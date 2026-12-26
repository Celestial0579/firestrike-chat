// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.api

import io.github.celestial0579.owuiclient.data.auth.ProxyGate
import io.github.celestial0579.owuiclient.data.auth.ProxyHandler
import io.github.celestial0579.owuiclient.data.dto.AccessGrantDto
import io.github.celestial0579.owuiclient.data.repository.FolderRepository
import io.github.celestial0579.owuiclient.data.settings.AppSettings
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import okhttp3.CookieJar
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Exact paths, methods and bodies of the folder, tag, archive, search and share calls (Open WebUI 0.14.3). */
class FolderApiTest {
    private lateinit var server: MockWebServer
    private lateinit var api: OwuiApi
    private lateinit var repo: FolderRepository

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val base = (ServerUrl.parse(server.url("/").toString()) as ServerUrlResult.Ok).url
        api = OwuiApi({ AppSettings(server = base, httpAccepted = true) }, CookieJar.NO_COOKIES, OwuiApiTest.FakeTokens(), "test")
        repo = FolderRepository(api, ProxyHandler(ProxyGate()) { ProbeResult.OK })
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun json(body: String, code: Int = 200) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    private fun body(request: RecordedRequest): JsonElement = OwuiJson.parseToJsonElement(request.body.readUtf8())

    private fun parsed(text: String): JsonElement = OwuiJson.parseToJsonElement(text)

    @Test
    fun listsFolders() = runTest {
        server.enqueue(
            json(
                "[{\"id\":\"f1\",\"user_id\":\"u\",\"name\":\"Work\",\"parent_id\":null,\"is_expanded\":true," +
                    "\"unread_count\":0,\"write_access\":true,\"created_at\":1,\"updated_at\":2}," +
                    "{\"id\":\"f2\",\"user_id\":\"o\",\"name\":\"Team\",\"parent_id\":\"x\",\"owner_name\":\"Ann\"," +
                    "\"write_access\":false,\"meta\":{\"icon\":null},\"created_at\":1,\"updated_at\":2}]",
            ),
        )
        val folders = api.folders()
        assertEquals(listOf("f1", "f2"), folders.map { it.id })
        assertTrue(folders[0].isExpanded)
        assertEquals("Ann", folders[1].ownerName)
        assertEquals(false, folders[1].writeAccess)
        val r = server.takeRequest()
        assertEquals("GET", r.method)
        assertEquals("/api/v1/folders/", r.path)
        assertEquals("Bearer tkn", r.getHeader("Authorization"))
    }

    @Test
    fun createsRenamesMovesAndDeletesFolders() = runTest {
        server.enqueue(json("{\"id\":\"n1\",\"user_id\":\"u\",\"name\":\"Work\",\"parent_id\":null,\"created_at\":1,\"updated_at\":1}"))
        assertEquals("n1", api.createFolder("Work", null)?.id)
        var r = server.takeRequest()
        assertEquals("POST", r.method)
        assertEquals("/api/v1/folders/", r.path)
        assertEquals(parsed("{\"name\":\"Work\",\"parent_id\":null}"), body(r))

        server.enqueue(json("null"))
        assertNull(api.createFolder("Sub", "n1"))
        r = server.takeRequest()
        assertEquals(parsed("{\"name\":\"Sub\",\"parent_id\":\"n1\"}"), body(r))

        server.enqueue(json("{\"id\":\"n1\",\"user_id\":\"u\",\"name\":\"Job\",\"created_at\":1,\"updated_at\":1}"))
        api.renameFolder("n1", "Job")
        r = server.takeRequest()
        assertEquals("POST", r.method)
        assertEquals("/api/v1/folders/n1/update", r.path)
        assertEquals(parsed("{\"name\":\"Job\"}"), body(r))

        server.enqueue(json("{\"id\":\"n1\",\"user_id\":\"u\",\"name\":\"Job\",\"created_at\":1,\"updated_at\":1}"))
        api.moveFolder("n1", "p 1")
        r = server.takeRequest()
        assertEquals("/api/v1/folders/n1/update/parent", r.path)
        assertEquals(parsed("{\"parent_id\":\"p 1\"}"), body(r))

        server.enqueue(json("{\"id\":\"n1\",\"user_id\":\"u\",\"name\":\"Job\",\"created_at\":1,\"updated_at\":1}"))
        api.moveFolder("n1", null)
        r = server.takeRequest()
        assertEquals(parsed("{\"parent_id\":null}"), body(r))

        server.enqueue(json("true"))
        api.deleteFolder("a b", deleteContents = false)
        r = server.takeRequest()
        assertEquals("DELETE", r.method)
        assertEquals("/api/v1/folders/a%20b?delete_contents=false", r.path)

        server.enqueue(json("true"))
        api.deleteFolder("n1", deleteContents = true)
        assertEquals("/api/v1/folders/n1?delete_contents=true", server.takeRequest().path)
    }

