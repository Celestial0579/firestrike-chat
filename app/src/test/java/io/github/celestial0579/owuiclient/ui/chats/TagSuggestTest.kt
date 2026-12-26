// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.chats

import io.github.celestial0579.owuiclient.data.dto.TagDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tags above the chat list (0.5.5: "oben sind gefuehlte 100 Kategorien"). */
class TagSuggestTest {
    private val many = (1..100).map { TagDto("tag_$it", "Tag $it") }
    private val tags = listOf(
        TagDto("reisen", "Reisen"),
        TagDto("reise_planung", "Reise Planung"),
        TagDto("bahn_reise", "Bahn Reise"),
        TagDto("vorreiser", "Vorreiser"),
        TagDto("kochen", "Kochen"),
    )

    @Test
    fun plainListShowsNoTagsEvenWithHundredTags() {
        val chips = TagSuggest.chips(many, query = "", focused = false, active = null)
        assertNull(chips.active)
        assertEquals(0, chips.suggestions.size)
    }

    @Test
    fun focusedEmptySearchOffersAtMostEight() {
        val chips = TagSuggest.chips(many, query = "", focused = true, active = null)
        assertEquals(TagSuggest.MAX, chips.suggestions.size)
    }

    @Test
    fun typedTextOffersOnlyMatchingTagsBestFirst() {
        val got = TagSuggest.chips(tags, query = "reise", focused = false, active = null).suggestions.map { it.id }
        // starts with (shorter first), then a later word starts with it, then inside a word
        assertEquals(listOf("reisen", "reise_planung", "bahn_reise", "vorreiser"), got)
        assertTrue(TagSuggest.pick(tags, "koch").map { it.id } == listOf("kochen"))
        assertEquals(emptyList<TagDto>(), TagSuggest.pick(tags, "zug"))
        assertEquals(listOf("kochen"), TagSuggest.pick(tags, "Kochen").map { it.id }) // case and exact
        assertEquals(listOf("reise_planung"), TagSuggest.pick(tags, "reise planung").map { it.id }) // space = underscore
        assertEquals(listOf("kochen"), TagSuggest.pick(tags, "tag:koch").map { it.id }) // web app syntax
    }

    @Test
    fun exactMatchBeatsLongerOnes() {
        val got = TagSuggest.pick(listOf(TagDto("reisen", "Reisen"), TagDto("reise", "Reise")), "reise").map { it.id }
        assertEquals(listOf("reise", "reisen"), got)
        // the exact id wins even with a longer name
        val byId = TagSuggest.pick(listOf(TagDto("reisen", "Reisen"), TagDto("reise", "Reise ins Archiv")), "reise").map { it.id }
        assertEquals(listOf("reise", "reisen"), byId)
        // a typed space finds the underscore of an id without name
        assertEquals(listOf("reise_planung"), TagSuggest.pick(listOf(TagDto("reise_planung")), "reise planung").map { it.id })
    }

    @Test
    fun typedTextOffersAtMostEight() {
        val got = TagSuggest.chips(many, query = "tag", focused = true, active = null).suggestions
        assertEquals(TagSuggest.MAX, got.size)
        assertTrue(got.all { it.id.startsWith("tag_") })
    }

    @Test
    fun activeFilterStaysVisibleAfterLeavingTheSearchAndIsNotSuggestedTwice() {
        val active = tags.first()
        val outside = TagSuggest.chips(tags, query = "", focused = false, active = active)
        assertEquals(active, outside.active)
        assertEquals(0, outside.suggestions.size)
        val inside = TagSuggest.chips(tags, query = "reise", focused = true, active = active)
        assertEquals(active, inside.active)
        assertTrue(inside.suggestions.none { it.id == active.id })
    }

    @Test
    fun blankNameFallsBackToId() {
        assertEquals("auto_tag", TagSuggest.label(TagDto("auto_tag")))
        assertEquals(listOf("auto_tag"), TagSuggest.pick(listOf(TagDto("auto_tag")), "auto").map { it.id })
    }
}
