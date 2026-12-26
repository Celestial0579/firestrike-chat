// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.auth

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** PKCE (RFC 7636, S256) and state helpers for the Open WebUI device login flow. */
object Pkce {
    private val random = SecureRandom()

    private fun b64url(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    /** 32 random bytes -> 43 characters `[A-Za-z0-9_-]`. */
    fun randomToken(): String = ByteArray(32).also { random.nextBytes(it) }.let(::b64url)

    fun challenge(verifier: String): String =
        b64url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

    /** Loopback redirect: http, host exactly 127.0.0.1, explicit port, no query/fragment. */
    fun loopbackRedirect(): String = "http://127.0.0.1:${49152 + random.nextInt(16000)}/callback"
}

/** A started device login: what the WebView needs and what the exchange needs. */
data class SsoRequest(
    val sessionId: String,
    val state: String,
    val verifier: String,
    val redirectUri: String,
) {
    override fun toString(): String = "SsoRequest(<redacted>)"

    /**
     * If [url] is the loopback callback for this request, returns the authorization code
     * (or throws [IllegalStateException] on a state mismatch / error). Null otherwise.
     */
    fun codeFromCallback(url: String): String? {
        val callback = url.toHttpUrlOrNull() ?: return null
        val expected = redirectUri.toHttpUrlOrNull() ?: return null
        if (callback.host != expected.host || callback.port != expected.port ||
            callback.encodedPath != expected.encodedPath
        ) {
            return null
        }
        check(callback.queryParameter("state") == state) { "state mismatch" }
        return callback.queryParameter("code")?.takeIf { it.isNotEmpty() }
            ?: throw IllegalStateException("no code")
    }
}
