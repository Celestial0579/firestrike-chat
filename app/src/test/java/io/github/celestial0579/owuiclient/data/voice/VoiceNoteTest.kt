// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** "Notiz: Milch kaufen" in voice mode (0.6.0). */
class VoiceNoteTest {
    @Test
    fun noteSentencesKeepTheText() {
        assertEquals("Milch kaufen", VoiceNote.parse("Notiz: Milch kaufen."))
        assertEquals("Anruf beim Zahnarzt Montag", VoiceNote.parse("Schreib eine Notiz Anruf beim Zahnarzt Montag"))
        assertEquals("Reifen wechseln", VoiceNote.parse("Bitte, neue Notiz, Reifen wechseln"))
        assertEquals("buy milk", VoiceNote.parse("Take a note buy milk"))
        assertEquals("Q3 numbers", VoiceNote.parse("note: Q3 numbers"))
    }

    @Test
    fun otherSentencesGoToTheModel() {
        assertNull(VoiceNote.parse("Was ist eine Notiz?"))
        assertNull(VoiceNote.parse("Notiz"))
        assertNull(VoiceNote.parse("Notiz: ..."))
        assertNull(VoiceNote.parse("Notizen sind praktisch"))
        assertNull(VoiceNote.parse("Wie schreibe ich eine gute Notiz"))
    }

    @Test
    fun titleIsTheFirstWords() {
        assertEquals("Milch kaufen", VoiceNote.title("Milch kaufen"))
        assertEquals("eins zwei drei vier fünf sechs…", VoiceNote.title("eins zwei drei vier fünf sechs sieben"))
        assertEquals(61, VoiceNote.title("a".repeat(80)).length)
    }
}
