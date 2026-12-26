// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.system

import androidx.core.app.NotificationCompat
import io.github.celestial0579.owuiclient.data.chat.ChatPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyConversationTest {

    private fun line(sender: String?, text: String, time: Long = 0L) = ConversationLine(sender, text, time)

    // ------------------------------------------------------------------ actions (Android Auto)

    @Test
    fun replyActionIsWhatAndroidAutoNeeds() {
        val reply = ConversationAction.REPLY
        assertEquals(NotificationCompat.Action.SEMANTIC_ACTION_REPLY, reply.semanticAction)
        assertEquals("reply_text", reply.remoteInputKey)
        assertFalse("must not open the phone's screen", reply.showsUserInterface)
        assertTrue("the system writes the reply text into the intent", reply.mutable)
        assertTrue(reply.visible)
    }

    @Test
    fun markAsReadIsInvisibleImmutableAndWithoutInput() {
        val read = ConversationAction.MARK_READ
        assertEquals(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ, read.semanticAction)
        assertNull(read.remoteInputKey)
        assertFalse(read.showsUserInterface)
        assertFalse(read.mutable)
        assertFalse("Android Auto uses it, the phone does not show it", read.visible)
    }

    @Test
    fun intentActionsMapBackAndUnknownOnesAreIgnored() {
        ConversationAction.entries.forEach { assertEquals(it, ConversationAction.fromIntentAction(it.intentAction)) }
        assertNull(ConversationAction.fromIntentAction(null))
        assertNull(ConversationAction.fromIntentAction("android.intent.action.MAIN"))
        assertEquals(ConversationAction.entries.size, ConversationAction.entries.map { it.intentAction }.toSet().size)
    }

    @Test
    fun requestCodesDifferPerActionAndChat() {
        val codes = listOf("chat-a", "chat-b").flatMap { chat -> ConversationAction.entries.map { it.requestCode(chat) } }
        assertEquals(codes.size, codes.toSet().size)
        assertEquals(ConversationAction.REPLY.requestCode("chat-a"), ConversationAction.REPLY.requestCode("chat-a"))
        // The "open chat" PendingIntent uses chatId.hashCode(); the actions must not reuse it.
        ConversationAction.entries.forEach { assertNotEquals("chat-a".hashCode(), it.requestCode("chat-a")) }
    }

    // ------------------------------------------------------------------ store

    @Test
    fun replaceStartsTheConversationAgain() {
        val store = ConversationStore()
        store.append("c1", line(null, "old"), "Old title")
        val c = store.replace("c1", "Trip", listOf(line(null, "Question"), line("Model", "Answer")))
        assertEquals("Trip", c.title)
        assertEquals(listOf("Question", "Answer"), c.lines.map { it.text })
    }

    @Test
    fun appendKeepsTitleAndOrderAndLimitsLines() {
        val store = ConversationStore(maxLines = 3)
        store.replace("c1", "Trip", listOf(line(null, "q1"), line("M", "a1")))
        store.append("c1", line(null, "q2"))
        val c = store.append("c1", line("M", "a2"))
        assertEquals("Trip", c.title)
        assertEquals(listOf("a1", "q2", "a2"), c.lines.map { it.text })
        assertEquals(listOf("M", null, "M"), c.lines.map { it.sender })
    }

    @Test
    fun appendWithoutKnownChatUsesTheGivenOrDefaultTitle() {
        val store = ConversationStore()
        assertEquals(ChatPayload.DEFAULT_TITLE, store.append("x", line(null, "hi")).title)
        assertEquals("Named", store.append("y", line(null, "hi"), "Named").title)
        assertEquals("blank title keeps the known one", "Named", store.append("y", line("M", "ok"), " ").title)
        assertEquals(ChatPayload.DEFAULT_TITLE, store.replace("z", "", emptyList()).title)
    }

    @Test
    fun chatsAreSeparateAndClearForgetsOne() {
        val store = ConversationStore()
        store.replace("a", "A", listOf(line(null, "qa")))
        store.replace("b", "B", listOf(line(null, "qb")))
        store.clear("a")
        assertEquals(listOf("new"), store.append("a", line(null, "new")).lines.map { it.text })
        assertEquals(listOf("qb", "more"), store.append("b", line(null, "more")).lines.map { it.text })
    }

    // ------------------------------------------------------------------ text

    @Test
    fun textIsPlainForReadingAloud() {
        assertEquals("Use withTimeout here.", ConversationText.of("Use **`withTimeout`** [here](https://example.org/doc)."))
        assertEquals("Title\nOne\nTwo", ConversationText.of("# Title\n- One\n- Two"))
    }

    @Test
    fun codeOnlyAnswersKeepTheirRawText() {
        val text = ConversationText.of("```kotlin\nval x = 1\n```")
        assertTrue(text, text.contains("val x = 1"))
    }

    @Test
    fun longTextIsCutAtAWordWithEllipsis() {
        val long = List(600) { "word" }.joinToString(" ")
        val text = ConversationText.of(long)
        assertTrue(text.length <= ConversationText.MAX_CHARS)
        assertTrue(text.endsWith("word\u2026"))
        val short = "Short answer."
        assertEquals(short, ConversationText.of(short))
    }

    @Test
    fun longTextWithoutSpacesIsCutHard() {
        val text = ConversationText.of("x".repeat(ConversationText.MAX_CHARS + 50))
        assertEquals(ConversationText.MAX_CHARS, text.length)
        assertTrue(text.endsWith("\u2026"))
    }
}
