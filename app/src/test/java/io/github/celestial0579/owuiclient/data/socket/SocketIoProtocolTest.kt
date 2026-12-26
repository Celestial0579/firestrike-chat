// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.socket

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SocketIoProtocolTest {
    @Test
    fun engineOpenReadsSessionAndPingTiming() {
        val open = EngineIo.decode("""0{"sid":"abc","upgrades":[],"pingInterval":25000,"pingTimeout":20000,"maxPayload":1000000}""")
        assertEquals(EnginePacket.Open("abc", 25_000, 20_000), open)
    }

    @Test
    fun engineOpenWithoutTimingUsesDefaults() {
        assertEquals(EnginePacket.Open("x", 25_000, 20_000), EngineIo.decode("""0{"sid":"x"}"""))
    }

    @Test
    fun engineSimplePackets() {
        assertEquals(EnginePacket.Close, EngineIo.decode("1"))
        assertEquals(EnginePacket.Ping(""), EngineIo.decode("2"))
        assertEquals(EnginePacket.Ping("probe"), EngineIo.decode("2probe"))
        assertEquals(EnginePacket.Pong(""), EngineIo.decode("3"))
        assertEquals(EnginePacket.Message("40"), EngineIo.decode("440"))
        assertEquals(EnginePacket.Upgrade, EngineIo.decode("5"))
        assertEquals(EnginePacket.Noop, EngineIo.decode("6"))
    }

    @Test
    fun engineRejectsBrokenFrames() {
        assertNull(EngineIo.decode(""))
        assertNull(EngineIo.decode("9"))
        assertNull(EngineIo.decode("0not json"))
        assertNull(EngineIo.decode("""0{"pingInterval":1}"""))
    }

    @Test
    fun engineEncodeRoundTrips() {
        val packets = listOf(
            EnginePacket.Open("s\"1", 1000, 2000),
            EnginePacket.Close,
            EnginePacket.Ping(""),
            EnginePacket.Pong("probe"),
            EnginePacket.Message("""2["a"]"""),
            EnginePacket.Upgrade,
            EnginePacket.Noop,
        )
        for (p in packets) assertEquals(p, EngineIo.decode(EngineIo.encode(p)))
        assertEquals("3", EngineIo.encode(EnginePacket.Pong("")))
        assertEquals("""42["x"]""", EngineIo.encode(EnginePacket.Message("""2["x"]""")))
    }

    @Test
    fun socketConnectWithAuth() {
        val connect = SocketPacket.Connect(SocketIo.DEFAULT_NAMESPACE, buildJsonObject { put("token", "T") })
        assertEquals("""0{"token":"T"}""", SocketIo.encode(connect))
        assertEquals(
            SocketPacket.Connect("/", buildJsonObject { put("sid", "s1") }),
            SocketIo.decode("""0{"sid":"s1"}"""),
        )
        assertEquals(SocketPacket.Connect("/", null), SocketIo.decode("0"))
    }

    @Test
    fun socketEventsWithAndWithoutAck() {
        val event = SocketIo.decode("""2["events",{"chat_id":"c"}]""") as SocketPacket.Event
        assertEquals("events", event.name)
        assertNull(event.ackId)
        assertEquals(1, event.args.size)

        val withAck = SocketIo.decode("""212["events",{"a":1},2]""") as SocketPacket.Event
        assertEquals(12L, withAck.ackId)
        assertEquals(2, withAck.args.size)

        val encoded = SocketIo.encode(SocketPacket.Event("/", 3, "user-join", listOf(JsonObject(emptyMap()))))
        assertEquals("""23["user-join",{}]""", encoded)
        assertEquals("""2["heartbeat",{}]""", SocketIo.encode(SocketPacket.Event("/", null, "heartbeat", listOf(JsonObject(emptyMap())))))
    }

    @Test
    fun socketAckAndNamespace() {
        val ack = SocketIo.decode("""37[{"id":"u1","name":"N"}]""") as SocketPacket.Ack
        assertEquals(7L, ack.ackId)
        assertEquals("u1", ((ack.args[0] as JsonObject)["id"] as JsonPrimitive).content)
        assertEquals("""35[true]""", SocketIo.encode(SocketPacket.Ack("/", 5, listOf(JsonPrimitive(true)))))

        val ns = SocketIo.decode("""2/admin,4["x",1]""") as SocketPacket.Event
        assertEquals("/admin", ns.namespace)
        assertEquals(4L, ns.ackId)
        assertEquals("""2/admin,4["x",1]""", SocketIo.encode(ns))
        assertEquals(SocketPacket.Disconnect("/admin"), SocketIo.decode("1/admin,"))
        assertEquals("1", SocketIo.encode(SocketPacket.Disconnect("/")))
    }

    @Test
    fun socketConnectErrorAndBrokenPackets() {
        assertEquals(SocketPacket.ConnectError("/", "Not authorized"), SocketIo.decode("""4{"message":"Not authorized"}"""))
        assertNull(SocketIo.decode(""))
        assertNull(SocketIo.decode("5-0[]"))
        assertNull(SocketIo.decode("""2{"not":"an array"}"""))
        assertNull(SocketIo.decode("3[]"))
        assertNull(SocketIo.decode("2[broken"))
        assertEquals(SocketPacket.Ack("/", 1, emptyList()), SocketIo.decode("31"))
        assertEquals(JsonArray(emptyList()), JsonArray((SocketIo.decode("31[]") as SocketPacket.Ack).args))
    }
}
