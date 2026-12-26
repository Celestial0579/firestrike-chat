// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.voice

import io.github.celestial0579.owuiclient.data.api.OwuiJson
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Voice mode hint while the answer is silent (0.5.6): spoken on a search, else one tone. */
class SearchCueTest {

    private fun status(json: String): JsonObject = OwuiJson.parseToJsonElement(json) as JsonObject

    @Test
    fun searchStatusIsSpokenOnce() {
        val cue = SearchCue(startedAt = 0)
        assertEquals(SearchCue.Cue.SAY, cue.onStatus(status("""{"action":"web_search_queries_generated","queries":["wetter"],"done":false}""")))
        assertNull(cue.onStatus(status("""{"action":"web_search","description":"Searching","done":false}""")))
        assertNull(cue.tick(10_000)) // no tone after the spoken hint
        assertFalse(cue.pending)
    }

    @Test
    fun toneAfterThreeSecondsOfSilenceOnlyOnce() {
        val cue = SearchCue(startedAt = 1_000)
        assertNull(cue.tick(3_999))
        assertEquals(SearchCue.Cue.TONE, cue.tick(4_000))
        assertNull(cue.tick(9_000))
        assertNull(cue.onStatus(status("""{"action":"web_search","done":false}""")))
    }

    @Test
    fun nothingOnceTheAnswerSpeaks() {
        val cue = SearchCue(startedAt = 0)
        cue.onContent("   ")
        assertTrue(cue.pending) // blank text is no answer yet
        cue.onContent("Morgen")
        assertFalse(cue.pending)
        assertNull(cue.tick(60_000))
        assertNull(cue.onStatus(status("""{"action":"web_search","done":false}""")))
    }

    @Test
    fun otherOrFinishedStatusIsNoSearch() {
        val cue = SearchCue(startedAt = 0)
        assertNull(cue.onStatus(status("""{"action":"web_search","done":true}""")))
        assertNull(cue.onStatus(status("""{"action":"knowledge_search","done":true,"hidden":true}""")))
        assertNull(cue.onStatus(status("""{"action":"sources_retrieved","done":false}""")))
        assertNull(cue.onStatus(status("""{"description":"Thinking"}""")))
        assertNull(cue.onStatus(status("""{"action":5}""")))
        assertNull(cue.onStatus(null))
        assertTrue(cue.pending)
        assertEquals(SearchCue.Cue.SAY, cue.onStatus(status("""{"action":"knowledge_search","query":"x"}""")))
    }
}
