// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.sse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SseParserTest {

    private fun parseAll(vararg chunks: String): List<SseEvent> {
        val parser = SseParser()
        val out = ArrayList<SseEvent>()
        chunks.forEach { out += parser.feed(it) }
        out += parser.finish()
        return out
    }

    private fun decodeAll(events: List<SseEvent>): List<ChatStreamEvent> = events.flatMap { ChatStreamDecoder.decode(it) }

    @Test
    fun parsesSimpleEvents() {
        val events = parseAll("data: {\"a\":1}\n\ndata: [DONE]\n\n")
        assertEquals(listOf("{\"a\":1}", "[DONE]"), events.map { it.data })
    }

    @Test
    fun handlesChunksSplitAnywhereIncludingCrLf() {
        val full = "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"Hel\"}}]}\r\n\r\n" +
            "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"lo\"}}]}\r\n\r\ndata: [DONE]\r\n\r\n"
        // Feed one character at a time: every split position is exercised.
        val events = parseAll(*full.map { it.toString() }.toTypedArray())
        val decoded = decodeAll(events)
        val text = decoded.filterIsInstance<ChatStreamEvent.Delta>().joinToString("") { it.content }
        assertEquals("Hello", text)
        assertEquals(ChatStreamEvent.Done, decoded.last())
    }

    @Test
    fun splitInsideJsonAcrossChunks() {
        val events = parseAll("data: {\"choices\":[{\"del", "ta\":{\"content\":\"x\"}}]}\n", "\n")
        assertEquals(listOf(ChatStreamEvent.Delta("x")), decodeAll(events))
    }

    @Test
    fun multiLineDataIsJoinedAndCommentsIgnored() {
        val events = parseAll(": keep-alive\n", "event: message\ndata: line1\ndata: line2\n\n")
        assertEquals(1, events.size)
        assertEquals("message", events[0].event)
        assertEquals("line1\nline2", events[0].data)
    }

    @Test
    fun finalEventWithoutBlankLineIsFlushed() {
        val events = parseAll("data: [DONE]")
        assertEquals(listOf(ChatStreamEvent.Done), decodeAll(events))
    }

    @Test
    fun doneMarker() {
        assertEquals(listOf(ChatStreamEvent.Done), ChatStreamDecoder.decode(SseEvent(null, "[DONE]")))
    }

    @Test
    fun errorEventInsideStream() {
        val events = parseAll("data: {\"error\":{\"message\":\"Model not found\"}}\n\ndata: [DONE]\n\n")
        val decoded = decodeAll(events)
        assertEquals(ChatStreamEvent.Error("Model not found"), decoded[0])
        assertEquals(ChatStreamEvent.Done, decoded[1])
    }

    @Test
    fun errorAsPlainStringAndDetail() {
        assertEquals(
            listOf(ChatStreamEvent.Error("boom")),
            ChatStreamDecoder.decode(SseEvent(null, "{\"error\":\"boom\"}")),
        )
        assertEquals(
            listOf(ChatStreamEvent.Error("Upstream failed")),
            ChatStreamDecoder.decode(SseEvent(null, "{\"detail\":\"Upstream failed\"}")),
        )
    }

    @Test
    fun unknownOpenWebUiEventsAreIgnoredSafely() {
        val sources = "{\"sources\":[{\"source\":{\"id\":\"s1\",\"name\":\"doc\"},\"document\":[\"x\"],\"metadata\":[{}]}]}"
        val status = "{\"type\":\"status\",\"data\":{\"description\":\"Searching\",\"done\":false}}"
        val d1 = ChatStreamDecoder.decode(SseEvent(null, sources))
        val d2 = ChatStreamDecoder.decode(SseEvent(null, status))
        assertTrue(d1.single() is ChatStreamEvent.Other)
        assertTrue(d2.single() is ChatStreamEvent.Other)
        assertTrue(ChatStreamDecoder.decode(SseEvent(null, "not json")).isEmpty())
        assertTrue(ChatStreamDecoder.decode(SseEvent(null, "[1,2]")).isEmpty())
    }

    @Test
    fun reasoningFinishReasonAndUsage() {
        val chunk = "{\"choices\":[{\"index\":0,\"delta\":{\"reasoning_content\":\"think\"},\"finish_reason\":\"stop\"}]," +
            "\"usage\":{\"prompt_tokens\":3,\"completion_tokens\":5,\"total_tokens\":8}}"
        val decoded = ChatStreamDecoder.decode(SseEvent(null, chunk))
        assertEquals(ChatStreamEvent.Delta("", "think"), decoded[0])
        assertEquals(ChatStreamEvent.Finish("stop"), decoded[1])
        assertTrue(decoded[2] is ChatStreamEvent.Usage)
    }

    @Test
    fun nullErrorFieldIsNotAnError() {
        val chunk = "{\"error\":null,\"choices\":[{\"index\":0,\"delta\":{\"content\":\"ok\"}}]}"
        assertEquals(listOf(ChatStreamEvent.Delta("ok")), ChatStreamDecoder.decode(SseEvent(null, chunk)))
    }

    @Test
    fun roleOnlyChunkProducesNothing() {
        val chunk = "{\"choices\":[{\"index\":0,\"delta\":{\"role\":\"assistant\"},\"finish_reason\":null}]}"
        assertTrue(ChatStreamDecoder.decode(SseEvent(null, chunk)).isEmpty())
    }

    @Test
    fun nonStreamingBody() {
        val body = "{\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\",\"content\":\"Hi\"},\"finish_reason\":\"stop\"}]}"
        val decoded = ChatStreamDecoder.decodeNonStreaming(body)
        assertEquals(ChatStreamEvent.Delta("Hi"), decoded[0])
    }
}
