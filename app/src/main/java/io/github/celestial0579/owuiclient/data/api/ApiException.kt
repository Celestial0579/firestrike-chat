// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.api

import java.io.IOException
import kotlinx.serialization.json.JsonObject

/** Typed failures shown to the user. Messages never contain credentials or chat content. */
sealed class ApiException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class NoServer : ApiException("No server configured")
    class InsecureHttpNotAccepted : ApiException("Plain http was not accepted for this server")
    /** [apiKey]: the request was sent with an API key (Open WebUI may restrict keys to some endpoints). */
    class Http(val code: Int, val detail: String?, val apiKey: Boolean = false) : ApiException("HTTP $code")
    class Unauthorized(val detail: String?) : ApiException("HTTP 401")
    class Network(cause: IOException) : ApiException("Network error", cause)
    class Tls(cause: IOException) : ApiException("TLS error", cause)
    class NotOpenWebUi : ApiException("Response is not from an Open WebUI server")
    class UnexpectedHtml : ApiException("Unexpected HTML response")
    class ProxyLoginCancelled : ApiException("Proxy login cancelled")
    class ProxyLoop : ApiException("Proxy login did not reach the app")
    class MfaEnrollRequired : ApiException("MFA enrollment required")
    class SessionExpired : ApiException("Session expired")
    class Stream(val detail: String) : ApiException("Stream error")
}

/**
 * Thrown by [ProxyDetectInterceptor] when a forward-auth proxy answered instead of Open WebUI.
 * It is an [IOException] so it travels through OkHttp unchanged.
 * [definite] is false for heuristic matches that need a probe before acting.
 */
class ProxyLoginRequiredException(val loginUrl: String?, val definite: Boolean) :
    IOException("Proxy login required")

/** Extract a short human readable `detail` from an error body. */
internal fun parseDetail(body: String): String? {
    if (body.isBlank()) return null
    return try {
        val obj = OwuiJson.parseToJsonElement(body) as? JsonObject ?: return null
        val d = obj["detail"] ?: obj["error"]?.let { e -> (e as? JsonObject)?.get("message") ?: e }
        when {
            d == null -> null
            d.stringOrNull != null -> d.stringOrNull
            d is JsonObject && d.str("code") != null -> d.str("code")
            else -> d.toString()
        }?.take(300)
    } catch (e: IllegalArgumentException) {
        null
    }
}

/**
 * Lower-case fragments of the 401 `detail` texts Open WebUI uses when the credential itself is
 * rejected (utils/auth.py: 'Not authenticated', 'Invalid token', ERROR_MESSAGES.INVALID_TOKEN,
 * ERROR_MESSAGES.UNAUTHORIZED, 'Invalid authentication request.', 'User mismatch. Please sign in
 * again.'; session refresh: 'Session expired or revoked.'). Other 401s (ERROR_MESSAGES.NOT_FOUND,
 * ACCESS_PROHIBITED, empty DEFAULT()) concern the resource, not the token.
 */
private val TOKEN_REJECTION_MARKERS = listOf(
    "not authenticated",
    "invalid token",
    "token is invalid",
    "session has expired",
    "sign in again",
    "401 unauthorized",
    "invalid authentication request",
    "expired or revoked",
)

/** True when a 401 [detail] says the bearer credential was rejected (refresh or sign-out is due). */
internal fun isTokenRejection(detail: String?): Boolean {
    val d = detail?.lowercase()?.trim().orEmpty()
    if (d.isEmpty()) return false
    return TOKEN_REJECTION_MARKERS.any { d.contains(it) }
}

internal fun httpError(code: Int, body: String, apiKey: Boolean = false): ApiException {
    val detail = parseDetail(body)
    return if (code == 401) ApiException.Unauthorized(detail) else ApiException.Http(code, detail, apiKey)
}

/** True when this response answers a request that carried an Open WebUI API key (`sk-...`). */
internal fun okhttp3.Response.sentApiKey(): Boolean =
    request.header("Authorization")?.startsWith("Bearer sk-") == true
