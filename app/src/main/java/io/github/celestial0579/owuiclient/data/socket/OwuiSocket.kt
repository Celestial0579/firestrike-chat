// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.socket

import io.github.celestial0579.owuiclient.data.api.str
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A WebSocket to `/ws/socket.io/?EIO=4&transport=websocket`; implemented with OkHttp in OwuiApi. */
interface SocketTransport {
    /** Opens a connection. Callbacks may arrive on any thread. Throws when no server is set. */
    fun open(listener: Listener): Connection

    interface Listener {
        fun onText(text: String)

        /** The connection ended; [error] is null for a regular close. */
        fun onClosed(error: Throwable?)
    }

    interface Connection {
        fun send(text: String): Boolean

        fun close()
    }
}

sealed interface SocketState {
    /** Not connected; [failures] counts attempts in a row that did not reach a signed-in session. */
    data class Disconnected(val failures: Int) : SocketState

    data object Connecting : SocketState

    /** Signed in: [sid] is the Socket.IO session id the web app sends as `session_id`. */
    data class Connected(val sid: String, val userId: String) : SocketState {
        override fun toString(): String = "Connected"
    }
}

/**
 * Socket.IO client for Open WebUI over a single WebSocket (no long-polling), following the web
 * app (src/routes/+layout.svelte): path `/ws/socket.io`, token in the connect packet's `auth`,
 * `user-join` after connecting, `heartbeat` every [heartbeatMs], reconnects with
 * [ReconnectBackoff]. The server pings (Engine.IO v4); a missing ping counts as a lost
 * connection. Received `events` are published on [events].
 *
 * All protocol state lives in one coroutine that handles inputs in order, so no locking is
 * needed. [token] supplies the bearer token (session JWT or API key); null means "signed out".
 */
