// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.auth

import io.github.celestial0579.owuiclient.data.api.ApiException
import io.github.celestial0579.owuiclient.data.api.ProbeResult
import io.github.celestial0579.owuiclient.data.api.ProxyLoginRequiredException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Single-flight coordination of the forward-auth proxy login. Any number of callers may wait;
 * the UI shows one login WebView while [pending] is non-null and calls [complete].
 */
class ProxyGate {
    data class Request(val id: Long, val loginUrl: String?)

    private val _pending = MutableStateFlow<Request?>(null)
    val pending: StateFlow<Request?> = _pending.asStateFlow()

    private var deferred: CompletableDeferred<Boolean>? = null
    private var nextId = 1L

    suspend fun awaitLogin(loginUrl: String?): Boolean {
        val d = synchronized(this) {
            deferred ?: CompletableDeferred<Boolean>().also {
                deferred = it
                _pending.value = Request(nextId++, loginUrl)
            }
        }
        return d.await()
    }

    fun complete(success: Boolean) {
        val d = synchronized(this) {
            val current = deferred
            deferred = null
            _pending.value = null
            current
        }
        d?.complete(success)
    }
}

/** Runs API calls and handles proxy logins: probe heuristics, wait for the login, replay once. */
class ProxyHandler(
    private val gate: ProxyGate,
    private val probe: suspend () -> ProbeResult,
) {
    suspend fun <T> run(block: suspend () -> T): T {
        try {
            return block()
        } catch (e: ProxyLoginRequiredException) {
            handle(e)
        }
        try {
            return block()
        } catch (e: ProxyLoginRequiredException) {
            throw ApiException.ProxyLoop()
        }
    }

    /** Waits for a successful proxy login or throws. */
    suspend fun handle(e: ProxyLoginRequiredException) {
        if (!e.definite) {
            // Heuristic match (HTML where JSON was expected, 403 HTML ...): only a probe decides.
            when (probe()) {
                ProbeResult.PROXY -> Unit
                ProbeResult.OK -> throw ApiException.UnexpectedHtml()
                ProbeResult.ERROR -> throw ApiException.NotOpenWebUi()
            }
        }
        if (!gate.awaitLogin(e.loginUrl)) throw ApiException.ProxyLoginCancelled()
    }
}
