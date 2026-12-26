// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/** `GET /api/models` -> `{"data":[...]}`. */
@Serializable
data class ModelsResponse(val data: List<ModelDto> = emptyList())

@Serializable
data class ModelDto(
    val id: String,
    val name: String? = null,
    @SerialName("owned_by") val ownedBy: String? = null,
    val preset: Boolean? = null,
    val info: ModelInfo? = null,
) {
    val displayName: String get() = name?.takeIf { it.isNotBlank() } ?: id
    val description: String? get() = info?.meta?.description?.takeIf { it.isNotBlank() }
    val hidden: Boolean get() = info?.meta?.hidden == true
}

@Serializable
data class ModelInfo(
    val meta: ModelMeta? = null,
    val params: JsonElement? = null,
    /** Set for workspace models built on another model (sent with ratings as `base_models`). */
    @SerialName("base_model_id") val baseModelId: String? = null,
)

@Serializable
data class ModelMeta(
    val description: String? = null,
    val hidden: Boolean? = null,
    val capabilities: JsonElement? = null,
    /** Tools the model preselects in the chat input (web UI: model editor, "Tools"). */
    val toolIds: List<String>? = null,
    /** Features the model preselects (web UI: model editor, "Default Features"): web_search, image_generation, code_interpreter. */
    val defaultFeatureIds: List<String>? = null,
)
