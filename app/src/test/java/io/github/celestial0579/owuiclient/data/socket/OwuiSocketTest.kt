// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.socket

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class OwuiSocketTest {
    private class FakeConnection(val listener: SocketTransport.Listener) : SocketTransport.Connection {
        val sent = mutableListOf<String>()
        var closed = false

        override fun send(text: String): Boolean {
            sent += text
            return true
        }

        override fun close() {
            closed = true
        }
    }

    private class FakeTransport : SocketTransport {
        val opened = mutableListOf<FakeConnection>()
        var failOpen = false

        override fun open(listener: SocketTransport.Listener): SocketTransport.Connection {
            if (failOpen) throw IOException("no server")
            return FakeConnection(listener).also { opened += it }
        }
    }

    private val transport = FakeTransport()

    private fun socket(scope: CoroutineScope, token: String? = "T") = OwuiSocket(
        scope = scope,
        transport = transport,
        token = { token },
        backoff = ReconnectBackoff(jitter = 0.0),
        heartbeatMs = 30_000,
    )

    /** Runs the server side of the handshake on the newest connection. */
    private fun TestScope.handshake(): FakeConnection {
        val conn = transport.opened.last()
        conn.listener.onText("""0{"sid":"e1","upgrades":[],"pingInterval":25000,"pingTimeout":20000}""")
        runCurrent()
        conn.listener.onText("""40{"sid":"s1"}""")
        runCurrent()
        // Like a real server: acknowledge with the id the client put on its user-join event.
        conn.listener.onText("""43${joinAckId(conn)}[{"id":"u1","name":"Example"}]""")
        runCurrent()
        return conn
    }

    /** Ack id of the newest `user-join` event on [conn] (it counts up across reconnects). */
    private fun joinAckId(conn: FakeConnection): String {
        val frame = conn.sent.last { it.contains("\"user-join\"") }
        return Regex("""^42(\d+)\["user-join"""").find(frame)?.groupValues?.get(1)
            ?: error("no ack id on user-join: $frame")
    }

    @Test
    fun handshakeSendsTokenAndJoinsLikeTheWebApp() = runTest {
        val socket = socket(backgroundScope)
        socket.start()
        runCurrent()
        assertEquals(1, transport.opened.size)
        assertEquals(SocketState.Connecting, socket.state.value)
        val conn = transport.opened[0]

        conn.listener.onText("""0{"sid":"e1","pingInterval":25000,"pingTimeout":20000}""")
        runCurrent()
        assertEquals("""40{"token":"T"}""", conn.sent.last())

        conn.listener.onText("""40{"sid":"s1"}""")
        runCurrent()
        assertEquals("""420["user-join",{"auth":{"token":"T"}}]""", conn.sent.last())
        assertEquals(SocketState.Connecting, socket.state.value)

        conn.listener.onText("""430[{"id":"u1","name":"Example"}]""")
        runCurrent()
        assertEquals(SocketState.Connected("s1", "u1"), socket.state.value)
    }

    @Test
    fun answersPingsAndSendsHeartbeats() = runTest {
        val socket = socket(backgroundScope)
        socket.start()
        runCurrent()
        val conn = handshake()
        conn.listener.onText("2")
        runCurrent()
        assertEquals("3", conn.sent.last())

        advanceTimeBy(30_001)
        runCurrent()
        assertEquals("""42["heartbeat",{}]""", conn.sent.last())
        assertTrue(socket.state.value is SocketState.Connected)
    }

    @Test
    fun eventsArePublishedAndAcksAreSent() = runTest {
        val socket = socket(backgroundScope)
        val received = mutableListOf<ChatSocketEvent>()
        backgroundScope.launch { socket.events.collect { received += it } }
        socket.start()
        runCurrent()
        val conn = handshake()

        conn.listener.onText(
            """42["events",{"chat_id":"c1","message_id":"m1","data":{"type":"status","data":{"description":"Searching"}}}]""",
        )
        conn.listener.onText(
            """4213["events",{"chat_id":"c1","message_id":"m1","data":{"type":"confirmation","data":{"title":"Run?"}}}]""",
        )
        conn.listener.onText("""42["other",{}]""")
        runCurrent()

        assertEquals(listOf("status", "confirmation"), received.map { it.type })
        assertEquals("c1", received[0].chatId)
        assertEquals("m1", received[0].messageId)
        assertNull(received[0].ack)
        val ack = received[1].ack
        assertNotNull(ack)
        ack!!(JsonPrimitive(true))
        runCurrent()
        assertEquals("""4313[true]""", conn.sent.last())
    }

    @Test
    fun missingPingsCountAsLostConnectionAndReconnect() = runTest {
        val socket = socket(backgroundScope)
        socket.start()
        runCurrent()
        val first = handshake()

        // pingInterval + pingTimeout without a ping.
        advanceTimeBy(45_001)
        runCurrent()
        assertTrue(first.closed)
        assertEquals(SocketState.Disconnected(0), socket.state.value)

        advanceTimeBy(1_001)
        runCurrent()
        assertEquals(2, transport.opened.size)
        val second = handshake()
        // The join on the new connection carries a new ack id; the old one must not count.
        assertEquals("1", joinAckId(second))
        assertEquals(SocketState.Connected("s1", "u1"), socket.state.value)
    }

    @Test
    fun refusedConnectionsBackOff() = runTest {
        val socket = socket(backgroundScope)
        socket.start()
        runCurrent()
        val first = transport.opened[0]
        first.listener.onText("""0{"sid":"e1","pingInterval":25000,"pingTimeout":20000}""")
        runCurrent()
        first.listener.onText("""44{"message":"Not authorized"}""")
        runCurrent()
        assertEquals(SocketState.Disconnected(1), socket.state.value)
        assertTrue(first.closed)

        advanceTimeBy(999)
        runCurrent()
        assertEquals(1, transport.opened.size)
        advanceTimeBy(2)
        runCurrent()
        assertEquals(2, transport.opened.size)

        // Second failure: the transport reports an error; the next try waits 2 s.
        transport.opened[1].listener.onClosed(IOException("reset"))
        runCurrent()
        assertEquals(SocketState.Disconnected(2), socket.state.value)
        advanceTimeBy(1_999)
        runCurrent()
        assertEquals(2, transport.opened.size)
        advanceTimeBy(2)
        runCurrent()
        assertEquals(3, transport.opened.size)

        // Callbacks of an old connection are ignored.
        first.listener.onText("""40{"sid":"old"}""")
        first.listener.onClosed(null)
        runCurrent()
        assertEquals(SocketState.Connecting, socket.state.value)
    }

    @Test
    fun anonymousJoinAndMissingTokenAreFailures() = runTest {
        val socket = socket(backgroundScope)
        socket.start()
        runCurrent()
        val conn = transport.opened[0]
        conn.listener.onText("""0{"sid":"e1"}""")
        runCurrent()
        conn.listener.onText("""40{"sid":"s1"}""")
        runCurrent()
        // The server does not know the token: user-join answers without a user.
        conn.listener.onText("""430[null]""")
        runCurrent()
        assertEquals(SocketState.Disconnected(1), socket.state.value)
        socket.stop()
        runCurrent()

        val signedOut = OwuiSocket(backgroundScope, transport, token = { null }, backoff = ReconnectBackoff(jitter = 0.0))
        signedOut.start()
        runCurrent()
        val next = transport.opened.last()
        next.listener.onText("""0{"sid":"e2"}""")
        runCurrent()
        assertTrue(next.sent.isEmpty())
        assertTrue(next.closed)
        assertEquals(SocketState.Disconnected(1), signedOut.state.value)
    }

    @Test
    fun failingTransportIsRetried() = runTest {
        transport.failOpen = true
        val socket = socket(backgroundScope)
        socket.start()
        runCurrent()
        assertEquals(SocketState.Disconnected(1), socket.state.value)
        transport.failOpen = false
        advanceTimeBy(1_001)
        runCurrent()
        assertEquals(1, transport.opened.size)
        assertEquals(SocketState.Connecting, socket.state.value)
    }

    @Test
    fun stopSaysGoodbyeAndStaysDisconnected() = runTest {
        val socket = socket(backgroundScope)
        socket.start()
        runCurrent()
        val conn = handshake()
        socket.stop()
        runCurrent()
        assertEquals("41", conn.sent.last())
        assertTrue(conn.closed)
        assertEquals(SocketState.Disconnected(0), socket.state.value)
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(1, transport.opened.size)
    }

    @Test
    fun awaitConnectedWaitsForTheSession() = runTest {
        val socket = socket(backgroundScope)
        assertNull(socket.awaitConnected(0))
        socket.start()
        runCurrent()
        val waiting = async { socket.awaitConnected(5_000) }
        runCurrent()
        assertFalse(waiting.isCompleted)
        handshake()
        assertEquals("s1", waiting.await()?.sid)

        val timedOut = async { OwuiSocket(backgroundScope, FakeTransport(), token = { "T" }).awaitConnected(1_000) }
        advanceTimeBy(1_001)
        assertNull(timedOut.await())
    }
}
