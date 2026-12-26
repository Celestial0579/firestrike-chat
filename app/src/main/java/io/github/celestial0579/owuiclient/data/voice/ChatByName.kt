// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.voice

/**
 * "Öffne den Chat Urlaub" in voice mode (0.6.0): the name to search for, and which of the found
 * chats the answer means ("der zweite", "Lissabon"). Opening is a switch: the caller asks for a
 * spoken "ja" before it opens anything.
 */
object ChatByName {
    /** How many found chats are read out to choose from. */
    const val MAX_CHOICES = 3

    private val FORWARD = Regex("(?:öffne|öffnen|zeig|zeige|open|show)\\s+(?:(?:den|die|das|my|the|mein|meinen)\\s+)?chat\\s+(?:(?:über|zu|zum|zur|namens|about|called|named)\\s+)?(?<name>.+)")
    private val BACKWARD = Regex("(?:(?:den|the)\\s+)?chat\\s+(?<name>.+?)\\s+(?:öffnen|zeigen|open)")

    /** The searched name, or null when [text] is no such sentence. */
    fun parse(text: String): String? {
        val n = VoiceCommands.normal(text)
        val m = FORWARD.matchEntire(n) ?: BACKWARD.matchEntire(n) ?: return null
        return m.groups["name"]!!.value.trim()
    }

    /** Index into [titles] the spoken [answer] picks, or null when it picks none clearly. */
    fun choose(answer: String, titles: List<String>): Int? {
        val n = VoiceCommands.normal(answer)
        if (n.isEmpty()) return null
        val words = n.split(' ')
        ORDINALS.entries.firstOrNull { (word, _) -> word in words }?.let { (_, index) ->
            return index.takeIf { it < titles.size }
        }
        val hits = titles.indices.filter { i -> titles[i].lowercase().contains(n) || n.contains(titles[i].lowercase()) }
        return hits.singleOrNull()
    }

    private val ORDINALS: Map<String, Int> = mapOf(
        "erste" to 0, "ersten" to 0, "erster" to 0, "eins" to 0, "1" to 0, "first" to 0, "one" to 0,
        "zweite" to 1, "zweiten" to 1, "zweiter" to 1, "zwei" to 1, "2" to 1, "second" to 1, "two" to 1,
        "dritte" to 2, "dritten" to 2, "dritter" to 2, "drei" to 2, "3" to 2, "third" to 2, "three" to 2,
    )
}
