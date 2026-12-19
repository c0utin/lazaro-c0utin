package com.lazarus.training.cloud

import android.content.Context
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.lazarus.training.LazarusApplication
import com.lazarus.training.data.AgentSet
import com.lazarus.training.data.BackupCodec
import com.lazarus.training.data.TrainingRepository
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Entered by the user on the phone and kept encrypted with the Android Keystore; never built into the APK. */
@Serializable
data class TursoSettings(
    val url: String = "",
    val token: String = "",
    val deviceId: String = UUID.randomUUID().toString(),
    // Last agent_sets row imported into Room. Restore resets it so agent sets replay.
    val agentCursor: Long = 0,
    val lastSnapshotSha: String? = null,
    val lastSyncAt: Long? = null,
    val status: String = "Not connected.",
)

data class TursoState(val ready: Boolean = false, val connected: Boolean = false, val url: String = "", val busy: Boolean = false, val status: String = "", val lastSyncAt: Long? = null)

/**
 * Direct sync with your own Turso database; no server in between. The phone imports sets your
 * agent logged (append-only agent_sets) into Room, then uploads a snapshot the agent reads.
 * Room stays the source of truth and logging never waits for this.
 */
class TursoSync(
    context: Context,
    private val repository: TrainingRepository,
    private val http: CloudHttp = CloudHttp(),
    private val store: SecureCloudStore = SecureCloudStore(context.applicationContext, "turso"),
) {
    private val work = WorkManager.getInstance(context.applicationContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val loaded = CompletableDeferred<Unit>()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private var settings = TursoSettings()
    private val _state = MutableStateFlow(TursoState())
    val state = _state.asStateFlow()

    init {
        scope.launch {
            try { settings = store.readText()?.let { json.decodeFromString<TursoSettings>(it) } ?: TursoSettings() }
            catch (_: Exception) { settings = TursoSettings(status = "Saved Turso settings could not be opened. Connect again; local workouts are unchanged.") }
            finally { publish(); loaded.complete(Unit) }
        }
    }

    private fun save(value: TursoSettings) { store.writeText(json.encodeToString(TursoSettings.serializer(), value)); settings = value; publish() }
    private fun publish(busy: Boolean = _state.value.busy) {
        _state.value = TursoState(true, settings.token.isNotEmpty(), settings.url, busy, settings.status, settings.lastSyncAt)
    }
    private suspend fun <T> locked(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        loaded.await()
        lock.withLock { publish(true); try { block() } finally { publish(false) } }
    }

    /** Checks the credentials and creates missing tables before saving anything. */
    suspend fun connect(url: String, token: String) = locked {
        val clean = url.trim().trimEnd('/')
        require(Regex("(libsql|https)://[A-Za-z0-9.-]+(:\\d+)?").matches(clean)) { "Use your database URL, like libsql://name-you.turso.io." }
        require(token.isNotBlank() && token.length <= 4096 && token.none { it.isWhitespace() }) { "Paste the database token without spaces." }
        query(clean, token.trim(), SCHEMA.map { Statement(it) })
        save(settings.copy(url = clean, token = token.trim(), agentCursor = 0, lastSnapshotSha = null, status = "Connected. Syncing…"))
        schedule()
    }

    suspend fun disconnect() = locked {
        work.cancelUniqueWork(WORK)
        store.clearConnectionFiles()
        settings = TursoSettings(status = "Disconnected. Local workouts were kept.")
        publish()
    }

    /** Imports agent sets, then uploads a snapshot when local data changed. Returns sets imported. */
    suspend fun sync(): Int = locked {
        if (settings.token.isEmpty()) return@locked 0
        try {
            var imported = 0
            while (true) {
                val rows = query(settings.url, settings.token, listOf(Statement(
                    "SELECT seq, id, exercise_id, exercise_name, muscle, weight, reps, rir, performed_at FROM agent_sets WHERE owner = ? AND seq > ? ORDER BY seq LIMIT 500",
                    listOf(OWNER, settings.agentCursor))))[0]
                if (rows.isEmpty()) break
                val page = rows.map { AgentSet(it.long("seq"), it.text("id"), it.text("exercise_id"), it.text("exercise_name"), it.text("muscle"),
                    it.text("weight"), it.text("reps"), it.text("rir"), it.long("performed_at")) }
                check(page.all { it.seq > settings.agentCursor }) { "Turso returned agent sets out of order." }
                imported += repository.importAgentSets(page)
                // Advance only after Room committed; a crash replays the page and duplicates are skipped by ID.
                save(settings.copy(agentCursor = page.maxOf { it.seq }))
            }
            uploadSnapshot()
            save(settings.copy(lastSyncAt = System.currentTimeMillis(), status = if (imported > 0) "Synced. Imported ${if (imported == 1) "1 set" else "$imported sets"} from your agent." else "Synced."))
            imported
        } catch (error: CancellationException) { throw error }
        catch (error: Exception) {
            save(settings.copy(status = error.message ?: "Sync failed. Your workouts are saved on this device."))
            throw error
        }
    }

    private suspend fun uploadSnapshot() {
        val backup = repository.backup()
        val raw = BackupCodec.encode(backup)
        val sha = sha256(raw)
        if (sha == settings.lastSnapshotSha) return
        require(raw.toByteArray(Charsets.UTF_8).size <= CloudConfig.MAX_CLOUD_BYTES) { "Your library is over 5 MB, too large for a snapshot. Agent sets still import." }
        val now = System.currentTimeMillis()
        val device = "${Build.MANUFACTURER} ${Build.MODEL}".take(80)
        query(settings.url, settings.token, listOf(
            Statement("INSERT OR IGNORE INTO devices(owner, device_id, name, last_sequence) VALUES (?, ?, ?, 0)", listOf(OWNER, settings.deviceId, device)),
            Statement("INSERT INTO snapshots(owner,id,device_id,device_name,sequence,uploaded_at,backup_created_at,format_version,workout_count,exercise_count,set_count,byte_count,sha256,backup_json) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                listOf(OWNER, UUID.randomUUID().toString(), settings.deviceId, device, now, now, backup.createdAt, backup.version, backup.workouts.size, backup.exercises.size, backup.sets.size, raw.toByteArray(Charsets.UTF_8).size, sha, raw)),
            Statement("UPDATE devices SET last_sequence = ?, name = ? WHERE owner = ? AND device_id = ?", listOf(now, device, OWNER, settings.deviceId)),
            Statement("DELETE FROM snapshots WHERE owner = ? AND device_id = ? AND id NOT IN (SELECT id FROM snapshots WHERE owner = ? AND device_id = ? ORDER BY sequence DESC LIMIT 10)",
                listOf(OWNER, settings.deviceId, OWNER, settings.deviceId)),
        ))
        save(settings.copy(lastSnapshotSha = sha))
    }

    /** Restore replaces local data; cancel queued sync first and replay agent sets afterwards. */
    suspend fun restore(replaceLocalData: suspend () -> Unit) {
        locked {
            work.cancelUniqueWork(WORK)
            replaceLocalData()
            if (settings.token.isNotEmpty()) save(settings.copy(agentCursor = 0, lastSnapshotSha = null))
        }
        schedule()
    }

    fun schedule() {
        scope.launch {
            loaded.await()
            if (settings.token.isEmpty()) return@launch
            runCatching {
                work.enqueueUniqueWork(WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, OneTimeWorkRequestBuilder<TursoSyncWorker>()
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build())
            }
        }
    }

    private class Statement(val sql: String, val args: List<Any?> = emptyList())
    private class Row(private val values: Map<String, String?>) {
        fun text(name: String) = values[name].orEmpty()
        fun long(name: String) = requireNotNull(values[name]?.toLongOrNull()) { "Turso returned an invalid $name." }
    }

    // Turso's HTTP API (/v2/pipeline). Statements run in order.
    private suspend fun query(url: String, token: String, statements: List<Statement>): List<List<Row>> {
        val body = buildJsonObject {
            putJsonArray("requests") {
                for (s in statements) add(buildJsonObject {
                    put("type", "execute")
                    putJsonObject("stmt") {
                        put("sql", s.sql)
                        putJsonArray("args") {
                            for (a in s.args) add(when (a) {
                                null -> buildJsonObject { put("type", "null") }
                                is Int, is Long -> buildJsonObject { put("type", "integer"); put("value", a.toString()) }
                                else -> buildJsonObject { put("type", "text"); put("value", a.toString()) }
                            })
                        }
                    }
                })
                add(buildJsonObject { put("type", "close") })
            }
        }
        val request = Request.Builder().url(url.replaceFirst("libsql://", "https://") + "/v2/pipeline").header("Authorization", "Bearer $token")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        val result = http.execute(request, 16 * 1024 * 1024)
        when {
            result.status == 401 || result.status == 403 -> throw CloudFailure("Turso rejected the token. Create a new one and connect again.")
            result.status == 429 || result.status >= 500 -> throw CloudFailure("Turso is unavailable. Sync will retry; your workouts are saved on this device.", retryable = true)
            result.status !in 200..299 -> throw CloudFailure("Turso rejected the request (HTTP ${result.status}). Check the database URL.")
        }
        return json.parseToJsonElement(result.body).jsonObject.getValue("results").jsonArray.take(statements.size).map { element ->
            val r = element.jsonObject
            if (r["type"]?.jsonPrimitive?.content != "ok") throw CloudFailure("Turso error: " + (r["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content ?: "unknown"))
            val res = r.getValue("response").jsonObject.getValue("result").jsonObject
            val cols = res.getValue("cols").jsonArray.map { it.jsonObject.getValue("name").jsonPrimitive.content }
            res.getValue("rows").jsonArray.map { row ->
                Row(cols.zip((row as JsonArray).map { cell -> (cell as JsonObject)["value"]?.let { (it as? JsonPrimitive)?.content } }).toMap())
            }
        }
    }

    companion object {
        /** Single-user database: the phone and the agent share this owner. */
        const val OWNER = "personal"
        private const val WORK = "lazarus-turso-sync"
        private val SCHEMA = listOf(
            "CREATE TABLE IF NOT EXISTS devices (owner TEXT NOT NULL, device_id TEXT NOT NULL, name TEXT NOT NULL, last_sequence INTEGER NOT NULL DEFAULT 0, PRIMARY KEY (owner, device_id))",
            "CREATE TABLE IF NOT EXISTS snapshots (owner TEXT NOT NULL, id TEXT NOT NULL, device_id TEXT NOT NULL, device_name TEXT NOT NULL, sequence INTEGER NOT NULL, uploaded_at INTEGER NOT NULL, backup_created_at INTEGER NOT NULL, format_version INTEGER NOT NULL, workout_count INTEGER NOT NULL, exercise_count INTEGER NOT NULL, set_count INTEGER NOT NULL, byte_count INTEGER NOT NULL, sha256 TEXT NOT NULL, backup_json TEXT NOT NULL, PRIMARY KEY (owner, id), UNIQUE (owner, device_id, sequence), FOREIGN KEY (owner, device_id) REFERENCES devices(owner, device_id))",
            "CREATE INDEX IF NOT EXISTS snapshots_by_owner_upload ON snapshots(owner, uploaded_at DESC)",
            "CREATE TABLE IF NOT EXISTS agent_sets (seq INTEGER PRIMARY KEY AUTOINCREMENT, owner TEXT NOT NULL, id TEXT NOT NULL, exercise_id TEXT NOT NULL, exercise_name TEXT NOT NULL, muscle TEXT NOT NULL, weight TEXT NOT NULL, reps TEXT NOT NULL, rir TEXT NOT NULL DEFAULT '', performed_at INTEGER NOT NULL, created_at INTEGER NOT NULL, UNIQUE (owner, id))",
            "CREATE INDEX IF NOT EXISTS agent_sets_by_owner_seq ON agent_sets(owner, seq)",
        )
    }
}

class TursoSyncWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = try {
        (applicationContext as LazarusApplication).turso.sync()
        Result.success()
    } catch (error: CancellationException) { throw error }
    catch (error: CloudFailure) { if (error.retryable) Result.retry() else Result.failure() }
    catch (_: Exception) { Result.failure() }
}
