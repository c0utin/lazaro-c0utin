package com.lazarus.training.cloud

import android.content.Context
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.lazarus.training.BuildConfig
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

class CloudManager(
    context: Context,
    private val repository: TrainingRepository,
    http: CloudHttp = CloudHttp(),
    private val store: SecureCloudStore = SecureCloudStore(context.applicationContext),
) {
    private val work = WorkManager.getInstance(context.applicationContext)
    private val auth = WorkOSAuth(http)
    private val api = CloudApi(http)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // This also serializes refresh-token rotation and account/restore transitions.
    private val operations = Mutex()
    private val initialized = CompletableDeferred<Unit>()
    @Volatile private var disk = CloudDiskState()
    private var tokens: WorkOSAuth.Tokens? = null
    private var healthy = true
    private val _state = MutableStateFlow(CloudState())
    val state = _state.asStateFlow()

    init {
        scope.launch {
            try {
                disk = store.read()
                if (disk.backendUrl != CloudConfig.apiUrl || disk.session?.clientId?.let { it != CloudConfig.clientId } == true) {
                    save(disk.copy(enabled = false, backendUrl = CloudConfig.apiUrl, session = disk.session?.takeIf { it.clientId == CloudConfig.clientId }, pendingAuth = null, generation = UUID.randomUUID().toString(), lastBackupAt = null, lastBackupOwner = null, status = "Confirm the cloud connection before uploading."))
                    store.clearPending()
                }
                publish()
                if (disk.enabled && CloudConfig.configured) schedulePeriodic()
            } catch (_: Exception) {
                healthy = false
                _state.value = CloudState(ready = true, storageError = true, status = "Saved cloud credentials could not be opened. Reset the cloud connection; local workouts are unchanged.")
            } finally { initialized.complete(Unit) }
        }
    }

    private fun save(value: CloudDiskState) { store.write(value); disk = value; publish() }
    private fun publish(busy: Boolean = _state.value.busy) {
        _state.value = CloudState(ready = true, user = disk.session?.user, boundOwner = disk.boundOwner,
            enabled = disk.enabled, busy = busy, status = disk.status,
            lastBackupAt = disk.lastBackupAt.takeIf { disk.lastBackupOwner == disk.session?.let { CloudConfig.owner(it.user.id) } }, storageError = !healthy)
    }
    private suspend fun <T> operation(requireHealthy: Boolean = true, block: suspend () -> T): T = withContext(Dispatchers.IO) {
        initialized.await()
        operations.withLock {
            check(!requireHealthy || healthy) { "Reset the cloud connection before trying again." }
            publish(true)
            try { block() }
            catch (error: CancellationException) { throw error }
            catch (error: SessionExpired) {
                tokens = null
                save(disk.copy(session = null, status = error.message.orEmpty()))
                throw error
            } catch (error: Exception) {
                val message = if (error is CloudFailure || error is IllegalArgumentException || error is IllegalStateException) error.message ?: "Cloud operation failed." else "Cloud operation failed. Your local data is unchanged."
                runCatching { save(disk.copy(status = message)) }
                throw CloudFailure(message, (error as? CloudFailure)?.retryable ?: false, (error as? CloudFailure)?.code.orEmpty())
            } finally { publish(false) }
        }
    }

    private suspend fun accessToken(): String {
        val session = disk.session ?: throw SessionExpired()
        require(session.clientId == CloudConfig.clientId) { "Sign in to the configured WorkOS environment." }
        tokens?.takeIf { it.stored.user.id == session.user.id && it.expiresAt > System.currentTimeMillis() + 60_000 }?.let { return it.accessToken }
        val refreshed = auth.refresh(session)
        // Persist the rotated refresh token before another operation can use it.
        save(disk.copy(session = refreshed.stored))
        tokens = refreshed
        return refreshed.accessToken
    }
    private fun owner(): String = disk.session?.let { CloudConfig.owner(it.user.id) } ?: throw SessionExpired()
    private fun invalidateUploads(status: String) {
        save(disk.copy(enabled = false, generation = UUID.randomUUID().toString(), status = status))
        store.clearPending()
        work.cancelUniqueWork(ONCE)
        work.cancelUniqueWork(PERIODIC)
        work.cancelUniqueWork(PULL)
    }

    suspend fun beginSignIn(): String = operation {
        require(CloudConfig.configured) { "Set the cloud API URL and WorkOS client ID for this build first." }
        invalidateUploads("Cloud uploads are paused while signing in.")
        val pending = PendingAuth(randomToken(), randomToken(), System.currentTimeMillis(), CloudConfig.redirectUri)
        save(disk.copy(pendingAuth = pending))
        WorkOSAuth.authorizeUrl(pending, CloudConfig.clientId)
    }
    suspend fun finishSignIn(uri: String) = operation {
        val pending = requireNotNull(disk.pendingAuth) { "No sign-in is pending. Start sign-in from Backup." }
        val code = WorkOSAuth.callbackCode(uri, pending)
        // Consume the validated callback once, before the network request.
        save(disk.copy(pendingAuth = null))
        val authenticated = auth.exchange(code, pending.verifier, pending.redirectUri)
        save(disk.copy(session = authenticated.stored, enabled = false, status = "Signed in. Confirm the account before enabling uploads."))
        tokens = authenticated
    }
    suspend fun signOut(): String? = operation {
        val sessionId = disk.session?.sessionId
        invalidateUploads("Signed out of cloud backup. Local workouts were kept.")
        tokens = null
        save(disk.copy(session = null, pendingAuth = null))
        sessionId?.let(WorkOSAuth::logoutUrl)
    }
    suspend fun enable() = operation {
        val owner = owner()
        require(disk.boundOwner == null || disk.boundOwner == owner) { "These local workouts are associated with another account. Sign into that account or explicitly restore the current account's backup first." }
        require(api.account(accessToken()) == owner) { "The server is configured for a different WorkOS environment." }
        save(disk.copy(boundOwner = owner, enabled = true, status = "Cloud backup enabled. A backup is queued."))
        schedulePeriodic()
        scheduleBackup()
    }
    suspend fun disable() = operation { invalidateUploads("Automatic cloud backup is off. Saved cloud snapshots were kept.") }
    suspend fun list(): List<CloudSnapshot> = operation { api.list(accessToken()) }
    suspend fun download(snapshot: CloudSnapshot): CloudRestore = operation {
        val owner = owner()
        CloudRestore(api.download(accessToken(), snapshot), owner)
    }

    // Called from the serialized local edit queue. No cloud call is made here.
    // The shared lock prevents a pending upload from crossing a restore boundary.
    suspend fun restore(cloudOwner: String?, replaceLocalData: suspend () -> Unit) = operation(requireHealthy = cloudOwner != null) {
        if (cloudOwner != null) require(owner() == cloudOwner) { "The signed-in account changed. Select the backup again." }
        if (!healthy || (disk.session == null && disk.boundOwner == null && !disk.enabled && cloudOwner == null)) {
            // File restore must work even if cloud credentials are inaccessible.
            // Removing only cloud connection files makes future uploads opt-in again.
            work.cancelUniqueWork(ONCE); work.cancelUniqueWork(PERIODIC)
            store.clearConnectionFiles()
            tokens = null
            disk = CloudDiskState(backendUrl = CloudConfig.apiUrl, status = "Local data restored. Cloud backup is off.")
            replaceLocalData()
            publish()
            return@operation
        }
        invalidateUploads("Uploads paused for restore.")
        replaceLocalData()
        save(disk.copy(boundOwner = cloudOwner, enabled = false, lastBackupAt = null, lastBackupOwner = null, agentCursor = 0, agentCursorOwner = null,
            status = "Data restored. Confirm the account to enable cloud backups for this library."))
    }

    /**
     * Imports sets logged by the personal agent. Needs the same explicit account association
     * as uploads, and advances the cursor only after Room commits, so a crash replays a page
     * (imports are idempotent by set ID). Returns how many sets were added.
     */
    suspend fun pullAgentSets(): Int = operation {
        if (!CloudConfig.configured || disk.session == null) return@operation 0
        val owner = owner()
        if (!canUpload(disk, owner)) return@operation 0
        var cursor = if (disk.agentCursorOwner == owner) disk.agentCursor else 0L
        var imported = 0
        while (true) {
            val page = api.agentSets(accessToken(), cursor)
            if (page.isEmpty()) break
            check(page.all { it.seq > cursor }) { "The server returned agent sets out of order." }
            imported += repository.importAgentSets(page)
            cursor = page.maxOf { it.seq }
            save(disk.copy(agentCursor = cursor, agentCursorOwner = owner))
        }
        if (imported > 0) save(disk.copy(status = "Imported ${if (imported == 1) "1 set" else "$imported sets"} from your agent."))
        imported
    }

    fun schedulePull() {
        scope.launch {
            initialized.await() // Called from onStart, possibly before saved settings load.
            val value = disk
            val owner = value.session?.let { CloudConfig.owner(it.user.id) } ?: return@launch
            if (!CloudConfig.configured || !healthy || !canUpload(value, owner)) return@launch
            runCatching {
                work.enqueueUniqueWork(PULL, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<CloudBackupWorker>().setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setInputData(workDataOf("pullOnly" to true)).build())
            }
        }
    }

    fun scheduleBackup(manual: Boolean = false) {
        val value = disk
        val owner = value.session?.let { CloudConfig.owner(it.user.id) } ?: return
        if (!CloudConfig.configured || !healthy || !canUpload(value, owner)) return
        val request = OneTimeWorkRequestBuilder<CloudBackupWorker>().setConstraints(constraints())
            .setInputData(workDataOf("owner" to owner, "generation" to value.generation))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
        try {
            work.enqueueUniqueWork(ONCE, if (manual) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.APPEND_OR_REPLACE, request)
            _state.value = _state.value.copy(status = "Backup queued. Waiting for network and sufficient battery.")
        } catch (_: Exception) {
            _state.value = _state.value.copy(status = "Could not queue a cloud backup. Your workout is saved locally; try Back up now.")
        }
    }
    private fun schedulePeriodic() {
        work.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<CloudBackupWorker>(12, TimeUnit.HOURS).setConstraints(constraints())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build())
    }
    private fun constraints() = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build()

    suspend fun upload(expectedOwner: String?, expectedGeneration: String?) = operation {
        if (!CloudConfig.configured || disk.session == null) return@operation
        val owner = owner()
        if (!canUpload(disk, owner) || (expectedOwner != null && expectedOwner != owner) || (expectedGeneration != null && expectedGeneration != disk.generation)) return@operation
        save(disk.copy(status = "Uploading a cloud backup…"))
        var pending = runCatching { store.pending() }.getOrElse { store.clearPending(); null }
        if (pending != null && (!pendingMatches(pending, disk, owner, CloudConfig.apiUrl) || pending.sha256 != sha256(pending.backupJson))) { store.clearPending(); pending = null }
        if (pending == null) {
            val raw = BackupCodec.encode(repository.backup())
            require(raw.toByteArray(Charsets.UTF_8).size <= CloudConfig.MAX_CLOUD_BYTES) { "Cloud backups are limited to 5 MB. Export this backup to a file instead." }
            val sequence = disk.nextSequence
            save(disk.copy(nextSequence = sequence + 1))
            pending = PendingUpload(owner, disk.generation, CloudConfig.apiUrl, UUID.randomUUID().toString(), disk.deviceId, sequence,
                "${Build.MANUFACTURER} ${Build.MODEL}${if (BuildConfig.DEBUG) " · development" else ""}".take(80), raw, sha256(raw))
            store.pending(pending)
        }
        try {
            val result = api.upload(accessToken(), pending)
            store.clearPending()
            save(disk.copy(lastBackupAt = result.uploadedAt, lastBackupOwner = owner, status = "Cloud backup saved."))
        } catch (error: CloudFailure) {
            if (!error.retryable) store.clearPending()
            throw error
        }
    }

    suspend fun reset() = withContext(Dispatchers.IO) {
        initialized.await()
        operations.withLock {
            work.cancelUniqueWork(ONCE); work.cancelUniqueWork(PERIODIC)
            tokens = null; healthy = false
            disk = CloudDiskState(backendUrl = CloudConfig.apiUrl, status = "Cloud connection reset. Local workouts were kept.")
            try { store.reset(); store.write(disk); healthy = true }
            finally { publish(false) }
        }
    }

    companion object { private const val ONCE = "lazarus-cloud-backup"; private const val PERIODIC = "lazarus-cloud-backup-periodic"; private const val PULL = "lazarus-agent-pull" }
}
