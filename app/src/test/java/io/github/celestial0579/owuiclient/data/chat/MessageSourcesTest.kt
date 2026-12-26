// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.chat

import io.github.celestial0579.owuiclient.data.api.OwuiJson
import io.github.celestial0579.owuiclient.data.sse.ChatStreamDecoder
import io.github.celestial0579.owuiclient.data.sse.ChatStreamEvent
import io.github.celestial0579.owuiclient.data.sse.SseEvent
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageSourcesTest {

    private fun obj(json: String): JsonObject = OwuiJson.parseToJsonElement(json) as JsonObject

    /** First SSE event of a direct-mode completion with web search results. */
    private val streamEvent = """
        {"sources":[
          {"source":{"id":"web_search","name":"web_search","type":"web_search"},
           "document":["Paris is the capital of France.","France has 13 regions."],
           "metadata":[{"source":"https://example.org/paris","title":"Paris"},
                       {"source":"https://www.gov.example/regions","name":"Regions of France"}],
           "distances":[0.9,0.7]}
        ]}
    """.trimIndent()

    @Test
    fun sourcesFromTheStreamEvent() {
        val events = ChatStreamDecoder.decode(SseEvent(null, streamEvent))
        val other = events.single() as ChatStreamEvent.Other
        val citations = MessageSources.citations(other.raw["sources"] as JsonArray)
        assertEquals(2, citations.size)
        assertEquals(1, citations[0].number)
        assertEquals("https://example.org/paris", citations[0].id)
        assertEquals("https://example.org/paris", citations[0].url)
        // No metadata name and not external: the URL is the name.
        assertEquals("https://example.org/paris", citations[0].name)
        assertEquals(listOf("Paris is the capital of France."), citations[0].snippets)
        assertEquals(2, citations[1].number)
        assertEquals("Regions of France", citations[1].name)
        assertEquals("example.org", MessageSources.shortLabel(citations[0]))
        assertEquals("Regions of France", MessageSources.shortLabel(citations[1]))
    }

    @Test
    fun savedChatSourcesGroupByIdAndUseCitationIds() {
        val message = obj(
            """
            {"id":"a","role":"assistant","content":"x","sources":[
              {"source":{"id":"file-1","name":"handbook.pdf","type":"file"},
               "document":["chunk one","chunk two","other file"],
               "metadata":[{"source":"file-1","name":"handbook.pdf"},{"source":"file-1","name":"handbook.pdf"},{"source":"file-2","name":"notes.md"}],
               "citation_ids":[3,3,4]}
            ]}
            """.trimIndent(),
        )
        val citations = MessageSources.fromMessage(message)
        assertEquals(2, citations.size)
        assertEquals(3, citations[0].number)
        assertEquals("handbook.pdf", citations[0].name)
        assertNull(citations[0].url)
        assertEquals(listOf("chunk one", "chunk two"), citations[0].snippets)
        assertEquals(4, citations[1].number)
        assertEquals("notes.md", citations[1].name)
    }

    @Test
    fun olderChatsUseCitationsAndSkipEntriesWithoutDocuments() {
        val message = obj(
            """
            {"citations":[
              {"source":{"id":"x","name":"X"}},
              {"source":{"name":"Tool","id":"tool"},"document":["result"],"metadata":[{}]}
            ]}
            """.trimIndent(),
        )
        val citations = MessageSources.fromMessage(message)
        assertEquals(1, citations.size)
        assertEquals("tool", citations[0].id)
        assertEquals("Tool", citations[0].name)
        assertEquals(1, citations[0].number)
    }

    @Test
    fun externalUrlSourcesKeepTheSourceName() {
        val citations = MessageSources.citations(
            OwuiJson.parseToJsonElement(
                """[{"source":{"id":"s","name":"Search tool"},"document":["d"],"metadata":[{"source":"https://a.example/x","external":true}]}]""",
            ) as JsonArray,
        )
        assertEquals("Search tool", citations.single().name)
        assertEquals("https://a.example/x", citations.single().url)
    }

    @Test
    fun onlyHttpUrlsAreOpenable() {
        assertTrue(MessageSources.isHttpUrl("https://example.org"))
        assertTrue(MessageSources.isHttpUrl("HTTP://example.org/a"))
        assertFalse(MessageSources.isHttpUrl("javascript:alert(1)"))
        assertFalse(MessageSources.isHttpUrl("file:///etc/passwd"))
        assertFalse(MessageSources.isHttpUrl("intent://x#Intent;end"))
        assertFalse(MessageSources.isHttpUrl("https://"))
        assertFalse(MessageSources.isHttpUrl("https://a b"))
        assertFalse(MessageSources.isHttpUrl(null))
    }

    private val nb = MessageSources.NO_BREAK_SPACE
    private val wj = MessageSources.WORD_JOINER
    private fun cite(n: Int) = "[$n](owui-cite:$n)"

    @Test
    fun linkifyTurnsKnownReferencesIntoLinks() {
        val known = setOf(1, 2)
        assertEquals("Paris$nb${cite(1)}.", MessageSources.linkify("Paris [1].", known))
        assertEquals("See$nb${cite(1)}$wj${cite(2)}", MessageSources.linkify("See [1, 2]", known))
        assertEquals("A$nb${cite(2)}", MessageSources.linkify("A [2#3]", known))
        // Unknown numbers, links, references and images stay untouched.
        assertEquals("x [7]", MessageSources.linkify("x [7]", known))
        assertEquals("[1](https://a.example)", MessageSources.linkify("[1](https://a.example)", known))
        assertEquals("[1]: https://a.example", MessageSources.linkify("[1]: https://a.example", known))
        // A colon after a reference inside a sentence is no definition.
        assertEquals("Nimm withTimeout$nb${cite(1)}:", MessageSources.linkify("Nimm withTimeout [1]:", known))
        assertEquals("[text][1]", MessageSources.linkify("[text][1]", known))
        assertEquals("![1]", MessageSources.linkify("![1]", known))
        // Inline code stays literal.
        assertEquals("`a[1]` and$nb${cite(1)}", MessageSources.linkify("`a[1]` and [1]", known))
        // No sources: nothing changes.
        assertEquals("Paris [1].", MessageSources.linkify("Paris [1].", emptySet()))
    }

    @Test
    fun neighbouringReferencesAreGroupedAndEachNumberShownOnce() {
        val known = setOf(1, 2, 3)
        assertEquals("Paris$nb${cite(1)}$wj${cite(2)}", MessageSources.linkify("Paris [1][1][2]", known))
        assertEquals("Paris$nb${cite(1)}$wj${cite(2)}.", MessageSources.linkify("Paris [1] [2] [1].", known))
        assertEquals("x$nb${cite(2)}$wj${cite(3)}", MessageSources.linkify("x [2, 3][3]", known))
        // Separate groups stay separate.
        assertEquals("a$nb${cite(1)} b$nb${cite(1)}", MessageSources.linkify("a [1] b [1]", known))
        // Unknown numbers of a group stay text after the chips.
        assertEquals("a$nb${cite(1)} [9]", MessageSources.linkify("a [1][9]", known))
    }

    @Test
    fun referenceIsBoundToTheWordBefore() {
        val known = setOf(1)
        // Without a space: a word joiner, so the line cannot break before the chip.
        assertEquals("Paris$wj${cite(1)}", MessageSources.linkify("Paris[1]", known))
        // At the end of a line and of the text.
        assertEquals("end$nb${cite(1)}\nnext", MessageSources.linkify("end [1]\nnext", known))
        // Start of a line or after a list/quote/heading marker: no word, marker space kept.
        assertEquals("${cite(1)} text", MessageSources.linkify("[1] text", known))
        assertEquals("- ${cite(1)} item", MessageSources.linkify("- [1] item", known))
        assertEquals("1. ${cite(1)}", MessageSources.linkify("1. [1]", known))
        assertEquals("> ${cite(1)}", MessageSources.linkify("> [1]", known))
        // List item text keeps its reference at the word.
        assertEquals("- Paris$nb${cite(1)}", MessageSources.linkify("- Paris [1]", known))
        // No extra blanks: tabs or several spaces become one no-break space.
        assertEquals("a$nb${cite(1)}", MessageSources.linkify("a  \t[1]", known))
    }

    @Test
    fun citationNumberOnlyForTheCiteScheme() {
        assertEquals(3, MessageSources.citationNumber("owui-cite:3"))
        assertNull(MessageSources.citationNumber("https://example.org"))
        assertNull(MessageSources.citationNumber("owui-cite:x"))
    }
}
