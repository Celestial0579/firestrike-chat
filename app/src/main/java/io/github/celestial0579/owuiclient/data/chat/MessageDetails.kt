// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.chat

import io.github.celestial0579.owuiclient.data.api.OwuiJson
import io.github.celestial0579.owuiclient.data.api.arr
import io.github.celestial0579.owuiclient.data.api.obj
import io.github.celestial0579.owuiclient.data.api.str
import io.github.celestial0579.owuiclient.data.api.stringOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull

/** Displayable part of an answer. */
sealed interface DetailBlock {
    /** Markdown answer text. */
    data class Text(val markdown: String) : DetailBlock

    /** Reasoning ("Thought for N seconds"); [durationSeconds] is null when unknown. */
    data class Reasoning(val text: String, val done: Boolean, val durationSeconds: Long?) : DetailBlock

    /** Tool call with its arguments and (once done) its result. */
    data class ToolCall(val name: String, val arguments: String, val result: String?, val done: Boolean) : DetailBlock

    /** Code interpreter run. */
    data class CodeRun(val language: String, val code: String, val output: String?, val done: Boolean) : DetailBlock

    /** Any other `<details>` block (summary + Markdown body). */
    data class Collapsible(val summary: String, val body: String) : DetailBlock
}

/**
 * Splits an answer into text and collapsible blocks, for both formats Open WebUI uses:
 * - 0.14: `message.output` items (`message`, `reasoning`, `function_call` +
 *   `function_call_output`, `open_webui:code_interpreter`, ...), see
 *   src/lib/components/chat/Messages/structuredOutput.ts.
 * - Older chats: `<details type="reasoning|code_interpreter|tool_calls" ...>` blocks inside
 *   `content`, plus raw `<think>` tags that a model writes into the direct-mode stream.
 */
object MessageDetails {

    /** Reasoning tags the server recognises by default (DEFAULT_REASONING_TAGS, common ones). */
    val REASONING_TAGS: List<String> = listOf("think", "thinking", "reason", "reasoning", "thought")

    private val pretty = Json { prettyPrint = true }

    fun blocks(message: ChatMessage): List<DetailBlock> {
        val output = message.raw.arr("output")
        if (output != null && output.isNotEmpty()) return withAllText(parseOutput(output), message.content, output)
        return parseContent(message.content)
    }

    /**
     * The answer text never gets lost: `content` (what the server stores as the answer) wins
     * over `output` items that carry less of it. Text missing at the end is added as a last
     * text block; text that differs otherwise replaces the output's text blocks (reasoning and
     * tool blocks stay). Whitespace does not count (the server joins message items with "\n").
     * Text of hidden message items counts as present (the server puts it into `content` too,
     * get_output_text), so it is never shown.
     */
    internal fun withAllText(fromOutput: List<DetailBlock>, content: String, output: JsonArray): List<DetailBlock> {
        val present = output.mapNotNull { it as? JsonObject }
            .filter { it.str("type") == "message" }
            .joinToString("\n") { partsText(it["content"]) }
        val presentKey = withoutSpace(present)
        // No answer text in the output at all: the content as before (also older `<details>` blocks).
        if (fromOutput.isEmpty() && presentKey.isEmpty()) return parseContent(content)
        val expected = parseContent(content).filterIsInstance<DetailBlock.Text>().joinToString("\n\n") { it.markdown }.trim()
        if (expected.isEmpty()) return fromOutput
        val expectedKey = withoutSpace(expected)
        // Nothing missing (the output may hold more, e.g. inline reasoning tags).
        if (presentKey.contains(expectedKey)) return fromOutput
        if (expectedKey.startsWith(presentKey)) {
            val rest = expected.substring(indexAfterVisible(expected, presentKey.length)).trim()
            return if (rest.isEmpty()) fromOutput else fromOutput + DetailBlock.Text(rest)
        }
        if (fromOutput.isEmpty()) return parseContent(content)
        return fromOutput.filter { it !is DetailBlock.Text } + DetailBlock.Text(expected)
    }

    private fun withoutSpace(s: String): String = buildString(s.length) { s.forEach { if (!it.isWhitespace()) append(it) } }

    /** Index in [s] right after its first [count] non-whitespace characters. */
    private fun indexAfterVisible(s: String, count: Int): Int {
        var seen = 0
        var i = 0
        while (i < s.length && seen < count) {
            if (!s[i].isWhitespace()) seen++
            i++
        }
        return i
    }

