// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.socket

import io.github.celestial0579.owuiclient.data.api.OwuiJson
import io.github.celestial0579.owuiclient.data.api.str
import io.github.celestial0579.owuiclient.data.api.stringOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/** Engine.IO v4 packet (one WebSocket text frame). Binary frames are not used by Open WebUI. */
sealed interface EnginePacket {
    /** `0{...}`: handshake with the Engine.IO session id and the server's ping timing. */
    data class Open(val sid: String, val pingIntervalMs: Long, val pingTimeoutMs: Long) : EnginePacket

    data object Close : EnginePacket

    /** `2`: the server pings (Engine.IO v4); the client answers [Pong] with the same data. */
    data class Ping(val data: String) : EnginePacket

    data class Pong(val data: String) : EnginePacket

    /** `4...`: a Socket.IO packet. */
    data class Message(val data: String) : EnginePacket

    data object Upgrade : EnginePacket

    data object Noop : EnginePacket
}

/** Engine.IO v4 text encoding (https://socket.io/docs/v4/engine-io-protocol/). */
object EngineIo {
    const val PROTOCOL = 4

    /** python-engineio defaults, used when the handshake leaves them out. */
    private const val DEFAULT_PING_INTERVAL_MS = 25_000L
    private const val DEFAULT_PING_TIMEOUT_MS = 20_000L

    /** Null for empty, unknown or malformed frames. */
    fun decode(frame: String): EnginePacket? {
        if (frame.isEmpty()) return null
        val rest = frame.substring(1)
        return when (frame[0]) {
            '0' -> {
                val obj = parseObject(rest) ?: return null
                val sid = obj.str("sid") ?: return null
                EnginePacket.Open(
                    sid = sid,
                    pingIntervalMs = (obj["pingInterval"] as? JsonPrimitive)?.longOrNull ?: DEFAULT_PING_INTERVAL_MS,
                    pingTimeoutMs = (obj["pingTimeout"] as? JsonPrimitive)?.longOrNull ?: DEFAULT_PING_TIMEOUT_MS,
                )
            }
            '1' -> EnginePacket.Close
            '2' -> EnginePacket.Ping(rest)
            '3' -> EnginePacket.Pong(rest)
            '4' -> EnginePacket.Message(rest)
            '5' -> EnginePacket.Upgrade
            '6' -> EnginePacket.Noop
            else -> null
        }
    }

    fun encode(packet: EnginePacket): String = when (packet) {
        is EnginePacket.Open -> "0" + buildString {
            append("{\"sid\":")
            append(OwuiJson.encodeToString(JsonElement.serializer(), JsonPrimitive(packet.sid)))
            append(",\"pingInterval\":").append(packet.pingIntervalMs)
            append(",\"pingTimeout\":").append(packet.pingTimeoutMs)
            append('}')
        }
        EnginePacket.Close -> "1"
        is EnginePacket.Ping -> "2" + packet.data
        is EnginePacket.Pong -> "3" + packet.data
        is EnginePacket.Message -> "4" + packet.data
        EnginePacket.Upgrade -> "5"
        EnginePacket.Noop -> "6"
    }
}

/** Socket.IO v5 packet (inside an Engine.IO message). */
sealed interface SocketPacket {
    val namespace: String

    /** Client: `0{auth}`; server: `0{"sid": ...}`. */
    data class Connect(override val namespace: String, val data: JsonObject?) : SocketPacket

    data class Disconnect(override val namespace: String) : SocketPacket

    /** `2[name, args...]`, with an [ackId] when the sender waits for an answer. */
    data class Event(
        override val namespace: String,
        val ackId: Long?,
        val name: String,
        val args: List<JsonElement>,
    ) : SocketPacket {
        override fun toString(): String = "Event(name=$name, ack=$ackId, args=${args.size})"
    }

    /** `3<id>[args...]`: answer to an event with an ack id. */
    data class Ack(override val namespace: String, val ackId: Long, val args: List<JsonElement>) : SocketPacket {
        override fun toString(): String = "Ack(id=$ackId, args=${args.size})"
    }

    /** `4{"message": ...}`: the server refused the connection (for example a rejected token). */
    data class ConnectError(override val namespace: String, val message: String?) : SocketPacket
}

/** Socket.IO v5 text encoding (https://socket.io/docs/v4/socket-io-protocol/). */
object SocketIo {
    const val DEFAULT_NAMESPACE = "/"

    /** Null for binary packets (types 5 and 6, not used by Open WebUI) and malformed packets. */
    fun decode(text: String): SocketPacket? {
        if (text.isEmpty()) return null
        val type = text[0]
        if (type !in '0'..'4') return null
        var i = 1
        var namespace = DEFAULT_NAMESPACE
        if (i < text.length && text[i] == '/') {
            val comma = text.indexOf(',', i)
            if (comma < 0) {
                namespace = text.substring(i)
                i = text.length
            } else {
                namespace = text.substring(i, comma)
                i = comma + 1
            }
        }
        val idStart = i
        while (i < text.length && text[i].isDigit()) i++
        val ackId = if (i > idStart) text.substring(idStart, i).toLongOrNull() ?: return null else null
        val payload = text.substring(i)
        val json: JsonElement? = if (payload.isEmpty()) null else parse(payload) ?: return null
        return when (type) {
            '0' -> SocketPacket.Connect(namespace, json as? JsonObject)
            '1' -> SocketPacket.Disconnect(namespace)
            '2' -> {
                val array = json as? JsonArray ?: return null
                val name = array.firstOrNull().stringOrNull ?: return null
                SocketPacket.Event(namespace, ackId, name, array.drop(1))
            }
            '3' -> {
                val id = ackId ?: return null
                SocketPacket.Ack(namespace, id, (json as? JsonArray)?.toList().orEmpty())
            }
            else -> SocketPacket.ConnectError(
                namespace,
                (json as? JsonObject)?.str("message") ?: json.stringOrNull,
            )
        }
    }

    fun encode(packet: SocketPacket): String {
        val head = StringBuilder()
        val payload: JsonElement? = when (packet) {
            is SocketPacket.Connect -> {
                head.append('0')
                packet.data
            }
            is SocketPacket.Disconnect -> {
                head.append('1')
                null
            }
            is SocketPacket.Event -> {
                head.append('2')
                JsonArray(listOf(JsonPrimitive(packet.name)) + packet.args)
            }
            is SocketPacket.Ack -> {
                head.append('3')
                JsonArray(packet.args)
            }
            is SocketPacket.ConnectError -> {
                head.append('4')
                packet.message?.let { JsonObject(mapOf("message" to JsonPrimitive(it))) }
            }
        }
        if (packet.namespace != DEFAULT_NAMESPACE) head.append(packet.namespace).append(',')
        when (packet) {
            is SocketPacket.Event -> packet.ackId?.let { head.append(it) }
            is SocketPacket.Ack -> head.append(packet.ackId)
            else -> Unit
        }
        if (payload != null) head.append(OwuiJson.encodeToString(JsonElement.serializer(), payload))
        return head.toString()
    }

    private fun parse(text: String): JsonElement? = try {
        OwuiJson.parseToJsonElement(text)
    } catch (e: IllegalArgumentException) {
        null
    }
}

private fun parseObject(text: String): JsonObject? = try {
    OwuiJson.parseToJsonElement(text) as? JsonObject
} catch (e: IllegalArgumentException) {
    null
}
