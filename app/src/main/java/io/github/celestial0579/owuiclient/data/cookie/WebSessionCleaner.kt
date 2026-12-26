// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.cookie

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import io.github.celestial0579.owuiclient.data.api.ServerUrl

/** WebView state handling. Must be called on the main thread. */
class WebSessionCleaner(private val context: Context) {

    /** Logout: remove all cookies, web storage and cache of the login WebView. */
    fun wipeAll() {
        try {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
            WebView(context).apply {
                clearCache(true)
                clearHistory()
                destroy()
            }
        } catch (e: Exception) {
            // WebView provider unavailable; nothing stored there.
        }
    }

    /**
     * Expire Open WebUI's own browser cookies for [server] before a device login, so the server
     * sees a fresh SSO sign-in. Forward-auth proxy cookies are kept (single WebView pass).
     */
    fun expireOpenWebUiCookies(server: ServerUrl) {
        try {
            val cm = CookieManager.getInstance()
            val origin = server.origin
            for (name in WebViewCookieJar.OPEN_WEBUI_COOKIES) {
                cm.setCookie(origin, "$name=; Max-Age=0; Path=/")
            }
            cm.setCookie(origin, "refresh_token=; Max-Age=0; Path=/api/v1/auths")
            cm.setCookie(origin, "mfa_challenge=; Max-Age=0; Path=/api/v1/auths/mfa")
            cm.flush()
        } catch (e: Exception) {
            // ignore
        }
    }

    /** Legacy SSO fallback: read Open WebUI's `token` cookie set by the server after OAuth. */
    fun readOpenWebUiToken(server: ServerUrl): String? = try {
        CookieManager.getInstance().getCookie(server.webRoot)
            ?.split(';')
            ?.map { it.trim() }
            ?.firstOrNull { it.startsWith("token=") }
            ?.removePrefix("token=")
            ?.takeIf { it.isNotBlank() }
    } catch (e: Exception) {
        null
    }

    fun flush() {
        try {
            CookieManager.getInstance().flush()
        } catch (e: Exception) {
            // ignore
        }
    }
}
