// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.system

import io.github.celestial0579.owuiclient.R
import io.github.celestial0579.owuiclient.data.api.ApiException
import io.github.celestial0579.owuiclient.data.api.OwuiJson
import io.github.celestial0579.owuiclient.data.chat.ChatTree
import io.github.celestial0579.owuiclient.data.dto.ModelDto
import io.github.celestial0579.owuiclient.data.sse.ChatStreamEvent
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Wake word on the locked phone (0.5.6): voice only, new chat, levels 0-2 (default: no tools). */
class LockedVoiceTest {

    private fun model(json: String): ModelDto = OwuiJson.decodeFromString(ModelDto.serializer(), json)

    private val helper = model(
        """{"id":"helper","name":"Helper","info":{"meta":{"toolIds":["calendar","home"],"capabilities":{"web_search":true}}}}""",
    )

    private class FakeBackend(
        var models: List<ModelDto>,
        var events: Flow<ChatStreamEvent> = flowOf(ChatStreamEvent.Delta("Morgen "), ChatStreamEvent.Delta("Sonne."), ChatStreamEvent.Done),
        var createFails: Boolean = false,
    ) : LockedBackend {
        val streamed = mutableListOf<Triple<String, List<JsonObject>, JsonObject>>()
        val created = mutableListOf<ChatTree>()
        val updated = mutableListOf<Pair<String, ChatTree>>()

        override suspend fun models(): List<ModelDto> = models

        override fun stream(model: String, messages: List<JsonObject>, extra: JsonObject): Flow<ChatStreamEvent> {
            streamed += Triple(model, messages, extra)
            return events
        }

        override suspend fun create(tree: ChatTree, models: List<String>): String {
            if (createFails) throw IOException("offline")
            created += tree
            return "new-chat"
        }

        override suspend fun update(chatId: String, tree: ChatTree, models: List<String>) {
            updated += chatId to tree
        }
    }

    private fun conversation(backend: FakeBackend, last: String? = null, level: LockLevel = LockLevel.ANSWERS): LockedConversation {
        var n = 0
        return LockedConversation(backend, lastModelId = { last }, level = { level }, newId = { "id" + ++n }, nowSeconds = { 100L })
    }

    @Test
    fun lockedOrScreenOffAnswersByVoiceWithoutAScreen() {
        assertEquals(WakeStart.LOCKED, LockedVoicePolicy.start(LockLevel.ANSWERS, locked = true, screenOn = false, foreground = false, canOpenFromBackground = true, signedIn = true))
        assertEquals(WakeStart.LOCKED, LockedVoicePolicy.start(LockLevel.ANSWERS, locked = true, screenOn = true, foreground = true, canOpenFromBackground = false, signedIn = true))
        assertEquals(WakeStart.LOCKED, LockedVoicePolicy.start(LockLevel.ANSWERS, locked = false, screenOn = false, foreground = false, canOpenFromBackground = false, signedIn = true))
    }

    @Test
    fun unlockedKeepsTheOldWays() {
        assertEquals(WakeStart.IN_APP, LockedVoicePolicy.start(LockLevel.ANSWERS, locked = false, screenOn = true, foreground = true, canOpenFromBackground = true, signedIn = true))
        assertEquals(WakeStart.OPEN_SCREEN, LockedVoicePolicy.start(LockLevel.ANSWERS, locked = false, screenOn = true, foreground = false, canOpenFromBackground = true, signedIn = true))
        assertEquals(WakeStart.NOTIFY, LockedVoicePolicy.start(LockLevel.ANSWERS, locked = false, screenOn = true, foreground = false, canOpenFromBackground = false, signedIn = true))
        // not signed in: nothing to ask, the notification opens the app
        assertEquals(WakeStart.NOTIFY, LockedVoicePolicy.start(LockLevel.ANSWERS, locked = true, screenOn = false, foreground = false, canOpenFromBackground = true, signedIn = false))
    }

    @Test
    fun levelOffKeepsTheNotificationWhileLocked() {
        assertEquals(WakeStart.NOTIFY, LockedVoicePolicy.start(LockLevel.OFF, locked = true, screenOn = false, foreground = false, canOpenFromBackground = true, signedIn = true))
        assertEquals(WakeStart.NOTIFY, LockedVoicePolicy.start(LockLevel.OFF, locked = false, screenOn = false, foreground = false, canOpenFromBackground = true, signedIn = true))
        // unlocked phones do not depend on the level
        assertEquals(WakeStart.IN_APP, LockedVoicePolicy.start(LockLevel.OFF, locked = false, screenOn = true, foreground = true, canOpenFromBackground = false, signedIn = true))
        assertEquals(WakeStart.LOCKED, LockedVoicePolicy.start(LockLevel.TOOLS, locked = true, screenOn = true, foreground = false, canOpenFromBackground = false, signedIn = true))
    }

