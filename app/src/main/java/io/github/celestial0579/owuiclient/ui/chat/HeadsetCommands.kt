// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.chat

/** What a press of the headset button does on the chat screen. */
internal enum class HeadsetCommand {
    NONE,

    /** Voice mode: like a tap on the screen (done speaking, interrupt, or continue when paused). */
    CALL_TAP,

    /** Dictation: stop listening and recognize the text (sent when auto-send is on). */
    FINISH_DICTATION,
}

/** The headset button belongs to the app only while voice mode is on or dictation records. */
internal fun ChatUiState.wantsHeadsetButton(): Boolean = call != null || dictation == Dictation.RECORDING

internal fun ChatUiState.headsetCommand(): HeadsetCommand {
    val c = call
    return when {
        c != null -> if (c.phase == CallPhase.TRANSCRIBING) HeadsetCommand.NONE else HeadsetCommand.CALL_TAP
        dictation == Dictation.RECORDING -> HeadsetCommand.FINISH_DICTATION
        else -> HeadsetCommand.NONE
    }
}