class OwuiSocket(
    private val scope: CoroutineScope,
    private val transport: SocketTransport,
    private val token: suspend () -> String?,
    private val backoff: ReconnectBackoff = ReconnectBackoff(),
    private val heartbeatMs: Long = DEFAULT_HEARTBEAT_MS,
) {
    private val _state = MutableStateFlow<SocketState>(SocketState.Disconnected(0))
    val state: StateFlow<SocketState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<ChatSocketEvent>(extraBufferCapacity = EVENT_BUFFER)
    val events: SharedFlow<ChatSocketEvent> = _events.asSharedFlow()

    private sealed interface Input {
        data object Start : Input
        data object Stop : Input
        data object Reconnect : Input
        class Text(val generation: Int, val text: String) : Input
        class Closed(val generation: Int) : Input
        class Timeout(val generation: Int) : Input
        class Heartbeat(val generation: Int) : Input
        class Send(val frame: String) : Input
    }

    private val inbox = Channel<Input>(Channel.UNLIMITED)

    // ---- owned by the loop coroutine
    private var wanted = false
    private var generation = 0
    private var connection: SocketTransport.Connection? = null
    private var pingWindowMs = CONNECT_TIMEOUT_MS
    private var currentToken: String? = null
    private var sid: String? = null
    private var joinAckId = -1L
    private var nextAckId = 0L
    private var failures = 0
    private var watchdog: Job? = null
    private var heartbeat: Job? = null
    private var retry: Job? = null

    init {
        scope.launch {
            for (input in inbox) {
                try {
                    handle(input)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // A broken frame or callback must not end the loop.
                    connectionLost()
                }
            }
        }
    }

    /** Connect (and keep reconnecting) until [stop]. */
    fun start() {
        inbox.trySend(Input.Start)
    }

    /** Disconnect and stay disconnected. */
    fun stop() {
        inbox.trySend(Input.Stop)
    }

    /** The session once connected, or null after [timeoutMs] (0 = only if connected now). */
    suspend fun awaitConnected(timeoutMs: Long): SocketState.Connected? {
        (state.value as? SocketState.Connected)?.let { return it }
        if (timeoutMs <= 0L) return null
        return withTimeoutOrNull(timeoutMs) { state.first { it is SocketState.Connected } as SocketState.Connected }
    }

    // ------------------------------------------------------------------ loop

    private suspend fun handle(input: Input) {
        when (input) {
            Input.Start -> {
                wanted = true
                if (connection == null && retry?.isActive != true) connect()
            }
            Input.Stop -> {
                wanted = false
                retry?.cancel()
                retry = null
                teardown(sayGoodbye = true)
                failures = 0
                backoff.reset()
                _state.value = SocketState.Disconnected(0)
            }
            Input.Reconnect -> if (wanted && connection == null) connect()
            is Input.Text -> if (input.generation == generation) onFrame(input.text)
            is Input.Closed -> if (input.generation == generation) connectionLost()
            is Input.Timeout -> if (input.generation == generation) connectionLost()
            is Input.Heartbeat -> if (input.generation == generation && _state.value is SocketState.Connected) {
                sendSocket(SocketPacket.Event(SocketIo.DEFAULT_NAMESPACE, null, HEARTBEAT_EVENT, listOf(JsonObject(emptyMap()))))
            }
            is Input.Send -> if (_state.value is SocketState.Connected) connection?.send(input.frame)
        }
    }

    private fun connect() {
        retry = null
        generation++
        val gen = generation
        sid = null
        _state.value = SocketState.Connecting
        val listener = object : SocketTransport.Listener {
            override fun onText(text: String) {
                inbox.trySend(Input.Text(gen, text))
            }

            override fun onClosed(error: Throwable?) {
                inbox.trySend(Input.Closed(gen))
            }
        }
        val opened = try {
            transport.open(listener)
        } catch (e: Exception) {
            null
        }
        if (opened == null) {
            connectionLost()
            return
        }
        connection = opened
        armWatchdog(CONNECT_TIMEOUT_MS)
    }

    private suspend fun onFrame(text: String) {
        when (val packet = EngineIo.decode(text)) {
            is EnginePacket.Open -> {
                pingWindowMs = packet.pingIntervalMs + packet.pingTimeoutMs
                armWatchdog(pingWindowMs)
                val t = token()
                if (t.isNullOrBlank()) {
                    connectionLost()
                    return
                }
                currentToken = t
                sendSocket(SocketPacket.Connect(SocketIo.DEFAULT_NAMESPACE, buildJsonObject { put("token", t) }))
            }
            is EnginePacket.Ping -> {
                connection?.send(EngineIo.encode(EnginePacket.Pong(packet.data)))
                armWatchdog(pingWindowMs)
            }
            is EnginePacket.Message -> SocketIo.decode(packet.data)?.let { onPacket(it) }
            EnginePacket.Close -> connectionLost()
            else -> Unit
        }
    }

    private suspend fun onPacket(packet: SocketPacket) {
        if (packet.namespace != SocketIo.DEFAULT_NAMESPACE) return
        when (packet) {
            is SocketPacket.Connect -> {
                val id = packet.data?.str("sid")
                val t = currentToken
                if (id == null || t == null) {
                    connectionLost()
                    return
                }
                sid = id
                // Like the web app: joins the user's room and confirms who the server sees.
                joinAckId = nextAckId++
                val auth = buildJsonObject { put("auth", buildJsonObject { put("token", t) }) }
                sendSocket(SocketPacket.Event(SocketIo.DEFAULT_NAMESPACE, joinAckId, USER_JOIN_EVENT, listOf(auth)))
            }
            is SocketPacket.Ack -> if (packet.ackId == joinAckId) {
                joinAckId = -1L
                val userId = (packet.args.firstOrNull() as? JsonObject)?.str("id")
                val session = sid
                if (userId == null || session == null) {
                    // Connected anonymously: the server would never send this session any events.
                    connectionLost()
                } else {
                    failures = 0
                    backoff.reset()
                    _state.value = SocketState.Connected(session, userId)
                    startHeartbeat()
                }
            }
            is SocketPacket.Event -> if (packet.name == ChatSocketEvent.NAME) {
                val ackId = packet.ackId
                val ack: ((JsonElement) -> Unit)? = if (ackId == null) {
                    null
                } else {
                    { value ->
                        val frame = EngineIo.encode(
                            EnginePacket.Message(SocketIo.encode(SocketPacket.Ack(SocketIo.DEFAULT_NAMESPACE, ackId, listOf(value)))),
                        )
                        inbox.trySend(Input.Send(frame))
                    }
                }
                ChatSocketEvent.parse(packet.args.firstOrNull(), ack)?.let { _events.emit(it) }
            }
            is SocketPacket.ConnectError -> connectionLost()
            is SocketPacket.Disconnect -> connectionLost()
        }
    }

    private fun sendSocket(packet: SocketPacket) {
        connection?.send(EngineIo.encode(EnginePacket.Message(SocketIo.encode(packet))))
    }

    /** Closes the connection and, while wanted, reconnects after the backoff delay. */
    private fun connectionLost() {
        val wasConnected = _state.value is SocketState.Connected
        teardown(sayGoodbye = false)
        if (!wasConnected) failures++
        _state.value = SocketState.Disconnected(failures)
        if (!wanted) return
        val wait = backoff.next()
        retry?.cancel()
        retry = scope.launch {
            delay(wait)
            inbox.send(Input.Reconnect)
        }
    }

    private fun teardown(sayGoodbye: Boolean) {
        watchdog?.cancel()
        watchdog = null
        heartbeat?.cancel()
        heartbeat = null
        val old = connection
        connection = null
        // Callbacks of the old connection are ignored from now on.
        generation++
        if (old != null) {
            if (sayGoodbye && sid != null) old.send(EngineIo.encode(EnginePacket.Message(SocketIo.encode(SocketPacket.Disconnect(SocketIo.DEFAULT_NAMESPACE)))))
            old.close()
        }
        sid = null
        joinAckId = -1L
        currentToken = null
    }

    private fun armWatchdog(ms: Long) {
        watchdog?.cancel()
        val gen = generation
        watchdog = scope.launch {
            delay(ms)
            inbox.send(Input.Timeout(gen))
        }
    }

    private fun startHeartbeat() {
        heartbeat?.cancel()
        val gen = generation
        heartbeat = scope.launch {
            while (true) {
                delay(heartbeatMs)
                inbox.send(Input.Heartbeat(gen))
            }
        }
    }

    companion object {
        /** The web app's default (`features.websocket_heartbeat_interval`, 30 s). */
        const val DEFAULT_HEARTBEAT_MS = 30_000L

        /** Time for the WebSocket upgrade and the Engine.IO handshake. */
        const val CONNECT_TIMEOUT_MS = 20_000L

        const val HEARTBEAT_EVENT = "heartbeat"
        const val USER_JOIN_EVENT = "user-join"
        private const val EVENT_BUFFER = 512
    }
}
