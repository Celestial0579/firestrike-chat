// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.repository

import io.github.celestial0579.owuiclient.data.auth.AuthKind
import io.github.celestial0579.owuiclient.data.auth.Credentials
import io.github.celestial0579.owuiclient.data.auth.accountKey
import io.github.celestial0579.owuiclient.data.auth.resetOnAccountChange
import io.github.celestial0579.owuiclient.data.dto.ComposerConfig
import io.github.celestial0579.owuiclient.data.dto.ComposerFeatures
import io.github.celestial0579.owuiclient.ui.chat.serverWebSearchSwitch
import io.github.celestial0579.owuiclient.ui.chat.webSearchAvailable
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression (Tim 12/26): API key sign-in cached the public config (no feature switches), the SSO
 * sign-in a few minutes later got that stale answer and the chat offered no web search.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AccountConfigCacheTest {
    private val server = "https://chat.example.org"
    private val apiKey = Credentials(kind = AuthKind.API_KEY, token = "sk-test")
    private val session = Credentials(kind = AuthKind.JWT, token = "jwt", userEmail = "user@example.org")
    private val publicConfig = ComposerConfig()
    private val sessionConfig = ComposerConfig(features = ComposerFeatures(enableWebSearch = true))

    private fun offered(c: ComposerConfig) =
        webSearchAvailable(serverWebSearchSwitch(c.features != null, c.features?.enableWebSearch), modelAllows = true)

    @Test
    fun keyLoginThenSsoWithinTtlOffersWebSearch() = runTest {
        var now = 0L
        val cache = AccountConfigCache<ComposerConfig>(ttlMs = 10L * 60L * 1000L, clock = { now })
        val answers = ArrayDeque(listOf(publicConfig, sessionConfig))
        var loads = 0
        val load: suspend () -> ComposerConfig? = { loads++; answers.removeFirst() }

        assertEquals(publicConfig, cache.get(server, apiKey.accountKey(), load = load))
        now += 2L * 60L * 1000L // SSO sign-in 2 minutes later
        val afterSso = cache.get(server, session.accountKey(), load = load)!!
        assertEquals(2, loads)
        assertTrue(offered(afterSso))
    }

    @Test
    fun sameAccountWithinTtlUsesTheCache() = runTest {
        var loads = 0
        val cache = AccountConfigCache<ComposerConfig>(ttlMs = 1_000L, clock = { 0L })
        cache.get(server, session.accountKey()) { loads++; sessionConfig }
        cache.get(server, session.accountKey()) { loads++; sessionConfig }
        assertEquals(1, loads)
        cache.get(server, session.accountKey(), fresh = true) { loads++; sessionConfig }
        assertEquals(2, loads)
    }

    @Test
    fun failedReadIsNotCached() = runTest {
        val cache = AccountConfigCache<ComposerConfig>(ttlMs = 1_000L, clock = { 0L })
        assertNull(cache.get(server, "a") { null })
        assertEquals(sessionConfig, cache.get(server, "a") { sessionConfig })
    }

    @Test
    fun unknownSwitchesOfferWebSearchButOffDoesNot() {
        assertTrue(offered(publicConfig)) // API key: server decides
        assertTrue(offered(sessionConfig))
        assertFalse(offered(ComposerConfig(features = ComposerFeatures(enableWebSearch = false))))
        assertFalse(webSearchAvailable(null, modelAllows = false))
    }

    @Test
    fun everyCredentialChangeResetsTheCaches() = runTest {
        val creds = MutableStateFlow<Credentials?>(apiKey)
        var resets = 0
        resetOnAccountChange(backgroundScope, creds, listOf({ resets++ }, { resets += 10 }))
        runCurrent()
        assertEquals(0, resets) // first value: nothing cached yet for an earlier account
        creds.value = null // sign-out
        runCurrent()
        assertEquals(11, resets)
        creds.value = session // SSO sign-in
        runCurrent()
        assertEquals(22, resets)
        creds.value = session.copy(token = "jwt2") // token refresh, same user: keep caches
        runCurrent()
        assertEquals(22, resets)
    }

    @Test
    fun accountKeySeparatesSignIns() {
        assertNull((null as Credentials?).accountKey())
        assertNotEquals(apiKey.accountKey(), session.accountKey())
        assertEquals(session.accountKey(), session.copy(token = "other").accountKey())
        assertNotEquals(apiKey.accountKey(), apiKey.copy(token = "sk-other").accountKey())
        assertNotEquals(session.accountKey(), session.copy(userEmail = "b@example.org").accountKey())
    }
}
