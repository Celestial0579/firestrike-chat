// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.chat

import io.github.celestial0579.owuiclient.data.api.arr
import io.github.celestial0579.owuiclient.data.api.str
import io.github.celestial0579.owuiclient.data.api.stringOrNull
import io.github.celestial0579.owuiclient.data.dto.ServerConfig
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Answer of `POST /api/chat/completions` in server-managed mode. */
data class LiveStart(
    /** Id of the chat the server answers in (new chats: created by the server). */
    val chatId: String?,
    val runIds: List<String>,
    /** Error text when the server refused to start. */
    val error: String?,
)

/**
 * Request body for server-managed answers, like the web app's sendMessageSocket (Chat.svelte,
 * Open WebUI 0.14.3). The server stores the user message and the answer itself and rebuilds the
 * history from the stored chat, so `messages` is left out:
 * - `user_message`: the full user message; `parent_id`: its parent (null and no `chat_id`
 *   means "new chat", the server then creates the chat and returns its id);
 * - `id`: the new answer's id (`assistant_message_id` too when an answer is continued);
 * - `session_id`: the socket session the events go to;
 * - `files`, `tool_ids`, `features` as in direct mode, but without forcing prompt-based
 *   function calling: tools use the model's native function calling;
 * - `background_tasks`: title and tags like the web app's defaults (follow-ups are not shown).
 */
object LivePayload {

    fun completionBody(
        user: ChatMessage,
        assistantId: String,
        chatId: String?,
        model: String,
        sessionId: String,
        extras: JsonObject,
        voice: Boolean,
        continuing: Boolean,
    ): JsonObject = buildJsonObject {
        put("model", model)
        put("stream", true)
        if (chatId != null) put("chat_id", chatId)
        put("parent_id", user.parentId?.let { JsonPrimitive(it) } ?: JsonNull)
        put("user_message", user.toJson())
        put("id", assistantId)
        if (continuing) put("assistant_message_id", assistantId)
        put("session_id", sessionId)
        extras.forEach { (key, value) -> if (key != "features" && key != "params") put(key, value) }
        val features = LinkedHashMap<String, JsonElement>()
        (extras["features"] as? JsonObject)?.let { features.putAll(it) }
        if (voice) features["voice"] = JsonPrimitive(true)
        if (features.isNotEmpty()) put("features", JsonObject(features))
        put(
            "background_tasks",
            buildJsonObject {
                put("title_generation", true)
                put("tags_generation", true)
                put("follow_up_generation", false)
            },
        )
    }

    fun parseStart(answer: JsonObject): LiveStart {
        val error = answer["error"]?.let { e ->
            when (e) {
                is JsonObject -> e.str("content") ?: e.str("message") ?: e.str("detail")
                JsonNull -> null
                else -> e.stringOrNull?.takeIf { it.isNotBlank() && it != "false" }
            }
        } ?: answer.str("detail")
        val runIds = answer.arr("run_ids")?.mapNotNull { it.stringOrNull }
            ?: listOfNotNull(answer.str("run_id"), answer.str("task_id"))
        return LiveStart(chatId = answer.str("chat_id")?.takeIf { it.isNotBlank() }, runIds = runIds, error = error)
    }
}

/** What the connected server offers beyond the direct API. */
object ServerFeatures {
    /** Oldest server whose chat completion API this app's server-managed mode follows. */
    private val MIN_LIVE_VERSION = listOf(0, 14, 0)

    /**
     * Server-managed mode needs the WebSocket transport (`features.enable_websocket`, public in
     * `/api/config`) and Open WebUI 0.14 or newer.
     */
    fun supportsServerManaged(config: ServerConfig): Boolean =
        config.features?.enableWebsocket != false && versionAtLeast(config.version, MIN_LIVE_VERSION)

    /** `"0.14.3"` (also `"v0.14.3"`, `"0.14.3-dev"`) compared numerically with [minimum]. */
    fun versionAtLeast(version: String?, minimum: List<Int>): Boolean {
        val parts = version?.trim()?.removePrefix("v")?.split('.', '-', '+')
            ?.map { part -> part.takeWhile { it.isDigit() } }
            ?.takeWhile { it.isNotEmpty() }
            ?.mapNotNull { it.toIntOrNull() }
            .orEmpty()
        if (parts.isEmpty()) return false
        for (i in minimum.indices) {
            val have = parts.getOrElse(i) { 0 }
            if (have != minimum[i]) return have > minimum[i]
        }
        return true
    }
}
