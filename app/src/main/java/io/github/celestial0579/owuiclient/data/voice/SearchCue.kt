// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.voice

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * Hint in voice mode while the answer is still silent (0.5.6): with web search on, the first
 * words can take many seconds. Once per answer: spoken ([Cue.SAY], "Ich suche kurz") when the
 * server reports a search, else a short tone ([Cue.TONE]) after [toneAfterMs] without text.
 * Nothing once the answer is being spoken.
 */
class SearchCue(private val startedAt: Long, private val toneAfterMs: Long = TONE_AFTER_MS) {
    enum class Cue { SAY, TONE }

    private var given = false
    private var answering = false

    /** True while a hint may still come. */
    val pending: Boolean get() = !given && !answering

    /** A server status event (`type: status`, its `data`). */
    fun onStatus(data: JsonObject?): Cue? {
        if (!pending || data == null) return null
        val action = (data["action"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        if (action !in SEARCH_ACTIONS) return null
        if ((data["done"] as? JsonPrimitive)?.booleanOrNull == true) return null
        given = true
        return Cue.SAY
    }

    /** Text of the answer arrived. */
    fun onContent(text: String) {
        if (text.isNotBlank()) answering = true
    }

    /** Called regularly with the clock; [Cue.TONE] once after [toneAfterMs] of silence. */
    fun tick(now: Long): Cue? {
        if (!pending || now - startedAt < toneAfterMs) return null
        given = true
        return Cue.TONE
    }

    companion object {
        const val TONE_AFTER_MS = 3_000L

        /** Status actions of Open WebUI that mean "searching". */
        val SEARCH_ACTIONS = setOf("web_search", "web_search_queries_generated", "queries_generated", "knowledge_search")
    }
}
