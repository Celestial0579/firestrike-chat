// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.cookie

import android.webkit.CookieManager
import io.github.celestial0579.owuiclient.data.api.ServerUrl
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

/** Minimal view of android.webkit.CookieManager so the jar can be unit tested. */
interface CookieBackend {
    /** `Cookie:` header format: `a=1; b=2`, or null. */
    fun getCookie(url: String): String?
    fun setCookie(url: String, value: String)
}

class AndroidCookieBackend : CookieBackend {
    private fun manager(): CookieManager? = try {
        CookieManager.getInstance()
    } catch (e: Exception) {
        null // WebView provider missing or updating
    }

    override fun getCookie(url: String): String? = manager()?.getCookie(url)

    override fun setCookie(url: String, value: String) {
        manager()?.setCookie(url, value, null)
    }
}

/**
 * Bridges WebView cookies (set during a forward-auth proxy login) into OkHttp, so API calls
 * carry the proxy session. Restricted to the configured server origin. Open WebUI's own
 * browser cookies are never sent: they would make Open WebUI treat the app as a browser
 * (CSRF check, "use the browser session endpoints").
 */
class WebViewCookieJar(
    private val backend: CookieBackend,
    private val server: () -> ServerUrl?,
) : CookieJar {

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        if (!allowed(url)) return emptyList()
        val raw = backend.getCookie(url.toString()) ?: return emptyList()
        return raw.split(';')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.contains('=') }
            .mapNotNull { Cookie.parse(url, it) }
            .filter { it.name !in OPEN_WEBUI_COOKIES }
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (!allowed(url)) return
        cookies.filter { it.name !in OPEN_WEBUI_COOKIES }
            .forEach { backend.setCookie(url.toString(), it.toString()) }
    }

    private fun allowed(url: HttpUrl): Boolean = server()?.isSameOrigin(url) == true

    companion object {
        val OPEN_WEBUI_COOKIES = setOf(
            "token",
            "refresh_token",
            "mfa_challenge",
            "owui-session",
            "oui-session",
            "oauth_session_id",
            "oauth_id_token",
        )
    }
}
