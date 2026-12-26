// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * Body of `POST /api/v1/evaluations/feedback` and `POST /api/v1/evaluations/feedback/{id}`
 * (`FeedbackForm` in backend/open_webui/models/feedbacks.py: type, data, meta, snapshot).
 */
@Serializable
data class FeedbackForm(
    val type: String = "rating",
    /** `RatingData`: rating (1 / -1), model_id, sibling_model_ids, reason, comment, details, tags. */
    val data: JsonObject? = null,
    /** model_id, message_id, message_index, chat_id, base_models. */
    val meta: JsonObject? = null,
    /** `{"chat": <the chat as GET /api/v1/chats/{id} returns it>}`. */
    val snapshot: JsonObject? = null,
)

/** `FeedbackModel` answer of the feedback endpoints. */
@Serializable
data class FeedbackResponse(
    val id: String,
    @SerialName("user_id") val userId: String? = null,
    val version: Int? = null,
    val type: String? = null,
    val data: JsonObject? = null,
    val meta: JsonObject? = null,
    @SerialName("created_at") val createdAt: Long? = null,
    @SerialName("updated_at") val updatedAt: Long? = null,
)
