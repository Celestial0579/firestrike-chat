// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Voice mode commands (0.6.0): only a whole short sentence is a command. */
class VoiceCommandsTest {

    @Test
    fun wholeSentenceInGermanAndEnglish() {
        assertEquals(VoiceCommand.STOP, VoiceCommands.parse("Stopp."))
        assertEquals(VoiceCommand.STOP, VoiceCommands.parse("stop!"))
        assertEquals(VoiceCommand.END, VoiceCommands.parse("Beenden"))
        assertEquals(VoiceCommand.END, VoiceCommands.parse("Hang up."))
        assertEquals(VoiceCommand.CONTINUE, VoiceCommands.parse("Mach weiter."))
        assertEquals(VoiceCommand.AGAIN, VoiceCommands.parse("Noch mal, bitte."))
        assertEquals(VoiceCommand.AGAIN, VoiceCommands.parse("Say that again?"))
        assertEquals(VoiceCommand.NEW_CHAT, VoiceCommands.parse("Neuer Chat"))
        assertEquals(VoiceCommand.HELP, VoiceCommands.parse("Was kannst du?"))
        assertEquals(VoiceCommand.STATUS, VoiceCommands.parse("Was läuft gerade?"))
        assertEquals(VoiceCommand.STATUS, VoiceCommands.parse("What's running?"))
        assertEquals(VoiceCommand.LOUDER, VoiceCommands.parse("Lauter"))
        assertEquals(VoiceCommand.QUIETER, VoiceCommands.parse("Bitte leiser."))
        assertEquals(VoiceCommand.FASTER, VoiceCommands.parse("Schneller sprechen"))
        assertEquals(VoiceCommand.SLOWER, VoiceCommands.parse("slower please"))
    }

    @Test
    fun questionsThatOnlyContainACommandWordGoToTheModel() {
        assertNull(VoiceCommands.parse("Stopp die Uhr um fünf"))
        assertNull(VoiceCommands.parse("Wie geht es weiter mit dem Projekt?"))
        assertNull(VoiceCommands.parse("Erzähl mir nochmal von Lissabon"))
        assertNull(VoiceCommands.parse("Mach das Licht lauter"))
        assertNull(VoiceCommands.parse("Bitte"))
        assertNull(VoiceCommands.parse("okay"))
        assertNull(VoiceCommands.parse(""))
        assertNull(VoiceCommands.parse(" . ! "))
    }

    @Test
    fun onlyAnExplicitYesConfirms() {
        assertTrue(VoiceCommands.isYes("Ja."))
        assertTrue(VoiceCommands.isYes("ja bitte"))
        assertTrue(VoiceCommands.isYes("Yes, please!"))
        assertFalse(VoiceCommands.isYes("Ja, aber erst morgen"))
        assertFalse(VoiceCommands.isYes("Nein"))
        assertFalse(VoiceCommands.isYes("jein"))
        assertFalse(VoiceCommands.isYes("vielleicht"))
        assertFalse(VoiceCommands.isYes(""))
        assertFalse(VoiceCommands.isYes("bitte"))
    }

    @Test
    fun politeWordsOnlyAtTheEdges() {
        assertEquals("stopp", VoiceCommands.normal("Bitte, stopp!"))
        assertEquals("noch mal", VoiceCommands.normal("Noch mal bitte"))
        assertEquals("bitte", VoiceCommands.normal("bitte"))
        assertEquals("was läuft", VoiceCommands.normal("  Was   läuft?  "))
    }

    @Test
    fun lastChatIsTheNewestOtherChat() {
        assertEquals(VoiceCommand.LAST_CHAT, VoiceCommands.parse("Weiter im letzten Chat."))
        assertEquals(VoiceCommand.LAST_CHAT, VoiceCommands.parse("last chat please"))
        assertEquals(VoiceCommand.CONTINUE, VoiceCommands.parse("weiter"))
        assertEquals("b", LastChat.pick(listOf("b", "c"), currentId = "a"))
        assertEquals("c", LastChat.pick(listOf("b", "c"), currentId = "b"))
        assertEquals("b", LastChat.pick(listOf("b", "c"), currentId = null))
        assertNull(LastChat.pick(listOf("a"), currentId = "a"))
        assertNull(LastChat.pick(emptyList(), currentId = null))
    }

    @Test
    fun speedStepsStayInRange() {
        assertEquals(1.25f, VoiceSpeed.step(1f, faster = true))
        assertEquals(0.75f, VoiceSpeed.step(1f, faster = false))
        assertEquals(1.5f, VoiceSpeed.step(1.5f, faster = true))
        assertEquals(0.75f, VoiceSpeed.step(0.75f, faster = false))
        assertEquals(1f, VoiceSpeed.valid(null))
        assertEquals(1f, VoiceSpeed.valid(3f))
        assertEquals(1f, VoiceSpeed.valid(Float.NaN))
        assertEquals(1.25f, VoiceSpeed.valid(1.25f))
    }
}
