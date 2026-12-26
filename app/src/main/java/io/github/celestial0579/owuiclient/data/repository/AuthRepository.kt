// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.repository

import io.github.celestial0579.owuiclient.data.api.ApiException
import io.github.celestial0579.owuiclient.data.api.OwuiApi
import io.github.celestial0579.owuiclient.data.api.ServerUrl
import io.github.celestial0579.owuiclient.data.auth.AuthKind
import io.github.celestial0579.owuiclient.data.auth.Credentials
import io.github.celestial0579.owuiclient.data.auth.Pkce
import io.github.celestial0579.owuiclient.data.auth.SsoRequest
import io.github.celestial0579.owuiclient.data.dto.AuthTokenResponse
import io.github.celestial0579.owuiclient.data.dto.CurrentUser
import io.github.celestial0579.owuiclient.data.dto.DeviceLoginExchangeRequest
import io.github.celestial0579.owuiclient.data.dto.DeviceLoginRequest
import io.github.celestial0579.owuiclient.data.secure.CredentialStore
import java.net.URLEncoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

sealed interface LoginOutcome {
    data object Success : LoginOutcome
    data class MfaRequired(val challengeToken: String) : LoginOutcome {
        override fun toString(): String = "MfaRequired(<redacted>)"
    }
    data object PendingApproval : LoginOutcome
}

/**
 * Login flows. Calls go directly to the API (no proxy overlay); the callers decide how to
 * handle a forward-auth proxy.
 */
