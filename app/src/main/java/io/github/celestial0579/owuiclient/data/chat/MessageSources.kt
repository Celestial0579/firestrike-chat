// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.chat

import io.github.celestial0579.owuiclient.data.api.arr
import io.github.celestial0579.owuiclient.data.api.obj
import io.github.celestial0579.owuiclient.data.api.str
import io.github.celestial0579.owuiclient.data.api.stringOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/**
 * One numbered source of an answer. Built like the web app's `getCitations`
 * (src/lib/utils/citations.ts): one citation per document id, all chunks of that id grouped.
 */
data class Citation(
    /** Number the model uses inline (`[1]`): `source.citation_ids[i]`, else the position. */
    val number: Int,
    val id: String,
    val name: String,
    /** Only set for http(s) ids; everything else is never opened. */
    val url: String?,
    val snippets: List<String>,
)

/**
 * `sources` of an answer (Open WebUI streams them as the first SSE event `{"sources": [...]}`
 * in direct mode and stores them as `message.sources`; older chats use `message.citations`).
 * Shape of one entry: `{source: {id, name, type?, url?}, document: [text...],
 * metadata: [{source, name, url?, external?}...], distances?: [...], citation_ids?: [...]}`.
 */
object MessageSources {

    /** Link target used for inline citation links inside the rendered Markdown. */
    const val CITE_SCHEME: String = "owui-cite:"

    fun fromMessage(raw: JsonObject): List<Citation> = citations(raw.arr("sources") ?: raw.arr("citations"))

    fun citations(sources: JsonArray?): List<Citation> {
        if (sources == null) return emptyList()
        val out = ArrayList<Building>()
        for (element in sources) {
            val source = element as? JsonObject ?: continue
            val documents = source.arr("document") ?: continue
            val metadata = source.arr("metadata")
            val citationIds = source.arr("citation_ids")
            val src = source.obj("source")
            for (index in documents.indices) {
                val meta = metadata?.getOrNull(index) as? JsonObject
                val id = meta?.str("source")?.takeIf { it.isNotBlank() }
                    ?: src?.str("id")?.takeIf { it.isNotBlank() }
                    ?: "N/A"
                val text = documentText(documents[index])
                val existing = out.firstOrNull { it.id == id }
                if (existing != null) {
                    if (text.isNotBlank()) existing.snippets.add(text)
                    continue
                }
                val url = if (isHttpUrl(id)) id else null
                val metaName = meta?.str("name")?.takeIf { it.isNotBlank() }
                val srcName = src?.str("name")?.takeIf { it.isNotBlank() }
                val external = (meta?.get("external") as? JsonPrimitive)?.booleanOrNull == true
                val name = metaName
                    ?: (if (url != null) (if (external && srcName != null) srcName else url) else null)
                    ?: srcName
                    ?: id
                val number = savedNumber(citationIds?.getOrNull(index)) ?: (out.size + 1)
                val snippets = ArrayList<String>()
                if (text.isNotBlank()) snippets.add(text)
                out.add(Building(number, id, name, url, snippets))
            }
        }
        return out.map { Citation(it.number, it.id, it.name, it.url, it.snippets.toList()) }
    }

    /** True only for absolute http/https URLs (nothing else is ever opened). */
    fun isHttpUrl(value: String?): Boolean {
        if (value == null) return false
        val v = value.trim()
        if (v.any { it.isWhitespace() }) return false
        val lower = v.lowercase()
        return (lower.startsWith("https://") && v.length > 8) || (lower.startsWith("http://") && v.length > 7)
    }

    /** Short host for chips, e.g. `example.org` for `https://www.example.org/a`. */
    fun shortLabel(citation: Citation): String {
        val url = citation.url
        if (url != null && citation.name == url) {
            val host = url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
            return host.removePrefix("www.").ifBlank { url }
        }
        return citation.name
    }

    /** One reference such as `[1]`, `[1, 2]` or `[1#3]`. */
    private val CITATION = Regex("""\[(\d{1,3}(?:#\d+)?(?:\s*,\s*\d{1,3}(?:#\d+)?)*)\]""")

    /** List item, quote or heading marker at the start of a line (`- `, `1. `, `> `, `## `). */
    private val LINE_MARKER = Regex("""\s*(?:[-*+]|\d{1,9}[.)]|>+|#{1,6})""")

    /** No break between the word and its reference (U+00A0), nor between grouped numbers (U+2060). */
    const val NO_BREAK_SPACE = '\u00A0'
    const val WORD_JOINER = '\u2060'

