// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadsetCommandTest {

    private fun call(phase: CallPhase) = ChatUiState(call = CallState(phase))

    @Test
    fun outsideVoiceModeTheButtonIsNotTaken() {
        assertFalse(ChatUiState().wantsHeadsetButton())
        assertEquals(HeadsetCommand.NONE, ChatUiState().headsetCommand())
        // Recognizing dictated text: nothing to start or stop.
        assertFalse(ChatUiState(dictation = Dictation.TRANSCRIBING).wantsHeadsetButton())
        assertEquals(HeadsetCommand.NONE, ChatUiState(dictation = Dictation.TRANSCRIBING).headsetCommand())
    }

    @Test
    fun voiceModeTakesTheButtonInEveryPhase() {
        CallPhase.entries.forEach { assertTrue(it.name, call(it).wantsHeadsetButton()) }
    }

    @Test
    fun inVoiceModeAPressIsATap() {
        listOf(CallPhase.LISTENING, CallPhase.THINKING, CallPhase.SPEAKING, CallPhase.PAUSED).forEach {
            assertEquals(it.name, HeadsetCommand.CALL_TAP, call(it).headsetCommand())
        }
        assertEquals(HeadsetCommand.NONE, call(CallPhase.TRANSCRIBING).headsetCommand())
    }

    @Test
    fun whileDictatingAPressStopsListening() {
        val state = ChatUiState(dictation = Dictation.RECORDING)
        assertTrue(state.wantsHeadsetButton())
        assertEquals(HeadsetCommand.FINISH_DICTATION, state.headsetCommand())
    }
}
