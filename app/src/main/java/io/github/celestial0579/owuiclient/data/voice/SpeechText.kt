// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.voice

/** How an answer is cut into pieces for text-to-speech (Open WebUI: audio.tts.split_on). */
enum class SplitMode {
    /** After every sentence (default, lowest delay). */
    PUNCTUATION,

    /** After every paragraph. */
    PARAGRAPHS,

    /** The whole answer at once. */
    NONE,
    ;

    companion object {
        fun fromServer(value: String?): SplitMode = when (value?.trim()?.lowercase()) {
            "paragraphs" -> PARAGRAPHS
            "none" -> NONE
            else -> PUNCTUATION
        }
    }
}

/** Turns Markdown into plain text that sounds right when read aloud. */
object SpeechText {
    private val fencedCode = Regex("(?s)```.*?(```|$)")
    private val image = Regex("!\\[[^\\]]*]\\([^)]*\\)")
    private val link = Regex("\\[([^\\]]+)]\\([^)]*\\)")
    private val inlineCode = Regex("`([^`]*)`")
    private val heading = Regex("(?m)^\\s{0,3}#{1,6}\\s+")
    private val quote = Regex("(?m)^\\s*>\\s?")
    private val bullet = Regex("(?m)^\\s*([-*+]|\\d+[.)])\\s+")
    private val emphasis = Regex("(\\*\\*|__|\\*|~~)(?=\\S)(.+?)(?<=\\S)\\1")
    private val underscore = Regex("(?<!\\w)_(?=\\S)(.+?)(?<=\\S)_(?!\\w)")
    private val tableRule = Regex("(?m)^\\s*\\|?\\s*:?-{3,}:?\\s*(\\|\\s*:?-{3,}:?\\s*)*\\|?\\s*$")
    private val pipes = Regex("\\s*\\|\\s*")
    private val bareUrl = Regex("https?://\\S+")
    private val htmlTag = Regex("</?[a-zA-Z][^>]*>")
    private val thinkBlock = Regex("(?s)<(think|thinking|details)[^>]*>.*?</\\1>")
    private val spaces = Regex("[ \\t]+")
    private val blankLines = Regex("\\n{3,}")

    // Source references are never spoken: [1], [1, 2], [1#3], [1](url), [^1], the bracket form
    // U+3010 1 U+2020 source U+3011, each with the space (also no-break space or word joiner) before it.
    private const val REF_NUMBER = "\\d{1,3}(?:#\\d+)?"
    private const val REF_ONE = "(?:(?<!!)\\[\\d{1,3}]\\([^)\\n]*\\)" +
        "|\\[\\^[^\\]\\s]{1,20}]" +
        "|\\u3010[^\\u3011\\n]{0,80}\\u3011" +
        "|\\[$REF_NUMBER(?:\\s*,\\s*$REF_NUMBER)*](?!\\())"
    private val refRun = Regex("(?:[ \\t\\u00A0\\u2060]*$REF_ONE)+")

    /** References directly at [start], without space before; used by the chunker after a sentence end. */
    internal val refAtStart = Regex("(?:$REF_ONE)+")

    /** The beginning of a reference whose end has not been streamed yet. */
    internal val partialRef = Regex("(?:\\[\\^?[^\\]\\s]{0,20}|\\[[\\d#,\\s]{0,40}|\\[\\d{1,3}]\\([^)\\n]*|\\u3010[^\\u3011\\n]{0,80})")

    /** Footnote and link definitions ("[^1]: ...", "[1]: https://..."): whole line. */
    private val refDefinition = Regex("(?m)^[ \\t]{0,3}\\[\\^?[^\\]\\n]{1,40}]:.*$")

    /** "Quellen:", "**Sources**", "## References" alone on a line. */
    private val sourcesHeader = Regex(
        "\\s{0,3}(?:#{1,6}\\s*)?(?:\\*\\*|__)?\\s*(?:Quellen|Quelle|Quellenangaben|Sources|Source|References|Referenzen|Belege)\\s*(?:\\*\\*|__)?\\s*:?\\s*(?:\\*\\*|__)?\\s*",
        RegexOption.IGNORE_CASE,
    )

