// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.chat

import io.github.celestial0579.owuiclient.data.api.OwuiJson
import io.github.celestial0579.owuiclient.data.api.obj
import io.github.celestial0579.owuiclient.data.api.str
import java.time.LocalDateTime
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Notes, earlier chats, web pages, recordings and "use entire document", as the web UI sends them. */
class AttachmentSourcesPayloadTest {

    private fun obj(json: String): JsonObject = OwuiJson.parseToJsonElement(json) as JsonObject

    private fun user(id: String, files: List<JsonObject>) =
        ChatMessage(
            id, null, emptyList(), "user", "Summarize", model = "m1", timestamp = 100,
            raw = AttachmentPayload.withFiles(JsonObject(emptyMap()), files),
        )

    @Test
    fun noteEntryKeepsOnlyTheLibraryPickerFields() {
        val note = obj(
            "{\"id\":\"n1\",\"title\":\"Plan\",\"data\":{\"content\":{\"md\":\"x\"}},\"is_pinned\":false," +
                "\"updated_at\":1700000000000000000,\"created_at\":1,\"user\":{\"id\":\"u\"}}",
        )
        val e = AttachmentPayload.noteEntry(note)
        // Same keys and order as {id, type, name: title, updated_at, status: "processed"}.
        assertEquals(
            "{\"id\":\"n1\",\"type\":\"note\",\"name\":\"Plan\",\"updated_at\":1700000000000000000,\"status\":\"processed\"}",
            e.toString(),
        )
        assertTrue(AttachmentPayload.isRetrievalEntry(e))
        assertEquals(AttachmentKind.NOTE, AttachmentPayload.kindOf(e))
        assertFalse("notes have no full-text switch", AttachmentPayload.supportsFullContext(e))
    }

    @Test
    fun chatEntryIsTheListItemWithTypeNameAndStatus() {
        val item = obj("{\"id\":\"c1\",\"title\":\"Trip\",\"updated_at\":5,\"created_at\":4}")
        val e = AttachmentPayload.chatEntry(item)
        assertEquals(
            "{\"id\":\"c1\",\"title\":\"Trip\",\"updated_at\":5,\"created_at\":4,\"type\":\"chat\",\"name\":\"Trip\",\"status\":\"processed\"}",
            e.toString(),
        )
        assertTrue(AttachmentPayload.isRetrievalEntry(e))
        assertEquals(AttachmentKind.CHAT, AttachmentPayload.kindOf(e))

        // Search results may carry a snippet; the web UI drops it (set to undefined).
        val searched = AttachmentPayload.chatEntry(obj("{\"id\":\"c2\",\"snippet\":\"…\"}"))
        assertNull(searched["snippet"])
        assertNull("no title, no name", searched["name"])
    }

    @Test
    fun urlsAreTrimmedValidatedAndDeduplicated() {
        val text = " https://example.org/a \n\nftp://example.org/f\nnot a url\nhttp://example.org/b\nhttps://example.org/a\n"
        assertEquals(listOf("https://example.org/a", "http://example.org/b"), AttachmentPayload.parseUrls(text))
        assertTrue(AttachmentPayload.parseUrls("example.org").isEmpty())
        assertTrue(AttachmentPayload.parseUrls("   ").isEmpty())
    }

    @Test
    fun webPageBecomesTextWithItsContentAndFullContext() {
        val response = obj(
            "{\"status\":true,\"type\":\"web\",\"name\":\"https://example.org/a\",\"url\":\"https://example.org/a\"," +
                "\"collection_name\":\"abc\",\"content\":\"Page text\",\"file\":null}",
        )
        val e = AttachmentPayload.webEntry("https://example.org/a", response)
        assertEquals(
            "{\"type\":\"text\",\"name\":\"https://example.org/a\",\"collection_name\":\"abc\",\"status\":\"uploaded\"," +
                "\"context\":\"full\",\"url\":\"https://example.org/a\",\"error\":\"\"," +
                "\"file\":{\"data\":{\"content\":\"Page text\"},\"meta\":{\"name\":\"https://example.org/a\",\"source\":\"https://example.org/a\"}}}",
            e.toString(),
        )
        assertTrue(AttachmentPayload.isRetrievalEntry(e))
        assertTrue(AttachmentPayload.isFullContext(e))
        assertTrue(AttachmentPayload.supportsFullContext(e))
        assertEquals(AttachmentKind.WEB, AttachmentPayload.kindOf(e))

        // Embedding bypassed: the server sends no collection; the text still travels inline.
        val bypass = AttachmentPayload.webEntry(
            "https://example.org/v",
            obj("{\"status\":true,\"type\":\"youtube\",\"name\":\"https://example.org/v\",\"url\":\"https://example.org/v\",\"collection_name\":null,\"content\":\"Transcript\"}"),
        )
        assertEquals(JsonNull, bypass["collection_name"])
        assertEquals("Transcript", bypass.obj("file")?.obj("data")?.str("content"))
    }

    @Test
    fun fileBehindAUrlBecomesAnUploadedFile() {
        val response = obj(
            "{\"status\":true,\"type\":\"file\",\"name\":\"report.pdf\",\"url\":\"https://example.org/report.pdf\",\"collection_name\":null," +
                "\"file\":{\"id\":\"f9\",\"filename\":\"report.pdf\",\"meta\":{\"name\":\"report.pdf\",\"content_type\":\"application/pdf\",\"size\":42,\"collection_name\":\"file-f9\"}}}",
        )
        val e = AttachmentPayload.webEntry("https://example.org/report.pdf", response)
        assertEquals("file", e.str("type"))
        assertEquals("report.pdf", e.str("name"))
        assertEquals("f9", e.str("id"))
        assertEquals("f9", e.str("url"))
        assertEquals("application/pdf", e.str("content_type"))
        assertEquals(JsonPrimitive(42), e["size"])
        assertEquals("file-f9", e.str("collection_name"))
        assertEquals("full", e.str("context"))
        assertEquals("f9", e.obj("file")?.str("id"))
        assertTrue(AttachmentPayload.isRetrievalEntry(e))
        assertEquals(listOf("type", "name", "collection_name", "status", "context", "url", "error", "file", "id", "content_type", "size"), e.keys.toList())
    }

