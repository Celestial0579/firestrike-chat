// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.voice

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * "Notiz: Milch kaufen" in voice mode (0.6.0): a private note in the server's notes, saved only
 * after the text was read back and a spoken "ja" followed.
 */
object VoiceNote {
    private const val TITLE_WORDS = 6
    private const val TITLE_CHARS = 60

    private val PREFIX = Regex(
        "^\\s*(?:(?:bitte|please|okay|ok)[,\\s]+)?(?:" +
            "notiz|neue notiz|schreib(?:e)?\\s+(?:mir\\s+)?(?:eine\\s+)?notiz|merk\\s+dir\\s+als\\s+notiz|" +
            "note|new note|take\\s+a\\s+note|write\\s+(?:a\\s+)?note|make\\s+a\\s+note" +
            ")(?:\\s*[:,.\\-]\\s*|\\s+)(?<text>.+)$",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )

    /** The note text as spoken (case kept), or null when [heard] is no note sentence. */
    fun parse(heard: String): String? {
        val m = PREFIX.matchEntire(heard) ?: return null
        val text = m.groups["text"]!!.value.trim().trimEnd('.').trim()
        return text.takeIf { it.any(Char::isLetterOrDigit) }
    }

    /** Title: the first words of the note, at most [TITLE_CHARS] characters. */
    fun title(text: String): String {
        val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val first = words.take(TITLE_WORDS).joinToString(" ").trimEnd(',', ';', ':')
        val cut = if (first.length <= TITLE_CHARS) first else first.take(TITLE_CHARS).trimEnd() + "…"
        return if (words.size > TITLE_WORDS && cut == first) "$first…" else cut
    }

    /** Body of `POST /api/v1/notes/create`, shaped like the web app's note import: private. */
    fun body(text: String): JsonObject = buildJsonObject {
        put("title", title(text))
        put(
            "data",
            buildJsonObject {
                put(
                    "content",
                    buildJsonObject {
                        put("json", JsonNull)
                        put("html", "<p>" + escape(text) + "</p>")
                        put("md", text)
                    },
                )
            },
        )
        put("meta", JsonNull)
        put("access_grants", JsonArray(emptyList()))
    }

    private fun escape(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
