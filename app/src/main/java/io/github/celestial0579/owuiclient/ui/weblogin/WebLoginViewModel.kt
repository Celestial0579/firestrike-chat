// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.weblogin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.celestial0579.owuiclient.AppContainer
import io.github.celestial0579.owuiclient.R
import io.github.celestial0579.owuiclient.data.api.ApiException
import io.github.celestial0579.owuiclient.data.api.ProbeResult
import io.github.celestial0579.owuiclient.data.api.ProxyLoginDetector
import io.github.celestial0579.owuiclient.data.api.ProxyLoginRequiredException
import io.github.celestial0579.owuiclient.data.api.ServerUrl
import io.github.celestial0579.owuiclient.data.auth.SsoRequest
import io.github.celestial0579.owuiclient.ui.common.UiError
import io.github.celestial0579.owuiclient.ui.common.toUiError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

sealed interface WebLoginMode {
    /** Forward-auth proxy login requested by [io.github.celestial0579.owuiclient.data.auth.ProxyGate]. */
    data class Proxy(val requestId: Long) : WebLoginMode

    /** Open WebUI SSO with an OAuth provider key from `/api/config`. */
    data class Sso(val provider: String, val createApiKey: Boolean) : WebLoginMode
}

data class WebLoginState(
    val loadUrl: String? = null,
    val loadSeq: Int = 0,
    val host: String = "",
    /** Host of the identity-confirmation popup while it is open. */
    val popupHost: String? = null,
    val closePopupSeq: Int = 0,
    val progress: Int = 0,
    val busy: Boolean = false,
    val error: UiError? = null,
    val apiKeyNotCreated: Boolean = false,
    val finished: Boolean? = null,
)

/**
 * Drives the login WebView. One pass handles: forward-auth proxy only; Open WebUI SSO via the
 * PKCE device login (Open WebUI 0.14+); a proxy in front followed by SSO; and the legacy cookie
 * flow of older servers.
 */
class WebLoginViewModel(private val c: AppContainer, private val mode: WebLoginMode) : ViewModel() {

    private enum class Phase { PROXY, PROXY_THEN_SSO, SSO_DEVICE, SSO_LEGACY, DONE }

    private val _state = MutableStateFlow(WebLoginState())
    val state: StateFlow<WebLoginState> = _state.asStateFlow()

    private val server: ServerUrl? = c.settings.current.server

    /** Plain http was accepted for the configured server only; other hosts must use https. */
    private val allowHttpForServer: Boolean = server != null && !server.isHttps && c.settings.current.httpAccepted

    private var phase = Phase.PROXY
    private var sso: SsoRequest? = null
    private var probing = false
    private var failedProbes = 0

    init {
        val srv = server
        if (srv == null) {
            _state.update { it.copy(error = UiError(R.string.error_no_server)) }
        } else {
            when (mode) {
                is WebLoginMode.Proxy -> {
                    phase = Phase.PROXY
                    load(srv.webRoot)
                }
                is WebLoginMode.Sso -> startSso(srv)
            }
        }
    }

    private fun load(url: String) = _state.update { it.copy(loadUrl = url, loadSeq = it.loadSeq + 1, error = null) }

    private fun startSso(srv: ServerUrl) {
        val provider = (mode as? WebLoginMode.Sso)?.provider ?: return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            c.webSession.expireOpenWebUiCookies(srv)
            try {
                val request = c.auth.startDeviceLogin()
                sso = request
                phase = Phase.SSO_DEVICE
                load(c.auth.deviceLoginUrl(srv, request, provider))
            } catch (e: ProxyLoginRequiredException) {
                if (!e.definite && c.api.probe() == ProbeResult.OK) {
                    startLegacy(srv, provider) // old server answering HTML for an unknown API path
                } else {
                    phase = Phase.PROXY_THEN_SSO
                    load(srv.webRoot)
                }
            } catch (e: ApiException.Http) {
                if (e.code == 404 || e.code == 405) {
                    startLegacy(srv, provider)
                } else {
                    _state.update { it.copy(error = e.toUiError()) }
                }
            } catch (e: ApiException.NotOpenWebUi) {
                startLegacy(srv, provider)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.toUiError()) }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    private fun startLegacy(srv: ServerUrl, provider: String) {
        phase = Phase.SSO_LEGACY
        load(c.auth.legacyOAuthUrl(srv, provider))
    }

    // ------------------------------------------------------------------ WebView callbacks

    /** Returns true when the WebView must not load [url] (blocked or handled by the app). */
    fun shouldOverride(url: String): Boolean {
        val parsed = url.toHttpUrlOrNull()
        if (parsed == null) {
            _state.update { it.copy(error = UiError(R.string.weblogin_blocked)) }
            return true
        }
        if (isLoopback(parsed)) {
            handleCallback(url)
            return true
        }
        if (!parsed.isHttps && !(allowHttpForServer && server?.isSameOrigin(parsed) == true)) {
            _state.update { it.copy(error = UiError(R.string.weblogin_blocked_http)) }
            return true
        }
        return false
    }

    fun onPageStarted(url: String) {
        val parsed = url.toHttpUrlOrNull() ?: return
        _state.update { it.copy(host = parsed.host) }
        if (isLoopback(parsed)) handleCallback(url)
    }

