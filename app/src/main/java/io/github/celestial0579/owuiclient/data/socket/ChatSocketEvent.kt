// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.socket

import io.github.celestial0579.owuiclient.data.api.obj
import io.github.celestial0579.owuiclient.data.api.str
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * One `events` emit of Open WebUI (backend socket/main.py, `get_event_emitter` and
 * `get_event_call`): `{chat_id, message_id, data: {type, data}}`, plus `shared` / `user_id` for
 * copies sent to a chat room and `internal` for sub-agent events.
 *
 * [ack] is set when the server waits for an answer (`confirmation`, `input`, `execute`); it
 * must be called exactly once.
 */
class ChatSocketEvent(
    val chatId: String?,
    val messageId: String?,
    val type: String,
    val data: JsonElement?,
    val shared: Boolean = false,
    val isInternal: Boolean = false,
    val ack: ((JsonElement) -> Unit)? = null,
) {
    val dataObject: JsonObject? get() = data as? JsonObject

    override fun toString(): String = "ChatSocketEvent(type=$type, ack=${ack != null})"

    companion object {
        const val NAME = "events"

        /** Null when [payload] is not an event object with a type. */
        fun parse(payload: JsonElement?, ack: ((JsonElement) -> Unit)? = null): ChatSocketEvent? {
            val obj = payload as? JsonObject ?: return null
            val inner = obj.obj("data") ?: return null
            val type = inner.str("type") ?: return null
            return ChatSocketEvent(
                chatId = obj.str("chat_id"),
                messageId = obj.str("message_id"),
                type = type,
                data = inner["data"],
                shared = (obj["shared"] as? JsonPrimitive)?.booleanOrNull == true,
                isInternal = (obj["internal"] as? JsonPrimitive)?.booleanOrNull == true,
                ack = ack,
            )
        }
    }
}