    /**
     * Turns inline references such as `[1]`, `[1, 2]` or `[1#3]` into Markdown links to
     * [CITE_SCHEME] for the numbers in [known] (the chat draws them as small source chips). Inline code spans are left untouched; fenced
     * code blocks never reach this function (see splitMarkdown). Unknown numbers stay text.
     */
    fun linkify(markdown: String, known: Set<Int>): String {
        if (known.isEmpty() || markdown.indexOf('[') < 0) return markdown
        val out = StringBuilder(markdown.length + 32)
        var i = 0
        val plain = StringBuilder()
        while (i < markdown.length) {
            val c = markdown[i]
            if (c == '`') {
                var run = 0
                while (i + run < markdown.length && markdown[i + run] == '`') run++
                val fence = "`".repeat(run)
                val close = findClosingTicks(markdown, i + run, run)
                if (close >= 0) {
                    out.append(linkifyPlain(plain.toString(), known))
                    plain.setLength(0)
                    out.append(markdown, i, close + run)
                    i = close + run
                    continue
                }
                plain.append(fence)
                i += run
                continue
            }
            plain.append(c)
            i++
        }
        out.append(linkifyPlain(plain.toString(), known))
        return out.toString()
    }

    /**
     * References next to each other (`[1][1][2]`, `[1] [2]`, `[1, 2]`) become one group: each
     * known number once, as `[n](owui-cite:n)` links joined by [WORD_JOINER]. The group is bound
     * to the word before it ([NO_BREAK_SPACE] instead of the space, else [WORD_JOINER]), so a line
     * never starts with a lone reference. Groups after `]`, `!` or `\\`, before `(`, and `[n]:` at the
     * start of a line (Markdown links, reference links, images, definitions) stay as they are.
     */
    private fun linkifyPlain(text: String, known: Set<Int>): String {
        if (text.indexOf('[') < 0) return text
        val matches = CITATION.findAll(text).toList()
        if (matches.isEmpty()) return text
        val out = StringBuilder(text.length + 32)
        var copied = 0
        var i = 0
        while (i < matches.size) {
            // Group: following references separated by spaces or tabs only.
            var j = i
            while (j + 1 < matches.size && text.substring(matches[j].range.last + 1, matches[j + 1].range.first).all { it == ' ' || it == '\t' }) j++
            val start = matches[i].range.first
            val end = matches[j].range.last + 1
            val before = text.getOrNull(start - 1)
            val after = text.getOrNull(end)
            val items = (i..j).flatMap { k -> matches[k].groupValues[1].split(',').map { it.trim() } }
            val numbers = items.mapNotNull { it.substringBefore('#').toIntOrNull()?.takeIf { n -> n in known } }.distinct()
            // Spaces or tabs between the word and the group.
            var wordEnd = start
            while (wordEnd > copied && (text[wordEnd - 1] == ' ' || text[wordEnd - 1] == '\t')) wordEnd--
            val lineStart = text.lastIndexOf('\n', wordEnd - 1) + 1
            val linePrefix = text.substring(lineStart, wordEnd)
            // `[1]: url` is a link definition only at the start of a line; "see [1]:" is a reference.
            val definition = after == ':' && linePrefix.isBlank()
            val skip = before == ']' || before == '!' || before == '\\' || after == '(' || definition || numbers.isEmpty()
            if (!skip) {
                // At the start of a line (also after a list, quote or heading marker) there is no
                // word to bind to, and the marker's space must stay.
                if (linePrefix.isBlank() || LINE_MARKER.matches(linePrefix)) {
                    out.append(text, copied, start)
                } else {
                    out.append(text, copied, wordEnd)
                    out.append(if (wordEnd < start) NO_BREAK_SPACE else WORD_JOINER)
                }
                out.append(numbers.joinToString(WORD_JOINER.toString()) { n -> "[$n]($CITE_SCHEME$n)" })
                val unknown = items.filter { it.substringBefore('#').toIntOrNull()?.let { n -> n in known } != true }
                unknown.forEach { out.append(" [").append(it).append(']') }
                copied = end
            }
            i = j + 1
        }
        out.append(text, copied, text.length)
        return out.toString()
    }

    /** Index of the next run of exactly [count] backticks at or after [from], or -1. */
    private fun findClosingTicks(s: String, from: Int, count: Int): Int {
        var i = from
        while (i < s.length) {
            if (s[i] == '`') {
                var run = 0
                while (i + run < s.length && s[i + run] == '`') run++
                if (run == count) return i
                i += run
            } else {
                i++
            }
        }
        return -1
    }

    /** Number from a [CITE_SCHEME] link, or null for any other link. */
    fun citationNumber(uri: String): Int? =
        if (uri.startsWith(CITE_SCHEME)) uri.removePrefix(CITE_SCHEME).toIntOrNull() else null

    private fun documentText(element: JsonElement?): String = when (element) {
        null -> ""
        is JsonPrimitive -> element.stringOrNull.orEmpty()
        is JsonObject -> element.str("text") ?: element.str("content") ?: ""
        else -> ""
    }

    private fun savedNumber(element: JsonElement?): Int? {
        val p = element as? JsonPrimitive ?: return null
        val n = p.longOrNull ?: p.doubleOrNull?.takeIf { it % 1.0 == 0.0 }?.toLong() ?: p.stringOrNull?.toLongOrNull()
        return n?.takeIf { it in 1..9_999 }?.toInt()
    }

    private class Building(
        val number: Int,
        val id: String,
        val name: String,
        val url: String?,
        val snippets: MutableList<String>,
    )
}
