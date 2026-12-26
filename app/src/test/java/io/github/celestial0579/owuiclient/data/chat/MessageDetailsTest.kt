// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.chat

import io.github.celestial0579.owuiclient.data.api.OwuiJson
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageDetailsTest {

    private fun obj(json: String): JsonObject = OwuiJson.parseToJsonElement(json) as JsonObject

    private fun message(json: String): ChatMessage = ChatMessage.copyFromRaw(obj(json))

    @Test
    fun legacyReasoningBlock() {
        val content = "<details type=\"reasoning\" done=\"true\" duration=\"5\">\n" +
            "<summary>Thought for 5 seconds</summary>\n" +
            "> First step\n> \n> Second step\n" +
            "</details>\n" +
            "The answer is 42."
        val blocks = MessageDetails.parseContent(content)
        assertEquals(
            listOf(
                DetailBlock.Reasoning("First step\n\nSecond step", done = true, durationSeconds = 5),
                DetailBlock.Text("The answer is 42."),
            ),
            blocks,
        )
    }

    @Test
    fun reasoningStillRunning() {
        val content = "<details type=\"reasoning\" done=\"false\">\n<summary>Thinking...</summary>\n> partial"
        val blocks = MessageDetails.parseContent(content)
        assertEquals(listOf(DetailBlock.Reasoning("partial", done = false, durationSeconds = null)), blocks)
    }

    @Test
    fun legacyToolCallWithEscapedAttributes() {
        val args = "&quot;{\\&quot;city\\&quot;: \\&quot;Berlin\\&quot;}&quot;"
        val result = "&quot;Sunny, 21 &amp;deg;C&quot;"
        val content = "Let me check.\n" +
            "<details type=\"tool_calls\" done=\"true\" id=\"call_1\" name=\"get_weather\" arguments=\"$args\" result=\"$result\" files=\"\" embeds=\"&quot;&quot;\">\n" +
            "<summary>Tool Executed</summary>\n</details>\n" +
            "It is sunny."
        val blocks = MessageDetails.parseContent(content)
        assertEquals(3, blocks.size)
        assertEquals(DetailBlock.Text("Let me check."), blocks[0])
        val tool = blocks[1] as DetailBlock.ToolCall
        assertEquals("get_weather", tool.name)
        assertTrue(tool.done)
        // The arguments are a JSON string holding JSON: shown pretty-printed.
        assertTrue(tool.arguments, tool.arguments.contains("\"city\": \"Berlin\""))
        assertEquals("Sunny, 21 &deg;C", tool.result)
        assertEquals(DetailBlock.Text("It is sunny."), blocks[2])
    }

    @Test
    fun legacyToolCallStillExecuting() {
        val content = "<details type=\"tool_calls\" done=\"false\" id=\"c\" name=\"search\" arguments=\"&quot;{}&quot;\">\n" +
            "<summary>Executing...</summary>\n</details>"
        val tool = MessageDetails.parseContent(content).single() as DetailBlock.ToolCall
        assertFalse(tool.done)
        assertEquals(null, tool.result)
        assertEquals("search", tool.name)
    }

    @Test
    fun legacyCodeInterpreter() {
        val output = "{&quot;stdout&quot;: &quot;3\\n&quot;, &quot;stderr&quot;: &quot;&quot;, &quot;result&quot;: &quot;&quot;}"
        val content = "<details type=\"code_interpreter\" done=\"true\" output=\"$output\">\n" +
            "<summary>Analyzed</summary>\n```python\nprint(1 + 2)\n```\n</details>\nDone."
        val blocks = MessageDetails.parseContent(content)
        assertEquals(
            listOf(
                DetailBlock.CodeRun("python", "print(1 + 2)", "3\n", done = true),
                DetailBlock.Text("Done."),
            ),
            blocks,
        )
    }

    @Test
    fun otherDetailsAreGenericCollapsibles() {
        val blocks = MessageDetails.parseContent("<details>\n<summary>More</summary>\nHidden *text*\n</details>")
        assertEquals(listOf(DetailBlock.Collapsible("More", "Hidden *text*")), blocks)
    }

    @Test
    fun nestedDetailsStayInsideTheirBlock() {
        val content = "<details><summary>Outer</summary>\n<details><summary>Inner</summary>x</details>\n</details>\nEnd"
        val blocks = MessageDetails.parseContent(content)
        assertEquals(2, blocks.size)
        val outer = blocks[0] as DetailBlock.Collapsible
        assertEquals("Outer", outer.summary)
        assertTrue(outer.body.contains("<summary>Inner</summary>"))
        assertEquals(DetailBlock.Text("End"), blocks[1])
    }

    @Test
    fun inlineThinkTagsFromTheStream() {
        assertEquals(
            listOf(DetailBlock.Reasoning("plan", done = true, durationSeconds = null), DetailBlock.Text("Answer")),
            MessageDetails.parseContent("<think>\nplan\n</think>\n\nAnswer"),
        )
        // Still thinking (stream not past </think> yet).
        assertEquals(
            listOf(DetailBlock.Reasoning("plan so f", done = false, durationSeconds = null)),
            MessageDetails.parseContent("<think>plan so f"),
        )
    }

    @Test
    fun tagsInsideCodeOrAfterTextAreNotParsed() {
        val code = "Example:\n```html\n<details><summary>x</summary>y</details>\n```"
        assertEquals(listOf(DetailBlock.Text(code)), MessageDetails.parseContent(code))
        val text = "Use the <think> tag like this."
        assertEquals(listOf(DetailBlock.Text(text)), MessageDetails.parseContent(text))
    }

    @Test
    fun plainContentIsOneTextBlock() {
        assertEquals(listOf(DetailBlock.Text("Hello **world**")), MessageDetails.parseContent("Hello **world**"))
        assertEquals(emptyList<DetailBlock>(), MessageDetails.parseContent(""))
    }

    @Test
    fun outputItemsOfOpenWebUi014() {
        val m = message(
            """
            {"id":"a1","parentId":"u1","role":"assistant","content":"",
             "output":[
               {"type":"reasoning","id":"r1","status":"completed","content":[{"type":"output_text","text":"Let me think."}],"summary":null,"duration":3},
               {"type":"function_call","id":"fc1","call_id":"fc1","name":"get_time","arguments":"{\"tz\":\"UTC\"}","status":"completed"},
               {"type":"function_call_output","call_id":"fc1","output":[{"type":"input_text","text":"12:00"}]},
               {"type":"open_webui:code_interpreter","id":"ci1","lang":"python","code":"print(2)","output":{"stdout":"2"},"ended_at":1.0},
               {"type":"message","id":"m1","status":"completed","role":"assistant","content":[{"type":"output_text","text":"It is noon."}]},
               {"type":"message","id":"m2","hidden":true,"content":[{"type":"output_text","text":"secret"}]}
             ]}
            """.trimIndent(),
        )
        val blocks = MessageDetails.blocks(m)
        assertEquals(4, blocks.size)
        assertEquals(DetailBlock.Reasoning("Let me think.", done = true, durationSeconds = 3), blocks[0])
        val tool = blocks[1] as DetailBlock.ToolCall
        assertEquals("get_time", tool.name)
        assertEquals("12:00", tool.result)
        assertTrue(tool.done)
        assertTrue(tool.arguments.contains("\"tz\": \"UTC\""))
        assertEquals(DetailBlock.CodeRun("python", "print(2)", "2", done = true), blocks[2])
        assertEquals(DetailBlock.Text("It is noon."), blocks[3])
        // Hidden items are not shown.
        assertEquals("It is noon.", MessageDetails.answerText(m))
    }

    @Test
    fun runningReasoningItem() {
        val m = message(
            """{"id":"a","role":"assistant","content":"","output":[{"type":"reasoning","status":"in_progress","content":[{"type":"output_text","text":"hm"}]}]}""",
        )
        assertEquals(listOf(DetailBlock.Reasoning("hm", done = false, durationSeconds = null)), MessageDetails.blocks(m))
    }

    @Test
    fun answerTextDropsReasoningFromLegacyContent() {
        val m = message(
            """{"id":"a","role":"assistant","content":"<details type=\"reasoning\" done=\"true\" duration=\"1\">\n<summary>Thought for 1 seconds</summary>\n> x\n</details>\nResult"}""",
        )
        assertEquals("Result", MessageDetails.answerText(m))
    }

    @Test
    fun statusHistoryWithPlaceholders() {
        val raw = obj(
            """
            {"statusHistory":[
              {"action":"web_search","description":"Searching \"{{searchQuery}}\"","query":"weather berlin","done":false},
              {"action":"web_search","description":"Searched {{count}} sites","urls":["https://a","https://b"],"done":true},
              {"description":"internal","hidden":true}
            ]}
            """.trimIndent(),
        )
        assertEquals(listOf("Searching \"weather berlin\"", "Searched 2 sites"), MessageDetails.statusLines(raw))
        assertEquals(emptyList<String>(), MessageDetails.statusLines(obj("{}")))
    }

    @Test
    fun generatedImagesFromFiles() {
        val raw = obj(
            """{"files":[{"type":"image","url":"/api/v1/files/abc/content"},{"type":"file","url":"/api/v1/files/doc/content"},{"type":"image","url":"/api/v1/files/abc/content"}]}""",
        )
        assertEquals(listOf("/api/v1/files/abc/content"), MessageDetails.imageUrls(raw))
    }

    @Test
    fun attributesAndEntities() {
        val attrs = MessageDetails.parseAttributes(" type=\"tool_calls\" name='x' arguments=\"&quot;a &lt;b&gt; &amp;amp;&quot;\"")
        assertEquals("tool_calls", attrs["type"])
        assertEquals("x", attrs["name"])
        assertEquals("\"a <b> &amp;\"", attrs["arguments"])
    }

    // ---- the answer text is never lost (Tim 1226: last paragraph missing in a screenshot)

    private val p1 = "Im Material finde ich keine Testberichte zu dieser Marke [11]."
    private val p2 = "Allgemein gilt: Antitranspirantien helfen bei starkem Schwitzen [17]."
    private val p3 = "Soll ich dir lieber die Testsieger nennen?"

    private fun stored(content: String, outputText: String, extraItems: String = ""): ChatMessage = message(
        """{"id":"a1","role":"assistant","done":true,"content":${JsonPrimitive(content)},
           "output":[$extraItems{"type":"message","id":"m1","status":"completed","role":"assistant",
             "content":[{"type":"output_text","text":${JsonPrimitive(outputText)}}]}]}""",
    )

    /** What the app shows of an answer: every text block, whitespace ignored. */
    private fun shownKey(m: ChatMessage): String = MessageDetails.answerText(m).filterNot { it.isWhitespace() }

    private fun serverKey(content: String): String = content.filterNot { it.isWhitespace() }

    @Test
    fun shownTextEqualsServerTextWhenOutputMatches() {
        val full = "$p1\n$p2\n$p3"
        val m = stored(full, full)
        assertEquals(serverKey(full), shownKey(m))
        assertEquals(listOf(DetailBlock.Text(full)), MessageDetails.blocks(m))
    }

    @Test
    fun missingLastParagraphIsShownFromContent() {
        val m = stored("$p1\n$p2\n$p3", "$p1\n$p2")
        assertEquals(serverKey("$p1\n$p2\n$p3"), shownKey(m))
        assertEquals(listOf(DetailBlock.Text("$p1\n$p2"), DetailBlock.Text(p3)), MessageDetails.blocks(m))
    }

    @Test
    fun differentOutputTextIsReplacedButReasoningStays() {
        val reasoning = """{"type":"reasoning","id":"r1","status":"completed","content":[{"type":"output_text","text":"thinking"}],"duration":2},"""
        val m = stored("$p1\n$p2\n$p3", "something else", reasoning)
        val blocks = MessageDetails.blocks(m)
        assertEquals(DetailBlock.Reasoning("thinking", done = true, durationSeconds = 2), blocks.first())
        assertEquals(serverKey("$p1\n$p2\n$p3"), shownKey(m))
        assertEquals(1, blocks.count { it is DetailBlock.Text })
    }

    @Test
    fun outputWithMoreThanContentStaysAsIs() {
        // Live answers: content is the joined output text; nothing missing, nothing doubled.
        val m = stored("$p1$p2", "$p1\n\n$p2")
        assertEquals(listOf(DetailBlock.Text("$p1\n\n$p2")), MessageDetails.blocks(m))
        // Stored content behind the output (still being written): the longer output stays.
        assertEquals(listOf(DetailBlock.Text("$p1\n$p2")), MessageDetails.blocks(stored(p1, "$p1\n$p2")))
        val empty = stored("", "$p1\n$p2")
        assertEquals(serverKey("$p1\n$p2"), shownKey(empty))
    }

    @Test
    fun serverJoinsMessageItemsWithNewline() {
        // Open WebUI 0.14 get_output_text: message items joined with "\n" (two items, one answer).
        val two = """{"type":"message","id":"m0","status":"completed","role":"assistant","content":[{"type":"output_text","text":"$p1"}]},"""
        val m = stored("$p1\n$p2", p2, two)
        assertEquals(listOf(DetailBlock.Text(p1), DetailBlock.Text(p2)), MessageDetails.blocks(m))
        assertEquals(serverKey("$p1\n$p2"), shownKey(m))
    }

    @Test
    fun hiddenItemTextStaysHidden() {
        val hidden = """{"type":"message","id":"m0","hidden":true,"content":[{"type":"output_text","text":"secret"}]},"""
        val m = stored("secret\n$p1\n$p2", "$p1\n$p2", hidden)
        assertEquals(listOf(DetailBlock.Text("$p1\n$p2")), MessageDetails.blocks(m))
    }

    @Test
    fun copyAndReadAloudGetTheWholeAnswer() {
        val m = stored("$p1\n$p2\n$p3", "$p1\n$p2")
        assertTrue(MessageDetails.answerText(m).endsWith(p3))
    }
}
