// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.chat

import io.github.celestial0579.owuiclient.data.api.OwuiJson
import io.github.celestial0579.owuiclient.data.api.arr
import io.github.celestial0579.owuiclient.data.api.str
import io.github.celestial0579.owuiclient.data.voice.SpokenPrefix
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Streamed answers of Open WebUI 0.14.3 (`response:completion` events, Responses format), as the
 * server's middleware sends them: item added, text deltas, item done, then the final
 * `chat:completion` with `done` and the whole output.
 */
class ResponseStreamTest {

    private fun obj(text: String): JsonObject = OwuiJson.parseToJsonElement(text) as JsonObject

    private fun answer() = ChatMessage("a1", "u1", emptyList(), "assistant", "", model = "m", timestamp = 1, done = false)

    private fun added(index: Int, id: String, seq: Int, hidden: Boolean = false): JsonObject {
        val flag = if (hidden) ",\"hidden\":true" else ""
        return obj(
            """{"type":"response.output_item.added","output_index":$index,"sequence":$seq,
               "item":{"id":"$id","type":"message","status":"in_progress","role":"assistant","content":[]$flag}}""",
        )
    }

    private fun delta(index: Int, id: String, text: String, seq: Int) = obj(
        """{"type":"response.output_text.delta","item_id":"$id","output_index":$index,"content_index":0,"delta":${JsonPrimitive(text)},"sequence":$seq}""",
    )

    private fun itemDone(index: Int, id: String, text: String, seq: Int) = obj(
        """{"type":"response.output_item.done","output_index":$index,"sequence":$seq,
           "item":{"id":"$id","type":"message","status":"completed","role":"assistant","content":[{"type":"output_text","text":${JsonPrimitive(text)}}]}}""",
    )

    private fun final(vararg texts: String): JsonObject {
        val items = texts.mapIndexed { i, text ->
            "{\"id\":\"m$i\",\"type\":\"message\",\"status\":\"completed\",\"role\":\"assistant\"," +
                "\"content\":[{\"type\":\"output_text\",\"text\":${JsonPrimitive(text)}}]}"
        }
        return obj("{\"done\":true,\"output\":[" + items.joinToString(",") + "]}")
    }

    /** What the chat screen does with the own answer: repeated sequences are skipped. */
    private fun play(start: ChatMessage, events: List<Pair<String, JsonObject>>, spoken: MutableList<String>? = null): ChatMessage {
        var m = start
        var last = Long.MIN_VALUE
        var read = ""
        for ((type, data) in events) {
            val seq = LiveMessage.sequence(data)
            if (seq != null) {
                if (seq <= last) continue
                last = seq
            }
            m = LiveMessage.apply(m, type, data)
            if (spoken != null) {
                val text = MessageDetails.answerText(m)
                val rest = SpokenPrefix.rest(read, text)
                if (rest.isNotBlank()) {
                    spoken.add(rest)
                    read = text
                }
            }
        }
        return m
    }

    private val p1 = "Im Material finde ich keine Testberichte [11]."
    private val p2 = "Soll ich dir lieber die Testsieger nennen?"

    private fun streamOf(vararg parts: String): List<Pair<String, JsonObject>> {
        var seq = 0
        val out = mutableListOf("response:completion" to added(0, "msg_1", ++seq))
        parts.forEach { out.add("response:completion" to delta(0, "msg_1", it, ++seq)) }
        return out
    }

    @Test
    fun deltasBuildTheTextInOrder() {
        val m = play(answer(), streamOf("Im Material ", "finde ich keine ", "Testberichte [11].\n", p2))
        assertEquals("$p1\n$p2", m.content)
        assertEquals("$p1\n$p2", ChatTree.outputText(m.raw.arr("output")!!))
        assertEquals(listOf(DetailBlock.Text("$p1\n$p2")), MessageDetails.blocks(m))
    }

    @Test
    fun finalOutputStaysTheTruth() {
        // A delta got lost (gap 3 -> 5): the final output still shows the whole answer.
        val events = streamOf("Im Material ", "finde ich keine ", "Testberichte [11].\n", p2).filterIndexed { i, _ -> i != 3 } +
            ("chat:completion" to final("$p1\n$p2"))
        val m = play(answer(), events)
        assertTrue(m.done)
        assertEquals("$p1\n$p2", m.content)
        assertEquals(listOf(DetailBlock.Text("$p1\n$p2")), MessageDetails.blocks(m))
    }

    @Test
    fun repeatedEventsAfterReconnectAreSkipped() {
        val base = streamOf("Im Material ", "finde ich keine ")
        val replay = base.drop(1) // the server sends the same deltas again after a reconnect
        val more = listOf("response:completion" to delta(0, "msg_1", "Testberichte [11].", 4))
        val m = play(answer(), base + replay + more)
        assertEquals(p1, m.content)
    }

    @Test
    fun deltaAfterDoneIsIgnored() {
        val done = play(answer(), streamOf(p1) + ("chat:completion" to final(p1)))
        val late = LiveMessage.apply(done, "response:completion", delta(0, "msg_1", " extra", 99))
        assertEquals(p1, late.content)
    }