    @Test
    fun folderChatsPageAndLegacyFallback() = runTest {
        server.enqueue(
            json(
                "{\"chats\":[{\"id\":\"c1\",\"title\":\"A\",\"user_id\":\"u\",\"updated_at\":5,\"created_at\":1," +
                    "\"owner_name\":\"Me\",\"participants\":[],\"readonly\":false}," +
                    "{\"id\":\"c2\",\"title\":\"B\",\"user_id\":\"o\",\"updated_at\":4,\"created_at\":1,\"readonly\":true}]," +
                    "\"folder_permission\":\"write\",\"total\":12,\"has_more\":true}",
            ),
        )
        val page = repo.folderChats("f1", 1)
        assertEquals(listOf("c1", "c2"), page.chats.map { it.id })
        assertEquals(setOf("c2"), page.readonlyIds)
        assertTrue(page.hasMore)
        assertEquals("/api/v1/folders/f1/shared/chats?page=1", server.takeRequest().path)

        // Server without the 0.14 endpoint: own chats via the older list.
        server.enqueue(json("{\"detail\":\"Not Found\"}", 404))
        server.enqueue(json("[{\"id\":\"c3\",\"title\":\"C\",\"updated_at\":1,\"created_at\":1}]"))
        val legacy = repo.folderChats("f1", 2)
        assertEquals(listOf("c3"), legacy.chats.map { it.id })
        assertFalse(legacy.hasMore)
        assertEquals("/api/v1/folders/f1/shared/chats?page=2", server.takeRequest().path)
        assertEquals("/api/v1/chats/folder/f1/list?page=2", server.takeRequest().path)
    }

    @Test
    fun chatListWithoutFolderChatsAndMoveChat() = runTest {
        server.enqueue(json("[]"))
        repo.chatsPage(3, excludeFolderChats = true)
        assertEquals("/api/v1/chats/?page=3", server.takeRequest().path)
        server.enqueue(json("[]"))
        repo.chatsPage(1, excludeFolderChats = false)
        assertEquals("/api/v1/chats/?page=1&include_folders=true", server.takeRequest().path)

        server.enqueue(json("{\"id\":\"c1\"}"))
        api.moveChatToFolder("c1", "f1")
        var r = server.takeRequest()
        assertEquals("POST", r.method)
        assertEquals("/api/v1/chats/c1/folder", r.path)
        assertEquals(parsed("{\"folder_id\":\"f1\"}"), body(r))

        server.enqueue(json("{\"id\":\"c1\"}"))
        api.moveChatToFolder("c1", null)
        r = server.takeRequest()
        assertEquals(parsed("{\"folder_id\":null}"), body(r))
    }

    @Test
    fun tags() = runTest {
        server.enqueue(json("[{\"id\":\"work_stuff\",\"name\":\"Work stuff\",\"user_id\":\"u\",\"meta\":null}]"))
        assertEquals("work_stuff", api.allTags().single().id)
        assertEquals("/api/v1/chats/all/tags", server.takeRequest().path)

        server.enqueue(json("[]"))
        api.chatTags("c1")
        assertEquals("/api/v1/chats/c1/tags", server.takeRequest().path)

        server.enqueue(json("[{\"id\":\"work_stuff\",\"name\":\"Work stuff\",\"user_id\":\"u\"}]"))
        assertEquals("Work stuff", api.addChatTag("c1", "Work stuff").single().name)
        var r = server.takeRequest()
        assertEquals("POST", r.method)
        assertEquals("/api/v1/chats/c1/tags", r.path)
        assertEquals(parsed("{\"name\":\"Work stuff\"}"), body(r))

        server.enqueue(json("[]"))
        assertTrue(api.removeChatTag("c1", "Work stuff").isEmpty())
        r = server.takeRequest()
        assertEquals("DELETE", r.method)
        assertEquals("/api/v1/chats/c1/tags", r.path)
        assertEquals(parsed("{\"name\":\"Work stuff\"}"), body(r))
    }