    @Test
    fun imageBehindAUrlGoesToTheModelAsImage() {
        val response = obj(
            "{\"status\":true,\"type\":\"image\",\"name\":\"cat.png\",\"url\":\"https://example.org/cat.png\",\"collection_name\":null," +
                "\"file\":{\"id\":\"i9\",\"meta\":{\"content_type\":\"image/png\",\"size\":7}}}",
        )
        val e = AttachmentPayload.webEntry("https://example.org/cat.png", response)
        assertEquals("image", e.str("type"))
        assertEquals("i9", e.str("url"))
        assertTrue(AttachmentPayload.isImageEntry(e))
        assertFalse(AttachmentPayload.isRetrievalEntry(e))
        val msgs = AttachmentPayload.completionMessages(ChatTree().add(user("u1", listOf(e))), "u1")
        val parts = msgs.single()["content"] as JsonArray
        assertEquals("i9", (parts[1] as JsonObject).obj("image_url")?.str("url"))
    }

    @Test
    fun fullContextSwitchSetsAndRemovesContext() {
        val doc = obj("{\"type\":\"file\",\"id\":\"d1\",\"url\":\"d1\",\"name\":\"a.pdf\",\"content_type\":\"application/pdf\"}")
        assertTrue(AttachmentPayload.supportsFullContext(doc))
        assertFalse(AttachmentPayload.isFullContext(doc))
        val full = AttachmentPayload.withFullContext(doc, true)
        assertEquals("full", full.str("context"))
        assertEquals("context comes last, like a new JS property", "context", full.keys.last())
        assertEquals(doc, AttachmentPayload.withFullContext(full, false))

        val image = obj("{\"type\":\"file\",\"id\":\"i1\",\"content_type\":\"image/jpeg\"}")
        assertFalse(AttachmentPayload.supportsFullContext(image))
        assertTrue(AttachmentPayload.supportsFullContext(obj("{\"type\":\"collection\",\"id\":\"k1\",\"meta\":{}}")))
        assertFalse(AttachmentPayload.supportsFullContext(obj("{\"type\":\"collection\",\"id\":\"k2\",\"meta\":{\"source\":\"external\"}}")))
        assertFalse(AttachmentPayload.supportsFullContext(obj("{\"type\":\"chat\",\"id\":\"c1\"}")))

        // The request carries the item with its context, so the server sends the whole text.
        val tree = ChatTree().add(user("u1", listOf(full)))
        assertEquals(listOf(full), AttachmentPayload.requestFiles(tree, "u1"))
    }

    @Test
    fun notesChatsAndPagesGoIntoRequestFiles() {
        val note = AttachmentPayload.noteEntry(obj("{\"id\":\"n1\",\"title\":\"Plan\",\"updated_at\":1}"))
        val chat = AttachmentPayload.chatEntry(obj("{\"id\":\"c1\",\"title\":\"Trip\"}"))
        val page = AttachmentPayload.webEntry("https://example.org/a", obj("{\"type\":\"web\",\"name\":\"https://example.org/a\",\"content\":\"t\"}"))
        val tree = ChatTree().add(user("u1", listOf(note, chat, page)))
        assertEquals(listOf(note, chat, page), AttachmentPayload.requestFiles(tree, "u1"))
        val extras = AttachmentPayload.requestExtras(tree, "u1", ComposerOptions())
        assertEquals(3, (extras["files"] as JsonArray).size)
        // Text-only messages stay plain strings.
        assertEquals(JsonPrimitive("Summarize"), AttachmentPayload.completionMessages(tree, "u1").single()["content"])
    }

    @Test
    fun recordingNameAndMetadataMatchTheWebUi() {
        assertEquals("Recording-2026-12-25 09-05-07.m4a", AttachmentPayload.recordingName(LocalDateTime.of(2026, 12, 25, 9, 5, 7)))
        assertEquals("{\"language\":\"de\"}", AttachmentPayload.uploadMetadata("audio/mp4", "de").toString())
        assertEquals("{\"language\":\"en\"}", AttachmentPayload.uploadMetadata("video/webm; codecs=vp9", "en").toString())
        assertNull(AttachmentPayload.uploadMetadata("application/pdf", "de"))
        assertNull(AttachmentPayload.uploadMetadata("audio/mp4", null))
        assertNull(AttachmentPayload.uploadMetadata("audio/mp4", " "))
    }

    @Test
    fun kindsOfSavedEntries() {
        assertEquals(AttachmentKind.AUDIO, MessageFile(obj("{\"type\":\"file\",\"content_type\":\"audio/mp4\",\"name\":\"Recording.m4a\"}")).kind)
        assertEquals(AttachmentKind.IMAGE, MessageFile(obj("{\"type\":\"image\",\"url\":\"i1\"}")).kind)
        assertEquals(AttachmentKind.KNOWLEDGE, MessageFile(obj("{\"type\":\"collection\",\"id\":\"k\"}")).kind)
        assertEquals(AttachmentKind.FILE, MessageFile(obj("{\"type\":\"file\",\"content_type\":\"application/pdf\"}")).kind)
        assertEquals(AttachmentKind.FILE, MessageFile(obj("{\"type\":\"folder\",\"id\":\"f\"}")).kind)
    }
}
