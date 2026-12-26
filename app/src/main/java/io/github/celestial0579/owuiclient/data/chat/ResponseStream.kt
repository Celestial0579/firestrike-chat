// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.chat

import io.github.celestial0579.owuiclient.data.api.arr
import io.github.celestial0579.owuiclient.data.api.obj
import io.github.celestial0579.owuiclient.data.api.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/**
 * Applies one streamed Responses event (`response:completion` socket event of Open WebUI 0.14:
 * `response.output_text.delta`, `response.output_item.added`/`.done`, `response.completed`, ...)
 * to the message's `output` items, like the web app's applyResponseStreamEvent
 * (src/lib/components/chat/Messages/structuredOutput.ts, 0.14.3). The final `chat:completion`
 * with `done` still carries the whole output and stays the truth.
 */
object ResponseStream {

    /** True for event data this object handles (`type` starting with `response.`). */
    fun isResponseEvent(data: JsonObject?): Boolean = data?.str("type")?.startsWith("response.") == true

    fun apply(output: JsonArray, event: JsonObject): JsonArray {
        val type = event.str("type").orEmpty()
        if (!type.startsWith("response.")) return output

        if (type == "response.completed") {
            val items = event.obj("response")?.arr("output")
            if (items.isNullOrEmpty()) return output
            val next = output.toMutableList()
            for (item in items) {
                val obj = item as? JsonObject ?: continue
                val index = findItem(next, obj)
                if (index >= 0) next[index] = obj else next.add(obj)
            }
            return JsonArray(next)
        }

        val next = output.toMutableList()
        val itemId = event.str("item_id")
        val byId = if (itemId != null) {
            next.indexOfFirst { (it as? JsonObject)?.let { o -> o.str("id") == itemId || o.str("call_id") == itemId } == true }
        } else {
            -1
        }
        val outputIndex = if (byId >= 0) byId else (event.int("output_index") ?: (output.size - 1).coerceAtLeast(0))

        if (type == "response.output_item.added" || type == "response.output_item.done") {
            val item = event.obj("item") ?: return output
            val existing = findItem(next, item)
            when {
                existing >= 0 -> {
                    next[existing] = item
                }
                outputIndex < next.size -> {
                    if (type == "response.output_item.added") {
                        next.add(outputIndex, item)
                    } else {
                        next[outputIndex] = item
                    }
                }
                else -> next.add(item)
            }
            return JsonArray(next)
        }

        val updates = type == "response.content_part.added" || type == "response.reasoning_summary_part.added" ||
            type.endsWith(".delta") || type.endsWith(".done")
        if (!updates || outputIndex < 0) return output

        val fallbackType = when {
            type.contains("reasoning") -> "reasoning"
            type.contains("function_call") -> "function_call"
            else -> "message"
        }
        while (next.size <= outputIndex) {
            next.add(
                if (next.size == outputIndex) newItem(itemId, fallbackType) else newItem(null, "message"),
            )
        }
        val item = LinkedHashMap<String, JsonElement>(next[outputIndex] as? JsonObject ?: JsonObject(emptyMap()))

        when {
            type == "response.content_part.added" -> {
                val part = event.obj("part")
                if (item.strOf("type") != "reasoning" && part != null) {
                    val parts = item.parts("content")
                    setPart(parts, event.int("content_index") ?: parts.size, part)
                    item["content"] = JsonArray(parts)
                }
            }
            type == "response.reasoning_summary_part.added" -> {
                val part = event.obj("part")
                if (part != null) {
                    val parts = item.parts("summary")
                    setPart(parts, event.int("summary_index") ?: parts.size, part, SUMMARY_PART)
                    item["summary"] = JsonArray(parts)
                }
            }
            type.endsWith(".delta") -> {
                val deltaType = type.split('.').getOrNull(1).orEmpty()
                val delta = event["delta"]
                when {
                    deltaType == "function_call_arguments" -> item["arguments"] = appendDelta(item["arguments"], delta)
                    deltaType == "reasoning_summary_text" -> {
                        val parts = item.parts("summary")
                        val index = event.int("summary_index") ?: 0
                        val part = ensurePart(parts, index, SUMMARY_PART)
                        parts[index] = JsonObject(part + ("text" to appendDelta(part["text"], delta)))
                        item["summary"] = JsonArray(parts)
                    }
                    item.strOf("type") == "open_webui:code_interpreter" ->
                        item["code"] = JsonPrimitive(item.strOf("code").orEmpty() + ((delta as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()))
                    else -> {
                        val key = if (deltaType == "output_text" || deltaType == "reasoning_text") "text" else deltaType
                        val parts = item.parts("content")
                        val index = event.int("content_index") ?: 0
                        val part = ensurePart(parts, index, TEXT_PART)
                        parts[index] = JsonObject(part + (key to appendDelta(part[key], delta)))
                        item["content"] = JsonArray(parts)
                    }
                }
            }
            type.endsWith(".done") -> {
                val typeName = type.split('.').getOrNull(1).orEmpty()
                val part = event.obj("part")
                if (typeName == "content_part" && part != null) {
                    val parts = item.parts("content")
                    setPart(parts, event.int("content_index") ?: (parts.size - 1).coerceAtLeast(0), part)
                    item["content"] = JsonArray(parts)
                } else if (typeName == "function_call_arguments" && event.containsKey("arguments")) {
                    item["arguments"] = event["arguments"] ?: JsonNull
                } else if ((typeName == "output_text" || typeName == "text" || typeName == "reasoning_text") && event.containsKey("text")) {
                    val parts = item.parts("content")
                    val index = event.int("content_index") ?: 0
                    val old = ensurePart(parts, index, TEXT_PART)
                    parts[index] = JsonObject(old + ("text" to (event["text"] ?: JsonNull)))
                    item["content"] = JsonArray(parts)
                }
            }
        }
        next[outputIndex] = JsonObject(item)
        return JsonArray(next)
    }

    private val TEXT_PART = buildJsonObject {
        put("type", "output_text")
        put("text", "")
    }
    private val SUMMARY_PART = buildJsonObject {
        put("type", "summary_text")
        put("text", "")
    }

    private fun newItem(id: String?, type: String): JsonObject = buildJsonObject {
        if (id != null) put("id", id)
        put("type", type)
        put("status", "in_progress")
        put("role", "assistant")
        put("content", JsonArray(emptyList()))
    }

    private fun findItem(items: List<JsonElement>, item: JsonObject): Int {
        val id = item.str("id")
        val callId = item.str("call_id")
        return items.indexOfFirst { existing ->
            val o = existing as? JsonObject ?: return@indexOfFirst false
            (!id.isNullOrEmpty() && o.str("id") == id) ||
                (!callId.isNullOrEmpty() && o.str("type") == item.strOf("type") && o.str("call_id") == callId)
        }
    }

    private fun Map<String, JsonElement>.strOf(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun Map<String, JsonElement>.parts(key: String): MutableList<JsonElement> =
        (this[key] as? JsonArray)?.toMutableList() ?: mutableListOf()

    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull

    private fun ensurePart(parts: MutableList<JsonElement>, index: Int, fallback: JsonObject): JsonObject {
        while (parts.size <= index) parts.add(fallback)
        return parts[index] as? JsonObject ?: fallback
    }

    private fun setPart(parts: MutableList<JsonElement>, index: Int, part: JsonObject, fallback: JsonObject = TEXT_PART) {
        if (index < 0) return
        ensurePart(parts, index, fallback)
        parts[index] = part
    }

    /** Strings are joined, objects merged, otherwise the delta wins (web appendDelta). */
    private fun appendDelta(current: JsonElement?, delta: JsonElement?): JsonElement {
        val c = current as? JsonPrimitive
        val d = delta as? JsonPrimitive
        if ((c != null && c.isString) || (d != null && d.isString)) {
            val left = if (c == null || c is JsonNull) "" else c.content
            val right = if (d == null || d is JsonNull) "" else d.content
            return JsonPrimitive(left + right)
        }
        if (current is JsonObject && delta is JsonObject) return JsonObject(current + delta)
        return delta?.takeIf { it !is JsonNull } ?: current?.takeIf { it !is JsonNull } ?: JsonPrimitive("")
    }
}