class AuthRepository(
    private val api: OwuiApi,
    private val store: CredentialStore,
    private val deviceName: String,
) {
    val credentials: StateFlow<Credentials?> = store.state

    /** Mode 1: API key (`sk-...`), validated with `GET /api/models`. */
    suspend fun loginWithApiKey(key: String): LoginOutcome {
        val trimmed = key.trim()
        api.models(bearer = trimmed)
        store.save(Credentials(kind = AuthKind.API_KEY, token = trimmed))
        return LoginOutcome.Success
    }

    /** Mode 2: e-mail/password (or LDAP), upgraded to a renewable native session when available. */
    suspend fun loginWithPassword(login: String, password: String, ldap: Boolean): LoginOutcome =
        finishSignin(if (ldap) api.ldapSignin(login, password) else api.signin(login.trim(), password))

    suspend fun verifyMfa(challengeToken: String, code: String, recovery: Boolean): LoginOutcome =
        finishSignin(api.verifyMfa(challengeToken, code.trim(), recovery))

    private suspend fun finishSignin(r: AuthTokenResponse): LoginOutcome {
        when (r.nextStep) {
            "pending" -> return LoginOutcome.PendingApproval
            "verify", "recover" -> return LoginOutcome.MfaRequired(r.challengeToken ?: throw ApiException.NotOpenWebUi())
            "enroll" -> throw ApiException.MfaEnrollRequired()
        }
        if (r.role == "pending") return LoginOutcome.PendingApproval
        val token = r.token ?: throw ApiException.NotOpenWebUi()
        // The sign-in token lives ~15 minutes on current servers; within the 5-minute recent-auth
        // window it can be exchanged for a 90-day native session. Only older servers, which lack
        // the endpoint (404/405), issue a long-lived token directly; every other failure (429
        // throttle, 403 reauthentication_required, ...) is shown instead of silently storing a
        // short-lived token as if the login had succeeded normally.
        val session = try {
            api.createNativeSession(token, deviceName)
        } catch (e: ApiException.Http) {
            if (e.code != 404 && e.code != 405) throw e
            null
        }
        store.save(credentialsFrom(session, fallbackToken = token, fallbackExpiry = r.expiresAt, user = null, signin = r))
        return LoginOutcome.Success
    }

    /** Mode 3, step 1: start a PKCE device login (Open WebUI 0.14+). */
    suspend fun startDeviceLogin(): SsoRequest {
        val verifier = Pkce.randomToken()
        val state = Pkce.randomToken()
        val redirect = Pkce.loopbackRedirect()
        val response = api.createDeviceLogin(DeviceLoginRequest(deviceName, redirect, state, Pkce.challenge(verifier)))
        return SsoRequest(response.sessionId, state, verifier, redirect)
    }

    fun deviceLoginUrl(server: ServerUrl, request: SsoRequest, provider: String): String =
        server.toString() + "/auth/sessions/" + enc(request.sessionId) + "?provider=" + enc(provider)

    fun legacyOAuthUrl(server: ServerUrl, provider: String): String =
        server.toString() + "/oauth/" + enc(provider) + "/login"

    /** Mode 3, step 2: exchange the code from the loopback redirect. */
    suspend fun completeDeviceLogin(request: SsoRequest, code: String) {
        val r = api.exchangeDeviceLogin(DeviceLoginExchangeRequest(request.sessionId, code, request.verifier, request.redirectUri))
        val token = r.token ?: throw ApiException.NotOpenWebUi()
        val user = userOrNull(token)
        store.save(credentialsFrom(r, fallbackToken = token, fallbackExpiry = r.expiresAt, user = user, signin = null))
    }

    /** Legacy SSO (servers without device login): the `token` cookie set after OAuth. */
    suspend fun completeCookieLogin(token: String) {
        val user = api.currentUser(bearer = token)
        store.save(
            Credentials(
                kind = AuthKind.JWT,
                token = token,
                userName = user.name,
                userEmail = user.email,
                userRole = user.role,
            ),
        )
    }

    /**
     * Optional after SSO: create a long-lived API key (needs the server to allow API keys for
     * this user and a recent sign-in). On success the app switches to the key.
     */
    suspend fun createLongLivedApiKey(): Boolean {
        val current = store.current ?: return false
        val key = try {
            api.createApiKey().apiKey
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null // includes ProxyLoginRequiredException (an IOException, not an ApiException)
        }
        if (key == null || !key.startsWith("sk-")) return false
        try {
            api.signout()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // the short session simply expires; the key is stored below in any case
        }
        store.save(
            Credentials(
                kind = AuthKind.API_KEY,
                token = key,
                userName = current.userName,
                userEmail = current.userEmail,
                userRole = current.userRole,
            ),
        )
        return true
    }

    /** Refresh name/e-mail/role (JWT sessions only; API keys cannot read `/api/v1/auths/`). */
    suspend fun refreshUserInfo() {
        val c = store.current ?: return
        if (c.kind == AuthKind.API_KEY) return
        val user = api.currentUser()
        store.current?.let { store.save(it.copy(userName = user.name, userEmail = user.email, userRole = user.role)) }
    }

    /** Revokes the server session (best effort) and wipes local credentials. */
    suspend fun logout() {
        val c = store.current
        try {
            if (c != null && c.kind != AuthKind.API_KEY) {
                try {
                    api.signout()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Offline, expired, or the forward-auth proxy wants a login
                    // (ProxyLoginRequiredException): the local wipe still happens.
                }
            }
        } finally {
            withContext(NonCancellable) { store.save(null) }
        }
    }

    private suspend fun userOrNull(token: String): CurrentUser? = try {
        api.currentUser(bearer = token)
    } catch (e: ApiException) {
        null
    }

    private fun credentialsFrom(
        session: AuthTokenResponse?,
        fallbackToken: String,
        fallbackExpiry: Double?,
        user: CurrentUser?,
        signin: AuthTokenResponse?,
    ): Credentials {
        val name = user?.name ?: signin?.name
        val email = user?.email ?: signin?.email
        val role = user?.role ?: signin?.role
        val sessionToken = session?.token
        return if (session != null && sessionToken != null && session.refreshToken != null) {
            Credentials(
                kind = AuthKind.SESSION,
                token = sessionToken,
                expiresAt = session.expiresAt?.toLong(),
                refreshToken = session.refreshToken,
                refreshExpiresAt = session.refreshExpiresAt?.toLong(),
                sessionId = session.sessionId,
                userName = name,
                userEmail = email,
                userRole = role,
            )
        } else {
            Credentials(
                kind = AuthKind.JWT,
                token = sessionToken ?: fallbackToken,
                expiresAt = (session?.expiresAt ?: fallbackExpiry)?.toLong(),
                userName = name,
                userEmail = email,
                userRole = role,
            )
        }
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}
