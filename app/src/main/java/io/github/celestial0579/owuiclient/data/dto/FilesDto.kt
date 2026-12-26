// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.dto

import io.github.celestial0579.owuiclient.data.api.stringOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/** `GET /api/v1/files/{id}/process/status`: "pending", "processing", "completed" or "failed". */
@Serializable
data class FileProcessStatus(
    val status: String? = null,
    val error: String? = null,
) {
    val isFinished: Boolean get() = status == STATUS_COMPLETED || status == STATUS_FAILED

    companion object {
        const val STATUS_COMPLETED = "completed"
        const val STATUS_FAILED = "failed"
    }
}

/**
 * Item of `GET /api/v1/tools/`: local tools, OpenAPI tool servers (`server:<id>`) and MCP servers
 * (`server:mcp:<id>`). The id is what the web UI sends in `tool_ids`.
 */
@Serializable
data class ToolDto(
    val id: String,
    val name: String? = null,
    val meta: ToolMetaDto? = null,
) {
    val displayName: String get() = name?.takeIf { it.isNotBlank() } ?: id
    val description: String? get() = meta?.description?.takeIf { it.isNotBlank() }
}

@Serializable
data class ToolMetaDto(val description: String? = null)

/**
 * `GET /api/v1/knowledge/search`. Items stay raw: the web UI attaches a knowledge base as
 * `{type: "collection", ...item, status: "processed"}`, so every field is kept.
 */
@Serializable
data class KnowledgeListResponse(
    val items: List<JsonObject> = emptyList(),
    val total: Int? = null,
)

/**
 * `GET /api/v1/notes/search`. Items stay raw (`id`, `title`, `updated_at`, ...); the web UI's
 * library picker builds the attachment from them.
 */
@Serializable
data class NoteListResponse(
    val items: List<JsonObject> = emptyList(),
    val total: Int? = null,
)

/**
 * The parts of `GET /api/config` the composer needs. `features.enable_*` and `file` are only sent
 * to signed-in sessions; with an API key the server answers the public config without them.
 */
@Serializable
data class ComposerConfig(
    val features: ComposerFeatures? = null,
    val file: FileLimitsDto? = null,
)

@Serializable
data class ComposerFeatures(
    @SerialName("enable_web_search") val enableWebSearch: Boolean? = null,
    @SerialName("enable_tools") val enableTools: Boolean? = null,
    @SerialName("enable_tool_servers") val enableToolServers: Boolean? = null,
    @SerialName("enable_image_generation") val enableImageGeneration: Boolean? = null,
    @SerialName("enable_code_interpreter") val enableCodeInterpreter: Boolean? = null,
    @SerialName("enable_notes") val enableNotes: Boolean? = null,
    /** Admin switch "Message rating" (`ui.enable_message_rating`); null = not sent (shown). */
    @SerialName("enable_message_rating") val enableMessageRating: Boolean? = null,
)

/** `file` block of `/api/config`. Numbers are read leniently (null, number or numeric string). */
@Serializable
data class FileLimitsDto(
    @SerialName("max_size") val maxSize: JsonElement? = null,
    @SerialName("max_count") val maxCount: JsonElement? = null,
    @SerialName("image_compression") val imageCompression: ImageCompressionDto? = null,
    /** The admin sends every attachment's entire text (`rag.full_context` or bypassed retrieval). */
    @SerialName("full_context") val fullContext: Boolean? = null,
) {
    /** Largest upload in MB, or null for "no limit known". */
    val maxSizeMb: Double? get() = number(maxSize)?.takeIf { it > 0 }

    /** Most files per message, or null for "no limit known". */
    val maxFiles: Int? get() = number(maxCount)?.toInt()?.takeIf { it > 0 }
}

@Serializable
data class ImageCompressionDto(
    val width: JsonElement? = null,
    val height: JsonElement? = null,
) {
    val maxWidth: Int? get() = number(width)?.toInt()?.takeIf { it > 0 }
    val maxHeight: Int? get() = number(height)?.toInt()?.takeIf { it > 0 }
}

private fun number(element: JsonElement?): Double? {
    val primitive = element as? JsonPrimitive ?: return null
    return primitive.doubleOrNull ?: primitive.stringOrNull?.trim()?.toDoubleOrNull()
}
