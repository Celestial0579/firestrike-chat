// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** Item of `GET /api/v1/chats/?page=N`, `GET /api/v1/chats/pinned` and the search (ChatTitleIdResponse). */
@Serializable
data class ChatListItem(
    val id: String,
    val title: String? = null,
    @SerialName("updated_at") val updatedAt: Double? = null,
    @SerialName("created_at") val createdAt: Double? = null,
    val archived: Boolean? = null,
    val pinned: Boolean? = null,
    /** When the user last read the chat (0.14+); 0 after "mark as unread", null on older servers. */
    @SerialName("last_read_at") val lastReadAt: Double? = null,
    /** Matching text of a search hit, when the server sends it with the list. */
    val snippet: String? = null,
)

/** `GET /api/v1/chats/{id}`, `POST /api/v1/chats/new`, `POST /api/v1/chats/{id}`. */
@Serializable
data class ChatResponse(
    val id: String,
    val title: String? = null,
    val chat: JsonObject? = null,
    @SerialName("updated_at") val updatedAt: Double? = null,
    @SerialName("created_at") val createdAt: Double? = null,
    val pinned: Boolean? = null,
    val archived: Boolean? = null,
    @SerialName("folder_id") val folderId: String? = null,
)
