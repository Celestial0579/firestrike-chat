// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.api

import kotlinx.serialization.json.JsonObject
import okhttp3.Headers
import okhttp3.HttpUrl

sealed interface ProxyVerdict {
    data object NotProxy : ProxyVerdict
    data class ProxyLogin(val loginUrl: String?, val definite: Boolean) : ProxyVerdict
}

/**
 * Generic detection of a forward-auth proxy (authentik, Authelia, oauth2-proxy, Pomerium,
 * Cloudflare Access, ...) answering in front of Open WebUI. Pure function, see docs/ROADMAP.md
 * and README for the rules. Open WebUI's own errors are FastAPI JSON `{"detail": ...}`.
 */
object ProxyLoginDetector {

    private val PATH_MARKERS = listOf(
        "/outpost.goauthentik.io/",
        "/application/o/authorize",
        "/oauth2/start",
        "/oauth2/sign_in",
        "/.pomerium/",
        "/cdn-cgi/access/",
    )
    private val QUERY_MARKERS = setOf("rd", "pomerium_redirect_uri", "redirect_url")

    fun hasProxyMarker(url: HttpUrl): Boolean {
        val path = url.encodedPath.lowercase()
        if (PATH_MARKERS.any { path.contains(it) }) return true
        if (url.host.endsWith("cloudflareaccess.com")) return true
        return url.queryParameterNames.any { it.lowercase() in QUERY_MARKERS }
    }

    fun classify(
        requestUrl: HttpUrl,
        code: Int,
        headers: Headers,
        contentType: String?,
        body: String,
    ): ProxyVerdict {
        val ct = contentType?.lowercase().orEmpty()
        return when {
            code in 300..399 -> classifyRedirect(requestUrl, headers["Location"])
            code == 407 -> ProxyVerdict.ProxyLogin(headers["Location"], true)
            code == 401 -> classify401(requestUrl, headers, ct, body)
            code == 403 ->
                if (ct.contains("text/html")) ProxyVerdict.ProxyLogin(null, false) else ProxyVerdict.NotProxy
            code in 200..299 ->
                if (ct.contains("text/html") && requestUrl.encodedPath.contains("/api/")) {
                    ProxyVerdict.ProxyLogin(null, false)
                } else {
                    ProxyVerdict.NotProxy
                }
            else -> ProxyVerdict.NotProxy
        }
    }

    private fun classifyRedirect(requestUrl: HttpUrl, location: String?): ProxyVerdict {
        if (location.isNullOrBlank()) return ProxyVerdict.NotProxy
        val target = requestUrl.resolve(location) ?: return ProxyVerdict.ProxyLogin(location, true)
        return if (target.host != requestUrl.host || hasProxyMarker(target)) {
            ProxyVerdict.ProxyLogin(target.toString(), true)
        } else {
            ProxyVerdict.NotProxy
        }
    }

    private fun classify401(requestUrl: HttpUrl, headers: Headers, ct: String, body: String): ProxyVerdict {
        headers["Location"]?.let { loc ->
            return ProxyVerdict.ProxyLogin(requestUrl.resolve(loc)?.toString() ?: loc, true)
        }
        val www = headers.values("WWW-Authenticate").joinToString(" ").lowercase()
        if (headers["Proxy-Authenticate"] != null || www.contains("basic") ||
            www.contains("oauth-authorization-server")
        ) {
            return ProxyVerdict.ProxyLogin(null, true)
        }
        if (ct.contains("text/html") || ct.contains("text/plain")) return ProxyVerdict.ProxyLogin(null, true)
        if (ct.contains("json")) {
            val obj = try {
                OwuiJson.parseToJsonElement(body) as? JsonObject
            } catch (e: IllegalArgumentException) {
                null
            } ?: return ProxyVerdict.NotProxy
            return when {
                obj.isEmpty() -> ProxyVerdict.ProxyLogin(null, true)
                obj.containsKey("error") && obj.containsKey("request_id") -> ProxyVerdict.ProxyLogin(null, true)
                else -> ProxyVerdict.NotProxy
            }
        }
        return if (body.isBlank()) ProxyVerdict.ProxyLogin(null, false) else ProxyVerdict.NotProxy
    }
}
