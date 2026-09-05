package com.lazarus.training.cloud

import java.io.IOException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class CloudHttp(private val client: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(java.time.Duration.ofSeconds(10)).readTimeout(java.time.Duration.ofSeconds(30))
    .callTimeout(java.time.Duration.ofSeconds(45)).retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build()) {
    data class Result(val status: Int, val body: String, val checksum: String?)

    suspend fun execute(request: Request, maxBytes: Int = CloudConfig.MAX_CLOUD_BYTES): Result = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(CloudFailure("Cloud connection failed. A backup will retry when a connection is available.", true))
            }
            override fun onResponse(call: Call, response: Response) {
                try {
                    val result = response.use {
                        val body = requireNotNull(it.body) { "Empty response." }
                        if (body.contentLength() > maxBytes) throw CloudFailure("The server response exceeds the supported size.")
                        val output = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        val input = body.byteStream()
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (output.size() + count > maxBytes) throw CloudFailure("The server response exceeds the supported size.")
                            output.write(buffer, 0, count)
                        }
                        Result(it.code, output.toString(Charsets.UTF_8.name()), it.header("X-Backup-Sha256"))
                    }
                    if (continuation.isActive) continuation.resume(result)
                } catch (error: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(if (error is CloudFailure) error else CloudFailure("The cloud response could not be read. Please retry.", true))
                }
            }
        })
    }
}
