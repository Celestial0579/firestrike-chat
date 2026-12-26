// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.chat

import io.github.celestial0579.owuiclient.data.api.OwuiJson
import io.github.celestial0579.owuiclient.data.api.arr
import io.github.celestial0579.owuiclient.data.api.str
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveMessageTest {
    private fun answer(content: String = "") =
        ChatMessage("a1", "u1", emptyList(), "assistant", content, model = "llama", timestamp = 1, done = false)

    private fun json(text: String): JsonElement = OwuiJson.parseToJsonElement(text)

    private fun ChatMessage.on(type: String, data: String): ChatMessage = LiveMessage.apply(this, type, json(data))

    @Test
    fun statusLinesAreCollected() {
        val m = answer()
            .on("status", """{"action":"web_search","description":"Searching","done":false}""")
            .on("status", """{"action":"web_search","description":"Found 3 sites","done":true}""")
        val history = m.raw.arr("statusHistory")!!
        assertEquals(2, history.size)
        assertEquals("Found 3 sites", (history[1] as JsonObject).str("description"))
        assertFalse(m.done)
    }

    @Test
    fun completionChoicesAppendAndContentReplaces() {
        val streamed = answer()
            .on("chat:completion", """{"choices":[{"delta":{"content":"Hel"}}]}""")
            .on("chat:completion", """{"choices":[{"delta":{"content":"lo"}}]}""")
        assertEquals("Hello", streamed.content)
        val replaced = streamed.on("chat:completion", """{"content":"Hello there"}""")
        assertEquals("Hello there", replaced.content)
    }

    @Test
    fun completionOutputSetsTextAndItems() {
        val m = answer("old").on(
            "chat:completion",
            """{"output":[{"type":"reasoning","summary":[]},{"type":"message","content":[{"type":"output_text","text":"Answer"}]}],"selected_model_id":"llama:8b"}""",
        )
        assertEquals("Answer", m.content)
        assertEquals(2, m.raw.arr("output")!!.size)
        assertEquals("llama:8b", m.raw.str("selectedModelId"))
    }

    @Test
    fun doneUsageSourcesAndErrors() {
        val data = """{"done":true,"usage":{"total_tokens":12},"sources":[{"source":{"name":"a"}}]}"""
        val m = answer("x").on("chat:completion", data)
        assertTrue(m.done)
        assertTrue(LiveMessage.isFinal("chat:completion", json(data)))
        assertEquals(12, (m.raw["usage"] as JsonObject)["total_tokens"].toString().toInt())
        assertEquals(1, m.raw.arr("sources")!!.size)

        val failed = answer().on("chat:completion", """{"error":{"content":"Model not found"}}""")
        assertTrue(failed.done)
        assertEquals("Model not found", failed.error)
        assertTrue(LiveMessage.isFinal("chat:completion", json("""{"error":"boom"}""")))
        assertFalse(LiveMessage.isFinal("chat:completion", json("""{"error":false,"done":false}""")))
        assertFalse(answer().on("chat:completion", """{"error":null}""").done)

        val error = answer().on("chat:message:error", """{"error":{"content":"Rate limit"}}""")
        assertEquals("Rate limit", error.error)
        assertTrue(error.done)
    }

    @Test
    fun deltaReplaceFilesAndFollowUps() {
        val m = answer("A")
            .on("chat:message:delta", """{"content":"B"}""")
            .on("message", """{"content":"C"}""")
        assertEquals("ABC", m.content)
        assertEquals("Z", m.on("replace", """{"content":"Z"}""").content)

        val files = m.on("chat:message:files", """{"files":[{"type":"image","url":"/api/v1/files/f1/content"}]}""")
        assertEquals("image", (files.raw.arr("files")!![0] as JsonObject).str("type"))
        val follow = m.on("chat:message:follow_ups", """{"follow_ups":["Why?"]}""")
        assertEquals(1, follow.raw.arr("followUps")!!.size)
    }

    @Test
    fun codeExecutionsAreUpsertedAndOtherSourcesAppended() {
        val m = answer()
            .on("source", """{"type":"code_execution","id":"c1","code":"print(1)"}""")
            .on("source", """{"type":"code_execution","id":"c1","result":{"output":"1"}}""")
            .on("citation", """{"source":{"name":"doc"},"document":["x"]}""")
        val runs = m.raw.arr("code_executions")!!
        assertEquals(1, runs.size)
        val run = runs[0] as JsonObject
        assertEquals("print(1)", run.str("code"))
        assertEquals("1", (run["result"] as JsonObject).str("output"))
        assertEquals(1, m.raw.arr("sources")!!.size)
    }

    @Test
    fun cancelEndsTheAnswer() {
        val m = answer("partial").on("chat:runs:cancel", "{}")
        assertTrue(m.done)
        assertEquals("partial", m.content)
        assertTrue(LiveMessage.isFinal("chat:runs:cancel", null))
    }

    @Test
    fun sequenceAndUnknownTypes() {
        assertEquals(7L, LiveMessage.sequence(json("""{"sequence":7}""")))
        assertNull(LiveMessage.sequence(json("""{"sequence":"7"}""")))
        assertNull(LiveMessage.sequence(json("{}")))
        val m = answer("same")
        assertEquals(m, LiveMessage.apply(m, "chat:title", json("\"Title\"")))
        assertEquals(m, LiveMessage.apply(m, "status", null))
        assertTrue("status" in LiveMessage.MESSAGE_TYPES)
        assertFalse("confirmation" in LiveMessage.MESSAGE_TYPES)
    }
}
