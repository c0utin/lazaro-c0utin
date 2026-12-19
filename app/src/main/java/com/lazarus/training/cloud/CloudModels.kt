package com.lazarus.training.cloud

import com.lazarus.training.BuildConfig
import com.lazarus.training.data.Backup
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import kotlinx.serialization.Serializable

object CloudConfig {
    val clientId = BuildConfig.WORKOS_CLIENT_ID
    val apiUrl = BuildConfig.CLOUD_API_URL.trimEnd('/')
    val redirectUri = "${BuildConfig.APPLICATION_ID}.auth://callback"
    val configured get() = clientId.matches(Regex("client_[A-Za-z0-9]+")) && apiUrl.startsWith("https://")
    const val MAX_CLOUD_BYTES = 5 * 1024 * 1024
    fun owner(userId: String) = "$clientId:$userId"
}

@Serializable
data class CloudUser(val id: String, val email: String)
@Serializable
data class StoredSession(val clientId: String, val user: CloudUser, val refreshToken: String, val sessionId: String)
@Serializable
data class PendingAuth(val state: String, val verifier: String, val createdAt: Long, val redirectUri: String)
@Serializable
data class CloudDiskState(
    val session: StoredSession? = null,
    val pendingAuth: PendingAuth? = null,
    val boundOwner: String? = null,
    val enabled: Boolean = false,
    val backendUrl: String = "",
    val deviceId: String = UUID.randomUUID().toString(),
    val nextSequence: Long = 1,
    val generation: String = UUID.randomUUID().toString(),
    val lastBackupAt: Long? = null,
    val lastBackupOwner: String? = null,
    val status: String = "Cloud backup is off.",
    // Last agent_sets row imported into Room, for agentCursorOwner. Restore resets it.
    val agentCursor: Long = 0,
    val agentCursorOwner: String? = null,
)

@Serializable
data class PendingUpload(
    val owner: String, val generation: String, val apiUrl: String,
    val id: String, val deviceId: String, val sequence: Long, val deviceName: String,
    val backupJson: String, val sha256: String,
)

@Serializable
data class CloudSnapshot(
    val id: String, val deviceId: String, val deviceName: String, val sequence: Long,
    val uploadedAt: Long, val createdAt: Long, val version: Int,
    val workoutCount: Int, val exerciseCount: Int, val setCount: Int,
    val byteCount: Int, val sha256: String,
)
@Serializable data class SnapshotList(val backups: List<CloudSnapshot>)
@Serializable data class SnapshotResult(val backup: CloudSnapshot)
@Serializable data class CloudAccount(val owner: String)
@Serializable data class AgentSetList(val sets: List<com.lazarus.training.data.AgentSet>)

data class CloudState(
    val ready: Boolean = false, val configured: Boolean = CloudConfig.configured,
    val user: CloudUser? = null, val boundOwner: String? = null,
    val enabled: Boolean = false, val busy: Boolean = false,
    val status: String = "Loading cloud settings…", val lastBackupAt: Long? = null,
    val storageError: Boolean = false,
) {
    val accountMismatch get() = user != null && boundOwner != null && boundOwner != CloudConfig.owner(user.id)
}
data class CloudRestore(val backup: Backup, val owner: String)

class CloudFailure(message: String, val retryable: Boolean = false, val code: String = "") : Exception(message)
class SessionExpired : Exception("Your cloud sign-in expired. Sign in again; your workouts are still on this device.")

fun randomToken(): String = ByteArray(32).also { SecureRandom().nextBytes(it) }.let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
fun pkceChallenge(verifier: String): String = Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
fun sha256(text: String): String = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
fun canUpload(state: CloudDiskState, owner: String) = state.enabled && state.boundOwner == owner && state.session?.let { it.clientId == CloudConfig.clientId && CloudConfig.owner(it.user.id) == owner } == true
fun pendingMatches(pending: PendingUpload, state: CloudDiskState, owner: String, apiUrl: String) = pending.owner == owner && pending.generation == state.generation && pending.apiUrl == apiUrl && pending.deviceId == state.deviceId
