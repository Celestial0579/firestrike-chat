// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.chat

import io.github.celestial0579.owuiclient.data.api.arr
import io.github.celestial0579.owuiclient.data.api.obj
import io.github.celestial0579.owuiclient.data.api.str
import io.github.celestial0579.owuiclient.data.api.stringOrNull
import io.github.celestial0579.owuiclient.data.dto.FeedbackForm
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Message rating like the web app's `feedbackHandler` (ResponseMessage.svelte): the rating is
 * stored as `message.annotation` (+ `message.feedbackId`) in the chat and as a feedback entry
 * (`type: "rating"`) via the evaluations API.
 */
object MessageFeedback {

    /** Reason keys of RateComment.svelte (sent as `reason`). */
    val LIKE_REASONS: List<String> = listOf(
        "accurate_information",
        "followed_instructions_perfectly",
        "showcased_creativity",
        "positive_attitude",
        "attention_to_detail",
        "thorough_explanation",
        "other",
    )

    val DISLIKE_REASONS: List<String> = listOf(
        "dont_like_the_style",
        "too_verbose",
        "not_helpful",
        "not_factually_correct",
        "didnt_fully_follow_instructions",
        "refused_when_it_shouldnt_have",
        "being_lazy",
        "other",
    )

    fun annotation(raw: JsonObject): JsonObject? = raw.obj("annotation")

    /** 1, -1 or null. */
    fun rating(raw: JsonObject): Int? = intOf(annotation(raw)?.get("rating"))?.takeIf { it == 1 || it == -1 }

    fun reason(raw: JsonObject): String? = annotation(raw)?.str("reason")

    fun comment(raw: JsonObject): String? = annotation(raw)?.str("comment")

    /** The 1-10 rating of the comment form (`annotation.details.rating`). */
    fun detailRating(raw: JsonObject): Int? = intOf(annotation(raw)?.obj("details")?.get("rating"))

    /** Thumbs up (1) or down (-1): a changed rating clears reason and details. */
    fun withRating(old: JsonObject?, rating: Int): JsonObject {
        val map = LinkedHashMap<String, JsonElement>(old ?: JsonObject(emptyMap()))
        val previous = intOf(old?.get("rating"))
        map["rating"] = JsonPrimitive(rating)
        if (previous != rating) {
            map["reason"] = JsonNull
            map["details"] = JsonNull
        }
        return JsonObject(map)
    }

    /** Save of the comment form: reason, comment, tags and `details.rating` are merged in. */
    fun withDetails(old: JsonObject?, reason: String?, comment: String, detailRating: Int?): JsonObject {
        val map = LinkedHashMap<String, JsonElement>(old ?: JsonObject(emptyMap()))
        map["reason"] = if (reason != null) JsonPrimitive(reason) else JsonNull
        map["comment"] = JsonPrimitive(comment)
        map["tags"] = old?.arr("tags") ?: JsonArray(emptyList())
        map["details"] = buildJsonObject {
            put("rating", if (detailRating != null) JsonPrimitive(detailRating) else JsonNull)
        }
        return JsonObject(map)
    }

    /** Tags were generated for this rating already (the web app asks only once). */
    fun hasTags(annotation: JsonObject?): Boolean = annotation?.get("tags").let { it != null && it !is JsonNull }

    /** [annotation] with the generated [tags] (the web app's `annotation.tags`). */
    fun withTags(annotation: JsonObject, tags: List<String>): JsonObject =
        JsonObject(annotation + ("tags" to JsonArray(tags.map { JsonPrimitive(it) })))

    /**
     * Feedback entry for [messageId] with [annotation].
     * @param snapshot the chat as `GET /api/v1/chats/{id}` returned it (web app: `getChatById`).
     * @param baseModelId `info.base_model_id` of the rated model, if known.
     */
    fun form(
        tree: ChatTree,
        messageId: String,
        annotation: JsonObject,
        chatId: String,
        snapshot: JsonObject?,
        baseModelId: String?,
    ): FeedbackForm {
        val message = tree.messages[messageId]
        val modelId = message?.raw?.str("selectedModelId") ?: message?.model ?: ""
        val parent = message?.parentId?.let { tree.messages[it] }
        val siblingModels = if (parent != null && parent.childrenIds.size > 1) {
            parent.childrenIds
                .filter { it != messageId }
                .mapNotNull { id -> tree.messages[id]?.let { it.raw.str("selectedModelId") ?: it.model } }
        } else {
            null
        }
        val data = LinkedHashMap<String, JsonElement>(annotation)
        data["model_id"] = JsonPrimitive(modelId)
        if (siblingModels != null) data["sibling_model_ids"] = JsonArray(siblingModels.map { JsonPrimitive(it) })
        val meta = buildJsonObject {
            put("model_id", modelId)
            put("message_id", messageId)
            put("message_index", tree.branch(messageId).size)
            put("chat_id", chatId)
            put("base_models", buildJsonObject { put(modelId, if (baseModelId != null) JsonPrimitive(baseModelId) else JsonNull) })
        }
        return FeedbackForm(
            type = "rating",
            data = JsonObject(data),
            meta = meta,
            snapshot = snapshot?.let { chat -> buildJsonObject { put("chat", chat) } },
        )
    }

    private fun intOf(element: JsonElement?): Int? {
        val p = element as? JsonPrimitive ?: return null
        if (p is JsonNull) return null
        return (p.longOrNull ?: p.doubleOrNull?.toLong() ?: p.stringOrNull?.toLongOrNull())?.toInt()
    }
}
