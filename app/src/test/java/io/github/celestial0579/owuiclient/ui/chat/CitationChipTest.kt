// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.chat

import io.github.celestial0579.owuiclient.data.chat.MessageSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Inline source chips: one id per number that the tap resolves back, width by digits. */
class CitationChipTest {

    @Test
    fun inlineIdResolvesToTheNumberTheTapOpens() {
        for (n in listOf(1, 9, 10, 123)) {
            assertEquals(n, MessageSources.citationNumber(citationInlineId(n)))
        }
    }

    @Test
    fun chipIsSmallButGrowsWithDigits() {
        val one = citationChipWidthEm(7)
        val two = citationChipWidthEm(42)
        val three = citationChipWidthEm(123)
        assertTrue(one < two && two < three)
        // One digit: under one em wide (drawn small); the touch area is widened by Compose.
        assertTrue(one in 0.8f..1.0f)
        assertTrue(three < 2f)
    }
}
