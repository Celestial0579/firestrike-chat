// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.voice

/** Commands the app answers itself in voice mode, instead of sending them (0.6.0). */
enum class VoiceCommand {
    /** Pause voice mode ("stopp"). */
    STOP,

    /** End voice mode ("beenden"). */
    END,

    /** Continue the last answer where it stopped ("weiter"). */
    CONTINUE,

    /** Read the last answer again ("nochmal"). */
    AGAIN,

    /** New chat in voice mode; only after a spoken "ja". */
    NEW_CHAT,

    /** Continue in the most recent other chat; after a spoken "ja" when this chat has messages. */
    LAST_CHAT,

    /** Say what voice mode can do ("was kannst du?"). */
    HELP,

    /** Say what is running: model ("was läuft?"). */
    STATUS,
    LOUDER,
    QUIETER,
    FASTER,
    SLOWER,
}

/**
 * Recognizes a command only when the whole sentence is one (case, punctuation and a polite
 * "bitte"/"please" ignored): "stopp" is a command, "stopp die Uhr um fünf" is a question for the
 * model. German and English.
 */
object VoiceCommands {
    private val PHRASES: Map<VoiceCommand, Set<String>> = mapOf(
        VoiceCommand.STOP to setOf("stopp", "stop", "halt", "pause", "anhalten"),
        VoiceCommand.END to setOf("beenden", "ende", "auflegen", "tschüss", "tschüs", "sprachmodus beenden", "end", "hang up", "goodbye", "bye", "end voice mode"),
        VoiceCommand.CONTINUE to setOf("weiter", "mach weiter", "weiterschreiben", "continue", "go on", "keep going"),
        VoiceCommand.AGAIN to setOf("nochmal", "noch mal", "noch einmal", "wiederholen", "wiederhole", "wiederhol das", "sag das nochmal", "again", "repeat", "say that again", "repeat that"),
        VoiceCommand.NEW_CHAT to setOf("neuer chat", "neues gespräch", "neuen chat", "new chat", "new conversation"),
        VoiceCommand.LAST_CHAT to setOf("letzter chat", "letzten chat", "weiter im letzten chat", "zurück zum letzten chat", "letzten chat öffnen", "last chat", "previous chat", "continue last chat", "open last chat"),
        VoiceCommand.HELP to setOf("hilfe", "was kannst du", "welche befehle", "befehle", "help", "what can you do", "commands"),
        VoiceCommand.STATUS to setOf("was läuft", "was läuft gerade", "status", "welches modell", "what is running", "what's running", "which model", "status please"),
        VoiceCommand.LOUDER to setOf("lauter", "louder", "volume up"),
        VoiceCommand.QUIETER to setOf("leiser", "quieter", "volume down"),
        VoiceCommand.FASTER to setOf("schneller", "schneller sprechen", "faster", "speak faster"),
        VoiceCommand.SLOWER to setOf("langsamer", "langsamer sprechen", "slower", "speak slower"),
    )

    private val YES = setOf("ja", "jawohl", "ja genau", "yes", "yes please", "yeah")

    /** The command [text] is, or null when it should go to the model. */
    fun parse(text: String): VoiceCommand? {
        val n = normal(text)
        if (n.isEmpty()) return null
        return PHRASES.entries.firstOrNull { n in it.value }?.key
    }

    /** Only an explicit spoken yes counts; everything else (also unclear speech) is no. */
    fun isYes(text: String): Boolean = normal(text) in YES

    fun normal(text: String): String {
        val words = text.lowercase()
            .replace(PUNCTUATION, " ")
            .split(' ')
            .filter { it.isNotBlank() }
            .toMutableList()
        if (words.size > 1 && words.last() in POLITE) words.removeAt(words.lastIndex)
        if (words.size > 1 && words.first() in POLITE) words.removeAt(0)
        return words.joinToString(" ")
    }

    private val PUNCTUATION = Regex("[.,!?;:…\"„“”«»()\\-]")
    private val POLITE = setOf("bitte", "please", "okay", "ok")
}

/** The chat "weiter im letzten Chat" opens: the most recent one that is not open now. */
object LastChat {
    fun pick(recentIds: List<String>, currentId: String?): String? = recentIds.firstOrNull { it != currentId }
}

/** Speaking speed of voice mode, changed by "schneller" / "langsamer". */
object VoiceSpeed {
    const val MIN = 0.75f
    const val MAX = 1.5f
    const val STEP = 0.25f

    fun step(current: Float, faster: Boolean): Float =
        (current + if (faster) STEP else -STEP).coerceIn(MIN, MAX)

    /** A stored value outside the range (or not a number) falls back to normal speed. */
    fun valid(value: Float?): Float = value?.takeIf { it in MIN..MAX } ?: 1f
}
