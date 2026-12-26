// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.chat

import io.github.celestial0579.owuiclient.data.api.arr
import io.github.celestial0579.owuiclient.data.api.obj
import io.github.celestial0579.owuiclient.data.api.str
import io.github.celestial0579.owuiclient.data.api.stringOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Applies server-managed chat events (socket `events`) to a message, like the web app's
 * chatEventHandler and chatCompletionEventHandler (Chat.svelte, Open WebUI 0.14.3):
 * - `chat:completion` / `response:completion`: `output` (and the text from it), streamed
 *   `choices` deltas or full `content`, `sources`, `selected_model_id`, `usage`, `error`, `done`;
 * - `status`: appended to `statusHistory`;
 * - `chat:message:delta` / `message`: text appended; `chat:message` / `replace`: text replaced;
 * - `chat:message:files` / `files`: generated images and other files; `chat:message:embeds`;
 * - `source` / `citation`: sources, or `code_executions` for code interpreter runs;
 * - `chat:message:error`, `chat:message:follow_ups`, `chat:runs:cancel`.
 * Chat-level events (title, tags, reloads, confirmations) are handled by the caller.
 */
object LiveMessage {
    val COMPLETION_TYPES: Set<String> = setOf("chat:completion", "response:completion")

    /** Events the server waits an answer for (they carry an ack). */
    val INTERACTION_TYPES: Set<String> = setOf("confirmation", "input", "execute")

    /** Events that change one message (see [apply]). */
    val MESSAGE_TYPES: Set<String> = COMPLETION_TYPES + setOf(
        "status",
        "chat:message:delta", "message",
        "chat:message", "replace",
        "chat:message:files", "files",
        "chat:message:embeds", "embeds",
        "chat:message:error",
        "chat:message:follow_ups",
        "source", "citation",
        "chat:runs:cancel",
    )

    /** `sequence` of a completion event, used to skip repeated events. */
    fun sequence(data: JsonElement?): Long? {
        val p = (data as? JsonObject)?.get("sequence") as? JsonPrimitive ?: return null
        if (p is JsonNull || p.isString) return null
        return p.longOrNull ?: p.doubleOrNull?.toLong()
    }

    /** True when the event ends the answer (done, error or cancelled). */
    fun isFinal(type: String, data: JsonElement?): Boolean {
        val obj = data as? JsonObject
        return when (type) {
            in COMPLETION_TYPES -> obj?.bool("done") == true || hasError(obj?.get("error"))
            "chat:message:error", "chat:runs:cancel" -> true
            else -> false
        }
    }

    /** [message] after the event; unchanged for types that do not concern a message. */
    fun apply(message: ChatMessage, type: String, data: JsonElement?): ChatMessage {
        val obj = data as? JsonObject
        return when (type) {
            in COMPLETION_TYPES -> when {
                obj == null -> message
                ResponseStream.isResponseEvent(obj) -> responseEvent(message, obj)
                else -> completion(message, obj)
            }
            "status" -> if (obj == null) message else withRaw(message, "statusHistory", JsonArray(message.raw.arr("statusHistory").orEmpty() + obj))
            "chat:message:delta", "message" -> {
                val text = obj?.str("content").orEmpty()
                if (text.isEmpty()) message else message.copy(content = message.content + text)
            }
            "chat:message", "replace" -> obj?.str("content")?.let { message.copy(content = it) } ?: message
            "chat:message:files", "files" -> (obj?.get("files") as? JsonArray)?.let { withRaw(message, "files", it) } ?: message
            "chat:message:embeds", "embeds" -> (obj?.get("embeds") as? JsonArray)?.let { withRaw(message, "embeds", it) } ?: message
            "chat:message:follow_ups" -> (obj?.get("follow_ups") as? JsonArray)?.let { withRaw(message, "followUps", it) } ?: message
            "chat:message:error" -> message.copy(done = true, error = errorText(obj?.get("error")) ?: errorText(obj) ?: GENERIC_ERROR)
            "source", "citation" -> if (obj == null) message else source(message, obj)
            "chat:runs:cancel" -> {
                val output = obj?.get("output") as? JsonArray
                val updated = if (output != null) withOutput(message, output) else message
                updated.copy(done = true)
            }
            else -> message
        }
    }

