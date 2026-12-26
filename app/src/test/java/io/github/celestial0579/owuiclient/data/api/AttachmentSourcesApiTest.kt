// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.api

import io.github.celestial0579.owuiclient.data.auth.ProxyGate
import io.github.celestial0579.owuiclient.data.auth.ProxyHandler
import io.github.celestial0579.owuiclient.data.chat.AttachmentPayload
import io.github.celestial0579.owuiclient.data.chat.ChatMessage
import io.github.celestial0579.owuiclient.data.chat.ChatTree
import io.github.celestial0579.owuiclient.data.chat.ComposerOptions
import io.github.celestial0579.owuiclient.data.repository.AttachmentSourceRepository
import io.github.celestial0579.owuiclient.data.repository.ChatRepository
import io.github.celestial0579.owuiclient.data.settings.AppSettings
import java.io.File
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.CookieJar
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** Notes, chat picker, web pages and upload metadata against a fake server. */
class AttachmentSourcesApiTest {
    private lateinit var server: MockWebServer
    private lateinit var api: OwuiApi
    private lateinit var repo: AttachmentSourceRepository

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val base = (ServerUrl.parse(server.url("/").toString()) as ServerUrlResult.Ok).url
        api = OwuiApi({ AppSettings(server = base, httpAccepted = true) }, CookieJar.NO_COOKIES, OwuiApiTest.FakeTokens(), "test")
        repo = AttachmentSourceRepository(api, ProxyHandler(ProxyGate()) { ProbeResult.OK })
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun json(body: String, code: Int = 200) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    @Test
    fun voiceNoteIsCreatedPrivateLikeTheWebImport() = runTest {
        server.enqueue(json("{\"id\":\"n9\",\"title\":\"Milch kaufen\"}"))
        assertEquals("n9", repo.createNote("Milch kaufen <bio>"))
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/api/v1/notes/create", req.path)
        val body = OwuiJson.parseToJsonElement(req.body.readUtf8()) as JsonObject
        assertEquals("\"Milch kaufen <bio>\"", body["title"].toString())
        val content = (body["data"] as JsonObject)["content"] as JsonObject
        assertEquals("\"Milch kaufen <bio>\"", content["md"].toString())
        assertEquals("\"<p>Milch kaufen &lt;bio&gt;</p>\"", content["html"].toString())
        assertEquals("[]", body["access_grants"].toString())
        assertEquals(setOf("title", "data", "meta", "access_grants"), body.keys)
    }

    @Test
    fun voiceNoteRefusedByTheServerIsAnError() = runTest {
        server.enqueue(json("{\"detail\":\"forbidden\"}", code = 403))
        try {
            repo.createNote("x")
            fail("expected 403")
        } catch (e: ApiException.Http) {
            assertEquals(403, e.code)
        }
    }

    @Test
    fun notesAreSearchedLikeTheLibraryPickerAndSortedNewestFirst() = runTest {
        server.enqueue(
            json(
                "{\"items\":[{\"id\":\"n1\",\"title\":\"Old\",\"updated_at\":10,\"created_at\":1,\"data\":null}," +
                    "{\"id\":\"\",\"title\":\"Broken\",\"updated_at\":99}," +
                    "{\"id\":\"n2\",\"title\":\"New\",\"updated_at\":20,\"created_at\":2}],\"total\":3}",
            ),
        )
        val notes = repo.notes("")
        assertEquals(listOf("n2", "n1"), notes.map { it.str("id") })
        val req = server.takeRequest()
        assertEquals("GET", req.method)
        assertEquals("/api/v1/notes/search?query=&permission=read&page=1", req.path)
        assertEquals("Bearer tkn", req.getHeader("Authorization"))

        server.enqueue(json("{\"items\":[],\"total\":0}"))
        repo.notes(" road trip ")
        assertEquals("/api/v1/notes/search?query=road+trip&permission=read&page=1", server.takeRequest().path)
    }

    @Test
    fun configTellsWhetherNotesAndEntireTextAreSwitchedOn() = runTest {
        server.enqueue(json("{\"features\":{\"enable_notes\":false},\"file\":{\"full_context\":true,\"full_text_threshold\":1000}}"))
        val cfg = api.composerConfig()
        assertEquals(false, cfg.features?.enableNotes)
        assertEquals(true, cfg.file?.fullContext)

        // API keys get the public config: nothing known, notes stay offered.
        server.enqueue(json("{\"status\":true,\"name\":\"S\"}"))
        val public = api.composerConfig()
        assertNull(public.features?.enableNotes)
        assertNull(public.file?.fullContext)
    }

    @Test
    fun notesSwitchedOffAnswerForbidden() = runTest {
        server.enqueue(json("{\"detail\":\"Notes is disabled\"}", 403))
        try {
            repo.notes("")
            fail("expected 403")
        } catch (e: ApiException.Http) {
            assertEquals(403, e.code)
        }
    }

    @Test
    fun chatPickerListsAllChatsOrSearchesAndLeavesOutTheOpenChat() = runTest {
        server.enqueue(
            json("[{\"id\":\"c1\",\"title\":\"Open one\",\"updated_at\":3},{\"id\":\"c2\",\"title\":\"Trip\",\"updated_at\":2,\"created_at\":1}]"),
        )
        val chats = repo.chats("", excludeId = "c1")
        assertEquals(listOf("c2"), chats.map { it.str("id") })
        // Raw items: every field the web UI spreads into the attachment is kept.
        assertEquals(setOf("id", "title", "updated_at", "created_at"), chats.single().keys)
        assertEquals("/api/v1/chats/?page=1&include_folders=true&include_pinned=true", server.takeRequest().path)

        server.enqueue(json("[{\"id\":\"c3\",\"title\":\"Budget\"}]"))
        repo.chats(" budget 2027", excludeId = null)
        assertEquals("/api/v1/chats/search?text=budget+2027&page=1", server.takeRequest().path)
    }

