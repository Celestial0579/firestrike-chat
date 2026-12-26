// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.chat

import io.github.celestial0579.owuiclient.data.api.OwuiJson
import io.github.celestial0579.owuiclient.data.api.obj
import io.github.celestial0579.owuiclient.data.api.str
import io.github.celestial0579.owuiclient.data.dto.ConfigFeatures
import io.github.celestial0579.owuiclient.data.dto.ServerConfig
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LivePayloadTest {
    private val user = ChatMessage("u1", "a0", emptyList(), "user", "Hi", model = "llama", timestamp = 1)

    private fun obj(text: String) = OwuiJson.parseToJsonElement(text) as JsonObject

    @Test
    fun bodyFollowsTheWebAppSocketRequest() {
        val tree = ChatTree().add(user)
        val extras = AttachmentPayload.requestExtras(
            tree,
            "u1",
            ComposerOptions(webSearch = true, toolIds = listOf("t1"), imageGeneration = true, codeInterpreter = true),
            legacyFunctionCalling = false,
        )
        val body = LivePayload.completionBody(user, "a1", "chat-1", "llama", "sid-1", extras, voice = true, continuing = false)

        assertEquals("llama", body.str("model"))
        assertEquals("chat-1", body.str("chat_id"))
        assertEquals("a0", body.str("parent_id"))
        assertEquals("a1", body.str("id"))
        assertEquals("sid-1", body.str("session_id"))
        assertTrue(body["stream"]!!.jsonPrimitive.boolean)
        assertEquals("u1", body.obj("user_message")?.str("id"))
        assertEquals("Hi", body.obj("user_message")?.str("content"))
        assertNull(body["messages"])
        assertNull(body["assistant_message_id"])
        // Native function calling: no prompt-based mode forced.
        assertNull(body["params"])
        assertEquals("""["t1"]""", body["tool_ids"].toString())
        val features = body.obj("features")!!
        for (key in listOf("web_search", "image_generation", "code_interpreter", "voice")) {
            assertTrue(key, features[key]!!.jsonPrimitive.boolean)
        }
        val tasks = body.obj("background_tasks")!!
        assertTrue(tasks["title_generation"]!!.jsonPrimitive.boolean)
        assertTrue(tasks["tags_generation"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun newChatHasNoChatIdAndNullParent() {
        val first = user.copy(parentId = null)
        val body = LivePayload.completionBody(first, "a1", null, "llama", "sid", JsonObject(emptyMap()), voice = false, continuing = true)
        assertNull(body["chat_id"])
        assertEquals(JsonNull, body["parent_id"])
        assertEquals("a1", body.str("assistant_message_id"))
        assertNull(body["features"])
    }

    @Test
    fun directModeExtrasStillForceLegacyFunctionCalling() {
        val tree = ChatTree().add(user)
        val extras = AttachmentPayload.requestExtras(tree, "u1", ComposerOptions(toolIds = listOf("t1")))
        assertEquals("legacy", extras.obj("params")?.str("function_calling"))
    }

    @Test
    fun startAnswerIsParsed() {
        val ok = LivePayload.parseStart(obj("""{"status":true,"run_ids":["r1","r2"],"chat_id":"c9"}"""))
        assertEquals(LiveStart("c9", listOf("r1", "r2"), null), ok)
        val legacy = LivePayload.parseStart(obj("""{"status":true,"task_id":"t1"}"""))
        assertEquals(listOf("t1"), legacy.runIds)
        assertNull(legacy.chatId)
        assertEquals("Model not found", LivePayload.parseStart(obj("""{"error":{"content":"Model not found"}}""")).error)
        assertEquals("Denied", LivePayload.parseStart(obj("""{"detail":"Denied"}""")).error)
        assertNull(LivePayload.parseStart(obj("""{"error":null,"chat_id":""}""")).chatId)
    }

    @Test
    fun serverManagedNeedsWebsocketAndVersion() {
        fun config(version: String?, websocket: Boolean?) =
            ServerConfig(version = version, features = ConfigFeatures(enableWebsocket = websocket))
        assertTrue(ServerFeatures.supportsServerManaged(config("0.14.3", true)))
        assertTrue(ServerFeatures.supportsServerManaged(config("0.15.0", null)))
        assertFalse(ServerFeatures.supportsServerManaged(config("0.14.3", false)))
        assertFalse(ServerFeatures.supportsServerManaged(config("0.13.9", true)))
        assertFalse(ServerFeatures.supportsServerManaged(config(null, true)))

        val min = listOf(0, 14, 0)
        assertTrue(ServerFeatures.versionAtLeast("v0.14.0", min))
        assertTrue(ServerFeatures.versionAtLeast("0.14.3-dev", min))
        assertTrue(ServerFeatures.versionAtLeast("1.0", min))
        assertFalse(ServerFeatures.versionAtLeast("0.6.43", min))
        assertFalse(ServerFeatures.versionAtLeast("dev", min))
    }

    @Test
    fun tagsAreParsedLikeTheWebApp() {
        assertEquals(listOf("Science", "Physics"), TagsParser.parse("""Sure! {"tags": ["Science", "Physics", "Science", " "]}"""))
        assertEquals(listOf("Code"), TagsParser.parse("{'tags': ['Code']}"))
        assertEquals(emptyList<String>(), TagsParser.parse("no json"))
        assertEquals(emptyList<String>(), TagsParser.parse(null))
        assertEquals(emptyList<String>(), TagsParser.parse("""{"tags": "x"}"""))
        assertEquals(emptyList<String>(), TagsParser.parse("{broken"))
    }

    @Test
    fun feedbackTagsAreAddedOnce() {
        val rated = MessageFeedback.withRating(null, 1)
        assertFalse(MessageFeedback.hasTags(rated))
        val tagged = MessageFeedback.withTags(rated, listOf("Science"))
        assertTrue(MessageFeedback.hasTags(tagged))
        assertEquals("""["Science"]""", tagged["tags"].toString())
        assertEquals(JsonPrimitive(1), tagged["rating"])
        assertTrue(MessageFeedback.hasTags(MessageFeedback.withTags(rated, emptyList())))
    }
}
