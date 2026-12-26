// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.voice

/**
 * What of a growing answer has not been read aloud yet. The text grows by streamed pieces, but
 * a later full copy (the server's output snapshot or final answer) may differ in whitespace
 * (items joined by a line break, trimmed ends). Only visible characters count, so nothing is
 * read twice and nothing is skipped.
 */
object SpokenPrefix {

    /** Part of [text] after what [spoken] already covered. */
    fun rest(spoken: String, text: String): String {
        val count = spoken.count { !it.isWhitespace() }
        if (count == 0) return text
        var seen = 0
        var i = 0
        while (i < text.length && seen < count) {
            if (!text[i].isWhitespace()) seen++
            i++
        }
        return text.substring(i)
    }
}
