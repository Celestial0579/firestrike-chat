// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.api

import io.github.celestial0579.owuiclient.data.auth.ProxyGate
import io.github.celestial0579.owuiclient.data.auth.ProxyHandler
import io.github.celestial0579.owuiclient.data.dto.ModelDto
import io.github.celestial0579.owuiclient.data.repository.ChatRepository
import io.github.celestial0579.owuiclient.data.settings.AppSettings
import io.github.celestial0579.owuiclient.system.ChatLockedBackend
import io.github.celestial0579.owuiclient.system.LockLevel
import io.github.celestial0579.owuiclient.system.LockedVoicePolicy
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.CookieJar
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * What a question on the locked phone sends, against a fake server: memories always off, no
 * live connection (no `session_id`, no `chat_id`), so the server adds no built-in tools and
 * no saved memories; tools only at level 2.
 */
class LockedVoiceRequestTest {
    private lateinit var server: MockWebServer
    private lateinit var backend: ChatLockedBackend

    private val helper: ModelDto = OwuiJson.decodeFromString(
        ModelDto.serializer(),
        """{"id":"helper","name":"Helper","info":{"meta":{"toolIds":["calendar"],"capabilities":{"web_search":true}}}}""",
    )

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val base = (ServerUrl.parse(server.url("/").toString()) as ServerUrlResult.Ok).url
        val api = OwuiApi({ AppSettings(server = base, httpAccepted = true) }, CookieJar.NO_COOKIES, OwuiApiTest.FakeTokens(), "test")
        backend = ChatLockedBackend(ChatRepository(api, ProxyHandler(ProxyGate()) { ProbeResult.OK }))
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private suspend fun sent(level: LockLevel): JsonObject {
        server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream").setBody("data: [DONE]\n\n"))
        val question = buildJsonObject {
            put("role", "user")
            put("content", "Was weißt du über mich?")
        }
        backend.stream("helper", listOf(question), LockedVoicePolicy.extras(helper, level)).toList()
        return OwuiJson.parseToJsonElement(server.takeRequest().body.readUtf8()) as JsonObject
    }

    @Test
    fun levelOneAsksForNoMemoriesAndNoTools() = runTest {
        val body = sent(LockLevel.ANSWERS)
        val features = body["features"] as JsonObject
        assertEquals(JsonPrimitive(false), features["memory"])
        assertEquals(JsonPrimitive(true), features["web_search"])
        assertEquals(JsonPrimitive(true), features["voice"])
        assertNull(body["tool_ids"])
        assertNull(body["tools"])
        assertNull(body["session_id"])
        assertNull(body["chat_id"])
        assertNull(body["id"])
        assertNull(body["files"])
        assertEquals(1, (body["messages"] as JsonArray).size) // only this question, no system prompt
    }

    @Test
    fun levelTwoAddsOnlyTheModelToolsMemoriesStayOff() = runTest {
        val body = sent(LockLevel.TOOLS)
        assertEquals(JsonArray(listOf(JsonPrimitive("calendar"))), body["tool_ids"])
        assertEquals(JsonPrimitive(false), (body["features"] as JsonObject)["memory"])
        assertNull(body["session_id"])
        assertNull(body["chat_id"])
    }
}
