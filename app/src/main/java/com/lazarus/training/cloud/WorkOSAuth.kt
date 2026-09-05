package com.lazarus.training.cloud

import java.net.URI
import java.net.URLEncoder
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class WorkOSAuth(private val http: CloudHttp) {
    data class Tokens(val stored: StoredSession, val accessToken: String, val expiresAt: Long)

    suspend fun exchange(code: String, verifier: String, redirectUri: String): Tokens = authenticate(buildJsonObject {
        put("client_id", CloudConfig.clientId); put("grant_type", "authorization_code")
        put("code", code); put("code_verifier", verifier); put("redirect_uri", redirectUri)
    }, refresh = false)

    suspend fun refresh(session: StoredSession): Tokens = authenticate(buildJsonObject {
        put("client_id", CloudConfig.clientId); put("grant_type", "refresh_token"); put("refresh_token", session.refreshToken)
    }, refresh = true).also {
        if (it.stored.user.id != session.user.id) throw CloudFailure("WorkOS returned a different account. Sign in again.")
    }

    private suspend fun authenticate(body: JsonObject, refresh: Boolean): Tokens {
        val result = http.execute(Request.Builder().url("https://api.workos.com/user_management/authenticate")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build(), 128 * 1024)
        if (result.status !in 200..299) {
            val code = runCatching { Json.parseToJsonElement(result.body).jsonObject["error"]?.jsonPrimitive?.content }.getOrNull()
            if (refresh && (result.status == 401 || code == "invalid_grant")) throw SessionExpired()
            throw CloudFailure("WorkOS sign-in could not finish. Check the client environment and callback registration, then retry.", result.status == 429 || result.status >= 500)
        }
        try {
            val json = Json.parseToJsonElement(result.body).jsonObject
            val user = json.getValue("user").jsonObject
            val access = json.getValue("access_token").jsonPrimitive.content
            // Read scheduling/logout hints only. The Worker verifies the JWT before
            // authorizing any request; decoding claims here is not authorization.
            val claims = Json.parseToJsonElement(String(Base64.getUrlDecoder().decode(access.split('.')[1]), Charsets.UTF_8)).jsonObject
            val id = user.getValue("id").jsonPrimitive.content
            require(id.matches(Regex("user_[A-Za-z0-9]+")) && claims.getValue("sub").jsonPrimitive.content == id)
            val stored = StoredSession(CloudConfig.clientId,
                CloudUser(id, user.getValue("email").jsonPrimitive.content),
                json.getValue("refresh_token").jsonPrimitive.content, claims.getValue("sid").jsonPrimitive.content)
            require(stored.refreshToken.isNotBlank())
            return Tokens(stored, access, claims.getValue("exp").jsonPrimitive.long * 1000)
        } catch (_: Exception) { throw CloudFailure("WorkOS returned an invalid sign-in response. Please sign in again.") }
    }

    companion object {
        fun authorizeUrl(pending: PendingAuth, clientId: String): String {
            val params = mapOf("client_id" to clientId, "response_type" to "code", "provider" to "authkit", "redirect_uri" to pending.redirectUri,
                "state" to pending.state, "code_challenge" to pkceChallenge(pending.verifier), "code_challenge_method" to "S256")
            return "https://api.workos.com/user_management/authorize?" + params.entries.joinToString("&") { "${it.key}=${encode(it.value)}" }
        }
        fun callbackCode(uri: String, pending: PendingAuth, now: Long = System.currentTimeMillis()): String {
            val received = URI(uri)
            val expected = URI(pending.redirectUri)
            require(received.scheme == expected.scheme && received.host == expected.host && received.path == expected.path && received.rawFragment == null && received.rawUserInfo == null && received.port == -1) { "Unexpected sign-in callback." }
            require(now - pending.createdAt in 0..600_000) { "This sign-in request expired. Start sign-in again." }
            val query = (received.rawQuery ?: "").split('&').filter { it.isNotEmpty() }.map {
                val pair = it.split('=', limit = 2)
                java.net.URLDecoder.decode(pair[0], "UTF-8") to java.net.URLDecoder.decode(pair.getOrElse(1) { "" }, "UTF-8")
            }
            require(query.map { it.first }.distinct().size == query.size) { "Duplicate callback parameters." }
            val params = query.toMap()
            require(params["state"] == pending.state) { "This callback does not match your sign-in request." }
            require(params["error"] == null) { "Sign-in was canceled or rejected. You can try again." }
            return requireNotNull(params["code"]?.takeIf { it.isNotBlank() && it.length <= 4096 }) { "No authorization code was returned." }
        }
        fun logoutUrl(sessionId: String) = "https://api.workos.com/user_management/sessions/logout?session_id=${encode(sessionId)}"
        private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")
    }
}
