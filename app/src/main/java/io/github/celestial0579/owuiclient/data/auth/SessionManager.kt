// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.auth

import io.github.celestial0579.owuiclient.data.api.ApiException
import io.github.celestial0579.owuiclient.data.api.TokenProvider
import io.github.celestial0579.owuiclient.data.dto.AuthTokenResponse
import io.github.celestial0579.owuiclient.data.secure.CredentialStore
import java.util.UUID

/**
 * Supplies the bearer token to OkHttp and renews native sessions. All methods block and are
 * called from OkHttp threads only. Refreshes are single-flight; the refresh `request_id` is
 * persisted before the call so that a retry after a lost response cannot revoke the session.
 */
class SessionManager(
    private val store: CredentialStore,
    private val refresher: (refreshToken: String, requestId: String) -> AuthTokenResponse,
    private val clock: () -> Long = { System.currentTimeMillis() / 1000 },
) : TokenProvider {

    private val lock = Any()

    override fun token(): String? {
        val creds = store.current ?: return null
        val exp = creds.expiresAt
        if (creds.refreshToken != null) {
            if (exp != null && clock() >= exp - REFRESH_MARGIN_SECONDS) {
                return refresh(creds.token) ?: store.current?.token
            }
        } else if (creds.kind != AuthKind.API_KEY && exp != null && clock() >= exp) {
            // Non-renewable JWT past its expiry: sign out locally; the UI returns to the login screen.
            signOutIfCurrent(creds.token)
            return null
        }
        return creds.token
    }

    override fun refreshAfterUnauthorized(failedToken: String): String? {
        val creds = store.current ?: return null
        if (creds.refreshToken == null) {
            // API key or plain JWT rejected by the server (revoked or expired): nothing can renew
            // it, so drop it locally instead of failing every request.
            signOutIfCurrent(failedToken)
            return null
        }
        return refresh(failedToken)
    }

    /** Clears the store only if [token] is still the stored one (not replaced by a new login). */
    private fun signOutIfCurrent(token: String) {
        synchronized(lock) {
            if (store.current?.token == token) store.saveBlocking(null)
        }
    }

    private fun refresh(seenToken: String): String? = synchronized(lock) {
        val creds = store.current ?: return null
        if (creds.token != seenToken) return creds.token // refreshed by another thread meanwhile
        val refreshToken = creds.refreshToken ?: return null
        val refreshExp = creds.refreshExpiresAt
        if (refreshExp != null && clock() >= refreshExp) {
            store.saveBlocking(null)
            return null
        }
        val requestId = creds.pendingRefreshRequestId ?: UUID.randomUUID().toString().also {
            store.saveBlocking(creds.copy(pendingRefreshRequestId = it))
        }
        return try {
            val r = refresher(refreshToken, requestId)
            val newToken = r.token ?: return null
            val updated = creds.copy(
                token = newToken,
                expiresAt = r.expiresAt?.toLong(),
                refreshToken = r.refreshToken ?: refreshToken,
                refreshExpiresAt = r.refreshExpiresAt?.toLong() ?: creds.refreshExpiresAt,
                sessionId = r.sessionId ?: creds.sessionId,
                pendingRefreshRequestId = null,
            )
            store.saveBlocking(updated)
            newToken
        } catch (e: ApiException.Unauthorized) {
            // Session expired or revoked: sign out locally; the UI returns to the login screen.
            store.saveBlocking(null)
            null
        } catch (e: Exception) {
            // Network or proxy problem: keep the pending request id for a safe retry.
            null
        }
    }

    private companion object {
        const val REFRESH_MARGIN_SECONDS = 60L
    }
}
