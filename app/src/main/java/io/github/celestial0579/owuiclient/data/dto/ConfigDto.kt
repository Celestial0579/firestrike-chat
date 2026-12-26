// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.dto

import io.github.celestial0579.owuiclient.data.api.stringOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement

/** `GET /api/config`. Every field is optional so that old and new servers parse. */
@Serializable
data class ServerConfig(
    val status: Boolean? = null,
    val name: String? = null,
    val version: String? = null,
    @SerialName("default_locale") val defaultLocale: String? = null,
    val onboarding: Boolean? = null,
    val oauth: OAuthConfig? = null,
    val features: ConfigFeatures? = null,
    @SerialName("default_models") val defaultModels: JsonElement? = null,
    /** Only sent to signed-in users with a session token (not to API keys). */
    val audio: AudioConfig? = null,
) {
    /** Provider key to display name, in server order. */
    val oauthProviders: List<Pair<String, String>>
        get() = oauth?.providers.orEmpty().map { (key, value) -> key to (value.stringOrNull?.takeIf { it.isNotBlank() } ?: displayFallback(key)) }

    val passwordLoginEnabled: Boolean get() = features?.enableLoginForm ?: true

    val ldapEnabled: Boolean get() = features?.enableLdap ?: false

    /** `default_models` is a comma separated string on current servers; accept a list as well. */
    val defaultModelIds: List<String>
        get() = when (val d = defaultModels) {
            is JsonArray -> d.mapNotNull { it.stringOrNull }
            null -> emptyList()
            else -> d.stringOrNull.orEmpty().split(',')
        }.map { it.trim() }.filter { it.isNotEmpty() }

    private fun displayFallback(key: String): String = if (key == "oidc" || key == "saml") "SSO" else key
}

@Serializable
data class OAuthConfig(
    val providers: Map<String, JsonElement> = emptyMap(),
    @SerialName("auto_redirect") val autoRedirect: Boolean? = null,
)

@Serializable
data class ConfigFeatures(
    val auth: Boolean? = null,
    @SerialName("auth_trusted_header") val authTrustedHeader: Boolean? = null,
    @SerialName("auth_sessions") val authSessions: Boolean? = null,
    @SerialName("enable_login_form") val enableLoginForm: Boolean? = null,
    @SerialName("enable_ldap") val enableLdap: Boolean? = null,
    @SerialName("enable_signup") val enableSignup: Boolean? = null,
    @SerialName("enable_api_keys") val enableApiKeys: Boolean? = null,
    @SerialName("enable_websocket") val enableWebsocket: Boolean? = null,
    @SerialName("enable_title_generation") val enableTitleGeneration: Boolean? = null,
)

/** `audio` block of `GET /api/config` (Open WebUI 0.14). */
@Serializable
data class AudioConfig(
    val tts: TtsConfig? = null,
    val stt: SttConfig? = null,
)

@Serializable
data class TtsConfig(
    /** "" = browser voice (no server TTS: `/audio/speech` answers 404). */
    val engine: String? = null,
    val voice: String? = null,
    @SerialName("split_on") val splitOn: String? = null,
)

@Serializable
data class SttConfig(
    /** "web" = browser speech recognition (the server cannot transcribe). "" = local Whisper. */
    val engine: String? = null,
)

/** `GET /api/v1/audio/voices`. */
@Serializable
data class VoicesResponse(val voices: List<VoiceDto> = emptyList())

@Serializable
data class VoiceDto(val id: String, val name: String? = null) {
    val displayName: String get() = name?.takeIf { it.isNotBlank() } ?: id
}

/** `POST /api/v1/audio/transcriptions`. */
@Serializable
data class TranscriptionResponse(val text: String? = null)