    @Test
    fun searchAndArchive() = runTest {
        server.enqueue(json("[{\"id\":\"c1\",\"title\":\"Hello\",\"updated_at\":1,\"created_at\":1,\"snippet\":null,\"active\":false}]"))
        assertEquals("c1", repo.search("hello world", "work_stuff", 2).single().id)
        assertEquals("/api/v1/chats/search?text=tag%3Awork_stuff+hello+world&page=2", server.takeRequest().path)

        server.enqueue(json("[]"))
        repo.search("  ", null, 1)
        assertEquals("/api/v1/chats/search?text=&page=1", server.takeRequest().path)

        server.enqueue(json("[{\"id\":\"a1\",\"title\":\"Old\",\"updated_at\":1,\"created_at\":1,\"archived\":true}]"))
        assertEquals(true, api.archivedChats(1, null).single().archived)
        assertEquals("/api/v1/chats/archived?page=1", server.takeRequest().path)

        server.enqueue(json("[]"))
        api.archivedChats(2, " a&b ")
        assertEquals("/api/v1/chats/archived?page=2&query=a%26b", server.takeRequest().path)
    }

    @Test
    fun shareLinkLifecycle() = runTest {
        server.enqueue(json("{\"id\":\"c1\",\"title\":\"T\",\"share_id\":null,\"folder_id\":\"f1\",\"archived\":false,\"chat\":{}}"))
        val info = api.chatInfo("c1")
        assertNull(info.shareId)
        assertEquals("f1", info.folderId)
        assertEquals("/api/v1/chats/c1", server.takeRequest().path)

        server.enqueue(json("{\"id\":\"c1\",\"user_id\":\"u\",\"title\":\"T\",\"chat\":{},\"share_id\":\"s-1\",\"archived\":false}"))
        assertEquals("s-1", repo.share("c1"))
        var r = server.takeRequest()
        assertEquals("POST", r.method)
        assertEquals("/api/v1/chats/c1/share", r.path)
        assertEquals("{}", r.body.readUtf8())
        assertEquals(server.url("/s/s-1").toString(), repo.shareUrl("s-1"))

        server.enqueue(json("[{\"id\":\"g\",\"principal_type\":\"user\",\"principal_id\":\"*\",\"permission\":\"read\"}]"))
        assertEquals("*", repo.shareAccess("c1")!!.single().principalId)
        assertEquals("/api/v1/chats/shared/c1/access", server.takeRequest().path)

        server.enqueue(json("{\"id\":\"c1\",\"user_id\":\"u\",\"title\":\"T\",\"chat\":{},\"archived\":false}"))
        repo.setShareAccess("c1", listOf(AccessGrantDto("anyone", "*", "read")))
        r = server.takeRequest()
        assertEquals("POST", r.method)
        assertEquals("/api/v1/chats/shared/c1/access/update", r.path)
        // share_mode must not be sent: the server would otherwise reset the mode.
        assertEquals(
            parsed("{\"access_grants\":[{\"principal_type\":\"anyone\",\"principal_id\":\"*\",\"permission\":\"read\"}]}"),
            body(r),
        )

        server.enqueue(json("true"))
        repo.deleteShare("c1")
        r = server.takeRequest()
        assertEquals("DELETE", r.method)
        assertEquals("/api/v1/chats/c1/share", r.path)

        // Older server without access control for shares.
        server.enqueue(json("{\"detail\":\"Not Found\"}", 404))
        assertNull(repo.shareAccess("c1"))
    }
}
