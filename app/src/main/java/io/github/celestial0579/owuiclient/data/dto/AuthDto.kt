// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SigninRequest(val email: String, val password: String)

/** LDAP form; field names follow the server's `LdapForm` (UNVERIFIED against every version). */
@Serializable
data class LdapRequest(val user: String, val password: String)

@Serializable
data class MfaVerifyRequest(
    @SerialName("challenge_token") val challengeToken: String,
    val code: String,
    val recovery: Boolean = false,
)

@Serializable
data class CreateSessionRequest(val name: String)

@Serializable
data class RefreshSessionRequest(
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("request_id") val requestId: String,
)

@Serializable
data class DeviceLoginRequest(
    val name: String,
    @SerialName("redirect_uri") val redirectUri: String,
    val state: String,
    @SerialName("code_challenge") val codeChallenge: String,
)

@Serializable
data class DeviceLoginRequestResponse(@SerialName("session_id") val sessionId: String)

@Serializable
data class DeviceLoginExchangeRequest(
    @SerialName("session_id") val sessionId: String,
    val code: String,
    @SerialName("code_verifier") val codeVerifier: String,
    @SerialName("redirect_uri") val redirectUri: String,
)

/**
 * Shared shape of sign-in, MFA verify, native session create/exchange/refresh responses.
 * Epoch fields are doubles because some servers emit fractional seconds.
 */
@Serializable
data class AuthTokenResponse(
    val token: String? = null,
    @SerialName("token_type") val tokenType: String? = null,
    @SerialName("expires_at") val expiresAt: Double? = null,
    @SerialName("session_id") val sessionId: String? = null,
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("refresh_expires_at") val refreshExpiresAt: Double? = null,
    val id: String? = null,
    val email: String? = null,
    val name: String? = null,
    val role: String? = null,
    @SerialName("next_step") val nextStep: String? = null,
    @SerialName("challenge_token") val challengeToken: String? = null,
) {
    override fun toString(): String = "AuthTokenResponse(nextStep=$nextStep, hasToken=${token != null})"
}

/** `GET /api/v1/auths/` (JWT only). */
@Serializable
data class CurrentUser(
    val id: String? = null,
    val email: String? = null,
    val name: String? = null,
    val role: String? = null,
)

@Serializable
data class ApiKeyResponse(@SerialName("api_key") val apiKey: String? = null) {
    override fun toString(): String = "ApiKeyResponse(<redacted>)"
}
