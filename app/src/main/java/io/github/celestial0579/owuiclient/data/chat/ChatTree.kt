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
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * One message of an Open WebUI chat history. [raw] keeps every field the server or the web UI
 * stored (sources, output, statusHistory, ...) so that saving never drops data.
 */
data class ChatMessage(
    val id: String,
    val parentId: String?,
    val childrenIds: List<String>,
    val role: String,
    val content: String,
    /** Assistant: answering model. User: the model the message was sent to. */
    val model: String? = null,
    val modelName: String? = null,
    /** Epoch seconds. */
    val timestamp: Long,
    val done: Boolean = true,
    val error: String? = null,
    val raw: JsonObject = EMPTY_OBJECT,
) {
    val isUser: Boolean get() = role == "user"

    companion object {
        /** Message parsed from a stored JSON object (keeps all unknown fields in [raw]). */
        fun copyFromRaw(obj: JsonObject): ChatMessage = ChatTree.messageFromJson(obj.str("id").orEmpty(), obj)
    }
    val isAssistant: Boolean get() = role == "assistant"

    override fun toString(): String = "ChatMessage(id=$id, role=$role, chars=${content.length})"

    fun toJson(): JsonObject = buildJsonObject {
        raw.forEach { (k, v) -> put(k, v) }
        put("id", id)
        put("parentId", parentId?.let { JsonPrimitive(it) } ?: JsonNull)
        put("childrenIds", JsonArray(childrenIds.map { JsonPrimitive(it) }))
        put("role", role)
        put("content", content)
        put("timestamp", timestamp)
        if (isUser) {
            if (model != null && raw["models"] == null) put("models", JsonArray(listOf(JsonPrimitive(model))))
        } else {
            model?.let { put("model", it) }
            modelName?.let { put("modelName", it) }
            if (raw["modelIdx"] == null) put("modelIdx", 0)
            put("done", done)
        }
        if (error != null) put("error", buildJsonObject { put("content", error) })
    }
}

/** Immutable message tree with Open WebUI semantics (parentId / childrenIds / currentId). */
data class ChatTree(
    val messages: Map<String, ChatMessage> = emptyMap(),
    val currentId: String? = null,
) {
    /** Messages from the root to [leafId] (inclusive). */
    fun branch(leafId: String? = currentId): List<ChatMessage> {
        val out = ArrayList<ChatMessage>()
        val seen = HashSet<String>()
        var id = leafId
        while (id != null && seen.add(id)) {
            val m = messages[id] ?: break
            out.add(m)
            id = m.parentId
        }
        out.reverse()
        return out
    }

    /** Add [message] below its parent, link the parent and make it the current message. */
    fun add(message: ChatMessage): ChatTree {
        val updated = LinkedHashMap(messages)
        val parentId = message.parentId
        if (parentId != null) {
            val parent = updated[parentId]
            if (parent != null && message.id !in parent.childrenIds) {
                updated[parentId] = parent.copy(childrenIds = parent.childrenIds + message.id)
            }
        }
        updated[message.id] = message
        return ChatTree(updated, message.id)
    }

    fun update(id: String, transform: (ChatMessage) -> ChatMessage): ChatTree {
        val m = messages[id] ?: return this
        return copy(messages = LinkedHashMap(messages).apply { put(id, transform(m)) })
    }

    fun toHistoryJson(): JsonObject = buildJsonObject {
        put("messages", JsonObject(messages.mapValues { it.value.toJson() }))
        put("currentId", currentId?.let { JsonPrimitive(it) } ?: JsonNull)
    }

    /** OpenAI-style `messages` for a completion that answers [upToId]. Failed/empty replies are skipped. */
    fun completionMessages(upToId: String): List<JsonObject> =
        branch(upToId)
            .filter { (it.isUser || it.isAssistant || it.role == "system") && it.error == null && it.content.isNotBlank() }
            .map { m ->
                buildJsonObject {
                    put("role", m.role)
                    put("content", m.content)
                }
            }

    companion object {
        fun fromHistory(history: JsonObject?): ChatTree {
            val msgs = history?.obj("messages") ?: return ChatTree()
            val parsed = LinkedHashMap<String, ChatMessage>()
            for ((key, value) in msgs) {
                val obj = value as? JsonObject ?: continue
                val m = messageFromJson(key, obj)
                parsed[m.id] = m
            }
            val current = history?.str("currentId")?.takeIf { it in parsed }
                ?: parsed.values.maxByOrNull { it.timestamp }?.id
            return ChatTree(parsed, current)
        }

        fun messageFromJson(key: String, obj: JsonObject): ChatMessage {
            val content = contentText(obj["content"]).ifBlank { outputTextOf(obj) }
            return ChatMessage(
                id = obj.str("id") ?: key,
                parentId = obj.str("parentId"),
                childrenIds = obj.arr("childrenIds")?.mapNotNull { it.stringOrNull }.orEmpty(),
                role = obj.str("role") ?: "assistant",
                content = content,
                model = obj.str("model") ?: obj.arr("models")?.firstOrNull().stringOrNull,
                modelName = obj.str("modelName"),
                timestamp = (obj["timestamp"] as? JsonPrimitive)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() } ?: 0L,
                done = (obj["done"] as? JsonPrimitive)?.booleanOrNull ?: true,
                error = errorText(obj["error"], content),
                raw = obj,
            )
        }

        private fun contentText(element: JsonElement?): String = when (element) {
            is JsonArray -> element.mapNotNull { (it as? JsonObject)?.str("text") }.joinToString("\n")
            else -> element.stringOrNull.orEmpty()
        }

        /** Text of Open WebUI `output` items (`[{type:"message", content:[{type:"output_text", text}]}]`). */
        private fun outputTextOf(obj: JsonObject): String {
            val output = obj.arr("output") ?: return ""
            return outputText(output)
        }

        /** Answer text of `output` items (the web app's getOutputText: non-blank message items joined by "\n"). */
        fun outputText(output: JsonArray): String =
            output.mapNotNull { it as? JsonObject }
                .filter { (it.str("type") ?: "message") == "message" }
                .map { item -> item.arr("content")?.mapNotNull { (it as? JsonObject)?.str("text") }.orEmpty().joinToString("") }
                .filter { it.isNotBlank() }
                .joinToString("\n")

        private fun errorText(element: JsonElement?, content: String): String? = when (element) {
            null, JsonNull -> null
            is JsonObject -> element.str("content") ?: element.str("message") ?: "Error"
            is JsonPrimitive -> when {
                element.booleanOrNull == true -> content.ifBlank { "Error" }
                element.booleanOrNull == false -> null
                else -> element.stringOrNull
            }
            else -> "Error"
        }

    }
}

private val EMPTY_OBJECT = JsonObject(emptyMap())
