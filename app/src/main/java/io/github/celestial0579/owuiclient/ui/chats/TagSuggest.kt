// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.chats

import io.github.celestial0579.owuiclient.data.dto.TagDto

/** What the chat list shows above the rows: the active tag filter and tag suggestions while searching. */
data class TagChips(val active: TagDto?, val suggestions: List<TagDto>)

/**
 * Tags like in the web app: Open WebUI creates tags for every chat by itself, so showing all of
 * them is an endless row. The plain list shows none; while searching (field focused or text
 * typed) up to [MAX] matching tags are offered, the best match first. An active filter stays
 * visible as one chip that removes it.
 */
object TagSuggest {
    const val MAX = 8

    fun chips(tags: List<TagDto>, query: String, focused: Boolean, active: TagDto?): TagChips {
        val searching = focused || query.isNotBlank()
        return TagChips(active, if (searching) pick(tags, query, active) else emptyList())
    }

    /** Matching tags, best first: exact, starts with, a word starts with, contains. */
    fun pick(tags: List<TagDto>, query: String, active: TagDto? = null): List<TagDto> {
        val q = normal(query.trim().removePrefix("tag:"))
        val candidates = tags.filter { it.id != active?.id }.distinctBy { it.id }
        if (q.isEmpty()) return candidates.sortedBy { label(it).lowercase() }.take(MAX)
        return candidates
            .mapNotNull { tag -> rank(tag, q)?.let { r -> tag to r } }
            .sortedWith(compareBy<Pair<TagDto, Int>> { it.second }.thenBy { label(it.first).length }.thenBy { label(it.first).lowercase() })
            .map { it.first }
            .take(MAX)
    }

    fun label(tag: TagDto): String = tag.name.ifBlank { tag.id }

    private fun normal(s: String): String = s.lowercase().replace(' ', '_')

    private fun rank(tag: TagDto, q: String): Int? {
        val names = listOf(normal(tag.name), normal(tag.id)).filter { it.isNotEmpty() }
        return when {
            names.any { it == q } -> 0
            names.any { it.startsWith(q) } -> 1
            names.any { n -> n.split('_', '-').any { it.startsWith(q) } } -> 2
            names.any { it.contains(q) } -> 3
            else -> null
        }
    }
}