    /** Answer text without reasoning or tool blocks (copy, read aloud). */
    fun answerText(message: ChatMessage): String =
        blocks(message).filterIsInstance<DetailBlock.Text>().joinToString("\n\n") { it.markdown }.trim()

    // ------------------------------------------------------------------ output items

    fun parseOutput(output: JsonArray): List<DetailBlock> {
        val items = output.mapNotNull { it as? JsonObject }
        val results = HashMap<String, JsonObject>()
        for (item in items) {
            if (item.str("type") == "function_call_output") item.str("call_id")?.let { results[it] = item }
        }
        val out = ArrayList<DetailBlock>()
        for (item in items) {
            if ((item["hidden"] as? JsonPrimitive)?.booleanOrNull == true) continue
            val status = item.str("status")
            when (item.str("type")) {
                "message" -> {
                    val text = partsText(item["content"])
                    if (text.isNotBlank()) out.add(DetailBlock.Text(text))
                }
                "reasoning" -> {
                    val text = partsText(item["content"]).ifBlank { partsText(item["summary"]) }
                    out.add(DetailBlock.Reasoning(text, done = status != "in_progress", durationSeconds = seconds(item["duration"])))
                }
                "function_call" -> {
                    val result = item.str("call_id")?.let { results[it] }?.let { partsText(it["output"]) }
                    out.add(
                        DetailBlock.ToolCall(
                            name = item.str("display_label") ?: item.str("name") ?: "",
                            arguments = prettyJson(item["arguments"].stringOrNull.orEmpty()),
                            result = result?.let { prettyJson(it) },
                            done = result != null || status == "completed" || status == "failed",
                        ),
                    )
                }
                "open_webui:code_interpreter" -> out.add(
                    DetailBlock.CodeRun(
                        language = item.str("lang").orEmpty(),
                        code = item.str("code").orEmpty(),
                        output = codeOutput(item["output"]),
                        done = status == "completed" || item["ended_at"].let { it != null && it !is JsonNull } || item["output"].let { it != null && it !is JsonNull },
                    ),
                )
                "web_search_call", "file_search_call", "computer_call", "image_generation_call" -> out.add(
                    DetailBlock.ToolCall(
                        name = item.str("display_label") ?: item.str("type").orEmpty(),
                        arguments = (item["action"] ?: item["queries"])?.let { prettyJson(it.toString()) }.orEmpty(),
                        result = null,
                        done = status != "in_progress" && status != "searching",
                    ),
                )
                else -> Unit // function_call_output (merged above), context compaction, unknown
            }
        }
        return out
    }

    /** Text of content parts: a string, or `[{type, text}]`. */
    private fun partsText(element: JsonElement?): String = when (element) {
        null, JsonNull -> ""
        is JsonPrimitive -> element.stringOrNull.orEmpty()
        is JsonArray -> element.mapNotNull { part ->
            when (part) {
                is JsonObject -> part.str("text")
                is JsonPrimitive -> part.stringOrNull
                else -> null
            }
        }.joinToString("")
        is JsonObject -> element.str("text").orEmpty()
    }

    private fun seconds(element: JsonElement?): Long? {
        val p = element as? JsonPrimitive ?: return null
        val d = p.doubleOrNull ?: p.stringOrNull?.toDoubleOrNull() ?: return null
        return if (d.isNaN() || d < 0) null else d.toLong()
    }

    private fun codeOutput(element: JsonElement?): String? = when (element) {
        null, JsonNull -> null
        is JsonObject -> listOf("stdout", "stderr", "result")
            .mapNotNull { key -> element[key]?.let { v -> v.stringOrNull ?: v.takeIf { it !is JsonNull }?.toString() } }
            .filter { it.isNotBlank() }
            .joinToString("\n")
            .ifBlank { null }
        is JsonPrimitive -> element.stringOrNull?.takeIf { it.isNotBlank() }
        else -> partsText(element).ifBlank { null }
    }

    // ------------------------------------------------------------------ content

    private val OPENER = Regex("<details(?=[\\s>])|<(" + REASONING_TAGS.joinToString("|") + ")>")

