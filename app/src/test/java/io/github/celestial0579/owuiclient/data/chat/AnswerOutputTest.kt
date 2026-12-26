// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.chat

import io.github.celestial0579.owuiclient.data.api.OwuiJson
import io.github.celestial0579.owuiclient.data.api.str
import io.github.celestial0579.owuiclient.data.sse.ChatStreamDecoder
import io.github.celestial0579.owuiclient.data.sse.ChatStreamEvent
import io.github.celestial0579.owuiclient.data.sse.SseParser
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnswerOutputTest {

    private var clock = 1_000_000L

    private fun answer(content: String = "", output: JsonArray? = null) =
        AnswerOutput(baseContent = content, baseOutput = output, idSeed = "abc", nowMs = { clock })

    private fun JsonArray.item(i: Int): JsonObject = this[i] as JsonObject

    @Test
    fun reasoningDeltasBecomeOutputItems() {
        // What the server streams in direct mode: delta.reasoning_content, then delta.content.
        val sse = "data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"Let me \"}}]}\n\n" +
            "data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"think.\"}}]}\n\n" +
            "data: {\"choices\":[{\"delta\":{\"content\":\"Hi\"}}]}\n\n" +
            "data: {\"choices\":[{\"delta\":{\"content\":\" there\"},\"finish_reason\":\"stop\"}]}\n\n" +
            "data: [DONE]\n\n"
        val events = SseParser().feed(sse).flatMap { ChatStreamDecoder.decode(it) }
        val a = answer()
        for (e in events) {
            if (e is ChatStreamEvent.Delta) {
                a.onReasoning(e.reasoning)
                if (e.content.isNotEmpty()) clock += 4_000L
                a.onContent(e.content)
            }
        }
        assertEquals("Hi there", a.finalContent())
        val output = a.output(done = true)!!
        assertEquals(2, output.size)
        val reasoning = output.item(0)
        assertEquals("reasoning", reasoning.str("type"))
        assertEquals("completed", reasoning.str("status"))
        assertEquals("r_abc", reasoning.str("id"))
        assertEquals(4L, (reasoning["duration"] as JsonPrimitive).long)
        assertEquals("reasoning_content", (reasoning["attributes"] as JsonObject).str("type"))
        val message = output.item(1)
        assertEquals("message", message.str("type"))
        assertEquals("msg_abc", message.str("id"))
        assertEquals("completed", message.str("status"))

        // The web app and this app read it back the same way.
        val raw = OwuiJson.parseToJsonElement("""{"id":"x","role":"assistant","content":"Hi there"}""") as JsonObject
        val m = ChatMessage.copyFromRaw(a.applyTo(raw, done = true))
        assertEquals(
            listOf(DetailBlock.Reasoning("Let me think.", done = true, durationSeconds = 4), DetailBlock.Text("Hi there")),
            MessageDetails.blocks(m),
        )
    }

    @Test
    fun whileReasoningTheItemIsInProgress() {
        val a = answer()
        a.onReasoning("hmm")
        val output = a.output(done = false)!!
        assertEquals(1, output.size)
        assertEquals("in_progress", output.item(0).str("status"))
        assertNull(output.item(0)["duration"])
    }

    @Test
    fun inlineThinkTagsAreSplitOff() {
        val a = answer()
        a.onContent("<think>\nplan")
        clock += 2_000L
        a.onContent("\n</think>\n\nAnswer")
        assertEquals("Answer", a.finalContent())
        val output = a.output(done = true)!!
        val reasoning = output.item(0)
        assertEquals("<think>", reasoning.str("start_tag"))
        assertEquals("plan", ((reasoning["content"] as JsonArray)[0] as JsonObject).str("text"))
        assertEquals(2L, (reasoning["duration"] as JsonPrimitive).long)
        assertEquals("Answer", (((output.item(1)["content"] as JsonArray)[0]) as JsonObject).str("text"))
    }

    @Test
    fun plainAnswerNeedsNoOutput() {
        val a = answer()
        a.onContent("Just text")
        assertEquals("Just text", a.finalContent())
        assertNull(a.output(done = true))
        val raw = OwuiJson.parseToJsonElement("""{"id":"x"}""") as JsonObject
        assertTrue(a.applyTo(raw, done = true) === raw)
    }

    @Test
    fun continueAppendsToContentAndOutput() {
        val stored = OwuiJson.parseToJsonElement(
            """[{"type":"reasoning","status":"completed","content":[{"type":"output_text","text":"r"}]},
                {"type":"message","id":"m1","status":"completed","content":[{"type":"output_text","text":"Once upon"}]}]""",
        ) as JsonArray
        val a = answer(content = "Once upon", output = stored)
        assertTrue(a.continuing)
        a.onReasoning("ignored")
        a.onContent(" a time")
        assertEquals("Once upon a time", a.finalContent())
        val output = a.output(done = true)!!
        assertEquals(2, output.size)
        val text = ((output.item(1)["content"] as JsonArray)[0] as JsonObject).str("text")
        assertEquals("Once upon a time", text)
        // Without stored output only the content grows.
        val plain = answer(content = "Hello")
        plain.onContent(" world")
        assertEquals("Hello world", plain.finalContent())
        assertNull(plain.output(done = true))
    }

    @Test
    fun splitInlineOnlyAtTheStart() {
        assertNull(AnswerOutput.splitInline("Text <think>x</think>"))
        val open = AnswerOutput.splitInline("  <thinking>abc")!!
        assertEquals("thinking", open.tag)
        assertFalse(open.closed)
        assertEquals("abc", open.reasoning)
    }
}
