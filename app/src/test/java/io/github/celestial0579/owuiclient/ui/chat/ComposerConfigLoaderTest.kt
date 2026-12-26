// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.chat

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The composer's server config is read again after a failed read and after sign-in / account switch. */
@OptIn(ExperimentalCoroutinesApi::class)
class ComposerConfigLoaderTest {

    private class Fake(var answers: MutableList<String?>) {
        var loads = 0
        var resets = 0
        val fresh = mutableListOf<Boolean>()
        val applied = mutableListOf<String>()
        suspend fun load(fresh: Boolean): String? {
            loads++
            this.fresh += fresh
            return if (answers.isEmpty()) null else answers.removeAt(0)
        }
    }

    @Test
    fun failedFirstReadIsRetried() = runTest {
        val f = Fake(mutableListOf(null, "web-on"))
        val accounts = MutableStateFlow<String?>("a")
        val loader = ComposerConfigLoader(backgroundScope, accounts, f::load, { f.resets++ }, { f.applied += it })
        loader.start()
        runCurrent()
        assertEquals(1, f.loads)
        assertFalse(loader.loaded)
        advanceTimeBy(5_001)
        assertEquals(2, f.loads)
        assertEquals(listOf("web-on"), f.applied)
        assertTrue(loader.loaded)
    }

    @Test
    fun openingTheMenuRetriesAtOnce() = runTest {
        val f = Fake(mutableListOf(null, "web-on"))
        val loader = ComposerConfigLoader(backgroundScope, MutableStateFlow<String?>("a"), f::load, { f.resets++ }, { f.applied += it })
        loader.start()
        runCurrent()
        loader.retryNow()
        runCurrent()
        assertEquals(listOf("web-on"), f.applied)
        loader.retryNow() // already loaded: no further read
        runCurrent()
        assertEquals(2, f.loads)
    }

    @Test
    fun accountChangeReadsAgain() = runTest {
        val f = Fake(mutableListOf("web-off", "web-on"))
        val accounts = MutableStateFlow<String?>("a")
        val loader = ComposerConfigLoader(backgroundScope, accounts, f::load, { f.resets++ }, { f.applied += it })
        loader.start()
        runCurrent()
        accounts.value = null // signed out: nothing read
        runCurrent()
        assertEquals(1, f.loads)
        accounts.value = "b" // signed in again (other account)
        runCurrent()
        assertEquals(listOf("web-off", "web-on"), f.applied)
        assertEquals(2, f.resets)
    }

    @Test
    fun givesUpAfterTheLastPause() = runTest {
        val f = Fake(mutableListOf())
        val loader = ComposerConfigLoader(backgroundScope, MutableStateFlow<String?>("a"), f::load, {}, { f.applied += it })
        loader.start()
        advanceTimeBy(10L * 60L * 1000L)
        assertEquals(4, f.loads) // first read + 3 retries
        assertTrue(f.applied.isEmpty())
    }

    @Test
    fun answerWithoutSwitchesIsReadAgainFreshWhenTheMenuOpens() = runTest {
        // API key: /api/config has no feature switches -> applied, but "+" reads again (no cache).
        val f = Fake(mutableListOf("public", "session"))
        val loader = ComposerConfigLoader(
            backgroundScope, MutableStateFlow<String?>("a"), f::load, {}, { f.applied += it },
            complete = { it != "public" },
        )
        loader.start()
        runCurrent()
        assertEquals(listOf("public"), f.applied)
        assertFalse(loader.loaded)
        advanceTimeBy(10L * 60L * 1000L)
        assertEquals(1, f.loads) // no timed retries for a complete read
        loader.retryNow()
        runCurrent()
        assertEquals(listOf("public", "session"), f.applied)
        assertEquals(listOf(false, true), f.fresh)
        assertTrue(loader.loaded)
    }

    /** Server config as the composer applies it: switches known (session) or not (API key). */
    private data class Cfg(val known: Boolean, val web: Boolean?)

    private fun menuOffersWebSearch(c: Cfg) = webSearchAvailable(serverWebSearchSwitch(c.known, c.web), modelAllows = true)

    @Test
    fun reLoginInTheOpenChatKeepsWebSearchInTheMenu() = runTest {
        val answers = mutableListOf(Cfg(true, true), Cfg(true, true))
        var offered = false
        var loads = 0
        val accounts = MutableStateFlow<String?>("SESSION|user@example.org")
        val loader = ComposerConfigLoader(
            backgroundScope, accounts, { _ -> loads++; answers.removeAt(0) }, {}, { offered = menuOffersWebSearch(it) },
            complete = { it.known },
        )
        loader.start()
        runCurrent()
        assertTrue(offered)
        accounts.value = null // signed out (session expired)
        runCurrent()
        accounts.value = "SESSION|user@example.org" // signed in again, same chat screen, no new chat
        runCurrent()
        assertEquals(2, loads)
        assertTrue(offered)
    }

    @Test
    fun apiKeyThenPasswordSignInShowsWebSearchWithTheServersSwitch() = runTest {
        // API key: public config without switches; then password sign-in: switches known.
        val answers = mutableListOf(Cfg(false, null), Cfg(true, true))
        var offered = false
        val accounts = MutableStateFlow<String?>("API_KEY|123")
        val loader = ComposerConfigLoader(
            backgroundScope, accounts, { _ -> answers.removeAt(0) }, {}, { offered = menuOffersWebSearch(it) },
            complete = { it.known },
        )
        loader.start()
        runCurrent()
        assertTrue(offered) // unknown: the menu still offers it, the server decides
        assertFalse(loader.loaded)
        accounts.value = "JWT|user@example.org"
        runCurrent()
        assertTrue(offered)
        assertTrue(loader.loaded)
    }

    @Test
    fun serverSwitchOffHidesWebSearch() {
        assertFalse(menuOffersWebSearch(Cfg(true, false)))
        assertFalse(menuOffersWebSearch(Cfg(true, null)))
    }
}
