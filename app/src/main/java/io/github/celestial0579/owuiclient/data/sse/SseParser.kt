// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.sse

/** One server-sent event (WHATWG `text/event-stream`). */
data class SseEvent(val event: String?, val data: String)

/**
 * Incremental SSE parser. Chunks may split lines (and CRLF pairs) anywhere.
 * Not thread-safe; use one instance per stream.
 */
class SseParser {
    private val line = StringBuilder()
    private val data = StringBuilder()
    private var hasData = false
    private var eventName: String? = null
    private var lastWasCr = false

    fun feed(chunk: String): List<SseEvent> {
        val out = ArrayList<SseEvent>(2)
        for (c in chunk) {
            when (c) {
                '\n' -> {
                    if (lastWasCr) {
                        lastWasCr = false
                    } else {
                        processLine(out)
                    }
                }
                '\r' -> {
                    lastWasCr = true
                    processLine(out)
                }
                else -> {
                    lastWasCr = false
                    line.append(c)
                }
            }
        }
        return out
    }

    /** End of stream: dispatches a final event that was not terminated by a blank line. */
    fun finish(): List<SseEvent> {
        val out = ArrayList<SseEvent>(1)
        if (line.isNotEmpty()) processLine(out)
        dispatch(out)
        return out
    }

    private fun processLine(out: MutableList<SseEvent>) {
        val l = line.toString()
        line.setLength(0)
        if (l.isEmpty()) {
            dispatch(out)
            return
        }
        if (l.startsWith(":")) return
        val colon = l.indexOf(':')
        val field = if (colon < 0) l else l.substring(0, colon)
        var value = if (colon < 0) "" else l.substring(colon + 1)
        if (value.startsWith(" ")) value = value.substring(1)
        when (field) {
            "data" -> {
                if (hasData) data.append('\n')
                data.append(value)
                hasData = true
            }
            "event" -> eventName = value
            else -> Unit // id, retry and unknown fields are not needed
        }
    }

    private fun dispatch(out: MutableList<SseEvent>) {
        if (hasData) out.add(SseEvent(eventName, data.toString()))
        data.setLength(0)
        hasData = false
        eventName = null
    }
}
