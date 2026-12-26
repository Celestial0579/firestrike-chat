// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.api

import io.github.celestial0579.owuiclient.data.chat.TagsParser
import io.github.celestial0579.owuiclient.data.settings.AppSettings
import io.github.celestial0579.owuiclient.data.socket.SocketTransport
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.CookieJar
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class LiveApiTest {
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

    @Test
    fun startPostsTheBodyAndReturnsTheAnswer() = runTest {
        server.enqueue(json("""{"status":true,"run_ids":["r1"],"chat_id":"c1"}"""))
        val body = buildJsonObject {
            put("model", "llama")
            put("session_id", "sid-1")
        }
        val answer = api.startLiveCompletion(body)
        assertEquals("c1", answer.str("chat_id"))

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/chat/completions", request.path)
        assertEquals("Bearer tkn", request.getHeader("Authorization"))
        assertEquals(body, OwuiJson.parseToJsonElement(request.body.readUtf8()) as JsonObject)
    }

    @Test
    fun cancelUsesTheChatRunsEndpoint() = runTest {
        server.enqueue(json("""{"status":true}"""))
        api.cancelChatRuns("chat/1")
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/chats/chat%2F1/runs/cancel", request.path)
    }

    @Test
    fun tagsUseTheSystemModelEndpoint() = runTest {
        server.enqueue(json("""{"choices":[{"message":{"content":"{\"tags\": [\"Science\"]}"}}]}"""))
        val body = buildJsonObject {
            put("model", "llama")
            put("chat_id", "c1")
        }
        val raw = api.generateTagsRaw(body)
        assertEquals(listOf("Science"), TagsParser.parse(raw))
        val request = server.takeRequest()
        assertEquals("/api/v1/system_model/tags/completions", request.path)
        assertEquals(body, OwuiJson.parseToJsonElement(request.body.readUtf8()) as JsonObject)
    }

    @Test
    fun tagsFallBackToTheTasksEndpoint() = runTest {
        server.enqueue(json("""{"detail":"Not Found"}""", code = 404))
        server.enqueue(json("""{"choices":[{"message":{"content":"{}"}}]}"""))
        val raw = api.generateTagsRaw(JsonObject(emptyMap()))
        assertEquals(emptyList<String>(), TagsParser.parse(raw))
        assertEquals("/api/v1/system_model/tags/completions", server.takeRequest().path)
        assertEquals("/api/v1/tasks/tags/completions", server.takeRequest().path)
    }

    @Test
    fun tagsWithoutChoicesAreNull() = runTest {
        server.enqueue(json("""{"detail":"ok"}"""))
        assertNull(api.generateTagsRaw(JsonObject(emptyMap())))
    }

    @Test
    fun socketTransportOpensTheSocketIoPath() {
        val serverSide = LinkedBlockingQueue<String>()
        server.enqueue(
            MockResponse().withWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        webSocket.send("""0{"sid":"e1","pingInterval":25000,"pingTimeout":20000}""")
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        serverSide.add(text)
                        webSocket.close(1000, null)
                    }
                },
            ),
        )
        val received = LinkedBlockingQueue<String>()
        val closed = CountDownLatch(1)
        val connection = api.socketTransport().open(
            object : SocketTransport.Listener {
                override fun onText(text: String) {
                    received.add(text)
                }

                override fun onClosed(error: Throwable?) {
                    closed.countDown()
                }
            },
        )
        assertEquals("""0{"sid":"e1","pingInterval":25000,"pingTimeout":20000}""", received.poll(5, TimeUnit.SECONDS))
        assertTrue(connection.send("""40{"token":"tkn"}"""))
        assertEquals("""40{"token":"tkn"}""", serverSide.poll(5, TimeUnit.SECONDS))
        assertTrue(closed.await(5, TimeUnit.SECONDS))

        val request = server.takeRequest()
        assertEquals("/ws/socket.io/?EIO=4&transport=websocket", request.path)
        assertEquals("Bearer tkn", request.getHeader("Authorization"))
        connection.close()
    }
}