    fun onPageFinished(url: String) {
        val parsed = url.toHttpUrlOrNull() ?: return
        _state.update { it.copy(host = parsed.host) }
        val srv = server ?: return
        if (!srv.isSameOrigin(parsed) || ProxyLoginDetector.hasProxyMarker(parsed)) return
        when (phase) {
            Phase.PROXY, Phase.PROXY_THEN_SSO -> probe(srv)
            Phase.SSO_LEGACY -> readLegacyToken(srv, url, parsed)
            Phase.SSO_DEVICE -> showAuthError(parsed)
            Phase.DONE -> Unit
        }
    }

    fun onMainFrameError(url: String) {
        val parsed = url.toHttpUrlOrNull()
        if (parsed != null && isLoopback(parsed)) {
            handleCallback(url)
        } else {
            _state.update { it.copy(error = UiError(R.string.weblogin_page_error)) }
        }
    }

    fun onSslError() = _state.update { it.copy(error = UiError(R.string.error_tls)) }

    /** Only Open WebUI's identity confirmation (`<base>/oauth/{provider}/reauth`) may open a popup. */
    fun allowPopup(url: String): Boolean {
        val srv = server ?: return false
        if (mode !is WebLoginMode.Sso) return false
        val parsed = url.toHttpUrlOrNull() ?: return false
        if (!srv.isSameOrigin(parsed)) return false
        val basePath = srv.resolve("/").encodedPath.trimEnd('/')
        val path = parsed.encodedPath
        if (!path.startsWith("$basePath/")) return false
        return REAUTH_PATH.matches(path.substring(basePath.length))
    }

    fun isServerOrigin(url: String): Boolean = server?.isSameOrigin(url) == true

    fun onPopupHost(host: String?) = _state.update { it.copy(popupHost = host) }

    /** Back while the popup is open closes the popup, not the whole login. */
    fun closePopup() = _state.update { it.copy(closePopupSeq = it.closePopupSeq + 1, popupHost = null) }

    fun onProgress(progress: Int) = _state.update { it.copy(progress = progress) }

    fun cancel() = _state.update { it.copy(finished = false) }

    fun dismissError() = _state.update { it.copy(error = null) }

    fun acknowledgeApiKeyNotCreated() = _state.update { it.copy(apiKeyNotCreated = false, finished = true) }

    // ------------------------------------------------------------------ internals

    private fun isLoopback(url: HttpUrl): Boolean {
        val r = sso ?: return false
        val expected = r.redirectUri.toHttpUrlOrNull() ?: return false
        return url.host == expected.host && url.port == expected.port
    }

    private fun handleCallback(url: String) {
        val request = sso ?: return
        if (phase == Phase.DONE) return
        val code = try {
            request.codeFromCallback(url)
        } catch (e: IllegalStateException) {
            _state.update { it.copy(error = UiError(R.string.weblogin_state_mismatch)) }
            return
        } ?: return
        phase = Phase.DONE
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                c.auth.completeDeviceLogin(request, code)
                finishSso()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                phase = Phase.SSO_DEVICE
                _state.update { it.copy(busy = false, error = e.toUiError()) }
            }
        }
    }

    private suspend fun finishSso() {
        val createKey = (mode as? WebLoginMode.Sso)?.createApiKey == true
        if (createKey && !c.auth.createLongLivedApiKey()) {
            _state.update { it.copy(busy = false, apiKeyNotCreated = true) }
            return
        }
        _state.update { it.copy(busy = false, finished = true) }
    }

    private fun probe(srv: ServerUrl) {
        if (probing) return
        probing = true
        viewModelScope.launch {
            c.webSession.flush()
            val result = c.api.probe()
            probing = false
            when (result) {
                ProbeResult.OK -> {
                    if (phase == Phase.PROXY) {
                        phase = Phase.DONE
                        _state.update { it.copy(finished = true) }
                    } else if (phase == Phase.PROXY_THEN_SSO) {
                        startSso(srv)
                    }
                }
                ProbeResult.PROXY -> {
                    failedProbes++
                    if (failedProbes >= 2) _state.update { it.copy(error = UiError(R.string.error_proxy_loop)) }
                }
                ProbeResult.ERROR -> Unit // keep the page; the user can cancel
            }
        }
    }

    private fun readLegacyToken(srv: ServerUrl, url: String, parsed: HttpUrl) {
        if (parsed.encodedPath.startsWith("/oauth/")) return
        parsed.queryParameter("error")?.let { err ->
            _state.update { it.copy(error = UiError(R.string.weblogin_sso_error, detail = err.take(200))) }
            return
        }
        val fragmentToken = url.substringAfter("#token=", "").substringBefore('&').takeIf { it.isNotBlank() }
        val token = c.webSession.readOpenWebUiToken(srv) ?: fragmentToken ?: return
        phase = Phase.DONE
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                c.auth.completeCookieLogin(token)
                finishSso()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                phase = Phase.SSO_LEGACY
                _state.update { it.copy(busy = false, error = e.toUiError()) }
            }
        }
    }

    private companion object {
        val REAUTH_PATH = Regex("/oauth/[^/]+/reauth/?")
    }

    private fun showAuthError(parsed: HttpUrl) {
        val err = parsed.queryParameter("error") ?: return
        _state.update { it.copy(error = UiError(R.string.weblogin_sso_error, detail = err.take(200))) }
    }
}
