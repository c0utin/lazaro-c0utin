package com.lazarus.training

import com.lazarus.training.cloud.*
import java.util.Base64
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class CloudHttpTest {
    private fun client(status: Int, body: String, inspect: (Request) -> Unit = {}): CloudHttp = CloudHttp(OkHttpClient.Builder().addInterceptor {
        inspect(it.request())
        Response.Builder().request(it.request()).protocol(Protocol.HTTP_1_1).code(status).message("test")
            .body(body.toResponseBody("application/json".toMediaType())).build()
    }.build())

    @Test fun responseReadsAreBounded() = runBlocking {
        val request = Request.Builder().url("https://test.invalid").build()
        assertEquals("hello", client(200, "hello").execute(request, 100).body)
        try { client(200, "x".repeat(101)).execute(request, 100); fail("Oversized response accepted") } catch (_: CloudFailure) { }
    }
    @Test fun refreshUsesPublicClientAndReturnsRotatedCredentials() = runBlocking {
        val claims = """{"sub":"user_alice","sid":"session_new","exp":2000000000}"""
        val access = "header." + Base64.getUrlEncoder().withoutPadding().encodeToString(claims.toByteArray()) + ".signature"
        val response = """{"access_token":"$access","refresh_token":"rotated-secret","user":{"id":"user_alice","email":"alice@example.test"}}"""
        val http = client(200, response) { request ->
            assertEquals("https://api.workos.com/user_management/authenticate", request.url.toString())
            val buffer = okio.Buffer(); request.body!!.writeTo(buffer)
            val json = Json.parseToJsonElement(buffer.readUtf8()).jsonObject
            assertEquals("refresh_token", json.getValue("grant_type").jsonPrimitive.content)
            assertEquals("previous-secret", json.getValue("refresh_token").jsonPrimitive.content)
            assertFalse(json.containsKey("client_secret"))
        }
        val session = StoredSession(CloudConfig.clientId, CloudUser("user_alice", "alice@example.test"), "previous-secret", "sid")
        val result = WorkOSAuth(http).refresh(session)
        assertEquals("rotated-secret", result.stored.refreshToken)
        assertEquals("session_new", result.stored.sessionId)
    }
    @Test fun onlyInvalidCredentialsExpireSessionNotTemporaryServerFailures() = runBlocking {
        val session = StoredSession(CloudConfig.clientId, CloudUser("user_alice", "alice@example.test"), "refresh", "sid")
        try { WorkOSAuth(client(400, """{"error":"invalid_grant"}""")).refresh(session); fail("Expected expired session") } catch (_: SessionExpired) { }
        try { WorkOSAuth(client(503, "unavailable")).refresh(session); fail("Expected transient failure") }
        catch (error: CloudFailure) { assertTrue(error.retryable) }
    }
}