    @Test
    fun levelsAreStoredAsNumbersDefaultAnswers() {
        assertEquals(LockLevel.OFF, LockLevel.of(0))
        assertEquals(LockLevel.ANSWERS, LockLevel.of(1))
        assertEquals(LockLevel.TOOLS, LockLevel.of(2))
        assertEquals(LockLevel.ANSWERS, LockLevel.of(null))
        assertEquals(LockLevel.ANSWERS, LockLevel.of(7))
        assertEquals(LockLevel.ANSWERS, LockLevel.DEFAULT)
    }

    @Test
    fun onlyRaisingNeedsTheDeviceCheck() {
        assertTrue(LockLevel.needsCheck(LockLevel.OFF, LockLevel.ANSWERS))
        assertTrue(LockLevel.needsCheck(LockLevel.ANSWERS, LockLevel.TOOLS))
        assertTrue(LockLevel.needsCheck(LockLevel.OFF, LockLevel.TOOLS))
        assertFalse(LockLevel.needsCheck(LockLevel.TOOLS, LockLevel.ANSWERS))
        assertFalse(LockLevel.needsCheck(LockLevel.ANSWERS, LockLevel.OFF))
        assertFalse(LockLevel.needsCheck(LockLevel.ANSWERS, LockLevel.ANSWERS))
    }

    @Test
    fun conversationAtToolsLevelSendsTheModelTools() = runTest {
        val backend = FakeBackend(listOf(helper))
        conversation(backend, level = LockLevel.TOOLS).ask("Licht?") {}
        assertEquals(JsonArray(listOf(JsonPrimitive("calendar"), JsonPrimitive("home"))), backend.streamed.single().third["tool_ids"])
    }

    @Test
    fun byDefaultNoToolsNoMemoryButWebSearch() {
        val extras = LockedVoicePolicy.extras(helper, LockLevel.ANSWERS)
        assertNull(extras["tool_ids"])
        val features = extras["features"] as JsonObject
        assertEquals(JsonPrimitive(true), features["web_search"])
        assertEquals(JsonPrimitive(false), features["memory"])
        assertEquals(setOf("features"), extras.keys)
    }

    @Test
    fun modelToolsOnlyAtTheToolsLevel() {
        val extras = LockedVoicePolicy.extras(helper, LockLevel.TOOLS)
        assertEquals(JsonArray(listOf(JsonPrimitive("calendar"), JsonPrimitive("home"))), extras["tool_ids"])
        assertEquals(JsonPrimitive(false), (extras["features"] as JsonObject)["memory"])
    }

    @Test
    fun webSearchWhenTheModelSaysNothingAboutIt() {
        val features = LockedVoicePolicy.extras(ModelDto("m1", "Model One"), LockLevel.ANSWERS)["features"] as JsonObject
        assertEquals(JsonPrimitive(true), features["web_search"])
        assertEquals(JsonPrimitive(false), features["memory"])
    }

    @Test
    fun noWebSearchWhenTheModelRefusesIt() {
        val plain = model("""{"id":"p","info":{"meta":{"capabilities":{"web_search":false}}}}""")
        assertEquals(mapOf("memory" to JsonPrimitive(false)), LockedVoicePolicy.extras(plain, LockLevel.ANSWERS)["features"])
    }

    @Test
    fun firstQuestionStartsANewChatAndTheNextOneContinuesIt() = runTest {
        val backend = FakeBackend(listOf(ModelDto("m1", "Model One"), helper))
        val c = conversation(backend, last = "helper")
        val spoken = StringBuilder()
        assertTrue(c.ask("  Wetter morgen?  ") { spoken.append(it) })
        assertEquals("Morgen Sonne.", spoken.toString())
        assertEquals("new-chat", c.chatId)
        val first = backend.created.single()
        assertEquals(2, first.messages.size)
        val (modelId, history, extras) = backend.streamed.single()
        assertEquals("helper", modelId)
        assertEquals(1, history.size) // only this question, nothing of older chats
        assertNull(extras["tool_ids"])

        assertTrue(c.ask("Und übermorgen?") {})
        assertEquals("new-chat", backend.updated.single().first)
        assertEquals(3, backend.streamed.last().second.size) // question, answer, question
        assertEquals(1, backend.created.size)
    }

