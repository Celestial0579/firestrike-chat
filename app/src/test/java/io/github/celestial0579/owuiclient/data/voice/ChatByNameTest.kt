// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** "Öffne den Chat Urlaub" in voice mode (0.6.0). */
class ChatByNameTest {
    @Test
    fun sentencesWithAName() {
        assertEquals("urlaub", ChatByName.parse("Öffne den Chat Urlaub."))
        assertEquals("lissabon reise", ChatByName.parse("Öffne Chat über Lissabon-Reise"))
        assertEquals("kotlin timeouts", ChatByName.parse("Open the chat about Kotlin timeouts, please"))
        assertEquals("q3 bericht", ChatByName.parse("Den Chat Q3 Bericht öffnen"))
    }

    @Test
    fun otherSentencesGoToTheModel() {
        assertNull(ChatByName.parse("Was ist ein Chat?"))
        assertNull(ChatByName.parse("Öffne den Chat"))
        assertNull(ChatByName.parse("Wie öffne ich einen Chat in Teams?"))
        assertNull(ChatByName.parse("neuer Chat"))
    }

    @Test
    fun pickByNumberOrName() {
        val titles = listOf("Lissabon-Reise: Packliste", "Kotlin: Timeouts", "Q3-Bericht")
        assertEquals(1, ChatByName.choose("Der zweite.", titles))
        assertEquals(0, ChatByName.choose("first", titles))
        assertEquals(2, ChatByName.choose("Nummer 3", titles))
        assertEquals(1, ChatByName.choose("Kotlin", titles))
        assertNull(ChatByName.choose("der vierte", titles))
        assertNull(ChatByName.choose("der zweite", titles.take(1)))
        assertNull(ChatByName.choose("irgendwas", titles))
        assertNull(ChatByName.choose("", titles))
        assertNull(ChatByName.choose("", listOf("Kotlin")))
        assertNull(ChatByName.choose("Kotlin", listOf("Kotlin: Timeouts", "Kotlin: Flows")))
    }
}
