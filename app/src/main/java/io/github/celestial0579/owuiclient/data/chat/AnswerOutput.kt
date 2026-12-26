// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.chat

import io.github.celestial0579.owuiclient.data.api.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Collects one streamed answer (direct mode) and turns it into what Open WebUI 0.14 stores:
 * `content` with the answer text and, when the model reasoned, `output` items
 * (`reasoning` + `message`, the shape the server's middleware writes in socket mode), so the
 * web app shows "Thought for N seconds" for chats written by this app as well.
 *
 * Reasoning arrives as `delta.reasoning_content` (the server converts Ollama `thinking` and
 * Responses reasoning to it) or as `<think>` tags inside the content; both are handled.
 *
 * Continuing an answer ([baseContent] not empty) appends to the existing text; an existing
 * `output` gets the new text appended to its last `message` item.
 *
 * @param nowMs wall clock in epoch milliseconds (injectable for tests).
 */
class AnswerOutput(
    private val baseContent: String = "",
    private val baseOutput: JsonArray? = null,
    private val idSeed: String,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    private val appended = StringBuilder()
    private val reasoning = StringBuilder()
    private var reasoningStartMs = 0L
    private var reasoningEndMs = 0L
    private var inlineEndMs = 0L

    val continuing: Boolean get() = baseContent.isNotEmpty()

    fun onReasoning(text: String) {
        if (text.isEmpty()) return
        if (reasoningStartMs == 0L) reasoningStartMs = nowMs()
        reasoning.append(text)
    }

    fun onContent(text: String) {
        if (text.isEmpty()) return
        val now = nowMs()
        if (reasoning.isNotEmpty() && reasoningEndMs == 0L) reasoningEndMs = now
        // Inline <think> tags: the reasoning starts with the first content chunk.
        if (!continuing && appended.isEmpty() && reasoningStartMs == 0L) reasoningStartMs = now
        appended.append(text)
        if (inlineEndMs == 0L && !continuing && reasoning.isEmpty()) {
            val split = splitInline(appended.toString())
            if (split != null && split.closed) inlineEndMs = now
        }
    }

    /** Raw text as streamed (with inline reasoning tags), for display while streaming. */
    val streamedContent: String get() = baseContent + appended.toString()

    /** `content` to store: the answer without inline reasoning tags. */
    fun finalContent(): String {
        if (continuing) return streamedContent
        val split = if (reasoning.isEmpty()) splitInline(appended.toString()) else null
        return split?.answer ?: appended.toString()
    }

    /** `output` to store or show, or null when the answer needs none (no reasoning, no base output). */
    fun output(done: Boolean): JsonArray? {
        if (continuing) {
            val base = baseOutput ?: return null
            return appendToLastMessage(base, appended.toString(), done)
        }
        val inline = if (reasoning.isEmpty()) splitInline(appended.toString()) else null
        val reasoningText: String
        val answer: String
        val startTag: String
        val endTag: String
        val attributeType: String?
        val reasoningDone: Boolean
        val endMs: Long
        if (reasoning.isNotEmpty()) {
            reasoningText = reasoning.toString()
            answer = appended.toString()
            startTag = "<think>"
            endTag = "</think>"
            attributeType = "reasoning_content"
            reasoningDone = done || reasoningEndMs != 0L
            endMs = if (reasoningEndMs != 0L) reasoningEndMs else nowMs()
        } else if (inline != null) {
            reasoningText = inline.reasoning
            answer = inline.answer
            startTag = "<" + inline.tag + ">"
            endTag = "</" + inline.tag + ">"
            attributeType = null
            reasoningDone = done || inline.closed
            endMs = if (inlineEndMs != 0L) inlineEndMs else nowMs()
        } else {
            return null
        }
        val startMs = if (reasoningStartMs != 0L) reasoningStartMs else endMs
        val durationSeconds = ((endMs - startMs).coerceAtLeast(0L)) / 1000L
        return buildJsonArray {
            add(
                buildJsonObject {
                    put("type", "reasoning")
                    put("id", "r_" + idSeed)
                    put("status", if (reasoningDone) "completed" else "in_progress")
                    put("start_tag", startTag)
                    put("end_tag", endTag)
                    put("attributes", if (attributeType != null) buildJsonObject { put("type", attributeType) } else JsonObject(emptyMap()))
                    put("content", textParts(reasoningText.trim()))
                    put("summary", JsonNull)
                    put("started_at", startMs / 1000.0)
                    if (reasoningDone) {
                        put("ended_at", endMs / 1000.0)
                        put("duration", durationSeconds)
                    }
                },
            )
            if (answer.isNotEmpty() || done) add(messageItem("msg_" + idSeed, answer.trimStart(), done))
        }
    }

    /** Raw message fields after this answer: [raw] plus `output` (when needed). */
    fun applyTo(raw: JsonObject, done: Boolean): JsonObject {
        val output = output(done) ?: return raw
        val map = LinkedHashMap<String, JsonElement>(raw)
        map["output"] = output
        return JsonObject(map)
    }

    data class InlineSplit(val tag: String, val reasoning: String, val answer: String, val closed: Boolean)

    companion object {
        /** `<think>...</think>` (or another reasoning tag) at the very start of [text]. */
        fun splitInline(text: String): InlineSplit? {
            val start = text.indexOfFirst { !it.isWhitespace() }
            if (start < 0 || text[start] != '<') return null
            for (tag in MessageDetails.REASONING_TAGS) {
                val open = "<$tag>"
                if (!text.startsWith(open, start)) continue
                val bodyStart = start + open.length
                val close = text.indexOf("</$tag>", bodyStart)
                return if (close < 0) {
                    InlineSplit(tag, text.substring(bodyStart).trim(), "", closed = false)
                } else {
                    InlineSplit(tag, text.substring(bodyStart, close).trim(), text.substring(close + tag.length + 3).trimStart(), closed = true)
                }
            }
            return null
        }

        fun textParts(text: String): JsonArray = buildJsonArray {
            add(
                buildJsonObject {
                    put("type", "output_text")
                    put("text", text)
                },
            )
        }

        fun messageItem(id: String, text: String, done: Boolean): JsonObject = buildJsonObject {
            put("type", "message")
            put("id", id)
            put("status", if (done) "completed" else "in_progress")
            put("role", "assistant")
            put("content", textParts(text))
        }

        /** [output] with [text] appended to the last `output_text` part of its last `message` item. */
        fun appendToLastMessage(output: JsonArray, text: String, done: Boolean): JsonArray {
            if (text.isEmpty()) return output
            val items = output.toMutableList()
            val index = items.indexOfLast { (it as? JsonObject)?.str("type") == "message" }
            if (index < 0) {
                items.add(messageItem("msg_continued", text, done))
                return JsonArray(items)
            }
            val item = items[index] as JsonObject
            val parts = (item["content"] as? JsonArray)?.toMutableList() ?: mutableListOf()
            val partIndex = parts.indexOfLast { (it as? JsonObject)?.str("type") == "output_text" }
            if (partIndex < 0) {
                parts.add(buildJsonObject { put("type", "output_text"); put("text", text) })
            } else {
                val part = parts[partIndex] as JsonObject
                val newPart = LinkedHashMap<String, JsonElement>(part)
                newPart["text"] = JsonPrimitive(part.str("text").orEmpty() + text)
                parts[partIndex] = JsonObject(newPart)
            }
            val newItem = LinkedHashMap<String, JsonElement>(item)
            newItem["content"] = JsonArray(parts)
            if (done) newItem["status"] = JsonPrimitive("completed")
            items[index] = JsonObject(newItem)
            return JsonArray(items)
        }
    }
}
