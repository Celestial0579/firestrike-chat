// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.chat

import io.github.celestial0579.owuiclient.data.api.OwuiJson
import io.github.celestial0579.owuiclient.data.chat.AttachmentPayload
import io.github.celestial0579.owuiclient.data.chat.ChatMessage
import io.github.celestial0579.owuiclient.data.chat.ChatTree
import io.github.celestial0579.owuiclient.data.dto.ModelDto
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Voice mode (call, wake word, hands-free) always asks for web search when it is offered; typed
 * chats start with the model's default features like the web app (0.5.5).
 */
class VoiceWebSearchTest {
    private val tree = ChatTree().add(ChatMessage("u1", null, emptyList(), "user", "Wetter morgen?", model = "m1", timestamp = 1))

    private fun features(state: ComposerUiState, offered: Boolean, voice: Boolean): JsonObject? {
        val options = state.toOptions(offered, imageGenerationOffered = false, codeInterpreterOffered = false, voice = voice)
        return AttachmentPayload.requestExtras(tree, "u1", options)["features"] as JsonObject?
    }

    private fun model(json: String): ModelDto = OwuiJson.decodeFromString(ModelDto.serializer(), json)

    @Test
    fun voiceWithSwitchOffStillSendsWebSearch() {
        val off = ComposerUiState(webSearch = false)
        assertEquals(JsonPrimitive(true), features(off, offered = true, voice = true)?.get("web_search"))
        assertEquals(JsonPrimitive(true), features(off.copy(webSearch = true), offered = true, voice = true)?.get("web_search"))
    }

    @Test
    fun voiceWithoutWebSearchOfferedSendsNone() {
        assertNull(features(ComposerUiState(webSearch = false), offered = false, voice = true))
        assertNull(features(ComposerUiState(webSearch = true), offered = false, voice = true))
    }

    @Test
    fun typedMessageAfterVoiceUsesTheSwitchAsBefore() {
        val off = ComposerUiState(webSearch = false)
        features(off, offered = true, voice = true)
        assertFalse(off.webSearch)
        assertNull(features(off, offered = true, voice = false))
        val on = ComposerUiState(webSearch = true)
        features(on, offered = true, voice = true)
        assertEquals(JsonPrimitive(true), features(on, offered = true, voice = false)?.get("web_search"))
    }

    @Test
    fun parsesDefaultFeaturesOfTheModelKnownOnesOnly() {
        val m = model(
            """{"id":"m","info":{"meta":{"defaultFeatureIds":["web_search","code_interpreter","voice","web_search"]}}}""",
        )
        assertEquals(listOf("web_search", "code_interpreter"), modelFeatureIds(m))
        assertEquals(emptyList<String>(), modelFeatureIds(model("""{"id":"plain","info":{"meta":{}}}""")))
        assertEquals(emptyList<String>(), modelFeatureIds(null))
    }

    @Test
    fun modelDefaultSwitchesWebSearchOnAndTheUserCanTurnItOff() {
        val first = ComposerUiState().withFeatureDefaults(emptyList(), listOf("web_search", "image_generation"))
        assertTrue(first.webSearch)
        assertTrue(first.imageGeneration)
        assertFalse(first.codeInterpreter)
        // switched off by the user: a model with the same default does not turn it on again
        val userOff = first.withWebSearchToggled()
        assertFalse(userOff.withFeatureDefaults(listOf("web_search"), listOf("web_search")).webSearch)
    }

    @Test
    fun modelChangeDropsOldDefaultsAndKeepsUserChoices() {
        // web search came from the old model, code interpreter the user switched on
        val s = ComposerUiState(webSearch = true, codeInterpreter = true)
        val next = s.withFeatureDefaults(oldDefaults = listOf("web_search"), newDefaults = listOf("image_generation"))
        assertFalse(next.webSearch)
        assertTrue(next.codeInterpreter)
        assertTrue(next.imageGeneration)
    }
}