    /** A line of a source list: starts with a reference, a link or an address. */
    private val sourceLine = Regex("^\\s*(?:[-*+]|\\d{1,3}[.)])?\\s*(?:\\[\\^?$REF_NUMBER]|\\u3010|\\[[^\\]\\n]+]\\([^)]*\\)|<?https?://)")

    fun isSourcesHeader(line: String): Boolean = sourcesHeader.matches(line)

    /** Drops a source list at the end: a header line followed only by source lines (or nothing). */
    internal fun dropSourceBlock(s: String): String {
        val lines = s.split('\n')
        for (i in lines.indices) {
            if (!isSourcesHeader(lines[i])) continue
            val rest = lines.drop(i + 1).filter { it.isNotBlank() }
            if (rest.all { sourceLine.containsMatchIn(it) }) return lines.take(i).joinToString("\n")
        }
        return s
    }

    /** Removes references outside inline code (`list[1]` stays). */
    internal fun stripRefs(s: String): String {
        val out = StringBuilder(s.length)
        var last = 0
        for (m in inlineCode.findAll(s)) {
            out.append(refRun.replace(s.substring(last, m.range.first), ""))
            out.append(m.value)
            last = m.range.last + 1
        }
        out.append(refRun.replace(s.substring(last), ""))
        return out.toString()
    }

    fun clean(markdown: String): String {
        var s = markdown.replace("\r", "")
        s = thinkBlock.replace(s, " ")
        s = fencedCode.replace(s, "\n")
        s = dropSourceBlock(s)
        s = refDefinition.replace(s, "")
        s = stripRefs(s)
        s = image.replace(s, " ")
        s = link.replace(s) { it.groupValues[1] }
        s = inlineCode.replace(s) { it.groupValues[1] }
        s = htmlTag.replace(s, " ")
        s = tableRule.replace(s, "")
        s = heading.replace(s, "")
        s = quote.replace(s, "")
        s = bullet.replace(s, "")
        // Emphasis can nest (**_x_**): two passes are enough for real answers.
        repeat(2) {
            s = emphasis.replace(s) { it.groupValues[2] }
            s = underscore.replace(s) { it.groupValues[1] }
        }
        s = bareUrl.replace(s, " ")
        s = s.lines().joinToString("\n") { line -> if (line.contains('|')) pipes.replace(line.trim().trim('|'), ", ") else line }
        s = spaces.replace(s, " ")
        s = s.lines().joinToString("\n") { it.trim() }
        s = blankLines.replace(s, "\n\n")
        return s.trim()
    }
}

/**
 * Cuts a streamed answer into speakable pieces as soon as they are complete, so that the first
 * sentence can be spoken while the model is still writing. Code blocks are skipped. Very short
 * pieces are merged with the next one ([minLength]) so that the voice does not stutter.
 */
class SentenceChunker(private val mode: SplitMode, private val minLength: Int = 40) {
    private val buffer = StringBuilder()
    private var consumed = 0

    /** Adds the next part of the answer; returns the pieces that are now complete. */
    fun feed(delta: String): List<String> {
        buffer.append(delta)
        return drain(final = false)
    }

    /** End of the answer: returns what is left. */
    fun finish(): List<String> = drain(final = true)

    private fun drain(final: Boolean): List<String> {
        val out = mutableListOf<String>()
        while (true) {
            val pending = buffer.substring(consumed)
            val cut = if (final) null else cutPoint(pending)
            if (cut == null) {
                if (final) {
                    val rest = SpeechText.clean(pending)
                    if (rest.isNotBlank()) out += rest
                    consumed = buffer.length
                }
                return merge(out, final)
            }
            val piece = SpeechText.clean(pending.substring(0, cut))
            consumed += cut
            if (piece.isNotBlank()) out += piece
        }
    }

