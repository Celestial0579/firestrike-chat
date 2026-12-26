// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.api

import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response

/** Request tag: never attach the stored credential to this request. */
object NoAuth

/** Supplies the current bearer credential; implemented by the session manager. */
interface TokenProvider {
    /** Current token, refreshed proactively when it is about to expire. Blocking. */
    fun token(): String?

    /** Called after Open WebUI answered 401 for [failedToken]; returns a new token or null. */
    fun refreshAfterUnauthorized(failedToken: String): String?
}

/**
 * Headers that make proxies answer API style (401 instead of a login page where they support it).
 * No Origin/Referer is ever sent, so Open WebUI treats the app as a native client.
 */
class DefaultHeadersInterceptor(private val userAgent: String) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val builder = request.newBuilder()
            .header("X-Requested-With", "XMLHttpRequest")
            .header("User-Agent", userAgent)
        if (request.header("Accept") == null) builder.header("Accept", "application/json")
        return chain.proceed(builder.build())
    }
}

/** Adds `Authorization: Bearer` for requests to the configured server and retries once after a refresh. */
class AuthInterceptor(
    private val tokens: TokenProvider,
    private val server: () -> ServerUrl?,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val srv = server()
        if (request.tag(NoAuth::class.java) != null || request.header("Authorization") != null ||
            srv == null || !srv.isSameOrigin(request.url)
        ) {
            return chain.proceed(request)
        }
        val token = tokens.token() ?: return chain.proceed(request)
        val response = chain.proceed(request.withBearer(token))
        if (response.code != 401) return response
        // Open WebUI also answers 401 for things unrelated to the credential (a missing chat,
        // ACCESS_PROHIBITED). Only a rejected token justifies a refresh or a local sign-out.
        val detail = parseDetail(response.peekBody(DETAIL_PEEK_BYTES).string())
        if (!isTokenRejection(detail)) return response
        val fresh = tokens.refreshAfterUnauthorized(token) ?: return response
        response.close()
        return chain.proceed(request.withBearer(fresh))
    }

    private fun Request.withBearer(token: String): Request =
        newBuilder().header("Authorization", "Bearer $token").build()

    private companion object {
        const val DETAIL_PEEK_BYTES = 4096L
    }
}

/** Turns forward-auth proxy answers into [ProxyLoginRequiredException]. */
class ProxyDetectInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        val contentType = response.header("Content-Type")
        val needsBody = response.code == 401 || response.code == 403 || response.code == 407 ||
            (response.isSuccessful && contentType?.contains("text/html", ignoreCase = true) == true)
        val body = if (needsBody) response.peekBody(PEEK_BYTES).string() else ""
        val verdict = ProxyLoginDetector.classify(request.url, response.code, response.headers, contentType, body)
        if (verdict is ProxyVerdict.ProxyLogin) {
            response.close()
            throw ProxyLoginRequiredException(verdict.loginUrl, verdict.definite)
        }
        return response
    }

    private companion object {
        const val PEEK_BYTES = 4096L
    }
}

/**
 * Follows redirects that stay on the same origin (scheme, host and port) and are not proxy
 * login hops (for example a trailing-slash redirect). The followed request keeps the
 * `Authorization` header, so a redirect to another port or scheme is never followed.
 * Everything else stays visible to [ProxyDetectInterceptor].
 */
class SameHostRedirectInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        var request = chain.request()
        var response = chain.proceed(request)
        var hops = 0
        while (response.code in REDIRECT_CODES && hops < MAX_HOPS) {
            val location = response.header("Location") ?: break
            val target = request.url.resolve(location) ?: break
            if (!isInternal(request.url, target)) break
            hops++
            val keepMethod = response.code == 307 || response.code == 308
            val builder = request.newBuilder().url(target)
            if (!keepMethod && request.method != "GET" && request.method != "HEAD") {
                builder.method("GET", null).removeHeader("Content-Type").removeHeader("Content-Length")
            }
            response.close()
            request = builder.build()
            response = chain.proceed(request)
        }
        return response
    }

    private fun isInternal(from: HttpUrl, to: HttpUrl): Boolean =
        from.scheme == to.scheme && from.host == to.host && from.port == to.port &&
            !ProxyLoginDetector.hasProxyMarker(to)

    private companion object {
        val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        const val MAX_HOPS = 5
    }
}
