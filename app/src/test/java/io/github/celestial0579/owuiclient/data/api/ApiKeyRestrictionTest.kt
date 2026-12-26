// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.api

import io.github.celestial0579.owuiclient.data.settings.AppSettings
import kotlinx.coroutines.test.runTest
import okhttp3.CookieJar
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * Open WebUI can restrict API keys to some endpoints; others then answer 403. The error marks
 * whether the refused request carried an API key, so the app can say why and offer a sign-in.
 */
class ApiKeyRestrictionTest {
    private lateinit var server: MockWebServer
    private val tokens = OwuiApiTest.FakeTokens()
    private lateinit var api: OwuiApi

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val base = (ServerUrl.parse(server.url("/").toString()) as ServerUrlResult.Ok).url
        api = OwuiApi({ AppSettings(server = base, httpAccepted = true) }, CookieJar.NO_COOKIES, tokens, "test")
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun forbidden() = MockResponse().setResponseCode(403)
        .setHeader("Content-Type", "application/json")
        .setBody("{\"detail\":\"API key not allowed to access this endpoint.\"}")

    private suspend fun voicesError(): ApiException.Http {
        try {
            api.voices()
        } catch (e: ApiException.Http) {
            return e
        }
        fail("expected 403")
        throw AssertionError()
    }

    @Test
    fun forbiddenWithApiKeyIsMarked() = runTest {
        tokens.current = "sk-test"
        server.enqueue(forbidden())
        val e = voicesError()
        assertEquals(403, e.code)
        assertTrue(e.apiKey)
        assertEquals("Bearer sk-test", server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun forbiddenWithSessionTokenIsNotMarked() = runTest {
        tokens.current = "session"
        server.enqueue(forbidden())
        assertFalse(voicesError().apiKey)
    }
}
