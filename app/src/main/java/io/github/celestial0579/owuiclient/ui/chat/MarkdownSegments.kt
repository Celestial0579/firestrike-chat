// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.chat

/** Part of a message: Markdown prose, a fenced code block (rendered with a copy button) or an image. */
sealed interface Segment {
    data class Prose(val text: String) : Segment
    data class Code(val language: String, val code: String) : Segment

    /** Markdown image `![alt](url)`, loaded by the app itself (the Markdown renderer shows none). */
    data class Image(val alt: String, val url: String) : Segment
}

/** `![alt](url)` or `![alt](<url> "title")`. */
private val IMAGE = Regex("""!\[([^\]\n]*)\]\(\s*<?([^\s)>]+)>?(?:\s+"[^"\n]*")?\s*\)""")

/** Splits Markdown at ``` / ~~~ fences. An unclosed fence (still streaming) is treated as code. */
fun splitMarkdown(content: String): List<Segment> {
    val out = ArrayList<Segment>()
    val prose = StringBuilder()
    val code = StringBuilder()
    var fence: String? = null
    var language = ""

    fun flushProse() {
        if (prose.isNotBlank()) out.addAll(splitImages(prose.toString().trimEnd('\n')))
        prose.setLength(0)
    }

    for (line in content.split('\n')) {
        val trimmed = line.trimStart()
        val currentFence = fence
        if (currentFence == null) {
            val marker = when {
                trimmed.startsWith("```") -> "```"
                trimmed.startsWith("~~~") -> "~~~"
                else -> null
            }
            if (marker != null) {
                flushProse()
                fence = marker
                language = trimmed.removePrefix(marker).trim().substringBefore(' ')
                code.setLength(0)
            } else {
                prose.append(line).append('\n')
            }
        } else if (trimmed.startsWith(currentFence) && trimmed.removePrefix(currentFence).isBlank()) {
            out.add(Segment.Code(language, code.toString().trimEnd('\n')))
            fence = null
            code.setLength(0)
        } else {
            code.append(line).append('\n')
        }
    }
    if (fence != null) {
        out.add(Segment.Code(language, code.toString().trimEnd('\n')))
    } else {
        flushProse()
    }
    return out
}

/** Prose without images stays one segment; images split it into prose, image, prose. */
private fun splitImages(prose: String): List<Segment> {
    if (!prose.contains("![")) return listOf(Segment.Prose(prose))
    val out = ArrayList<Segment>()
    var last = 0
    for (m in IMAGE.findAll(prose)) {
        val before = prose.substring(last, m.range.first).trim('\n', ' ')
        if (before.isNotBlank()) out.add(Segment.Prose(before))
        out.add(Segment.Image(m.groupValues[1].trim(), m.groupValues[2]))
        last = m.range.last + 1
    }
    if (last == 0) return listOf(Segment.Prose(prose))
    val after = prose.substring(last).trim('\n', ' ')
    if (after.isNotBlank()) out.add(Segment.Prose(after))
    return out
}

/** Line starts that belong to a Markdown structure (list, table, quote, heading, indented code). */
private val STRUCTURE_START = Regex("""^(\s|[-*+]\s|[>|#]|\d+[.)]\s)""")

/** Sentence end, optionally followed by closing quotes, brackets or emphasis. */
private val SENTENCE_END = Regex("""[.!?\u2026]["'\u201D\u2019)\]*_]*$""")

/**
 * Models often separate paragraphs with a single line break, which Markdown keeps inside one
 * paragraph (no gap). A line break after a sentence end, between two plain text lines, becomes
 * a paragraph break; lists, tables, quotes, headings and indented lines stay as they are.
 */
fun paragraphBreaks(prose: String): String {
    if (!prose.contains('\n')) return prose
    val lines = prose.split('\n')
    val out = StringBuilder(prose.length + 16)
    for (i in lines.indices) {
        val line = lines[i]
        out.append(line)
        if (i == lines.lastIndex) break
        out.append('\n')
        val next = lines[i + 1]
        val plain = line.isNotBlank() && next.isNotBlank() &&
            !STRUCTURE_START.containsMatchIn(line) && !STRUCTURE_START.containsMatchIn(next)
        if (plain && SENTENCE_END.containsMatchIn(line.trimEnd())) out.append('\n')
    }
    return out.toString()
}
