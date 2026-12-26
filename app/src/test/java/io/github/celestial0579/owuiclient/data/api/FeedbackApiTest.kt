// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.api

import io.github.celestial0579.owuiclient.data.chat.ChatMessage
import io.github.celestial0579.owuiclient.data.chat.ChatTree
import io.github.celestial0579.owuiclient.data.chat.MessageFeedback
import io.github.celestial0579.owuiclient.data.dto.FeedbackForm
import io.github.celestial0579.owuiclient.data.settings.AppSettings
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.put
import okhttp3.CookieJar
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class FeedbackApiTest {
    private lateinit var server: MockWebServer
    private lateinit var api: OwuiApi

    private val tokens = object : TokenProvider {
        override fun token(): String? = "tkn"
        override fun refreshAfterUnauthorized(failedToken: String): String? = null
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

    private val feedbackAnswer =
        """{"id":"fb-1","user_id":"u","version":0,"type":"rating","data":{"rating":1},"meta":{},"created_at":1,"updated_at":2}"""

    private fun form(): FeedbackForm {
        val user = ChatMessage("u1", null, emptyList(), "user", "Hi", timestamp = 1)
        val answer = ChatMessage("a1", "u1", emptyList(), "assistant", "Hello", model = "llama", timestamp = 2)
        val tree = ChatTree().add(user).add(answer)
        val snapshot = buildJsonObject { put("id", "chat-1") }
        return MessageFeedback.form(tree, "a1", MessageFeedback.withRating(null, 1), "chat-1", snapshot, null)
    }

    @Test
    fun createFeedbackPostsTheWebAppBody() = runTest {
        server.enqueue(json(feedbackAnswer))
        val saved = api.createFeedback(form())
        assertEquals("fb-1", saved.id)
        assertEquals(1, (saved.data!!["rating"] as JsonPrimitive).int)

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/evaluations/feedback", request.path)
        assertEquals("Bearer tkn", request.getHeader("Authorization"))
        val body = OwuiJson.parseToJsonElement(request.body.readUtf8()) as JsonObject
        assertEquals(setOf("type", "data", "meta", "snapshot"), body.keys)
        assertEquals("rating", body.str("type"))
        val data = body.obj("data")!!
        assertEquals(1, (data["rating"] as JsonPrimitive).int)
        assertEquals("llama", data.str("model_id"))
        val meta = body.obj("meta")!!
        assertEquals("chat-1", meta.str("chat_id"))
        assertEquals("a1", meta.str("message_id"))
        assertEquals(2, (meta["message_index"] as JsonPrimitive).int)
        assertEquals("chat-1", body.obj("snapshot")!!.obj("chat")!!.str("id"))
    }

    @Test
    fun updateFeedbackPostsToTheEntry() = runTest {
        server.enqueue(json(feedbackAnswer))
        api.updateFeedback("fb-1", form())
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/evaluations/feedback/fb-1", request.path)
        val body = OwuiJson.parseToJsonElement(request.body.readUtf8()) as JsonObject
        assertEquals("rating", body.str("type"))
    }

    @Test
    fun formWithoutSnapshotOmitsTheKey() = runTest {
        server.enqueue(json(feedbackAnswer))
        api.createFeedback(FeedbackForm(data = buildJsonObject { put("rating", -1) }))
        val body = OwuiJson.parseToJsonElement(server.takeRequest().body.readUtf8()) as JsonObject
        assertEquals(setOf("type", "data"), body.keys)
    }

    @Test
    fun feedbackErrorsAreTyped() = runTest {
        server.enqueue(json("{\"detail\":\"Not found\"}", 404))
        try {
            api.updateFeedback("gone", form())
            fail("expected error")
        } catch (e: ApiException.Http) {
            assertEquals(404, e.code)
        }
    }

    @Test
    fun chatSnapshotIsTheRawChat() = runTest {
        server.enqueue(json("""{"id":"chat-1","user_id":"u","title":"T","chat":{"history":{"messages":{}}},"share_id":null}"""))
        val chat = api.getChatJson("chat-1")
        assertEquals("u", chat.str("user_id"))
        assertEquals("/api/v1/chats/chat-1", server.takeRequest().path)
    }

    @Test
    fun serverImagesAreLoadedWithTheCredential() = runTest {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3)
        server.enqueue(MockResponse().setHeader("Content-Type", "image/png").setBody(Buffer().write(png)))
        val bytes = api.answerImage("/api/v1/files/abc/content", 1024)
        assertArrayEquals(png, bytes)
        val request = server.takeRequest()
        assertEquals("/api/v1/files/abc/content", request.path)
        assertEquals("Bearer tkn", request.getHeader("Authorization"))
    }

    @Test
    fun imagesThatAreNotUsableAreNull() = runTest {
        server.enqueue(MockResponse().setHeader("Content-Type", "image/svg+xml").setBody("<svg/>"))
        assertNull(api.answerImage("/a.svg", 1024))
        server.enqueue(MockResponse().setHeader("Content-Type", "text/plain").setBody("x"))
        assertNull(api.answerImage("/a.png", 1024))
        server.enqueue(MockResponse().setHeader("Content-Type", "image/png").setBody(Buffer().write(ByteArray(2048))))
        assertNull(api.answerImage("/big.png", 1024))
        server.enqueue(MockResponse().setResponseCode(404))
        assertNull(api.answerImage("/missing.png", 1024))
        // Protocol-relative and plain-http foreign URLs are never requested.
        assertNull(api.answerImage("//evil.example/x.png", 1024))
        assertNull(api.answerImage("http://evil.example/x.png", 1024))
        assertNull(api.answerImage("javascript:alert(1)", 1024))
        assertEquals(4, server.requestCount)
    }
}