    @Test
    fun unreachableServerIsRememberedForTheSpokenError() = runTest {
        val backend = object : LockedBackend {
            override suspend fun models(): List<ModelDto> = throw ApiException.Network(IOException("offline"))
            override fun stream(model: String, messages: List<JsonObject>, extra: JsonObject): Flow<ChatStreamEvent> = flowOf()
            override suspend fun create(tree: ChatTree, models: List<String>): String = "x"
            override suspend fun update(chatId: String, tree: ChatTree, models: List<String>) = Unit
        }
        val c = LockedConversation(backend, lastModelId = { null }, level = { LockLevel.ANSWERS })
        assertFalse(c.ask("Hallo") {})
        assertEquals(R.string.error_network, c.lastError)
        assertEquals(R.string.voice_err_network, io.github.celestial0579.owuiclient.ui.chat.SpokenErrors.of(c.lastError!!))
    }

    @Test
    fun successfulAnswerHasNoError() = runTest {
        val c = conversation(FakeBackend(listOf(helper)))
        assertTrue(c.ask("Hallo") {})
        assertNull(c.lastError)
    }

    @Test
    fun withoutModelsNothingIsSent() = runTest {
        val backend = FakeBackend(emptyList())
        assertFalse(conversation(backend).ask("Hallo") {})
        assertTrue(backend.streamed.isEmpty())
        assertTrue(backend.created.isEmpty())
    }

    @Test
    fun blankQuestionIsNotSent() = runTest {
        val backend = FakeBackend(listOf(helper))
        assertFalse(conversation(backend).ask("   ") {})
        assertTrue(backend.streamed.isEmpty())
    }

    @Test
    fun streamErrorEndsTheTurnButTheChatIsKept() = runTest {
        val backend = FakeBackend(listOf(helper), events = flowOf(ChatStreamEvent.Error("model down")))
        val c = conversation(backend)
        assertFalse(c.ask("Hallo") {})
        assertEquals("model down", backend.created.single().messages.values.single { it.isAssistant }.error)
        assertEquals(R.string.error_stream, c.lastError)
    }

    @Test
    fun saveFailureStillAnswersAndTriesAgainNextTurn() = runTest {
        val backend = FakeBackend(listOf(helper), createFails = true)
        val c = conversation(backend)
        assertTrue(c.ask("Hallo") {})
        assertNull(c.chatId)
        backend.createFails = false
        assertTrue(c.ask("Noch da?") {})
        assertEquals("new-chat", c.chatId)
        assertTrue(backend.updated.isEmpty())
    }

    @Test
    fun chosenLockModelWinsElseLastUsedElseFirst() {
        val one = ModelDto("m1", "Model One")
        val models = listOf(one, helper)
        assertEquals("helper", LockedModel.pick(models, lockModelId = "helper", lastModelId = "m1")?.id)
        assertEquals("m1", LockedModel.pick(models, lockModelId = null, lastModelId = "m1")?.id)
        assertEquals("helper", LockedModel.pick(models, lockModelId = "gone", lastModelId = "helper")?.id)
        assertEquals("m1", LockedModel.pick(models, lockModelId = "gone", lastModelId = "gone")?.id)
        assertNull(LockedModel.pick(emptyList(), lockModelId = "helper", lastModelId = "m1"))
    }

    @Test
    fun everyModelChangeNeedsTheDeviceCheck() {
        assertTrue(LockedModel.needsCheck(null, "helper"))
        assertTrue(LockedModel.needsCheck("helper", null))
        assertTrue(LockedModel.needsCheck("m1", "helper"))
        assertFalse(LockedModel.needsCheck("helper", "helper"))
        assertFalse(LockedModel.needsCheck(null, null))
    }

    @Test
    fun conversationUsesTheLockModel() = runTest {
        val backend = FakeBackend(listOf(ModelDto("m1", "Model One"), helper))
        var n = 0
        val c = LockedConversation(backend, lastModelId = { "m1" }, lockModelId = { "helper" }, level = { LockLevel.ANSWERS }, newId = { "id" + ++n }, nowSeconds = { 1L })
        c.ask("Hallo") {}
        assertEquals("helper", backend.streamed.single().first)
    }

    @Test
    fun lastUsedModelElseFirst() = runTest {
        val backend = FakeBackend(listOf(ModelDto("m1", "Model One"), helper))
        conversation(backend, last = "gone").ask("Hallo") {}
        assertEquals("m1", backend.streamed.single().first)
    }
}
