// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.system

import io.github.celestial0579.owuiclient.data.api.ApiException
import io.github.celestial0579.owuiclient.data.chat.ChatMessage
import io.github.celestial0579.owuiclient.data.chat.ChatTree
import io.github.celestial0579.owuiclient.data.dto.ModelDto
import io.github.celestial0579.owuiclient.data.repository.LoadedChat
import io.github.celestial0579.owuiclient.data.sse.ChatStreamEvent
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BackgroundReplyTest {

    private class FakeBackend(
        var chat: LoadedChat? = null,
        var models: List<ModelDto> = listOf(ModelDto("m1", "Model One")),
        var events: Flow<ChatStreamEvent> = flowOf(ChatStreamEvent.Delta("Turn "), ChatStreamEvent.Delta("left."), ChatStreamEvent.Done),
        var saveFails: Boolean = false,
    ) : ReplyBackend {
        val streamed = mutableListOf<Triple<String, List<JsonObject>, Boolean>>()
        var saved: Pair<ChatTree, List<String>>? = null
        var savedChatId: String? = null

        override suspend fun loadChat(id: String): LoadedChat = chat ?: throw ApiException.Http(404, "not found")

        override suspend fun models(): List<ModelDto> = models

        override fun stream(model: String, messages: List<JsonObject>, voice: Boolean, extra: JsonObject): Flow<ChatStreamEvent> {
            streamed += Triple(model, messages, voice)
            return events
        }

        override suspend fun save(chatId: String, tree: ChatTree, models: List<String>) {
            if (saveFails) throw IOException("offline")
            savedChatId = chatId
            saved = tree to models
        }
    }

    private fun existingChat(models: List<String> = listOf("m1")): LoadedChat {
        val q = ChatMessage("q1", null, emptyList(), "user", "Where is the station?", model = "m1", timestamp = 1)
        val a = ChatMessage("a1", "q1", emptyList(), "assistant", "Two streets ahead.", model = "m1", timestamp = 2)
        val tree = ChatTree().add(q).add(a)
        return LoadedChat("chat-1", "Trip", tree, JsonObject(emptyMap()), models)
    }

    private fun replier(backend: FakeBackend, lastModel: String? = null): BackgroundReply {
        var n = 0
        return BackgroundReply(backend, lastModelId = { lastModel }, newId = { "id" + ++n }, nowSeconds = { 100L })
    }

    @Test
    fun answersAndSavesTheChatLikeTheChatScreen() = runTest {
        val backend = FakeBackend(chat = existingChat())
        val result = replier(backend).send("chat-1", "  And then?  ")

        assertEquals(BackgroundReply.Result.Answered("Trip", "Model One", "Turn left."), result)
        val (model, messages, voice) = backend.streamed.single()
        assertEquals("m1", model)
        assertTrue("sent as a voice message", voice)
        assertEquals(
            listOf("user" to "Where is the station?", "assistant" to "Two streets ahead.", "user" to "And then?"),
            messages.map { it["role"]!!.jsonPrimitive.content to it["content"]!!.jsonPrimitive.content },
        )

        assertEquals("chat-1", backend.savedChatId)
        val (tree, models) = backend.saved!!
        assertEquals(listOf("m1"), models)
        val user = tree.messages.getValue("id1")
        val answer = tree.messages.getValue("id2")
        assertEquals("a1", user.parentId)
        assertEquals("And then?", user.content)
        assertEquals("id1", answer.parentId)
        assertEquals("Turn left.", answer.content)
        assertTrue(answer.done)
        assertNull(answer.error)
        assertEquals("Model One", answer.modelName)
        assertEquals("id2", tree.currentId)
        assertEquals(listOf("id1"), tree.messages.getValue("a1").childrenIds)
        assertEquals(listOf("id2"), user.childrenIds)
    }

    @Test
    fun sourcesAndUsageAreStoredWithTheAnswer() = runTest {
        val sources = JsonArray(listOf(JsonObject(mapOf("name" to JsonPrimitive("doc")))))
        val usage = JsonObject(mapOf("total_tokens" to JsonPrimitive(12)))
        val backend = FakeBackend(
            chat = existingChat(),
            events = flowOf(
                ChatStreamEvent.Other(JsonObject(mapOf("sources" to sources))),
                ChatStreamEvent.Delta("Yes."),
                ChatStreamEvent.Usage(usage),
            ),
        )
        replier(backend).send("chat-1", "Sure?")
        val raw = backend.saved!!.first.messages.getValue("id2").raw
        assertEquals(sources, raw["sources"])
        assertEquals(usage, raw["usage"])
    }

    @Test
    fun theChatModelWinsThenTheLastUsedThenTheFirst() = runTest {
        val models = listOf(ModelDto("m1", "One"), ModelDto("m2", "Two"), ModelDto("m3", "Three"))

        val own = FakeBackend(chat = existingChat(listOf("gone", "m3")), models = models)
        replier(own, lastModel = "m2").send("chat-1", "x")
        assertEquals("m3", own.streamed.single().first)

        val last = FakeBackend(chat = existingChat(listOf("gone")), models = models)
        replier(last, lastModel = "m2").send("chat-1", "x")
        assertEquals("m2", last.streamed.single().first)

        val first = FakeBackend(chat = existingChat(emptyList()), models = models)
        replier(first, lastModel = "also-gone").send("chat-1", "x")
        assertEquals("m1", first.streamed.single().first)
    }

    @Test
    fun aChatThatCannotBeLoadedFailsWithoutSaving() = runTest {
        val backend = FakeBackend(chat = null)
        assertEquals(BackgroundReply.Result.Failed(null), replier(backend).send("chat-1", "hello"))
        assertTrue(backend.streamed.isEmpty())
        assertNull(backend.saved)
    }

    @Test
    fun noModelFailsWithTheTitle() = runTest {
        val backend = FakeBackend(chat = existingChat(), models = emptyList())
        assertEquals(BackgroundReply.Result.Failed("Trip"), replier(backend).send("chat-1", "hello"))
        assertNull(backend.saved)
    }

    @Test
    fun blankTextIsNotSent() = runTest {
        val backend = FakeBackend(chat = existingChat())
        assertEquals(BackgroundReply.Result.Failed(null), replier(backend).send("chat-1", "   "))
        assertTrue(backend.streamed.isEmpty())
    }

    @Test
    fun aStreamErrorIsSavedWithTheMessageAndReportedAsFailed() = runTest {
        val backend = FakeBackend(chat = existingChat(), events = flowOf(ChatStreamEvent.Error("model overloaded")))
        assertEquals(BackgroundReply.Result.Failed("Trip"), replier(backend).send("chat-1", "hello"))
        val answer = backend.saved!!.first.messages.getValue("id2")
        assertEquals("model overloaded", answer.error)
        assertTrue(answer.done)
    }

    @Test
    fun aBrokenConnectionKeepsThePartialAnswer() = runTest {
        val backend = FakeBackend(
            chat = existingChat(),
            events = flow {
                emit(ChatStreamEvent.Delta("Half"))
                throw IOException("connection reset")
            },
        )
        assertEquals(BackgroundReply.Result.Failed("Trip"), replier(backend).send("chat-1", "hello"))
        val answer = backend.saved!!.first.messages.getValue("id2")
        assertEquals("Half", answer.content)
        assertNotNull(answer.error)
    }

    @Test
    fun aFailedSaveIsReported() = runTest {
        val backend = FakeBackend(chat = existingChat(), saveFails = true)
        assertEquals(BackgroundReply.Result.Failed("Trip"), replier(backend).send("chat-1", "hello"))
    }

    @Test
    fun chatUpdatesReachCollectorsThatListen() = runTest {
        val updates = ChatUpdates()
        updates.notifyChanged("before-anyone-listens")
        val seen = mutableListOf<String>()
        backgroundScope.launch { updates.changed.collect { seen += it } }
        runCurrent()
        updates.notifyChanged("chat-1")
        runCurrent()
        assertEquals(listOf("chat-1"), seen)
    }
}
