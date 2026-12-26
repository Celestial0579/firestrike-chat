// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.auth

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
enum class AuthKind {
    /** `sk-...` API key, sent as Bearer. */
    API_KEY,

    /** Renewable native session (`/api/v1/auths/sessions`): access JWT + rotating refresh token. */
    SESSION,

    /** Non-renewable JWT (older servers, or servers without native sessions). */
    JWT,
}

/** Stored only encrypted (see CredentialStore). [toString] never reveals secrets. */
@Serializable
data class Credentials(
    val kind: AuthKind,
    val token: String,
    /** Access token expiry, epoch seconds. */
    val expiresAt: Long? = null,
    val refreshToken: String? = null,
    val refreshExpiresAt: Long? = null,
    val sessionId: String? = null,
    /** Request id of an unfinished refresh; reused on retry so a lost response cannot revoke the session. */
    val pendingRefreshRequestId: String? = null,
    val userName: String? = null,
    val userEmail: String? = null,
    val userRole: String? = null,
) {
    override fun toString(): String = "Credentials(kind=$kind, expiresAt=$expiresAt, renewable=${refreshToken != null})"
}

/**
 * Identity of the signed-in account for caches of account-dependent answers: changes on sign-out,
 * sign-in (also from an API key to a session of the same user) and on an account switch, not on
 * a token refresh of the same session user. Null when signed out.
 */
fun Credentials?.accountKey(): String? {
    val c = this ?: return null
    return c.kind.name + "|" + (c.userEmail ?: c.token.hashCode().toString())
}

/**
 * Calls every [resets] when the account ([accountKey] of [credentials]) changes after the first
 * value: cached server answers of the previous sign-in must not be shown to the next one.
 */
fun resetOnAccountChange(
    scope: CoroutineScope,
    credentials: Flow<Credentials?>,
    resets: List<() -> Unit>,
): Job = scope.launch {
    var previous: String? = null
    var first = true
    credentials.collect { c ->
        val key = c.accountKey()
        if (first) {
            first = false
        } else if (key != previous) {
            resets.forEach { it() }
        }
        previous = key
    }
}
