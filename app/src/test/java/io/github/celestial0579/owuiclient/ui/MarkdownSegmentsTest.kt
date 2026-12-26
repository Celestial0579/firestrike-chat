// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui

import io.github.celestial0579.owuiclient.ui.chat.Segment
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
}
