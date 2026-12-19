package com.lazarus.training.cloud

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class SecureCloudStore(context: Context, suffix: String = "main") {
    private val alias = "${context.packageName}.cloud.$suffix"
    private val file = AtomicFile(File(context.filesDir, "cloud/$suffix.enc"))
    private val pendingFile = AtomicFile(File(context.filesDir, "cloud/$suffix-upload.json"))
    private val json = Json { encodeDefaults = true }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        }.generateKey()
    }

    @Synchronized fun read(): CloudDiskState = readText()?.let { json.decodeFromString(it) } ?: CloudDiskState()

    @Synchronized fun write(state: CloudDiskState) = writeText(json.encodeToString(state))

    /** Decrypted file contents, or null when nothing is saved yet. */
    @Synchronized fun readText(): String? {
        if (!file.baseFile.exists()) return null
        require(file.baseFile.length() <= 256 * 1024) { "Cloud credential file is oversized." }
        val bytes = file.openRead().use { input ->
            val bytes = input.readBytes()
            require(bytes.size <= 256 * 1024) { "Cloud credential file is oversized." }
            bytes
        }
        require(bytes.size > 30 && bytes[0] == 1.toByte()) { "Invalid encrypted cloud settings." }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(1, 13)))
        return cipher.doFinal(bytes.copyOfRange(13, bytes.size)).toString(Charsets.UTF_8)
    }

    @Synchronized fun writeText(text: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val bytes = byteArrayOf(1) + cipher.iv + cipher.doFinal(text.toByteArray(Charsets.UTF_8))
        writeAtomic(file, bytes)
    }

    @Synchronized fun pending(): PendingUpload? {
        if (!pendingFile.baseFile.exists()) return null
        require(pendingFile.baseFile.length() <= CloudConfig.MAX_CLOUD_BYTES * 3L) { "Queued cloud backup is oversized." }
        return pendingFile.openRead().bufferedReader().use { json.decodeFromString(it.readText()) }
    }
    @Synchronized fun pending(value: PendingUpload) = writeAtomic(pendingFile, json.encodeToString(value).toByteArray(Charsets.UTF_8))
    @Synchronized fun clearPending() = pendingFile.delete()
    @Synchronized fun clearConnectionFiles() { file.delete(); pendingFile.delete() }
    @Synchronized fun reset() {
        clearConnectionFiles()
        KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(alias) }
    }

    private fun writeAtomic(target: AtomicFile, bytes: ByteArray) {
        target.baseFile.parentFile?.mkdirs()
        val output = target.startWrite()
        try { output.write(bytes); target.finishWrite(output) }
        catch (error: Exception) { target.failWrite(output); throw error }
    }
}
