package com.lazarus.training.cloud

import com.lazarus.training.data.BackupCodec
import java.net.URLEncoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class CloudApi(private val http: CloudHttp) {
    private val json = Json { ignoreUnknownKeys = true }
    private fun request(path: String, token: String): Request.Builder {
        require(CloudConfig.configured) { "Cloud backup has not been configured for this build." }
        return Request.Builder().url(CloudConfig.apiUrl + path).header("Authorization", "Bearer $token")
    }
    private fun checked(result: CloudHttp.Result): String {
        if (result.status in 200..299) return result.body
        val code = runCatching { json.parseToJsonElement(result.body).jsonObject["error"]?.jsonPrimitive?.content }.getOrNull().orEmpty()
        val message = when (result.status) {
            401 -> "Cloud authentication was rejected. Sign in again or check the server's WorkOS environment."
            403 -> "This WorkOS account is not enabled on the backup server."
            404 -> "This cloud backup no longer exists. Refresh the list."
            413 -> "Cloud backups are limited to 5 MB. You can still export this backup to a file."
            409 -> if (code == "obsolete_backup") "A newer backup from this device is already stored." else "The cloud backup conflicts with an existing backup or device limit."
            else -> if (result.status >= 500) "Cloud storage is unavailable. Your workouts remain saved locally." else "The backup server rejected this request. Use file export while checking the configuration."
        }
        throw CloudFailure(message, result.status == 429 || result.status >= 500, code)
    }
    suspend fun account(token: String): String = json.decodeFromString<CloudAccount>(checked(http.execute(request("/v1/account", token).get().build(), 4096))).owner
    suspend fun list(token: String): List<CloudSnapshot> = json.decodeFromString<SnapshotList>(checked(http.execute(request("/v1/backups", token).get().build(), 128 * 1024))).backups
    suspend fun agentSets(token: String, after: Long): List<com.lazarus.training.data.AgentSet> =
        json.decodeFromString<AgentSetList>(checked(http.execute(request("/v1/agent-sets?after=$after", token).get().build(), 1024 * 1024))).sets
    suspend fun upload(token: String, pending: PendingUpload): CloudSnapshot {
        val result = http.execute(request("/v1/backups/${pending.id}", token)
            .header("X-Device-Id", pending.deviceId)
            .header("X-Device-Name", URLEncoder.encode(pending.deviceName, "UTF-8").replace("+", "%20"))
            .header("X-Backup-Sequence", pending.sequence.toString())
            .put(pending.backupJson.toRequestBody("application/json".toMediaType())).build(), 16 * 1024)
        return json.decodeFromString<SnapshotResult>(checked(result)).backup.also {
            require(it.id == pending.id && it.sha256 == pending.sha256 && it.deviceId == pending.deviceId && it.sequence == pending.sequence) { "The server did not confirm the expected backup." }
        }
    }
    suspend fun download(token: String, snapshot: CloudSnapshot): com.lazarus.training.data.Backup {
        require(snapshot.id.matches(Regex("[0-9a-fA-F-]{36}"))) { "Invalid backup ID." }
        val result = http.execute(request("/v1/backups/${snapshot.id}", token).get().build())
        val raw = checked(result)
        require(sha256(raw) == snapshot.sha256 && result.checksum == snapshot.sha256) { "Backup checksum mismatch. Nothing has been restored." }
        return BackupCodec.decode(raw).also {
            require(it.exercises.size == snapshot.exerciseCount && it.workouts.size == snapshot.workoutCount && it.sets.size == snapshot.setCount) { "Backup metadata mismatch. Nothing has been restored." }
        }
    }
}
