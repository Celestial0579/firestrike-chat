// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui

import io.github.celestial0579.owuiclient.ui.chat.Segment
import io.github.celestial0579.owuiclient.ui.chat.paragraphBreaks
import io.github.celestial0579.owuiclient.ui.chat.splitMarkdown
import org.junit.Assert.assertEquals
import org.junit.Test

class MarkdownSegmentsTest {
    @Test
    fun splitsProseAndCode() {
        val md = "Intro **bold**\n\n```kotlin\nval x = 1\n```\nAfter"
        assertEquals(
            listOf(Segment.Prose("Intro **bold**"), Segment.Code("kotlin", "val x = 1"), Segment.Prose("After")),
            splitMarkdown(md),
        )
    }

    @Test
    fun unclosedFenceWhileStreamingIsCode() {
        assertEquals(listOf(Segment.Prose("Text"), Segment.Code("", "partial")), splitMarkdown("Text\n```\npartial"))
    }

    @Test
    fun plainText() {
        assertEquals(listOf(Segment.Prose("Just text")), splitMarkdown("Just text"))
        assertEquals(emptyList<Segment>(), splitMarkdown(""))
    }

    // ---- paragraph gaps (single line breaks after a sentence)

    @Test
    fun sentenceLineBreakBecomesParagraph() {
        assertEquals(
            "Keine Testberichte [11].\n\nAllgemein gilt aber das.\n\nSoll ich?",
            paragraphBreaks("Keine Testberichte [11].\nAllgemein gilt aber das.\nSoll ich?"),
        )
        assertEquals("Wirklich?\n\n**Tipp:** so.", paragraphBreaks("Wirklich?\n**Tipp:** so."))
        assertEquals("Er sagte \"ja.\"\n\nDann", paragraphBreaks("Er sagte \"ja.\"\nDann"))
    }

    @Test
    fun lineBreakInsideASentenceStays() {
        assertEquals("eine Zeile\nweiter im Satz", paragraphBreaks("eine Zeile\nweiter im Satz"))
        assertEquals("Absatz.\n\nNeu", paragraphBreaks("Absatz.\n\nNeu"))
    }

    @Test
    fun structuresStayAsTheyAre() {
        val list = "Punkte:\n- eins.\n- zwei.\nFazit."
        assertEquals(list, paragraphBreaks(list))
        val numbered = "Schritte.\n1. Start.\n2. Ende."
        assertEquals(numbered, paragraphBreaks(numbered))
        val table = "| a | b |\n|---|---|\n| 1. | 2. |"
        assertEquals(table, paragraphBreaks(table))
        val quote = "Er schrieb.\n> Zitat."
        assertEquals(quote, paragraphBreaks(quote))
        val heading = "Ende.\n# Titel"
        assertEquals(heading, paragraphBreaks(heading))
        val indented = "Code folgt.\n    x = 1."
        assertEquals(indented, paragraphBreaks(indented))
    }

    @Test
    fun noLineBreakNoChange() {
        assertEquals("Nur ein Satz.", paragraphBreaks("Nur ein Satz."))
        assertEquals("", paragraphBreaks(""))
    }
}
