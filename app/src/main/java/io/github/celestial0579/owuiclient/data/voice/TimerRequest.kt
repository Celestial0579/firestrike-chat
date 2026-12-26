// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.voice

/**
 * "Timer 10 Minuten" in voice mode (0.6.0): the phone's clock app sets the timer, without the
 * server. Only a whole sentence about a timer counts ("stell einen Timer auf 5 Minuten",
 * "timer for 90 seconds", "10 Minuten Timer"); German and English, digits or small number words.
 */
object TimerRequest {
    /** Longest timer the clock apps accept through the intent (24 hours). */
    const val MAX_SECONDS = 24 * 60 * 60

    /** Length in seconds, or null when [text] is no timer sentence. */
    fun parse(text: String): Int? {
        val n = VoiceCommands.normal(text)
        val m = FORWARD.matchEntire(n) ?: BACKWARD.matchEntire(n) ?: return null
        val amount = number(m.groups["n"]!!.value) ?: return null
        val unit = UNITS.entries.firstOrNull { m.groups["u"]!!.value in it.value }?.key ?: return null
        val seconds = amount * unit
        return seconds.takeIf { it in 1..MAX_SECONDS }
    }

    private fun number(word: String): Int? = word.toIntOrNull() ?: WORDS[word]

    private const val N = "(?<n>\\d{1,5}|[a-zäöüß]+)"
    private const val U = "(?<u>[a-zäöü]+)"
    private const val VERB = "(?:(?:stell|stelle|setz|setze|start|starte|set|start|make)\\s+)?"
    private const val ART = "(?:(?:einen|den|ein|a|the)\\s+)?"
    private const val PREP = "(?:(?:auf|für|von|for|of)\\s+)?"
    private val FORWARD = Regex("$VERB${ART}timer\\s+$PREP$N\\s+$U")
    private val BACKWARD = Regex("$VERB$ART$N\\s+$U(?:\\s+|-)?timer(?:\\s+(?:stellen|starten))?")

    private val UNITS: Map<Int, Set<String>> = mapOf(
        1 to setOf("sekunde", "sekunden", "second", "seconds", "sek", "sec"),
        60 to setOf("minute", "minuten", "minutes", "min"),
        3600 to setOf("stunde", "stunden", "hour", "hours"),
    )

    private val WORDS: Map<String, Int> = mapOf(
        "eine" to 1, "einer" to 1, "ein" to 1, "eins" to 1, "one" to 1, "a" to 1, "an" to 1,
        "zwei" to 2, "two" to 2, "drei" to 3, "three" to 3, "vier" to 4, "four" to 4,
        "fünf" to 5, "five" to 5, "sechs" to 6, "six" to 6, "sieben" to 7, "seven" to 7,
        "acht" to 8, "eight" to 8, "neun" to 9, "nine" to 9, "zehn" to 10, "ten" to 10,
        "fünfzehn" to 15, "fifteen" to 15, "zwanzig" to 20, "twenty" to 20,
        "dreißig" to 30, "thirty" to 30, "fünfundvierzig" to 45, "sechzig" to 60, "sixty" to 60,
    )
}