    fun parseContent(content: String): List<DetailBlock> {
        if (content.isEmpty()) return emptyList()
        val fences = fencedRanges(content)
        val out = ArrayList<DetailBlock>()
        val text = StringBuilder()

        fun flushText() {
            val t = text.toString().trim('\n', '\r', ' ')
            if (t.isNotBlank()) out.add(DetailBlock.Text(t))
            text.setLength(0)
        }

        var i = 0
        while (i < content.length) {
            var found: MatchResult? = OPENER.find(content, i)
            while (found != null) {
                val at = found.range.first
                if (fences.none { range -> at in range }) break
                found = OPENER.find(content, found.range.last + 1)
            }
            if (found == null) {
                text.append(content, i, content.length)
                break
            }
            val match: MatchResult = found
            val tagName = match.groupValues[1]
            if (tagName.isNotEmpty() && (text.isNotBlank() || content.substring(i, match.range.first).isNotBlank())) {
                // Reasoning tags only count before any answer text (like a model's preamble).
                text.append(content, i, match.range.last + 1)
                i = match.range.last + 1
                continue
            }
            text.append(content, i, match.range.first)
            flushText()
            if (tagName.isNotEmpty()) {
                val bodyStart = match.range.last + 1
                val endTag = "</$tagName>"
                val close = content.indexOf(endTag, bodyStart)
                val body = if (close < 0) content.substring(bodyStart) else content.substring(bodyStart, close)
                out.add(DetailBlock.Reasoning(body.trim(), done = close >= 0, durationSeconds = null))
                i = if (close < 0) content.length else close + endTag.length
                continue
            }
            val openEnd = content.indexOf('>', match.range.first)
            if (openEnd < 0) {
                // Tag still being streamed: hide the fragment.
                i = content.length
                break
            }
            val attrs = parseAttributes(content.substring(match.range.first + "<details".length, openEnd))
            val close = findClosingDetails(content, openEnd + 1)
            val inner = if (close < 0) content.substring(openEnd + 1) else content.substring(openEnd + 1, close)
            out.add(detailsBlock(attrs, inner, closed = close >= 0))
            i = if (close < 0) content.length else close + "</details>".length
        }
        flushText()
        return out
    }

    private fun detailsBlock(attrs: Map<String, String>, inner: String, closed: Boolean): DetailBlock {
        val summaryMatch = SUMMARY.find(inner)
        val summary = summaryMatch?.groupValues?.get(1)?.trim().orEmpty()
        val body = (if (summaryMatch != null) inner.removeRange(summaryMatch.range) else inner).trim('\n', '\r', ' ')
        val done = attrs["done"]?.let { it == "true" } ?: closed
        return when (attrs["type"]) {
            "reasoning" -> DetailBlock.Reasoning(
                text = body.lines().joinToString("\n") { line -> line.removePrefix(">").removePrefix(" ") }.trim(),
                done = done,
                durationSeconds = attrs["duration"]?.toDoubleOrNull()?.takeIf { it >= 0 }?.toLong(),
            )
            "code_interpreter" -> {
                val (lang, code) = firstFence(body)
                DetailBlock.CodeRun(
                    language = lang,
                    code = code,
                    output = attrs["output"]?.let { decodeAttrJson(it) }?.let { codeOutputText(it) },
                    done = done,
                )
            }
            "tool_calls" -> DetailBlock.ToolCall(
                name = attrs["name"].orEmpty(),
                arguments = attrs["arguments"]?.let { displayJson(decodeAttrJson(it)) }.orEmpty(),
                result = attrs["result"]?.let { displayJson(decodeAttrJson(it)) },
                done = done,
            )
            else -> DetailBlock.Collapsible(summary, body)
        }
    }

    private val SUMMARY = Regex("(?s)<summary>(.*?)</summary>")
    private val ATTRIBUTE = Regex("""([A-Za-z_:][-A-Za-z0-9_:.]*)\s*=\s*("([^"]*)"|'([^']*)')""")

    fun parseAttributes(s: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (m in ATTRIBUTE.findAll(s)) {
            val value = if (m.groupValues[2].startsWith("\"")) m.groupValues[3] else m.groupValues[4]
            out[m.groupValues[1]] = htmlUnescape(value)
        }
        return out
    }

    fun htmlUnescape(s: String): String {
        if (s.indexOf('&') < 0) return s
        return s.replace("&quot;", "\"")
            .replace("&#34;", "\"")
            .replace("&#x27;", "'")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
    }

    /** Index of the `</details>` that closes the block whose body starts at [from], or -1. */
    private fun findClosingDetails(s: String, from: Int): Int {
        var depth = 1
        var i = from
        while (i < s.length) {
            val open = s.indexOf("<details", i)
            val close = s.indexOf("</details>", i)
            if (close < 0) return -1
            if (open in 0 until close) {
                depth++
                i = open + "<details".length
            } else {
                depth--
                if (depth == 0) return close
                i = close + "</details>".length
            }
        }
        return -1
    }

