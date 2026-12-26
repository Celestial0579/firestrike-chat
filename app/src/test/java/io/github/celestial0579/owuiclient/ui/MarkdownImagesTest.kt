// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui

import io.github.celestial0579.owuiclient.data.repository.MessageRepository
import io.github.celestial0579.owuiclient.ui.chat.Segment
import io.github.celestial0579.owuiclient.ui.chat.splitMarkdown
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MarkdownImagesTest {
    @Test
    fun generatedImageBecomesItsOwnSegment() {
        val md = "Here you go:\n\n![Generated Image](/api/v1/files/abc/content)\n\nEnjoy."
        assertEquals(
            listOf(
                Segment.Prose("Here you go:"),
                Segment.Image("Generated Image", "/api/v1/files/abc/content"),
                Segment.Prose("Enjoy."),
            ),
            splitMarkdown(md),
        )
    }

    @Test
    fun imageWithTitleAndAngleBrackets() {
        assertEquals(
            listOf(Segment.Image("", "https://example.org/a.png")),
            splitMarkdown("![](<https://example.org/a.png> \"A title\")"),
        )
    }

    @Test
    fun imagesInsideCodeStayCode() {
        assertEquals(
            listOf(Segment.Code("md", "![x](/y.png)")),
            splitMarkdown("```md\n![x](/y.png)\n```"),
        )
    }

    @Test
    fun linksAreNotImages() {
        assertEquals(listOf(Segment.Prose("[x](/y.png) and ! [z]")), splitMarkdown("[x](/y.png) and ! [z]"))
    }

    @Test
    fun dataUrlsAreDecodedLocally() {
        // "abc" in base64
        assertArrayEquals("abc".toByteArray(), MessageRepository.decodeDataUrl("data:image/png;base64,YWJj"))
        assertNull(MessageRepository.decodeDataUrl("data:image/svg+xml;base64,YWJj"))
        assertNull(MessageRepository.decodeDataUrl("data:text/html;base64,YWJj"))
        assertNull(MessageRepository.decodeDataUrl("data:image/png,raw"))
    }
}
