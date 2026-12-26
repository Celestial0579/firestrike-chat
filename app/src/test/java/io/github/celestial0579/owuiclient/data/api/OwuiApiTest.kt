// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.api

import io.github.celestial0579.owuiclient.data.settings.AppSettings
import io.github.celestial0579.owuiclient.data.sse.ChatStreamEvent
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.CookieJar
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class OwuiApiTest {
    private lateinit var server: MockWebServer
    private lateinit var api: OwuiApi
    private val tokens = FakeTokens()

    class FakeTokens : TokenProvider {
        var current: String? = "tkn"
        var refreshed: String? = null
        override fun token(): String? = current
        override fun refreshAfterUnauthorized(failedToken: String): String? = refreshed?.also { current = it }
    }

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

    private fun json(body: String, code: Int = 200) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    @Test
    fun streamsDirectModeCompletion() = runTest {
        val sse = buildString {
            append("data: {\"sources\":[{\"source\":{\"id\":\"s\"}}]}\n\n")
            append("data: {\"id\":\"x\",\"object\":\"chat.completion.chunk\",\"choices\":[{\"index\":0,\"delta\":{\"role\":\"assistant\",\"content\":\"Hello\"},\"finish_reason\":null}]}\n\n")
            append("data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\" world\"},\"finish_reason\":\"stop\"}]}\n\n")
            append("data: {\"choices\":[],\"usage\":{\"prompt_tokens\":1,\"completion_tokens\":2,\"total_tokens\":3}}\n\n")
            append("data: [DONE]\n\n")
        }
        server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream").setBody(sse))
        val body = buildJsonObject {
            put("model", "m1")
            put("stream", true)
            put("messages", JsonArray(listOf(buildJsonObject { put("role", "user"); put("content", "Hi") })))
        }
        val events = api.streamCompletion(body).toList()
        val text = events.filterIsInstance<ChatStreamEvent.Delta>().joinToString("") { it.content }
        assertEquals("Hello world", text)
        assertTrue(events.any { it is ChatStreamEvent.Usage })
        assertEquals(ChatStreamEvent.Done, events.last())

        val request = server.takeRequest()
        assertEquals("/api/chat/completions", request.path)
        assertEquals("Bearer tkn", request.getHeader("Authorization"))
        assertNull(request.getHeader("Origin"))
        val sent = OwuiJson.parseToJsonElement(request.body.readUtf8()) as JsonObject
        // Direct mode: none of the server-managed fields may be present.
        assertFalse(sent.containsKey("chat_id"))
        assertFalse(sent.containsKey("session_id"))
        assertFalse(sent.containsKey("parent_id"))
        assertEquals("m1", sent.str("model"))
    }

    @Test
    fun streamErrorBeforeStartIsTyped() = runTest {
        server.enqueue(json("{\"detail\":\"Model not found\"}", 400))
        try {
            api.streamCompletion(buildJsonObject { put("model", "x") }).toList()
            fail("expected error")
        } catch (e: ApiException.Http) {
            assertEquals(400, e.code)
            assertEquals("Model not found", e.detail)
        }
    }

    @Test
    fun retriesOnceAfterRefresh() = runTest {
        tokens.refreshed = "fresh"
        server.enqueue(json("{\"detail\":\"401 Unauthorized\"}", 401))
        server.enqueue(json("{\"data\":[{\"id\":\"m1\",\"name\":\"Model\"}]}"))
        val models = api.models()
        assertEquals("m1", models.single().id)
        assertEquals("Bearer tkn", server.takeRequest().getHeader("Authorization"))
        assertEquals("Bearer fresh", server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun resource401DoesNotRefreshOrSignOut() = runTest {
        tokens.refreshed = "fresh"
        server.enqueue(json("{\"detail\":\"We could not find what you're looking for :/\"}", 401))
        try {
            api.getChat("gone")
            fail("expected error")
        } catch (e: ApiException.Unauthorized) {
            assertEquals(1, server.requestCount)
            assertEquals("tkn", tokens.current)
        }
    }

    @Test
    fun tokenRejectionDetails() {
        assertTrue(isTokenRejection("Not authenticated"))
        assertTrue(isTokenRejection("Your session has expired or the token is invalid. Please sign in again."))
        assertTrue(isTokenRejection("401 Unauthorized"))
        assertTrue(isTokenRejection("Invalid token"))
        assertFalse(isTokenRejection("We could not find what you're looking for :/"))
        assertFalse(isTokenRejection("You do not have permission to access this resource. Please contact your administrator for assistance."))
        assertFalse(isTokenRejection(""))
        assertFalse(isTokenRejection(null))
    }

    @Test
    fun modelImageSeparatesMissingFromFailure() = runTest {
        server.enqueue(json("{\"detail\":\"Not Found\"}", 404))
        assertNull(api.modelImage("m1"))
        server.enqueue(json("{\"detail\":\"boom\"}", 500))
        try {
            api.modelImage("m1")
            fail("expected error")
        } catch (e: ApiException.Http) {
            assertEquals(500, e.code)
        }
        server.enqueue(MockResponse().setHeader("Content-Type", "image/png").setBody(okio.Buffer().write(ByteArray(10))))
        assertEquals(10, api.modelImage("m1")!!.size)
        server.enqueue(
            MockResponse().setHeader("Content-Type", "image/png")
                .setBody(okio.Buffer().write(ByteArray((OwuiApi.MAX_IMAGE_BYTES + 1).toInt()))),
        )
        assertNull(api.modelImage("m1"))
    }

    @Test
    fun configIsFetchedWithoutCredential() = runTest {
        server.enqueue(json("{\"status\":true,\"name\":\"Open WebUI\",\"version\":\"0.14.3\"}"))
        val config = api.getConfig()
        assertEquals("0.14.3", config.version)
        assertNull(server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun chatPagesAndPathEncoding() = runTest {
        server.enqueue(json("[{\"id\":\"c1\",\"title\":\"A\",\"updated_at\":1}]"))
        server.enqueue(json("true"))
        assertEquals("c1", api.listChats(2).single().id)
        assertEquals("/api/v1/chats/?page=2&include_folders=true", server.takeRequest().path)
        api.deleteChat("a b/c")
        val del = server.takeRequest()
        assertEquals("DELETE", del.method)
        assertEquals("/api/v1/chats/a%20b%2Fc", del.path)
    }

    @Test
    fun nonJsonAnswerIsNotOpenWebUi() = runTest {
        server.enqueue(json("not json"))
        try {
            api.models()
            fail("expected error")
        } catch (e: ApiException.NotOpenWebUi) {
            // expected
        }
    }

    @Test
    fun plainHttpNeedsConsent() = runTest {
        val base = (ServerUrl.parse(server.url("/").toString()) as ServerUrlResult.Ok).url
        val strict = OwuiApi({ AppSettings(server = base, httpAccepted = false) }, CookieJar.NO_COOKIES, tokens, "test")
        try {
            strict.models()
            fail("expected error")
        } catch (e: ApiException.InsecureHttpNotAccepted) {
            assertEquals(0, server.requestCount)
        }
    }
}
