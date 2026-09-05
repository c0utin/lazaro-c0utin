package com.lazarus.training

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.lazarus.training.cloud.*
import java.io.File
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class CloudStorageTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun credentialsAreEncryptedAndPendingPkceSurvivesReopening() {
        val suffix = "test-${UUID.randomUUID()}"
        val store = SecureCloudStore(context, suffix)
        val state = CloudDiskState(
            session = StoredSession("client_test", CloudUser("user_test", "private@example.test"), "DO_NOT_STORE_PLAINTEXT_REFRESH_TOKEN", "session_test"),
            pendingAuth = PendingAuth("state", "private-verifier", 1000, "test.auth://callback"),
            boundOwner = "client_test:user_test", enabled = true,
        )
        try {
            store.write(state)
            assertEquals(state, SecureCloudStore(context, suffix).read())
            val encrypted = File(context.filesDir, "cloud/$suffix.enc").readBytes()
            assertFalse(encrypted.toString(Charsets.ISO_8859_1).contains("DO_NOT_STORE_PLAINTEXT_REFRESH_TOKEN"))
            assertFalse(encrypted.toString(Charsets.ISO_8859_1).contains("private-verifier"))
            store.write(state.copy(pendingAuth = null))
            assertNull(SecureCloudStore(context, suffix).read().pendingAuth)
            val tampered = File(context.filesDir, "cloud/$suffix.enc").readBytes()
            tampered[tampered.lastIndex] = (tampered.last().toInt() xor 1).toByte()
            File(context.filesDir, "cloud/$suffix.enc").writeBytes(tampered)
            assertThrows(Exception::class.java) { store.read() }
        } finally { store.reset() }
    }

    @Test fun pendingUploadSurvivesRestartAndResetNeverTouchesWorkoutFiles() {
        val suffix = "test-${UUID.randomUUID()}"
        val store = SecureCloudStore(context, suffix)
        val localData = File(context.filesDir, "local-workout-sentinel-$suffix")
        localData.writeText("local data")
        val pending = PendingUpload("owner", "generation", "https://example.test", "id", "device", 1, "Phone", "{}", sha256("{}"))
        try {
            store.pending(pending)
            assertEquals(pending, SecureCloudStore(context, suffix).pending())
            store.reset()
            assertNull(store.pending())
            assertNull(store.read().session)
            assertEquals("local data", localData.readText())
        } finally { store.reset(); localData.delete() }
    }
}
