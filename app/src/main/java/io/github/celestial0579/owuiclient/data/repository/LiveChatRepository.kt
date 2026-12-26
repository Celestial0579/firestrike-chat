// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.repository

import io.github.celestial0579.owuiclient.data.api.OwuiApi
import io.github.celestial0579.owuiclient.data.auth.ProxyHandler
import io.github.celestial0579.owuiclient.data.chat.LivePayload
import io.github.celestial0579.owuiclient.data.chat.LiveStart
import io.github.celestial0579.owuiclient.data.chat.ServerFeatures
import io.github.celestial0579.owuiclient.data.settings.SettingsStore
import io.github.celestial0579.owuiclient.data.socket.ChatSocketEvent
import io.github.celestial0579.owuiclient.data.socket.OwuiSocket
import io.github.celestial0579.owuiclient.data.socket.SocketState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject

/**
 * Server-managed chats: the live connection (socket.io) and the calls that start and stop
 * answers on the server. The socket is open only while someone holds it ([hold]: a visible
 * chat screen, a running answer), the setting is on and the server offers it
 * ([ServerFeatures.supportsServerManaged]). [supported] probes `/api/config` once per server.
 */
class LiveChatRepository(
    private val api: OwuiApi,
    private val proxy: ProxyHandler,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
    private val socket: OwuiSocket,
) {
    /** All chat events of the signed-in user (all chats, also from other devices). */
    val events: SharedFlow<ChatSocketEvent> get() = socket.events

    private val holders = HashSet<Any>()
    private val reconcileMutex = Mutex()

    private class Support(val server: String, val supported: Boolean)

    @Volatile
    private var support: Support? = null

    /** Server the socket was started for. */
    private var socketServer: String? = null

    init {
        scope.launch {
            settings.state
                .map { it.serverManaged to it.server?.toString() }
                .distinctUntilChanged()
                .collect { reconcile() }
        }
    }

    /** Keeps the socket open for [owner] (no effect while the mode is off or not supported). */
    fun hold(owner: Any) {
        synchronized(holders) { holders.add(owner) }
        scope.launch { reconcile() }
    }

    fun release(owner: Any) {
        val changed = synchronized(holders) { holders.remove(owner) }
        if (changed) scope.launch { reconcile() }
    }

    /** The setting is on and the server offers server-managed chats. */
    suspend fun enabled(): Boolean = settings.current.serverManaged && supported()

    /** The server offers server-managed chats (cached per server; failures are not cached). */
    suspend fun supported(): Boolean {
        val server = settings.current.server?.toString() ?: return false
        val known = support
        if (known != null && known.server == server) return known.supported
        val config = try {
            api.getConfig(authenticated = false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return false
        }
        val result = ServerFeatures.supportsServerManaged(config)
        support = Support(server, result)
        return result
    }

    /**
     * Socket session id for one answer, held for [owner] (release it when the answer ends), or
     * null for direct mode: switched off, not supported, or no connection within a few seconds
     * (immediately after repeated failures; the socket keeps trying in the background).
     */
    suspend fun session(owner: Any): String? {
        if (!enabled()) return null
        synchronized(holders) { holders.add(owner) }
        reconcile()
        val state = socket.state.value
        val wait = if (state is SocketState.Disconnected && state.failures >= FAILURES_BEFORE_SKIP) 0L else CONNECT_WAIT_MS
        val connected = socket.awaitConnected(wait)
        if (connected == null) release(owner)
        return connected?.sid
    }

    /** Starts an answer on the server (body from [LivePayload.completionBody]). */
    suspend fun start(body: JsonObject): LiveStart = LivePayload.parseStart(proxy.run { api.startLiveCompletion(body) })

    /** Stops the chat's running answers on the server. */
    suspend fun cancel(chatId: String) = proxy.run { api.cancelChatRuns(chatId) }

    private suspend fun reconcile() {
        reconcileMutex.withLock {
            val held = synchronized(holders) { holders.isNotEmpty() }
            val server = settings.current.server?.toString()
            val want = held && server != null && enabled()
            if (!want || server != socketServer) {
                socket.stop()
                socketServer = null
            }
            if (want) {
                socketServer = server
                socket.start()
            }
        }
    }

    private companion object {
        const val CONNECT_WAIT_MS = 5_000L
        const val FAILURES_BEFORE_SKIP = 2
    }
}
