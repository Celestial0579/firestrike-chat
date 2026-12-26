// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.sse

import io.github.celestial0579.owuiclient.data.api.OwuiJson
import io.github.celestial0579.owuiclient.data.api.obj
import io.github.celestial0579.owuiclient.data.api.str
import io.github.celestial0579.owuiclient.data.api.stringOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/** Decoded events of an OpenAI-compatible chat completion stream from Open WebUI. */
sealed interface ChatStreamEvent {
    data class Delta(val content: String, val reasoning: String = "") : ChatStreamEvent
    data class Finish(val reason: String) : ChatStreamEvent
    data class Usage(val usage: JsonObject) : ChatStreamEvent
    data class Error(val message: String) : ChatStreamEvent
    data object Done : ChatStreamEvent

    /** Open WebUI pre-events (e.g. `sources`) and anything unknown; safe to ignore. */
    data class Other(val raw: JsonObject) : ChatStreamEvent
}

object ChatStreamDecoder {

    fun decode(event: SseEvent): List<ChatStreamEvent> {
        val payload = event.data.trim()
        if (payload.isEmpty()) return emptyList()
        if (payload == "[DONE]") return listOf(ChatStreamEvent.Done)
        val obj = try {
            OwuiJson.parseToJsonElement(payload) as? JsonObject
        } catch (e: IllegalArgumentException) {
            null
        } ?: return emptyList()
        return decodeObject(obj, streaming = true)
    }

    /** A non-streamed `chat.completion` JSON body (server ignored `stream:true`). */
    fun decodeNonStreaming(body: String): List<ChatStreamEvent> {
        val obj = try {
            OwuiJson.parseToJsonElement(body) as? JsonObject
        } catch (e: IllegalArgumentException) {
            null
        } ?: return listOf(ChatStreamEvent.Error("Invalid response"))
        return decodeObject(obj, streaming = false)
    }

    private fun decodeObject(obj: JsonObject, streaming: Boolean): List<ChatStreamEvent> {
        errorMessage(obj)?.let { return listOf(ChatStreamEvent.Error(it)) }
        val out = ArrayList<ChatStreamEvent>(2)
        val choice = (obj["choices"] as? JsonArray)?.firstOrNull() as? JsonObject
        if (choice != null) {
            val part = if (streaming) choice.obj("delta") ?: choice.obj("message") else choice.obj("message") ?: choice.obj("delta")
            val content = part?.get("content").stringOrNull.orEmpty()
            val reasoning = (part?.get("reasoning_content") ?: part?.get("reasoning")).stringOrNull.orEmpty()
            if (content.isNotEmpty() || reasoning.isNotEmpty()) out.add(ChatStreamEvent.Delta(content, reasoning))
            choice["finish_reason"].stringOrNull?.let { out.add(ChatStreamEvent.Finish(it)) }
        }
        obj.obj("usage")?.let { out.add(ChatStreamEvent.Usage(it)) }
        if (out.isEmpty() && choice == null) out.add(ChatStreamEvent.Other(obj))
        return out
    }

    private fun errorMessage(obj: JsonObject): String? {
        val error = obj["error"]
        if (error != null && error !is JsonNull && !(error is JsonPrimitive && error.booleanOrNull == false)) {
            val msg = (error as? JsonObject)?.let { it.str("message") ?: it.str("content") ?: it.str("detail") }
                ?: error.stringOrNull
            return msg?.takeIf { it.isNotBlank() } ?: "Unknown error"
        }
        if (obj["choices"] == null && obj.containsKey("detail")) {
            return obj["detail"].stringOrNull ?: obj["detail"].toString()
        }
        return null
    }
}