    /**
     * Streamed Responses event (`response:completion`, 0.14): updates `output`; text deltas are
     * appended to the content, and a finished item sets the content from the output (web app's
     * responseCompletionEventHandler). Skipped once the answer is done (the final output wins).
     */
    private fun responseEvent(message: ChatMessage, data: JsonObject): ChatMessage {
        if (message.done) return message
        val output = ResponseStream.apply(message.raw.arr("output") ?: JsonArray(emptyList()), data)
        val type = data.str("type").orEmpty()
        val content = when {
            type == "response.output_text.delta" -> {
                val delta = (data["delta"] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
                if (message.content.isEmpty() && delta == "\n") message.content else message.content + delta
            }
            type == "response.completed" || type.endsWith(".done") -> ChatTree.outputText(output).ifEmpty { message.content }
            else -> message.content
        }
        return message.copy(content = content, raw = JsonObject(message.raw + ("output" to output)))
    }

    private fun completion(message: ChatMessage, data: JsonObject): ChatMessage {
        var m = message
        val output = data["output"] as? JsonArray
        val choices = data["choices"] as? JsonArray
        val content = data["content"]
        when {
            output != null -> m = withOutput(m, output)
            choices != null -> {
                val choice = choices.firstOrNull() as? JsonObject
                val delta = (choice?.obj("delta") ?: choice?.obj("message"))?.str("content").orEmpty()
                if (delta.isNotEmpty()) m = m.copy(content = m.content + delta)
            }
            content != null && content !is JsonNull -> m = m.copy(content = content.stringOrNull.orEmpty())
        }
        val sources = data["sources"] as? JsonArray
        if (sources != null && m.raw["sources"] == null) m = withRaw(m, "sources", sources)
        data.str("selected_model_id")?.let { m = withRaw(m, "selectedModelId", JsonPrimitive(it)) }
        (data["usage"] as? JsonObject)?.let { m = withRaw(m, "usage", it) }
        val error = data["error"]
        if (hasError(error)) {
            m = m.copy(done = true, error = errorText(error) ?: GENERIC_ERROR)
        }
        if (data.bool("done") == true) m = m.copy(done = true)
        return m
    }

    /** Code interpreter runs go to `code_executions` (upsert by id), everything else to `sources`. */
    private fun source(message: ChatMessage, data: JsonObject): ChatMessage {
        if (data.str("type") == "code_execution") {
            val id = data.str("id")
            val list = message.raw.arr("code_executions").orEmpty().toMutableList()
            val index = if (id == null) -1 else list.indexOfFirst { (it as? JsonObject)?.str("id") == id }
            if (index >= 0) {
                val old = list[index] as JsonObject
                list[index] = JsonObject(old + data)
            } else {
                list.add(data)
            }
            return withRaw(message, "code_executions", JsonArray(list))
        }
        return withRaw(message, "sources", JsonArray(message.raw.arr("sources").orEmpty() + data))
    }

    private fun withOutput(message: ChatMessage, output: JsonArray): ChatMessage =
        withRaw(message, "output", output).copy(content = ChatTree.outputText(output))

    private fun withRaw(message: ChatMessage, key: String, value: JsonElement): ChatMessage =
        message.copy(raw = JsonObject(message.raw + (key to value)))

    private fun hasError(element: JsonElement?): Boolean = when (element) {
        null, JsonNull -> false
        is JsonPrimitive -> element.booleanOrNull != false && element.stringOrNull?.isNotBlank() != false
        else -> true
    }

    private fun errorText(element: JsonElement?): String? = when (element) {
        null, JsonNull -> null
        is JsonObject -> element.str("content") ?: element.str("message") ?: element.str("detail")
        is JsonPrimitive -> element.stringOrNull?.takeIf { it.isNotBlank() && element.booleanOrNull == null }
        else -> null
    }

    private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull

    private const val GENERIC_ERROR = "Error"
}
