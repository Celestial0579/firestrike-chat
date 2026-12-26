// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Test

/** Server questions read out in voice mode (0.6.0). */
class InteractionSpeechTest {
    private fun asked(title: String? = null, message: String? = null, tool: String? = null, input: Boolean = false) =
        LiveInteraction(input = input, title = title, message = message, toolName = tool, placeholder = null, value = "")

    @Test
    fun toolApprovalIsReadWithTheTool() {
        assertEquals(
            "Tool approval. Run this tool now? Tool: send mail. Say yes.",
            InteractionSpeech.question(asked("Tool approval", "Run this tool **now**?", "send_mail"), "Tool: %1\$s", "Say yes."),
        )
    }

    @Test
    fun emptyAndRepeatedPartsAreLeftOut() {
        assertEquals("Confirm. Say yes.", InteractionSpeech.question(asked("Confirm", "Confirm."), "Tool: %1\$s", "Say yes."))
        assertEquals("Say yes.", InteractionSpeech.question(asked(), "Tool: %1\$s", "Say yes."))
        assertEquals("Delete it? Say yes.", InteractionSpeech.question(asked("Delete it?", "delete it"), "Tool: %1\$s", "Say yes."))
        assertEquals("Go? Say yes.", InteractionSpeech.question(asked(" : ", "Go?"), "Tool: %1\$s", "Say yes."))
        assertEquals("Careful! Really? Say yes.", InteractionSpeech.question(asked("Careful!", "Really?"), "Tool: %1\$s", "Say yes."))
        assertEquals("Your name. Please say it.", InteractionSpeech.question(asked(message = "Your name:", tool = " ", input = true), "Tool: %1\$s", "Please say it."))
    }
}
