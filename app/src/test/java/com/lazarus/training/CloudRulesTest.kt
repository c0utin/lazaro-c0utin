package com.lazarus.training

import com.lazarus.training.cloud.*
import org.junit.Assert.*
import org.junit.Test

class CloudRulesTest {
    private val redirect = "com.lazarus.training.debug.auth://callback"
    private val pending = PendingAuth("expected-state", "verifier", 1000, redirect)

    @Test fun pkceMatchesRfc7636AndUsesUrlSafeRandomness() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", sha256(""))
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", pkceChallenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
        val generated = List(100) { randomToken() }
        assertEquals(100, generated.distinct().size)
        assertTrue(generated.all { it.matches(Regex("[A-Za-z0-9_-]{43}")) })
    }
    @Test fun authorizationUrlContainsNoSecretAndUsesPkce() {
        val url = WorkOSAuth.authorizeUrl(pending, "client_public")
        assertTrue(url.startsWith("https://api.workos.com/user_management/authorize?"))
        assertTrue(url.contains("code_challenge_method=S256"))
        assertTrue(url.contains("provider=authkit"))
        assertFalse(url.contains("client_secret"))
        assertFalse(url.contains("code_verifier"))
    }
    @Test fun validatesCallbackTargetStateExpiryAndDuplicateParameters() {
        assertEquals("a+b", WorkOSAuth.callbackCode("$redirect?code=a%2Bb&state=expected-state", pending, 2000))
        for (uri in listOf(
            "$redirect?code=a&state=wrong", "$redirect?code=a&state=expected-state&state=other",
            "$redirect?code=a&state=expected-state&code=b", "$redirect?state=expected-state",
            "$redirect?state=expected-state&error=access_denied", "$redirect?code=a&state=expected-state#fragment",
            "other.auth://callback?code=a&state=expected-state", "$redirect/other?code=a&state=expected-state",
            "com.lazarus.training.debug.auth://callback:123?code=a&state=expected-state",
        )) assertThrows(IllegalArgumentException::class.java) { WorkOSAuth.callbackCode(uri, pending, 2000) }
        assertThrows(IllegalArgumentException::class.java) { WorkOSAuth.callbackCode("$redirect?code=a&state=expected-state", pending, 602000) }
        assertThrows(IllegalArgumentException::class.java) { WorkOSAuth.callbackCode("$redirect?code=a&state=expected-state", pending, 500) }
    }
    @Test fun uploadRequiresExplicitAssociationWithTheCurrentAccount() {
        val session = StoredSession(CloudConfig.clientId, CloudUser("user_alice", "alice@example.test"), "refresh", "sid")
        val owner = CloudConfig.owner("user_alice")
        val state = CloudDiskState(session = session, boundOwner = owner, enabled = true)
        assertTrue(canUpload(state, owner))
        assertFalse(canUpload(state.copy(enabled = false), owner))
        assertFalse(canUpload(state.copy(boundOwner = null), owner))
        assertFalse(canUpload(state.copy(session = null), owner))
        assertFalse(canUpload(state.copy(session = session.copy(user = CloudUser("user_bob", "bob@example.test"))), owner))
        assertFalse(canUpload(state.copy(session = session.copy(clientId = "client_different")), owner))
    }
    @Test fun queuedSnapshotsCannotCrossAccountRestoreBackendOrDeviceBoundaries() {
        val state = CloudDiskState(deviceId = "device", generation = "generation")
        val upload = PendingUpload("owner", "generation", "https://backup.example", "id", "device", 1, "Phone", "{}", sha256("{}"))
        assertTrue(pendingMatches(upload, state, "owner", "https://backup.example"))
        assertFalse(pendingMatches(upload, state, "other-owner", "https://backup.example"))
        assertFalse(pendingMatches(upload, state.copy(generation = "after-restore"), "owner", "https://backup.example"))
        assertFalse(pendingMatches(upload, state.copy(deviceId = "other-device"), "owner", "https://backup.example"))
        assertFalse(pendingMatches(upload, state, "owner", "https://other.example"))
    }
}