    @Test
    fun itemDoneSetsTextFromOutput() {
        var seq = 0
        val events = listOf(
            "response:completion" to added(0, "msg_1", ++seq),
            "response:completion" to delta(0, "msg_1", "Im Materi", ++seq),
            "response:completion" to itemDone(0, "msg_1", p1, ++seq),
        )
        val m = play(answer(), events)
        assertEquals(p1, m.content)
        val item = m.raw.arr("output")!!.single() as JsonObject
        assertEquals("completed", item.str("status"))
    }

    @Test
    fun hiddenItemIsNotShown() {
        var seq = 0
        val events = listOf(
            "response:completion" to added(0, "msg_h", ++seq, hidden = true),
            "response:completion" to itemDone(0, "msg_h", "internal", ++seq).let { e ->
                obj(e.toString().replace("\"status\":\"completed\",", "\"status\":\"completed\",\"hidden\":true,"))
            },
            "response:completion" to added(1, "msg_1", ++seq),
            "response:completion" to delta(1, "msg_1", p1, ++seq),
        )
        val spoken = mutableListOf<String>()
        val m = play(answer(), events, spoken)
        assertEquals(listOf(DetailBlock.Text(p1)), MessageDetails.blocks(m))
        assertEquals(p1, MessageDetails.answerText(m))
        assertEquals(p1, spoken.joinToString("").trim())
    }

    @Test
    fun reasoningDeltasGoToTheReasoningItemNotTheText() {
        val events = listOf(
            "response:completion" to obj("""{"type":"response.output_item.added","output_index":0,"sequence":1,"item":{"id":"r1","type":"reasoning","status":"in_progress","content":[]}}"""),
            "response:completion" to obj("""{"type":"response.reasoning_text.delta","item_id":"r1","output_index":0,"content_index":0,"delta":"hm","sequence":2}"""),
            "response:completion" to added(1, "msg_1", 3),
            "response:completion" to delta(1, "msg_1", p1, 4),
        )
        val m = play(answer(), events)
        assertEquals(p1, m.content)
        val blocks = MessageDetails.blocks(m)
        assertEquals(DetailBlock.Reasoning("hm", done = false, durationSeconds = null), blocks[0])
        assertEquals(DetailBlock.Text(p1), blocks[1])
    }

    @Test
    fun deltaWithoutAddedItemCreatesIt() {
        val out = ResponseStream.apply(JsonArray(emptyList()), delta(0, "msg_x", "Hi", 1))
        val item = out.single() as JsonObject
        assertEquals("msg_x", item.str("id"))
        assertEquals("Hi", ChatTree.outputText(out))
    }

    @Test
    fun deltaFindsItsItemByIdEvenWithAnotherIndex() {
        val start = ResponseStream.apply(JsonArray(emptyList()), added(0, "msg_1", 1))
        val out = ResponseStream.apply(start, delta(5, "msg_1", "Hi", 2))
        assertEquals(1, out.size)
        assertEquals("Hi", ChatTree.outputText(out))
    }

    @Test
    fun emptyOutputItemKeepsOlderContentBlocks() {
        // Start of a stream: one empty message item, the content still in the older form.
        val content = "<details type=\"reasoning\" done=\"true\" duration=\"2\">\n<summary>Thought</summary>\n> hm\n</details>\nAnswer"
        val plain = answer().copy(content = content)
        val withItem = LiveMessage.apply(plain, "response:completion", added(0, "msg_1", 1))
        assertEquals(MessageDetails.blocks(plain), MessageDetails.blocks(withItem))
        assertTrue(MessageDetails.blocks(withItem).any { it is DetailBlock.Reasoning })
    }

    @Test
    fun firstLoneLineBreakIsSkipped() {
        val m = play(answer(), streamOf("\n", p1))
        assertEquals(p1, m.content)
    }

    @Test
    fun voiceModeReadsTheSameTextOnceAndInFull() {
        val spoken = mutableListOf<String>()
        // Streamed with a double space, the end never arrived as deltas; the final copy has the
        // whole answer with other whitespace. Nothing is read twice, nothing is skipped.
        val events = streamOf("Im  Material  finde ", "ich keine ") + ("chat:completion" to final(p1, p2))
        val m = play(answer(), events, spoken)
        assertEquals("$p1\n$p2", m.content)
        assertEquals(m.content.filterNot { it.isWhitespace() }, spoken.joinToString("").filterNot { it.isWhitespace() })
        assertTrue(spoken.last().trim().startsWith("Testberichte"))
    }

    @Test
    fun spokenPrefixIgnoresWhitespace() {
        assertEquals(" more", SpokenPrefix.rest("a b", "a\nb more"))
        assertEquals("", SpokenPrefix.rest("abc", "a b c"))
        assertEquals("all", SpokenPrefix.rest("", "all"))
        assertEquals("", SpokenPrefix.rest("abcdef", "abc"))
    }

    @Test
    fun outputTextJoinsItemsLikeTheWebApp() {
        val out = OwuiJson.parseToJsonElement(
            """[{"type":"message","content":[{"type":"output_text","text":"A"}]},{"type":"message","content":[{"type":"output_text","text":" "}]},{"type":"message","content":[{"type":"output_text","text":"B"}]}]""",
        ) as JsonArray
        assertEquals("A\nB", ChatTree.outputText(out))
    }
}
