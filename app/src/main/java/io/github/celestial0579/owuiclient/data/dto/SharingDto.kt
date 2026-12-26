// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** User of `GET /api/v1/users/search` and `GET /api/v1/users/{id}/info` (UserInfoResponse, only the shown parts). */
@Serializable
data class UserInfoDto(
    val id: String,
    val name: String = "",
    val email: String? = null,
)

/** `GET /api/v1/users/search?query=...&page=N` (UserInfoListResponse, 30 per page). */
@Serializable
data class UserSearchPage(
    val users: List<UserInfoDto> = emptyList(),
    val total: Int? = null,
)

/** Group of `GET /api/v1/groups/?share=true` and `GET /api/v1/groups/id/{id}/info`. */
@Serializable
data class GroupDto(
    val id: String,
    val name: String = "",
    val description: String? = null,
    @SerialName("member_count") val memberCount: Int? = null,
)

/** `GET /api/v1/chats/share/{share_id}`: only `chat.share_mode` is read. */
@Serializable
data class SharedChatDto(
    val id: String? = null,
    val chat: JsonObject? = null,
)
