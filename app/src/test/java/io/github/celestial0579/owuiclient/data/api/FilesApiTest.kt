// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.api

import io.github.celestial0579.owuiclient.data.auth.ProxyGate
import io.github.celestial0579.owuiclient.data.auth.ProxyHandler
import io.github.celestial0579.owuiclient.data.chat.AttachmentPayload
import io.github.celestial0579.owuiclient.data.chat.ChatMessage
import io.github.celestial0579.owuiclient.data.chat.ChatTree
import io.github.celestial0579.owuiclient.data.chat.ComposerOptions
import io.github.celestial0579.owuiclient.data.repository.ChatRepository
import io.github.celestial0579.owuiclient.data.settings.AppSettings
import java.io.File
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.CookieJar
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FilesApiTest {
    private lateinit var server: MockWebServer
    private lateinit var api: OwuiApi

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val base = (ServerUrl.parse(server.url("/").toString()) as ServerUrlResult.Ok).url
        api = OwuiApi({ AppSettings(server = base, httpAccepted = true) }, CookieJar.NO_COOKIES, OwuiApiTest.FakeTokens(), "test")
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun json(body: String, code: Int = 200) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    private fun tempFile(suffix: String, bytes: ByteArray): File =
        File.createTempFile("att", suffix).apply { writeBytes(bytes) }

    @Test
    fun uploadImageWithoutProcessingSendsMultipartFilePart() = runTest {
        server.enqueue(json("{\"id\":\"f1\",\"filename\":\"photo.jpg\",\"data\":{},\"meta\":{\"name\":\"photo.jpg\",\"content_type\":\"image/jpeg\",\"size\":4}}"))
        val file = tempFile(".bin", byteArrayOf(1, 2, 3, 4))
        val result = try {
            api.uploadFile(file, "photo.jpg", "image/jpeg", process = false)
        } finally {
            file.delete()
        }
        assertEquals("f1", result.str("id"))
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/api/v1/files/?process=false", req.path)
        assertEquals("Bearer tkn", req.getHeader("Authorization"))
        assertTrue(req.getHeader("Content-Type").orEmpty().startsWith("multipart/form-data"))
        val body = req.body.readUtf8()
        assertTrue(body, body.contains("Content-Disposition: form-data; name=\"file\"; filename=\"photo.jpg\""))
        assertTrue(body, body.contains("Content-Type: image/jpeg"))
        assertFalse("no metadata part for images", body.contains("name=\"metadata\""))
    }

    @Test
    fun uploadDocumentAsksForProcessing() = runTest {
        server.enqueue(json("{\"status\":true,\"id\":\"d1\",\"data\":{\"status\":\"pending\"},\"meta\":{\"name\":\"a b.pdf\"}}"))
        val file = tempFile(".bin", "%PDF".toByteArray())
        try {
            api.uploadFile(file, "a b.pdf", "application/pdf", process = true)
        } finally {
            file.delete()
        }
        val req = server.takeRequest()
        assertEquals("/api/v1/files/?process=true", req.path)
        val body = req.body.readUtf8()
        assertTrue(body, body.contains("filename=\"a b.pdf\""))
        assertTrue(body, body.contains("Content-Type: application/pdf"))
    }

    @Test
    fun processStatusIsPolledWithoutStreaming() = runTest {
        server.enqueue(json("{\"status\":\"failed\",\"error\":\"No text\"}"))
        val status = api.fileProcessStatus("d 1")
        assertEquals("failed", status.status)
        assertEquals("No text", status.error)
        assertTrue(status.isFinished)
        assertEquals("/api/v1/files/d%201/process/status", server.takeRequest().path)
    }

    @Test
    fun fileImageReturnsBytesOrNull() = runTest {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)
        server.enqueue(MockResponse().setHeader("Content-Type", "image/png").setBody(Buffer().write(png)))
        assertArrayEquals(png, api.fileImage("f1", 1024))
        assertEquals("/api/v1/files/f1/content", server.takeRequest().path)

        server.enqueue(json("{\"detail\":\"Not found\"}", 404))
        assertNull(api.fileImage("gone", 1024))

        server.enqueue(MockResponse().setHeader("Content-Type", "application/pdf").setBody("%PDF"))
        assertNull(api.fileImage("doc", 1024))

        server.enqueue(MockResponse().setHeader("Content-Type", "image/png").setBody(Buffer().write(ByteArray(64))))
        assertNull("over the limit", api.fileImage("big", 16))
    }

    @Test
    fun toolsAndKnowledgeLists() = runTest {
        server.enqueue(
            json(
                "[{\"id\":\"weather\",\"name\":\"Weather\",\"meta\":{\"description\":\"Forecasts\"},\"specs\":[]}," +
                    "{\"id\":\"server:mcp:git\",\"name\":\"\",\"meta\":{}}]",
            ),
        )
        val tools = api.tools()
        assertEquals(listOf("weather", "server:mcp:git"), tools.map { it.id })
        assertEquals("Weather", tools[0].displayName)
        assertEquals("Forecasts", tools[0].description)
        assertEquals("server:mcp:git", tools[1].displayName)
        assertNull(tools[1].description)
        assertEquals("/api/v1/tools/", server.takeRequest().path)

        server.enqueue(json("{\"items\":[{\"id\":\"k1\",\"name\":\"Docs\",\"description\":\"\",\"write_access\":true}],\"total\":1}"))
        val all = api.searchKnowledge(null, 1)
        assertEquals("k1", all.items.single().str("id"))
        assertEquals("/api/v1/knowledge/search?page=1", server.takeRequest().path)

        server.enqueue(json("{\"items\":[],\"total\":0}"))
        api.searchKnowledge(" hand buch ", 2)
        assertEquals("/api/v1/knowledge/search?query=hand+buch&page=2", server.takeRequest().path)
    }

    @Test
    fun composerConfigReadsSwitchesAndLimitsLeniently() = runTest {
        server.enqueue(
            json(
                "{\"name\":\"S\",\"features\":{\"enable_web_search\":true,\"enable_tools\":false}," +
                    "\"file\":{\"max_size\":\"25\",\"max_count\":null,\"image_compression\":{\"width\":1024,\"height\":null}}}",
            ),
        )
        val cfg = api.composerConfig()
        assertEquals(true, cfg.features?.enableWebSearch)
        assertEquals(false, cfg.features?.enableTools)
        assertEquals(25.0, cfg.file?.maxSizeMb ?: 0.0, 0.0)
        assertNull(cfg.file?.maxFiles)
        assertEquals(1024, cfg.file?.imageCompression?.maxWidth)
        assertNull(cfg.file?.imageCompression?.maxHeight)
        val req = server.takeRequest()
        assertEquals("/api/config", req.path)
        assertEquals("Bearer tkn", req.getHeader("Authorization"))

        // API keys get the public config: no switches, no limits.
        server.enqueue(json("{\"status\":true,\"name\":\"S\",\"features\":{\"auth\":true}}"))
        val public = api.composerConfig()
        assertNull(public.features?.enableWebSearch)
        assertNull(public.file)
    }

    @Test
    fun completionBodyCarriesFilesToolsAndFeatures() = runTest {
        server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream").setBody("data: [DONE]\n\n"))
        val repo = ChatRepository(api, ProxyHandler(ProxyGate()) { ProbeResult.OK })
        val doc = buildJsonObject {
            put("type", "file")
            put("id", "d1")
            put("url", "d1")
            put("name", "a.pdf")
            put("content_type", "application/pdf")
        }
        val image = buildJsonObject {
            put("type", "file")
            put("id", "i1")
            put("url", "i1")
            put("name", "p.jpg")
            put("content_type", "image/jpeg")
        }
        val user = ChatMessage(
            "u1", null, emptyList(), "user", "What is this?", model = "m1", timestamp = 1,
            raw = AttachmentPayload.withFiles(JsonObject(emptyMap()), listOf(doc, image)),
        )
        val tree = ChatTree().add(user)
        val extras = AttachmentPayload.requestExtras(tree, "u1", ComposerOptions(webSearch = true, toolIds = listOf("weather")))
        repo.streamReply("m1", AttachmentPayload.completionMessages(tree, "u1"), voice = true, extra = extras).toList()

        val req = server.takeRequest()
        assertEquals("/api/chat/completions", req.path)
        val body = OwuiJson.parseToJsonElement(req.body.readUtf8()) as JsonObject
        assertEquals("m1", body.str("model"))
        assertEquals(listOf(doc), body.arr("files"))
        assertEquals(JsonArray(listOf(JsonPrimitive("weather"))), body["tool_ids"])
        val features = body.obj("features")!!
        assertEquals(JsonPrimitive(true), features["web_search"])
        assertEquals(JsonPrimitive(true), features["voice"])
        assertEquals("legacy", body.obj("params")?.str("function_calling"))
        val content = (body.arr("messages")!!.single() as JsonObject).arr("content")!!
        assertEquals("text", (content[0] as JsonObject).str("type"))
        assertEquals("What is this?", (content[0] as JsonObject).str("text"))
        assertEquals("image_url", (content[1] as JsonObject).str("type"))
        assertEquals("i1", (content[1] as JsonObject).obj("image_url")?.str("url"))
    }

    @Test
    fun plainCompletionBodyIsUnchanged() = runTest {
        server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream").setBody("data: [DONE]\n\n"))
        val repo = ChatRepository(api, ProxyHandler(ProxyGate()) { ProbeResult.OK })
        val tree = ChatTree().add(ChatMessage("u1", null, emptyList(), "user", "Hi", model = "m1", timestamp = 1))
        val extras = AttachmentPayload.requestExtras(tree, "u1", ComposerOptions())
        repo.streamReply("m1", AttachmentPayload.completionMessages(tree, "u1"), extra = extras).toList()
        assertEquals(
            "{\"model\":\"m1\",\"stream\":true,\"messages\":[{\"role\":\"user\",\"content\":\"Hi\"}]}",
            server.takeRequest().body.readUtf8(),
        )
    }
}
