// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.auth

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.celestial0579.owuiclient.data.api.ApiException
import io.github.celestial0579.owuiclient.data.dto.AuthTokenResponse
import io.github.celestial0579.owuiclient.data.secure.CredentialCipher
import io.github.celestial0579.owuiclient.data.secure.CredentialStore
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthHelpersTest {

    /** Test cipher: reversible XOR, so stored bytes differ from the plain text. */
    private class XorCipher : CredentialCipher {
        override fun encrypt(plain: ByteArray) = ByteArray(plain.size) { (plain[it].toInt() xor 0x5A).toByte() }
        override fun decrypt(blob: ByteArray) = encrypt(blob)
    }

    private fun newStore(): Pair<CredentialStore, File> {
        val dir = Files.createTempDirectory("owui-test").toFile()
        val file = File(dir, "credentials.preferences_pb")
        val ds = PreferenceDataStoreFactory.create(produceFile = { file })
        return CredentialStore(ds, XorCipher()) to file
    }

    @Test
    fun pkceMatchesRfc7636Vector() {
        assertEquals(
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            Pkce.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"),
        )
        val token = Pkce.randomToken()
        assertEquals(43, token.length)
        assertTrue(token.matches(Regex("[A-Za-z0-9_-]+")))
        assertTrue(Pkce.loopbackRedirect().matches(Regex("http://127\\.0\\.0\\.1:\\d+/callback")))
    }

    @Test
    fun ssoCallbackChecksState() {
        val r = SsoRequest("sid", "state123", "verifier", "http://127.0.0.1:50000/callback")
        assertEquals("abc", r.codeFromCallback("http://127.0.0.1:50000/callback?code=abc&state=state123"))
        assertNull(r.codeFromCallback("https://openwebui.example/auth"))
        try {
            r.codeFromCallback("http://127.0.0.1:50000/callback?code=abc&state=other")
            throw AssertionError("expected state mismatch")
        } catch (e: IllegalStateException) {
            // expected
        }
        assertFalse(r.toString().contains("verifier"))
    }

    @Test
    fun credentialStoreEncryptsAndNeverPrintsSecrets() = runBlocking {
        val (store, file) = newStore()
        val creds = Credentials(AuthKind.API_KEY, token = "sk-secretvalue")
        store.save(creds)
        assertFalse(String(file.readBytes(), Charsets.ISO_8859_1).contains("sk-secretvalue"))
        assertFalse(creds.toString().contains("sk-"))
        store.save(null)
        assertNull(store.load())
    }

    @Test
    fun refreshIsSingleFlightAndPersistsRequestId() = runBlocking {
        val (store, _) = newStore()
        store.save(
            Credentials(
                AuthKind.SESSION,
                token = "old",
                expiresAt = 1000,
                refreshToken = "r1",
                refreshExpiresAt = 999_999,
                sessionId = "s",
            ),
        )
        val seenRequestIds = mutableListOf<String>()
        var fail = true
        val manager = SessionManager(store, { rt, requestId ->
            seenRequestIds += requestId
            assertEquals("r1", rt)
            if (fail) throw ApiException.Network(java.io.IOException("lost"))
            AuthTokenResponse(token = "new", expiresAt = 5000.0, refreshToken = "r2", refreshExpiresAt = 999_999.0)
        }, clock = { 2000 })

        // First attempt fails (lost response): same request id must be reused on retry.
        assertEquals("old", manager.token())
        fail = false
        assertEquals("new", manager.token())
        assertEquals(2, seenRequestIds.size)
        assertEquals(seenRequestIds[0], seenRequestIds[1])

        val after = store.current!!
        assertEquals("r2", after.refreshToken)
        assertNull(after.pendingRefreshRequestId)
        // Another caller that saw the old token gets the new one without a second refresh.
        assertEquals("new", manager.refreshAfterUnauthorized("old"))
        assertEquals(2, seenRequestIds.size)
    }

    @Test
    fun revokedSessionClearsCredentials() = runBlocking {
        val (store, _) = newStore()
        store.save(Credentials(AuthKind.SESSION, token = "old", expiresAt = 0, refreshToken = "r1"))
        val manager = SessionManager(store, { _, _ -> throw ApiException.Unauthorized("Session expired or revoked.") }, clock = { 10 })
        assertNull(manager.refreshAfterUnauthorized("old"))
        assertNull(store.current)
    }

    @Test
    fun rejectedNonRenewableCredentialIsDropped() = runBlocking {
        val (store, _) = newStore()
        store.save(Credentials(AuthKind.API_KEY, token = "sk-revoked"))
        val manager = SessionManager(store, { _, _ -> throw AssertionError("no refresh for API keys") }, clock = { 10 })
        // A 401 for a token that was already replaced (new login meanwhile) changes nothing.
        assertNull(manager.refreshAfterUnauthorized("sk-older"))
        assertEquals("sk-revoked", store.current?.token)
        assertNull(manager.refreshAfterUnauthorized("sk-revoked"))
        assertNull(store.current)
    }

    @Test
    fun expiredJwtIsDroppedBeforeUse() = runBlocking {
        val (store, _) = newStore()
        store.save(Credentials(AuthKind.JWT, token = "jwt", expiresAt = 100))
        var now = 50L
        val manager = SessionManager(store, { _, _ -> throw AssertionError("no refresh for JWT") }, clock = { now })
        assertEquals("jwt", manager.token())
        now = 100
        assertNull(manager.token())
        assertNull(store.current)
    }
}
