// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.chat

import io.github.celestial0579.owuiclient.data.api.OwuiJson
import io.github.celestial0579.owuiclient.data.api.arr
import io.github.celestial0579.owuiclient.data.api.obj
import io.github.celestial0579.owuiclient.data.api.str
import io.github.celestial0579.owuiclient.data.dto.ModelDto
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AttachmentPayloadTest {

    private fun obj(json: String): JsonObject = OwuiJson.parseToJsonElement(json) as JsonObject

    private val uploadedPdf = obj(
        "{\"status\":true,\"id\":\"d1\",\"user_id\":\"u\",\"filename\":\"a.pdf\",\"data\":{\"status\":\"pending\"}," +
            "\"meta\":{\"name\":\"a.pdf\",\"content_type\":\"application/pdf\",\"size\":10,\"data\":{}},\"created_at\":1}",
    )
    private val uploadedJpg = obj(
        "{\"id\":\"i1\",\"filename\":\"p.jpg\",\"data\":{},\"meta\":{\"name\":\"p.jpg\",\"content_type\":\"image/jpeg\",\"size\":5}}",
    )

    private fun docEntry() = AttachmentPayload.uploadedFileEntry(
        uploadedPdf,
        name = "a.pdf",
        size = 10,
        itemId = "item-1",
        processStatus = buildJsonObject {
            put("status", "completed")
            put("error", null as String?)
        },
    )

    private fun imageEntry() = AttachmentPayload.uploadedFileEntry(uploadedJpg, "p.jpg", 5, "item-2")

    private fun user(id: String, parent: String?, text: String, files: List<JsonObject> = emptyList()) =
        ChatMessage(
            id, parent, emptyList(), "user", text, model = "m1", timestamp = 100,
            raw = AttachmentPayload.withFiles(JsonObject(emptyMap()), files),
        )

    private fun assistant(id: String, parent: String, text: String) =
        ChatMessage(id, parent, emptyList(), "assistant", text, model = "m1", timestamp = 101)

    @Test
    fun uploadedFileEntryHasTheWebUiShape() {
        val e = docEntry()
        assertEquals("file", e.str("type"))
        assertEquals("d1", e.str("id"))
        assertEquals("d1", e.str("url"))
        assertEquals("a.pdf", e.str("name"))
        assertEquals("uploaded", e.str("status"))
        assertEquals("10", (e["size"] as JsonPrimitive).content)
        assertEquals("", e.str("error"))
        assertEquals("item-1", e.str("itemId"))
        assertEquals("application/pdf", e.str("content_type"))
        assertNull("no collection_name from the server", e["collection_name"])
        // The server's file object is kept, with the final processing state as its data.
        val file = e.obj("file")!!
        assertEquals("d1", file.str("id"))
        assertEquals("completed", file.obj("data")?.str("status"))
        assertEquals(JsonNull, file.obj("data")?.get("error"))
        assertEquals("application/pdf", file.obj("meta")?.str("content_type"))

        val img = imageEntry()
        assertEquals("image/jpeg", img.str("content_type"))
        assertEquals(uploadedJpg, img.obj("file"))
        assertTrue(AttachmentPayload.isImageEntry(img))
        assertFalse(AttachmentPayload.isRetrievalEntry(img))
        assertTrue(AttachmentPayload.isRetrievalEntry(e))
    }

    @Test
    fun collectionEntryIsTheKnowledgeItemWithTypeAndStatus() {
        val item = obj("{\"id\":\"k1\",\"name\":\"Docs\",\"description\":\"d\",\"write_access\":false}")
        val e = AttachmentPayload.collectionEntry(item)
        assertEquals("collection", e.str("type"))
        assertEquals("k1", e.str("id"))
        assertEquals("Docs", e.str("name"))
        assertEquals("processed", e.str("status"))
        assertEquals(JsonPrimitive(false), e["write_access"])
        assertTrue(AttachmentPayload.isRetrievalEntry(e))
    }

    @Test
    fun rasterImageRuleMatchesTheWebUi() {
        assertTrue(AttachmentPayload.isRasterImage("image/png"))
        assertTrue(AttachmentPayload.isRasterImage("IMAGE/JPEG; charset=binary"))
        assertFalse(AttachmentPayload.isRasterImage("image/svg+xml"))
        assertFalse(AttachmentPayload.isRasterImage("application/pdf"))
        assertFalse(AttachmentPayload.isRasterImage(null))
    }

    @Test
    fun completionMessagesPutImagesIntoContentParts() {
        val tree = ChatTree()
            .add(user("u1", null, "Describe", listOf(imageEntry(), docEntry())))
            .add(assistant("a1", "u1", "A cat"))
            .add(user("u2", "a1", "", listOf(imageEntry())))
        val msgs = AttachmentPayload.completionMessages(tree, "u2")
        assertEquals(3, msgs.size)
        val first = msgs[0].arr("content")!!
        assertEquals(2, first.size)
        assertEquals(obj("{\"type\":\"text\",\"text\":\"Describe\"}"), first[0])
        assertEquals(obj("{\"type\":\"image_url\",\"image_url\":{\"url\":\"i1\"}}"), first[1])
        assertEquals(JsonPrimitive("A cat"), msgs[1]["content"])
        // An image-only message is sent with an empty text part, like the web UI.
        val last = msgs[2].arr("content")!!
        assertEquals("", (last[0] as JsonObject).str("text"))
        assertEquals("image_url", (last[1] as JsonObject).str("type"))
        // Message files never go to the model as such.
        assertNull(msgs[0]["files"])
    }

    @Test
    fun documentOnlyMessageIsKeptAsText() {
        val tree = ChatTree().add(user("u1", null, "", listOf(docEntry())))
        val msgs = AttachmentPayload.completionMessages(tree, "u1")
        assertEquals(listOf(obj("{\"role\":\"user\",\"content\":\"\"}")), msgs)
        // Plain messages stay identical to ChatTree.completionMessages.
        val plain = ChatTree().add(user("p1", null, "Hi")).add(assistant("p2", "p1", "Hello")).add(user("p3", "p2", "More"))
        assertEquals(plain.completionMessages("p3"), AttachmentPayload.completionMessages(plain, "p3"))
    }

    @Test
    fun requestFilesCollectRetrievalItemsOfTheBranchWithoutDuplicates() {
        val knowledge = AttachmentPayload.collectionEntry(obj("{\"id\":\"k1\",\"name\":\"Docs\"}"))
        val doc = docEntry()
        val tree = ChatTree()
            .add(user("u1", null, "Read", listOf(doc, imageEntry())))
            .add(assistant("a1", "u1", "ok"))
            .add(user("u2", "a1", "And this", listOf(knowledge, doc)))
            .add(assistant("a2", "u2", "ok"))
            // A sibling branch must not leak its files.
            .add(user("x1", "a1", "Other", listOf(AttachmentPayload.collectionEntry(obj("{\"id\":\"k2\"}")))))
        assertEquals(listOf(doc, knowledge), AttachmentPayload.requestFiles(tree, "u2"))
        assertEquals(listOf(doc), AttachmentPayload.requestFiles(tree, "u1"))
        assertEquals(
            listOf("d1", "k2"),
            AttachmentPayload.chatFiles(tree).map { (it as JsonObject).str("id") },
        )
    }

    @Test
    fun requestExtrasMatchTheWebUiKeys() {
        val tree = ChatTree().add(user("u1", null, "Hi", listOf(docEntry())))
        val none = AttachmentPayload.requestExtras(ChatTree().add(user("p", null, "Hi")), "p", ComposerOptions())
        assertTrue(none.isEmpty())

        val files = AttachmentPayload.requestExtras(tree, "u1", ComposerOptions())
        assertEquals(setOf("files"), files.keys)
        assertEquals(1, files.arr("files")!!.size)

        val all = AttachmentPayload.requestExtras(tree, "u1", ComposerOptions(webSearch = true, toolIds = listOf("t1", "server:mcp:x")))
        assertEquals(JsonArray(listOf(JsonPrimitive("t1"), JsonPrimitive("server:mcp:x"))), all["tool_ids"])
        assertEquals(JsonPrimitive(true), all.obj("features")?.get("web_search"))
        assertEquals("legacy", all.obj("params")?.str("function_calling"))

        val toolsOnly = AttachmentPayload.requestExtras(tree, "u1", ComposerOptions(toolIds = listOf("t1")))
        assertNull(toolsOnly["features"])
        assertEquals("legacy", toolsOnly.obj("params")?.str("function_calling"))
    }

    @Test
    fun savedChatKeepsMessageFilesAndChatFiles() {
        val doc = docEntry()
        val tree = ChatTree().add(user("u1", null, "Read", listOf(doc, imageEntry()))).add(assistant("a1", "u1", "ok"))
        val chat = ChatPayload.build(tree, null, listOf("m1"), 1L).obj("chat")!!
        val stored = chat.obj("history")!!.obj("messages")!!.obj("u1")!!
        assertEquals(2, stored.arr("files")!!.size)
        assertEquals(JsonArray(listOf(doc)), chat["files"])
        // The linear message list carries the same files.
        assertEquals(stored.arr("files"), (chat.arr("messages")!![0] as JsonObject).arr("files"))

        val update = ChatPayload.update(tree, null, listOf("m1")).obj("chat")!!
        assertEquals(JsonArray(listOf(doc)), update["files"])
        val plain = ChatPayload.update(ChatTree().add(user("p", null, "Hi")), null, listOf("m1")).obj("chat")!!
        assertNull("no files key when there are none", plain["files"])
        assertEquals(JsonArray(emptyList()), ChatPayload.build(ChatTree().add(user("p", null, "Hi")), null, listOf("m1"), 1L).obj("chat")!!["files"])

        // Loading the chat again keeps the files in the raw message.
        val reloaded = ChatTree.fromHistory(chat.obj("history"))
        assertEquals(2, AttachmentPayload.filesOf(reloaded.messages.getValue("u1")).size)
    }

    @Test
    fun messageFileFindsTheImageBehindTheUrl() {
        assertEquals("i1", MessageFile(imageEntry()).imageFileId)
        assertEquals("g1", MessageFile(obj("{\"type\":\"image\",\"url\":\"/api/v1/files/g1/content\"}")).imageFileId)
        assertNull(MessageFile(obj("{\"type\":\"image\",\"url\":\"data:image/png;base64,AAAA\"}")).imageFileId)
        assertNull(MessageFile(obj("{\"type\":\"image\",\"url\":\"https://example.org/x.png\"}")).imageFileId)
        assertTrue(MessageFile(obj("{\"type\":\"image\",\"url\":\"data:image/png;base64,AAAA\"}")).isImage)
        assertEquals("a.pdf", MessageFile(docEntry()).name)
    }

    @Test
    fun capabilitiesDefaultToSupportedLikeTheWebUi() {
        val plain = ModelDto(id = "m")
        assertTrue(AttachmentPayload.modelCapability(plain, "vision"))
        assertTrue(AttachmentPayload.modelCapability(null, "vision"))
        val noVision = OwuiJson.decodeFromString(
            ModelDto.serializer(),
            "{\"id\":\"m\",\"info\":{\"meta\":{\"capabilities\":{\"vision\":false,\"audio_input\":true}}}}",
        )
        assertFalse(AttachmentPayload.modelCapability(noVision, "vision"))
        assertTrue(AttachmentPayload.modelCapability(noVision, "web_search"))
        assertTrue(AttachmentPayload.isNativeMedia(noVision, "audio/mpeg"))
        assertFalse(AttachmentPayload.isNativeMedia(noVision, "video/mp4"))
        assertFalse(AttachmentPayload.isNativeMedia(plain, "audio/mpeg"))
    }
}
