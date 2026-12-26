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

    fun clean(markdown: String): String {
        var s = markdown.replace("\r", "")
        s = thinkBlock.replace(s, " ")
        s = fencedCode.replace(s, "\n")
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
                    if (j >= text.length) return null // maybe more punctuation follows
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
