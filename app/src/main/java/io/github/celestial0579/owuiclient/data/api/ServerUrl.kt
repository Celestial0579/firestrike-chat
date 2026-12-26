// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.api

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Outcome of [ServerUrl.parse]. */
sealed interface ServerUrlResult {
    data class Ok(val url: ServerUrl) : ServerUrlResult
    data object Empty : ServerUrlResult
    data object Invalid : ServerUrlResult
    data object UnsupportedScheme : ServerUrlResult
}

/**
 * Normalised server base URL: scheme, host, optional port and optional path prefix
 * (for servers behind a reverse proxy sub-path). Never has a trailing slash, query,
 * fragment or user info. The only source of a server address is user input.
 */
class ServerUrl private constructor(private val base: HttpUrl) {

    val isHttps: Boolean get() = base.isHttps
    val host: String get() = base.host
    val scheme: String get() = base.scheme
    val port: Int get() = base.port

    /** Origin with trailing slash, e.g. `https://openwebui.example/`. */
    val origin: String
        get() = HttpUrl.Builder().scheme(base.scheme).host(base.host).port(base.port).build().toString()

    /** Base including the path prefix with trailing slash; the web UI root. */
    val webRoot: String get() = toString() + "/"

    /** Resolve an absolute API path such as `/api/config` (may contain a query). */
    fun resolve(path: String): HttpUrl {
        require(path.startsWith("/")) { "path must start with /" }
        return (toString() + path).toHttpUrl()
    }

    fun isSameOrigin(url: HttpUrl): Boolean =
        url.scheme == base.scheme && url.host == base.host && url.port == base.port

    fun isSameOrigin(url: String): Boolean = url.toHttpUrlOrNull()?.let { isSameOrigin(it) } ?: false

    override fun toString(): String = base.toString().trimEnd('/')

    override fun equals(other: Any?): Boolean = other is ServerUrl && other.toString() == toString()

    override fun hashCode(): Int = toString().hashCode()

    companion object {
        /** Path suffixes users commonly paste from the browser address bar. */
        private val STRIP_SUFFIXES = listOf("/api/v1", "/api", "/auth")

        fun parse(input: String): ServerUrlResult {
            val trimmed = input.trim()
            if (trimmed.isEmpty()) return ServerUrlResult.Empty
            val schemeEnd = trimmed.indexOf("://")
            val withScheme = if (schemeEnd < 0) {
                "https://$trimmed"
            } else {
                val scheme = trimmed.substring(0, schemeEnd).lowercase()
                if (scheme != "http" && scheme != "https") return ServerUrlResult.UnsupportedScheme
                scheme + trimmed.substring(schemeEnd)
            }
            val parsed = withScheme.toHttpUrlOrNull() ?: return ServerUrlResult.Invalid
            if (parsed.host.isBlank()) return ServerUrlResult.Invalid

            var path = parsed.encodedPath.trimEnd('/')
            var changed = true
            while (changed) {
                changed = false
                for (suffix in STRIP_SUFFIXES) {
                    if (path.endsWith(suffix)) {
                        path = path.removeSuffix(suffix).trimEnd('/')
                        changed = true
                    }
                }
            }
            val normalised = parsed.newBuilder()
                .username("")
                .password("")
                .query(null)
                .fragment(null)
                .encodedPath(if (path.isEmpty()) "/" else path)
                .build()
            return ServerUrlResult.Ok(ServerUrl(normalised))
        }

        /** Restore a URL that was stored after a successful [parse]. */
        fun fromStored(value: String?): ServerUrl? =
            (value?.let { parse(it) } as? ServerUrlResult.Ok)?.url
    }
}
