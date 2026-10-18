package com.lazarus.training

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lazarus.training.cloud.*
import com.lazarus.training.data.*
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class CloudManagerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var database: LazarusDatabase
    private lateinit var repository: TrainingRepository
    private lateinit var store: SecureCloudStore
    private lateinit var manager: CloudManager
    private var user = "user_alice"
    private var loseNextAck = false
    private val uploads = mutableListOf<Triple<String, String, String>>()
    private val json = Json { encodeDefaults = true }
    private val fixture get() = Backup(exercises = listOf(Exercise("e", "Bench press", "Chest")), workouts = listOf(Workout("w", "Private workout", 1000)), entries = emptyList(), sets = emptyList())

    @Before fun setup() = runBlocking {
        check(context.packageName.endsWith(".uitest.debug") && CloudConfig.apiUrl == "https://backup.example.test") { "Run scripts/test-android.sh with the isolated test application." }
        database = Room.inMemoryDatabaseBuilder(context, LazarusDatabase::class.java).build()
        repository = TrainingRepository(database)
        repository.restore(fixture)
        store = SecureCloudStore(context, "manager-test-${UUID.randomUUID()}")
        val http = CloudHttp(OkHttpClient.Builder().retryOnConnectionFailure(false).addInterceptor { chain ->
            val request = chain.request()
            val response = when {
                request.url.host == "api.workos.com" -> {
                    val claims = """{"sub":"$user","sid":"session_test","exp":${System.currentTimeMillis() / 1000 + 600}}"""
                    val token = "h." + Base64.getUrlEncoder().withoutPadding().encodeToString(claims.toByteArray()) + ".s"
                    """{"access_token":"$token","refresh_token":"rotated-$user","user":{"id":"$user","email":"$user@example.test"}}"""
                }
                request.url.encodedPath == "/v1/account" -> json.encodeToString(CloudAccount(CloudConfig.owner(user)))
                request.method == "PUT" -> {
                    val buffer = okio.Buffer(); request.body!!.writeTo(buffer)
                    val raw = buffer.readUtf8()
                    uploads.add(Triple(request.url.encodedPath, request.header("X-Backup-Sequence")!!, raw))
                    if (loseNextAck) { loseNextAck = false; throw IOException("Simulated connection loss after upload") }
                    val backup = BackupCodec.decode(raw)
                    val snapshot = CloudSnapshot(request.url.pathSegments.last(), request.header("X-Device-Id")!!, "Test phone",
                        request.header("X-Backup-Sequence")!!.toLong(), System.currentTimeMillis(), backup.createdAt, backup.version,
                        backup.workouts.size, backup.exercises.size, backup.sets.size, raw.toByteArray().size, sha256(raw))
                    json.encodeToString(SnapshotResult(snapshot))
                }
                else -> error("Unexpected request in cloud test: ${request.url.encodedPath}")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("test")
                .body(response.toResponseBody("application/json".toMediaType())).build()
        }.build())
        manager = CloudManager(context, repository, http, store)
        manager.state.first { it.ready }
        Unit
    }
    @After fun cleanup() = runBlocking {
        if (::manager.isInitialized) manager.reset()
        if (::store.isInitialized) store.reset()
        if (::database.isInitialized) database.close()
    }
    private suspend fun signIn() {
        val url = URI(manager.beginSignIn())
        val params = url.rawQuery.split('&').associate {
            val pair = it.split('=', limit = 2)
            pair[0] to URLDecoder.decode(pair[1], "UTF-8")
        }
        manager.finishSignIn("${CloudConfig.redirectUri}?code=test-code&state=${params.getValue("state")}")
    }

    @Test fun retriesUseExactlyTheSameDurableSnapshotAndThenCaptureNewChanges() = runBlocking {
        signIn()
        assertFalse(manager.state.value.enabled)
        manager.upload(null, null)
        assertTrue(uploads.isEmpty())
        manager.enable()
        loseNextAck = true
        try { manager.upload(null, null); fail("Expected lost acknowledgement") } catch (error: CloudFailure) { assertTrue(error.retryable) }
        assertNotNull(store.pending())
        repository.addExercise("New exercise", listOf(MuscleContribution("chest", "primary", 1.0)))
        manager.upload(null, null)
        assertEquals(uploads[0], uploads[1])
        assertNull(store.pending())
        assertNotNull(manager.state.value.lastBackupAt)
        manager.upload(null, null)
        assertNotEquals(uploads[1].first, uploads[2].first)
        assertEquals(2, BackupCodec.decode(uploads[2].third).exercises.size)
    }

    @Test fun switchingAccountsAndFileRestoreCannotUploadThePreviousLibrary() = runBlocking {
        signIn(); manager.enable()
        loseNextAck = true
        try { manager.upload(null, null) } catch (_: CloudFailure) { }
        user = "user_bob"
        signIn()
        assertNull(store.pending())
        assertTrue(manager.state.value.accountMismatch)
        try { manager.enable(); fail("Cross-account association must be refused") } catch (_: CloudFailure) { }
        manager.upload(null, null)
        assertEquals(1, uploads.size)
        val empty = Backup(exercises = emptyList(), workouts = emptyList(), entries = emptyList(), sets = emptyList())
        manager.restore(CloudConfig.owner(user)) { repository.restore(empty) }
        assertFalse(manager.state.value.enabled)
        manager.enable(); manager.upload(null, null)
        assertTrue(BackupCodec.decode(uploads.last().third).workouts.isEmpty())
        val before = uploads.size
        manager.restore(null) { repository.restore(fixture) }
        assertNull(manager.state.value.boundOwner)
        assertFalse(manager.state.value.enabled)
        manager.upload(null, null)
        assertEquals(before, uploads.size)
        manager.signOut()
        assertNull(manager.state.value.user)
        assertEquals(1, repository.snapshot().workouts.size)
    }

    @Test fun fileRestoreWorksEvenWhenCloudCredentialsAreCorrupt() = runBlocking {
        val suffix = "broken-test-${UUID.randomUUID()}"
        val brokenStore = SecureCloudStore(context, suffix)
        brokenStore.write(CloudDiskState())
        File(context.filesDir, "cloud/$suffix.enc").writeBytes(byteArrayOf(0, 1, 2))
        val brokenManager = CloudManager(context, repository, store = brokenStore)
        try {
            brokenManager.state.first { it.ready }
            assertTrue(brokenManager.state.value.storageError)
            val empty = Backup(exercises = emptyList(), workouts = emptyList(), entries = emptyList(), sets = emptyList())
            brokenManager.restore(null) { repository.restore(empty) }
            assertTrue(repository.snapshot().workouts.isEmpty())
            assertFalse(brokenManager.state.value.enabled)
            assertNull(brokenStore.read().session)
        } finally { brokenManager.reset(); brokenStore.reset() }
    }

    @Test fun aCallbackIsConsumedOnceAndTheWrongStateDoesNotConsumeIt() = runBlocking {
        val url = URI(manager.beginSignIn())
        val state = url.rawQuery.split('&').first { it.startsWith("state=") }.substringAfter('=')
        try { manager.finishSignIn("${CloudConfig.redirectUri}?code=test&state=wrong"); fail("Wrong state accepted") } catch (_: CloudFailure) { }
        assertNotNull(store.read().pendingAuth)
        manager.finishSignIn("${CloudConfig.redirectUri}?code=test&state=$state")
        assertNull(store.read().pendingAuth)
        try { manager.finishSignIn("${CloudConfig.redirectUri}?code=test&state=$state"); fail("Callback replay accepted") } catch (_: CloudFailure) { }
        assertEquals("user_alice", manager.state.value.user!!.id)
    }
}
