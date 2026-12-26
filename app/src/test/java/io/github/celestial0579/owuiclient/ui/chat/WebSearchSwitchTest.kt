// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.chat

import io.github.celestial0579.owuiclient.data.chat.AttachmentPayload
import io.github.celestial0579.owuiclient.data.chat.ChatMessage
import io.github.celestial0579.owuiclient.data.chat.ChatTree
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The "+" menu switch turns web search on and off; the request then carries `features.web_search`. */
class WebSearchSwitchTest {
    private val tree = ChatTree().add(ChatMessage("u1", null, emptyList(), "user", "Wetter morgen?", model = "m1", timestamp = 1))

    private fun extras(state: ComposerUiState, offered: Boolean): JsonObject =
        AttachmentPayload.requestExtras(tree, "u1", state.toOptions(offered, imageGenerationOffered = false, codeInterpreterOffered = false))

    @Test
    fun toggleTurnsWebSearchOnAndOff() {
        val on = ComposerUiState().withWebSearchToggled()
        assertTrue(on.webSearch)
        assertFalse(on.withWebSearchToggled().webSearch)
    }

    @Test
    fun switchedOnSendsWebSearchTrue() {
        val features = extras(ComposerUiState().withWebSearchToggled(), offered = true)["features"] as JsonObject
        assertEquals(JsonPrimitive(true), features["web_search"])
    }

    @Test
    fun offOrNotOfferedSendsNoWebSearch() {
        assertNull(extras(ComposerUiState(), offered = true)["features"])
        assertNull(extras(ComposerUiState().withWebSearchToggled(), offered = false)["features"])
    }

    @Test
    fun preselectedToolsAreSent() {
        val state = ComposerUiState(toolIds = mergeToolDefaults(emptyList(), emptyList(), listOf("weather")))
        assertEquals("[\"weather\"]", extras(state, offered = false)["tool_ids"].toString())
    }
}