    @Test
    fun webPageIsFetchedByTheServerAndBecomesATextEntry() = runTest {
        server.enqueue(
            json(
                "{\"status\":true,\"type\":\"web\",\"name\":\"https://example.org/a\",\"url\":\"https://example.org/a\"," +
                    "\"collection_name\":\"c0ffee\",\"content\":\"Hello page\",\"file\":null}",
            ),
        )
        val entry = repo.webPage("https://example.org/a")
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/api/v1/retrieval/process/url", req.path)
        assertTrue(req.getHeader("Content-Type").orEmpty().startsWith("application/json"))
        assertEquals("{\"url\":\"https://example.org/a\",\"collection_name\":null}", req.body.readUtf8())
        assertEquals("text", entry.str("type"))
        assertEquals("full", entry.str("context"))
        assertEquals("c0ffee", entry.str("collection_name"))
        assertEquals("Hello page", entry.obj("file")?.obj("data")?.str("content"))
    }

    @Test
    fun unreadableWebPageThrowsTheServerDetail() = runTest {
        server.enqueue(json("{\"detail\":\"Could not read content from https://example.org/x\"}", 400))
        try {
            repo.webPage("https://example.org/x")
            fail("expected 400")
        } catch (e: ApiException.Http) {
            assertEquals(400, e.code)
            assertTrue(e.detail.orEmpty(), e.detail.orEmpty().contains("Could not read content"))
        }
    }

    @Test
    fun audioUploadCarriesTheLanguageAsMetadata() = runTest {
        server.enqueue(json("{\"id\":\"a1\",\"data\":{\"status\":\"pending\"},\"meta\":{\"name\":\"Recording.m4a\",\"content_type\":\"audio/mp4\"}}"))
        val file = File.createTempFile("rec", ".m4a").apply { writeBytes(ByteArray(2048) { 1 }) }
        try {
            val metadata = AttachmentPayload.uploadMetadata("audio/mp4", "de")
            api.uploadFile(file, "Recording-2026-12-25 09-05-07.m4a", "audio/mp4", process = true, metadata = metadata)
        } finally {
            file.delete()
        }
        val req = server.takeRequest()
        assertEquals("/api/v1/files/?process=true", req.path)
        val body = req.body.readUtf8()
        assertTrue(body, body.contains("filename=\"Recording-2026-12-25 09-05-07.m4a\""))
        assertTrue(body, body.contains("Content-Type: audio/mp4"))
        assertTrue(body, body.contains("Content-Disposition: form-data; name=\"metadata\""))
        assertTrue(body, body.contains("{\"language\":\"de\"}"))
    }

    @Test
    fun documentUploadSendsNoMetadata() = runTest {
        server.enqueue(json("{\"id\":\"d1\",\"data\":{\"status\":\"pending\"},\"meta\":{}}"))
        val file = File.createTempFile("doc", ".bin").apply { writeBytes("%PDF".toByteArray()) }
        try {
            api.uploadFile(file, "a.pdf", "application/pdf", process = true, metadata = AttachmentPayload.uploadMetadata("application/pdf", "de"))
        } finally {
            file.delete()
        }
        assertFalse(server.takeRequest().body.readUtf8().contains("name=\"metadata\""))
    }

    @Test
    fun completionCarriesNotesChatsPagesAndEntireDocuments() = runTest {
        server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream").setBody("data: [DONE]\n\n"))
        val chats = ChatRepository(api, ProxyHandler(ProxyGate()) { ProbeResult.OK })
        val note = AttachmentPayload.noteEntry(OwuiJson.parseToJsonElement("{\"id\":\"n1\",\"title\":\"Plan\",\"updated_at\":1}") as JsonObject)
        val chat = AttachmentPayload.chatEntry(OwuiJson.parseToJsonElement("{\"id\":\"c1\",\"title\":\"Trip\"}") as JsonObject)
        val doc = AttachmentPayload.withFullContext(
            buildJsonObject {
                put("type", "file")
                put("id", "d1")
                put("url", "d1")
                put("name", "a.pdf")
                put("content_type", "application/pdf")
            },
            on = true,
        )
        val user = ChatMessage(
            "u1", null, emptyList(), "user", "Compare", model = "m1", timestamp = 1,
            raw = AttachmentPayload.withFiles(JsonObject(emptyMap()), listOf(note, chat, doc)),
        )
        val tree = ChatTree().add(user)
        val extras = AttachmentPayload.requestExtras(tree, "u1", ComposerOptions())
        chats.streamReply("m1", AttachmentPayload.completionMessages(tree, "u1"), extra = extras).toList()

        val body = OwuiJson.parseToJsonElement(server.takeRequest().body.readUtf8()) as JsonObject
        val files = body.arr("files")!!.map { it as JsonObject }
        assertEquals(listOf("note", "chat", "file"), files.map { it.str("type") })
        assertEquals(listOf("n1", "c1", "d1"), files.map { it.str("id") })
        assertEquals("full", files[2].str("context"))
        assertEquals("processed", files[0].str("status"))
        assertNull("no tools, no web search: no function calling mode", body["params"])
    }
}
