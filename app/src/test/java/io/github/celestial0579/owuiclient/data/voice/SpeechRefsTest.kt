// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Source references are never read aloud (Vorlesen, voice mode, notification, voice preview). */
class SpeechRefsTest {

    private fun clean(s: String) = SpeechText.clean(s)

    @Test
    fun citationFormsAreDropped() {
        assertEquals("Die Zugspitze ist 2962 m hoch.", clean("Die Zugspitze ist 2962 m hoch [1]."))
        assertEquals("Hoch und alt.", clean("Hoch [1, 2] und alt [3#2]."))
        assertEquals("Hoch und alt.", clean("Hoch [1][2] und alt [1] [3]."))
        assertEquals("Hoch.", clean("Hoch\u00A0[1]."))
        assertEquals("Hoch.", clean("Hoch\u00A0[1]\u2060[2]."))
        assertEquals("Hoch.", clean("Hoch [1](https://a.example)."))
        assertEquals("Hoch.", clean("Hoch [1](owui-cite:1)."))
        assertEquals("Hoch.", clean("Hoch[^1]."))
        assertEquals("Hoch.", clean("Hoch \u30101\u2020source\u3011."))
        assertEquals("Text am Anfang.", clean("[1] Text am Anfang."))
    }

    @Test
    fun similarTextStays() {
        assertEquals("Nimm list[1] dafuer.", clean("Nimm `list[1]` dafuer."))
        assertEquals("Im Jahr [2024] war es so.", clean("Im Jahr [2024] war es so."))
        assertEquals("Erledigt [x] ja.", clean("Erledigt [x] ja."))
        assertEquals("Siehe die Doku.", clean("Siehe [die Doku](https://d.example)."))
        assertEquals("Es sind 3 Bahnen und 12 Hütten.", clean("Es sind 3 Bahnen und 12 Hütten."))
        assertEquals("Ein Bild:", clean("Ein Bild: ![1](bild.png)"))
    }

    @Test
    fun definitionsAndTrailingSourceListAreDropped() {
        assertEquals("Antwort.", clean("Antwort.[^1]\n\n[^1]: Wikipedia, Zugspitze"))
        assertEquals("Antwort.", clean("Antwort [1].\n\n[1]: https://a.example"))
        assertEquals("Antwort.", clean("Antwort [1].\n\nQuellen:\n[1] Wikipedia - https://a.example\n[2] https://b.example"))
        assertEquals("Answer.", clean("Answer [1].\n\n**Sources:**\n- [1](https://a.example) Wiki\n- <https://b.example>"))
        assertEquals("Antwort.", clean("Antwort.\n\n## Quellen\n1. [Wiki](https://a.example)"))
        // a "Quellen:" line followed by normal text is not a source list
        val keep = clean("Quellen:\nDas Buch von Max ist die beste Quelle.")
        assertTrue(keep, keep.contains("Das Buch von Max"))
    }

    @Test
    fun sentenceEndBeforeReferenceStillCuts() {
        val c = SentenceChunker(SplitMode.PUNCTUATION, minLength = 1)
        assertEquals(listOf("Erster Satz."), c.feed("Erster Satz.[1] Zweiter"))
        assertEquals(listOf("Zweiter Satz."), c.feed(" Satz.[2][3] Dritter"))
        assertEquals(listOf("Dritter"), c.finish())
    }

    @Test
    fun pieceWithOnlyReferencesIsNoPiece() {
        val c = SentenceChunker(SplitMode.PUNCTUATION, minLength = 1)
        val all = c.feed("Satz eins. [1] [2]\n\n[3]\n\nSatz zwei.") + c.finish()
        assertEquals(listOf("Satz eins.", "Satz zwei."), all)
        assertTrue(all.none { it.isBlank() })
    }

    @Test
    fun referenceSplitOverTwoDeltasWaits() {
        val c = SentenceChunker(SplitMode.PUNCTUATION, minLength = 1)
        assertEquals(emptyList<String>(), c.feed("Ein Satz.[1"))
        assertEquals(emptyList<String>(), c.feed("2"))
        assertEquals(listOf("Ein Satz."), c.feed("] Weiter"))
        assertEquals(listOf("Weiter"), c.finish())
    }

    @Test
    fun bracketReferenceWithDotInsideWaitsUntilClosed() {
        val text = "Satz.\u30101\u2020source. x\u3011 Weiter geht es."
        val c = SentenceChunker(SplitMode.PUNCTUATION, minLength = 1)
        val stepwise = text.map { c.feed(it.toString()) }.flatten() + c.finish()
        assertEquals(listOf("Satz.", "Weiter geht es."), stepwise)
    }

    @Test
    fun sourceListIsHeldAndNeverSpokenWhileStreaming() {
        val text = "Die Antwort steht hier [1]. Noch ein Satz dazu.\n\nQuellen:\n[1] Wikipedia - https://a.example\n[2] Lexikon\n"
        for (mode in SplitMode.values()) {
            val c = SentenceChunker(mode, minLength = 1)
            val stepwise = text.map { c.feed(it.toString()) }.flatten() + c.finish()
            val spoken = stepwise.joinToString(" ")
            assertFalse("$mode: $spoken", spoken.contains("Quellen"))
            assertFalse("$mode: $spoken", spoken.contains("Wikipedia"))
            assertFalse("$mode: $spoken", spoken.contains("Lexikon"))
            assertFalse("$mode: $spoken", spoken.contains("1"))
        }
    }

    @Test
    fun streamingCharByCharMatchesWholeTextWithReferences() {
        val texts = listOf(
            "Die Zugspitze ist hoch [1]. Sie liegt im Gebirge[2][3]. Man fährt mit der Bahn [1, 2]!\n\nAbsatz zwei.[^1] Ende [4](https://x.example).",
            "Kurz.[1] Lang genug ist dieser zweite Satz mit Quelle\u00A0[2]. Und `list[1]` bleibt.\n- Punkt [3]\n- Punkt zwei",
            "Antwort [1].\n\nSources:\n- [1](https://a.example) A\n- [2](https://b.example) B",
        )
        for (mode in SplitMode.values()) {
            for (t in texts) {
                val whole = SentenceChunker(mode).let { it.feed(t) + it.finish() }
                val stepwise = SentenceChunker(mode).let { c -> t.map { c.feed(it.toString()) }.flatten() + c.finish() }
                assertEquals("$mode: $t", whole, stepwise)
                val spoken = whole.joinToString(" ")
                assertFalse("$mode: $spoken", Regex("(?<!list)\\[\\d").containsMatchIn(spoken))
                assertTrue("$mode: $spoken", whole.none { it.isBlank() })
            }
        }
    }

    @Test
    fun previewAndNotificationUseTheSameCleanText() {
        // ReplyConversation and the voice preview (ChatScreen) call SpeechText.clean directly.
        assertEquals("Fertig.", SpeechText.clean("Fertig [1][2]."))
    }
}
