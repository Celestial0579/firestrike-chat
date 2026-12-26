// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * Item of `GET /api/v1/folders/` (FolderNameIdResponse) and the answer of
 * `POST /api/v1/folders/` (FolderModel). Shared folders of other users carry [ownerName].
 */
@Serializable
data class FolderDto(
    val id: String,
    val name: String = "",
    @SerialName("parent_id") val parentId: String? = null,
    @SerialName("user_id") val userId: String? = null,
    @SerialName("is_expanded") val isExpanded: Boolean = false,
    /** Set only on folders shared with or by the user. */
    @SerialName("owner_name") val ownerName: String? = null,
    /** Missing on older servers; treat null as "may write". */
    @SerialName("write_access") val writeAccess: Boolean? = null,
    @SerialName("updated_at") val updatedAt: Double? = null,
    @SerialName("created_at") val createdAt: Double? = null,
)

/**
 * `GET /api/v1/folders/{id}` (FolderResponse) and the answer of `POST /api/v1/folders/{id}/access/update`.
 * [data] holds the folder settings of the web app's folder modal (`system_prompt`, `files`,
 * `description`, `model_ids`, `share_mode`, ...) and stays raw so that nothing gets lost.
 */
@Serializable
data class FolderDetails(
    val id: String,
    val name: String = "",
    @SerialName("parent_id") val parentId: String? = null,
    @SerialName("user_id") val userId: String? = null,
    val data: JsonObject? = null,
    @SerialName("access_grants") val accessGrants: List<AccessGrantDto> = emptyList(),
    /** Missing in the access update answer; treat null as "may write". */
    @SerialName("write_access") val writeAccess: Boolean? = null,
)

/** Chat row of `GET /api/v1/folders/{id}/shared/chats?page=N`. */
@Serializable
data class FolderChatItem(
    val id: String,
    val title: String? = null,
    @SerialName("updated_at") val updatedAt: Double? = null,
    @SerialName("created_at") val createdAt: Double? = null,
    @SerialName("user_id") val userId: String? = null,
    @SerialName("owner_name") val ownerName: String? = null,
    /** True for chats of other users in a folder shared with the user. */
    val readonly: Boolean = false,
)

/** `GET /api/v1/folders/{id}/shared/chats?page=N`: one page (10 chats) of a folder. */
@Serializable
data class FolderChatsPage(
    val chats: List<FolderChatItem> = emptyList(),
    val total: Int? = null,
    @SerialName("has_more") val hasMore: Boolean? = null,
)

/** TagModel of `GET /api/v1/chats/all/tags` and `GET|POST|DELETE /api/v1/chats/{id}/tags`. */
@Serializable
data class TagDto(
    /** Normalised name: lower case, spaces as underscores. Used in search as `tag:<id>`. */
    val id: String,
    val name: String = "",
    @SerialName("user_id") val userId: String? = null,
)

/** The parts of ChatResponse (`GET /api/v1/chats/{id}`, `POST .../share`) the history views need. */
@Serializable
data class ChatInfo(
    val id: String,
    val title: String? = null,
    @SerialName("share_id") val shareId: String? = null,
    @SerialName("folder_id") val folderId: String? = null,
    val archived: Boolean? = null,
    val pinned: Boolean? = null,
)

/** Access grant of a shared chat (`GET /api/v1/chats/shared/{id}/access`). */
@Serializable
data class AccessGrantDto(
    @SerialName("principal_type") val principalType: String = "",
    @SerialName("principal_id") val principalId: String = "",
    val permission: String = "",
)
