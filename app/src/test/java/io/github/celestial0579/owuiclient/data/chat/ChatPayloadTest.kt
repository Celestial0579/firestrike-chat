// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.chat

import io.github.celestial0579.owuiclient.data.api.arr
import io.github.celestial0579.owuiclient.data.api.obj
import io.github.celestial0579.owuiclient.data.api.str
import io.github.celestial0579.owuiclient.data.api.stringOrNull
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatPayloadTest {

    private fun user(id: String, parent: String?, text: String) =
        ChatMessage(id, parent, emptyList(), "user", text, model = "m1", timestamp = 100)

    private fun assistant(id: String, parent: String, text: String) =
        ChatMessage(id, parent, emptyList(), "assistant", text, model = "m1", modelName = "Model One", timestamp = 101)

    private fun JsonObject.children(id: String): List<String?> =
        obj("history")!!.obj("messages")!!.obj(id)!!.arr("childrenIds")!!.map { it.stringOrNull }

    @Test
    fun newChatBodyHasLinkedHistoryAndCurrentId() {
        val tree = ChatTree()
            .add(user("u1", null, "Hi"))
            .add(assistant("a1", "u1", "Hello"))
            .add(user("u2", "a1", "How are you?"))
            .add(assistant("a2", "u2", "Fine"))

        val body = ChatPayload.build(tree, title = null, models = listOf("m1"), timestampMs = 1_734_520_000_000)
        val chat = body.obj("chat")!!

        assertEquals("", chat.str("id"))
        assertEquals(ChatPayload.DEFAULT_TITLE, chat.str("title"))
        assertEquals(listOf("m1"), chat.arr("models")!!.map { it.stringOrNull })
        assertEquals(1_734_520_000_000L, (chat["timestamp"] as JsonPrimitive).content.toLong())
        val history = chat.obj("history")!!
        assertEquals("a2", history.str("currentId"))

        val msgs = history.obj("messages")!!
        assertEquals(4, msgs.size)
        assertEquals(JsonNull, msgs.obj("u1")!!["parentId"])
        assertEquals(listOf("a1"), chat.children("u1"))
        assertEquals(listOf("u2"), chat.children("a1"))
        assertEquals(listOf("a2"), chat.children("u2"))
        assertEquals(emptyList<String>(), chat.children("a2"))
        assertEquals("u2", msgs.obj("a2")!!.str("parentId"))

        val u1 = msgs.obj("u1")!!
        assertEquals("user", u1.str("role"))
        assertEquals(listOf("m1"), u1.arr("models")!!.map { it.stringOrNull })
        val a2 = msgs.obj("a2")!!
        assertEquals("m1", a2.str("model"))
        assertEquals("Model One", a2.str("modelName"))
        assertEquals("true", (a2["done"] as JsonPrimitive).content)
        assertNull(a2["error"])

        // Linear branch in order.
        assertEquals(listOf("u1", "a1", "u2", "a2"), chat.arr("messages")!!.map { (it as JsonObject).str("id") })
    }

    @Test
    fun regenerateAndEditCreateSiblings() {
        var tree = ChatTree().add(user("u1", null, "Hi")).add(assistant("a1", "u1", "Hello"))
        tree = tree.add(assistant("a1b", "u1", "Hey")) // regenerate
        assertEquals(listOf("a1", "a1b"), tree.messages["u1"]!!.childrenIds)
        assertEquals("a1b", tree.currentId)
        assertEquals(listOf("u1", "a1b"), tree.branch().map { it.id })

        tree = tree.add(user("u1b", null, "Hi again")) // edit of the first message: new root sibling
        assertEquals(listOf("u1b"), tree.branch().map { it.id })
        assertEquals(4, tree.messages.size)
    }

    @Test
    fun updateSendsOnlyChangedKeysAndPreservesUnknownMessageFields() {
        val raw = buildJsonObject {
            put("id", "a1")
            put("role", "assistant")
            put("content", "old")
            put("sources", "kept")
        }
        val tree = ChatTree()
            .add(user("u1", null, "Hi"))
            .add(ChatMessage.copyFromRaw(raw))
            .update("a1") { it.copy(content = "new", error = "boom") }
        val chat = ChatPayload.update(tree, title = null, models = listOf("m1")).obj("chat")!!
        // The server patches top-level keys: title, tags, params ... changed elsewhere must survive.
        assertEquals(setOf("models", "history", "messages"), chat.keys)
        val a1 = chat.obj("history")!!.obj("messages")!!.obj("a1")!!
        assertEquals("new", a1.str("content"))
        assertEquals("kept", a1.str("sources"))
        assertEquals("boom", a1.obj("error")!!.str("content"))
        assertEquals("Renamed", ChatPayload.update(tree, title = "Renamed", models = listOf("m1")).obj("chat")!!.str("title"))
    }

    @Test
    fun completionMessagesSkipFailedReplies() {
        val tree = ChatTree()
            .add(user("u1", null, "Hi"))
            .add(assistant("a1", "u1", "").copy(error = "failed"))
            .add(user("u2", "a1", "Again"))
        val msgs = tree.completionMessages("u2")
        assertEquals(listOf("Hi", "Again"), msgs.map { it.str("content") })
    }

    @Test
    fun titleOnlyBody() {
        assertEquals("T", ChatPayload.titleOnly("T").obj("chat")!!.str("title"))
    }

    @Test
    fun titleParser() {
        assertEquals("Trip to Rome", TitleParser.parse("{\"title\": \"Trip to Rome\"}"))
        assertEquals("Trip to Rome", TitleParser.parse("Sure! {'title': 'Trip to Rome'} done"))
        assertEquals("Plain title", TitleParser.parse("<think>hmm</think>\n\"Plain title\""))
        assertNull(TitleParser.parse("{\"detail\":\"Title generation is disabled\"}"))
        assertNull(TitleParser.parse(""))
    }
}