    /** Character ranges covered by fenced code blocks (``` or ~~~), unclosed ones to the end. */
    private fun fencedRanges(content: String): List<IntRange> {
        val out = ArrayList<IntRange>()
        var pos = 0
        var start = -1
        var fence: String? = null
        while (pos <= content.length) {
            val end = content.indexOf('\n', pos).let { if (it < 0) content.length else it }
            val trimmed = content.substring(pos, end).trimStart()
            val current = fence
            if (current == null) {
                val marker = when {
                    trimmed.startsWith("```") -> "```"
                    trimmed.startsWith("~~~") -> "~~~"
                    else -> null
                }
                if (marker != null) {
                    fence = marker
                    start = pos
                }
            } else if (trimmed.startsWith(current) && trimmed.removePrefix(current).isBlank()) {
                out.add(start until end)
                fence = null
            }
            if (end >= content.length) break
            pos = end + 1
        }
        if (fence != null && start >= 0) out.add(start until content.length)
        return out
    }

    private fun firstFence(body: String): Pair<String, String> {
        val lines = body.lines()
        val open = lines.indexOfFirst { it.trimStart().startsWith("```") }
        if (open < 0) return "" to body.trim()
        val lang = lines[open].trimStart().removePrefix("```").trim()
        val rest = lines.drop(open + 1)
        val close = rest.indexOfFirst { it.trimStart().startsWith("```") }
        val code = (if (close < 0) rest else rest.take(close)).joinToString("\n")
        return lang to code.trimEnd()
    }

    /** Attribute values are `html.escape(json.dumps(value))`; returns the decoded JSON or a string. */
    private fun decodeAttrJson(value: String): JsonElement = try {
        OwuiJson.parseToJsonElement(value)
    } catch (e: IllegalArgumentException) {
        JsonPrimitive(value)
    }

    private fun codeOutputText(element: JsonElement): String? = codeOutput(element)

    /** A JSON string is shown as its text (pretty-printed again when it is JSON itself). */
    private fun displayJson(element: JsonElement): String = when (element) {
        JsonNull -> ""
        is JsonPrimitive -> element.stringOrNull?.let { prettyJson(it) } ?: element.toString()
        else -> pretty.encodeToString(JsonElement.serializer(), element)
    }

    private fun prettyJson(text: String): String {
        val t = text.trim()
        if (!(t.startsWith("{") || t.startsWith("["))) return text
        return try {
            pretty.encodeToString(JsonElement.serializer(), OwuiJson.parseToJsonElement(t))
        } catch (e: IllegalArgumentException) {
            text
        }
    }

    /**
     * Images attached to an answer (`message.files` entries with `type: "image"` or an image
     * content type, as image generation stores them: `{type: "image", url: "/api/v1/files/.../content"}`).
     */
    fun imageUrls(raw: JsonObject): List<String> =
        raw.arr("files").orEmpty()
            .mapNotNull { it as? JsonObject }
            .filter { file ->
                file.str("type") == "image" ||
                    (file.str("content_type") ?: file.obj("meta")?.str("content_type")).orEmpty().startsWith("image/")
            }
            .mapNotNull { file -> file.str("url")?.takeIf { it.isNotBlank() } }
            .distinct()

    // ------------------------------------------------------------------ status history

    /**
     * Status lines the web app stored (`message.statusHistory`, or a single `message.status`).
     * Descriptions are i18n keys with `{{count}}` / `{{searchQuery}}` placeholders.
     */
    fun statusLines(raw: JsonObject): List<String> {
        val entries = raw.arr("statusHistory")?.mapNotNull { it as? JsonObject }
            ?: raw.obj("status")?.let { listOf(it) }
            ?: return emptyList()
        return entries
            .filter { (it["hidden"] as? JsonPrimitive)?.booleanOrNull != true }
            .mapNotNull { status -> status.str("description")?.let { fillPlaceholders(it, status) } }
            .filter { it.isNotBlank() }
    }

    private val PLACEHOLDER = Regex("""\{\{\s*([A-Za-z_]+)\s*\}\}""")

    private fun fillPlaceholders(description: String, status: JsonObject): String =
        PLACEHOLDER.replace(description) { m ->
            when (val key = m.groupValues[1]) {
                "count" -> status.str("count") ?: status.arr("urls")?.size?.toString()
                    ?: status.arr("items")?.size?.toString() ?: ""
                "searchQuery" -> status.str("query") ?: status.str("searchQuery") ?: ""
                else -> status.str(key) ?: ""
            }
        }
}
