// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.chat

import io.github.celestial0579.owuiclient.data.voice.SpeechText

/** How a question of the server is read out in voice mode (0.6.0). */
object InteractionSpeech {
    private val END_MARKS = setOf('.', '!', '?')

    /**
     * Title, message and the tool it is about, as speakable text, then [ask] ("Sag Ja oder
     * Nein." / "Bitte sprich deine Antwort."). [toolLabel] is a format with %1$s for the tool.
     */
    fun question(asked: LiveInteraction, toolLabel: String, ask: String): String {
        val parts = listOfNotNull(
            asked.title?.let { SpeechText.clean(it) },
            asked.message?.let { SpeechText.clean(it) },
            asked.toolName?.takeIf { it.isNotBlank() }?.let { toolLabel.replace("%1\$s", it.replace('_', ' ')) },
        ).map { it.trim().trimEnd(':', ' ') }.filter { it.isNotEmpty() }
            // "Confirm" as title and "Confirm." as message are read once.
            .distinctBy { it.trimEnd('.', '!', '?').lowercase() }
        // A question keeps its "?" (read with the voice going up), otherwise a full stop.
        return (parts.map { if (it.last() in END_MARKS) it else "$it." } + ask).joinToString(" ")
    }
}
