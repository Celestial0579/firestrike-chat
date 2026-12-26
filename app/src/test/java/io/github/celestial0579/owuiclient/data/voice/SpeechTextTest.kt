// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.voice

import io.github.celestial0579.owuiclient.data.dto.AudioConfig
import io.github.celestial0579.owuiclient.data.dto.SttConfig
import io.github.celestial0579.owuiclient.data.dto.TtsConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechTextTest {

    @Test
    fun cleanRemovesMarkdownCodeAndLinks() {
        val md = "# Title\n\nSome **bold** and `code` text with [a link](http://x.example).\n\n" +
            "```kotlin\nval x = 1\n```\n\n- item one\n- item two\n\nSee https://example.com/page now."
        val text = SpeechText.clean(md)
        assertTrue(text, text.startsWith("Title"))
        assertTrue(text, text.contains("Some bold and code text with a link."))
        assertTrue(text, text.contains("item one\nitem two"))
        assertFalse(text, text.contains("val x"))
        assertFalse(text, text.contains("```"))
        assertFalse(text, text.contains("**"))
        assertFalse(text, text.contains("http"))
        assertFalse(text, text.contains("#"))
    }

    @Test
    fun cleanKeepsSnakeCaseAndDropsReasoning() {
        assertEquals("Use my_var_name here.", SpeechText.clean("Use my_var_name here."))
        assertEquals("Antwort.", SpeechText.clean("<details type=\"reasoning\">secret</details>Antwort."))
        assertEquals("kursiv und fett", SpeechText.clean("_kursiv_ und __fett__"))
    }

    @Test
    fun punctuationSplitsSentencesAndKeepsAbbreviationsAndOrdinals() {
        val c = SentenceChunker(SplitMode.PUNCTUATION)
        assertEquals(
            listOf("Hallo Welt. Das ist ein Test, der lang genug ist."),
            c.feed("Hallo Welt. Das ist ein Test, der lang genug ist. Noch "),
        )
        assertEquals(emptyList<String>(), c.feed("mehr Text am 3. Mai, z. B. heute."))
        assertEquals(listOf("Noch mehr Text am 3. Mai, z. B. heute."), c.finish())
    }

    @Test
    fun codeBlocksAreNeverSpoken() {
        val c = SentenceChunker(SplitMode.PUNCTUATION)
        val first = c.feed("Hier ist Code:\n```\nprint(1). x\n```\nUnd danach geht es weiter mit Text.")
        val all = first + c.finish()
        assertEquals(listOf("Hier ist Code: Und danach geht es weiter mit Text."), all)
    }

    @Test
    fun streamingCharByCharGivesTheSameText() {
        val text = "Erster Satz ist hier. Zweiter Satz folgt sogleich! Dritter?\n\nAbsatz zwei mit Liste:\n- eins\n- zwei\nEnde."
        val whole = SentenceChunker(SplitMode.PUNCTUATION).let { it.feed(text) + it.finish() }
        val stepwise = SentenceChunker(SplitMode.PUNCTUATION).let { c -> text.map { ch -> c.feed(ch.toString()) }.flatten() + c.finish() }
        assertEquals(
            listOf("Erster Satz ist hier. Zweiter Satz folgt sogleich!", "Dritter? Absatz zwei mit Liste: eins zwei", "Ende."),
            whole,
        )
        assertEquals(whole, stepwise)
    }

    @Test
    fun paragraphAndNoneModes() {
        val p = SentenceChunker(SplitMode.PARAGRAPHS, minLength = 1)
        assertEquals(listOf("Absatz eins. Noch ein Satz."), p.feed("Absatz eins. Noch ein Satz.\n\nAbsatz zwei."))
        assertEquals(listOf("Absatz zwei."), p.finish())

        val n = SentenceChunker(SplitMode.NONE)
        assertEquals(emptyList<String>(), n.feed("Eins. Zwei.\n\nDrei."))
        assertEquals(listOf("Eins. Zwei.\n\nDrei."), n.finish())
    }

    @Test
    fun splitModeAndAudioSupportFromServerConfig() {
        assertEquals(SplitMode.PARAGRAPHS, SplitMode.fromServer("paragraphs"))
        assertEquals(SplitMode.NONE, SplitMode.fromServer("none"))
        assertEquals(SplitMode.PUNCTUATION, SplitMode.fromServer(null))

        val unknown = AudioSupport.from(null)
        assertTrue(unknown.serverStt)
        assertTrue(unknown.serverTts)

        val browserOnly = AudioSupport.from(AudioConfig(tts = TtsConfig(engine = ""), stt = SttConfig(engine = "web")))
        assertFalse(browserOnly.serverStt)
        assertFalse(browserOnly.serverTts)

        val server = AudioSupport.from(
            AudioConfig(tts = TtsConfig(engine = "openai", voice = "nova", splitOn = "paragraphs"), stt = SttConfig(engine = "")),
        )
        assertTrue(server.serverStt)
        assertTrue(server.serverTts)
        assertEquals("nova", server.defaultVoice)
        assertEquals(SplitMode.PARAGRAPHS, server.splitMode)
    }
}