    /**
     * Index just after the next complete piece, or null if there is none yet. Never cuts inside
     * a code block; a closed code block becomes a piece of its own (and is then dropped by
     * [SpeechText.clean]).
     */
    private fun cutPoint(text: String): Int? {
        if (mode == SplitMode.NONE) return null
        var i = 0
        var inFence = false
        while (i < text.length) {
            if (text.startsWith("```", i)) {
                if (!inFence && i > 0) return i // finish the text before the code block first
                inFence = !inFence
                i += 3
                if (!inFence) {
                    val nl = text.indexOf('\n', i)
                    return if (nl < 0) null else nl + 1
                }
                continue
            }
            if (inFence) {
                i++
                continue
            }
            val ch = text[i]
            if (ch == '\n' && SpeechText.isSourcesHeader(text.substring(text.lastIndexOf('\n', i - 1) + 1, i))) {
                // A source list may follow: hold the rest until the end, clean() drops the list.
                return null
            }
            if (ch == '\n' && i + 1 < text.length && text[i + 1] == '\n') return i + 2
            if (mode == SplitMode.PUNCTUATION) {
                if (ch == '\n' && i > 0 && text[i - 1] != '\n') {
                    // Single line break: ends a list item or a heading.
                    return i + 1
                }
                if (ch in ENDINGS) {
                    // Swallow closing quotes/brackets and repeated marks ("?!", "...").
                    var j = i + 1
                    while (j < text.length && (text[j] in ENDINGS || text[j] in CLOSERS)) j++
                    // "Satz.[1] Weiter": references right after the sentence end belong to it.
                    val ref = SpeechText.refAtStart.find(text, j)
                    if (ref != null && ref.range.first == j) j = ref.range.last + 1
                    if (j >= text.length) return null // maybe more punctuation or a reference follows
                    if (text[j] == '[' || text[j] == '\u3010') {
                        val tail = text.substring(j)
                        if (SpeechText.partialRef.matches(tail)) return null // reference still streaming
                    }
                    val next = text[j]
                    if ((next == ' ' || next == '\n') && !isAbbreviation(text, i) && !isNumber(text, i)) {
                        return j + 1
                    }
                    i = j
                    continue
                }
            }
            i++
        }
        return null
    }

    private fun isAbbreviation(text: String, dot: Int): Boolean {
        if (text[dot] != '.') return false
        var start = dot
        while (start > 0 && text[start - 1].isLetter()) start--
        val word = text.substring(start, dot)
        if (word.length == 1) return true // "z. B.", "e. g.", initials
        return word.lowercase() in ABBREVIATIONS
    }

    /** "am 3. Mai", "1. Schritt": a dot after a one- or two-digit number is an ordinal. */
    private fun isNumber(text: String, dot: Int): Boolean {
        if (text[dot] != '.') return false
        val digits = text.substring(0, dot).takeLastWhile { it.isDigit() }
        if (digits.isEmpty() || digits.length > 2) return false
        val before = dot - digits.length - 1
        return before < 0 || !text[before].isLetterOrDigit()
    }

    private val carry = StringBuilder()

    private fun merge(pieces: List<String>, final: Boolean): List<String> {
        val out = mutableListOf<String>()
        for (p in pieces) {
            if (carry.isNotEmpty()) carry.append(' ')
            carry.append(p)
            if (carry.length >= minLength) {
                out += carry.toString()
                carry.clear()
            }
        }
        if (final && carry.isNotEmpty()) {
            out += carry.toString()
            carry.clear()
        }
        return out
    }

    private companion object {
        val ENDINGS = setOf('.', '!', '?', '…', '。', '！', '？')
        val CLOSERS = setOf('"', '\'', ')', ']', '»', '«', '“', '”', '’')
        val ABBREVIATIONS = setOf(
            "bzw", "ca", "dr", "etc", "evtl", "ggf", "inkl", "max", "min", "mio", "mrd", "nr", "prof", "sog", "usw", "vgl", "zb",
            "mr", "mrs", "ms", "vs", "eg", "ie", "approx", "no", "st", "jr", "sr", "fig",
        )
    }
}
