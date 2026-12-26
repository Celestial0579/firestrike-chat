// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.api

import io.github.celestial0579.owuiclient.data.auth.ProxyGate
import io.github.celestial0579.owuiclient.data.auth.ProxyHandler
import io.github.celestial0579.owuiclient.data.chat.ChatTree
import io.github.celestial0579.owuiclient.data.dto.AccessGrantDto
import io.github.celestial0579.owuiclient.data.repository.ChatRepository
import io.github.celestial0579.owuiclient.data.repository.FolderRepository
import io.github.celestial0579.owuiclient.data.repository.FolderSettings
import io.github.celestial0579.owuiclient.data.repository.NamedAccess
import io.github.celestial0579.owuiclient.data.repository.PrincipalName
import io.github.celestial0579.owuiclient.data.repository.PrincipalType
import io.github.celestial0579.owuiclient.data.repository.ShareMode
import io.github.celestial0579.owuiclient.data.repository.SharingRepository
import io.github.celestial0579.owuiclient.data.settings.AppSettings
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.CookieJar
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * Paths, methods and bodies of the history calls added for Open WebUI 0.14.3: folder settings and
 * sharing, share modes, people search, search snippets, clone, unread and export.
 */
class HistoryApiTest {
    private lateinit var server: MockWebServer
    private lateinit var api: OwuiApi
    private lateinit var folders: FolderRepository
    private lateinit var chats: ChatRepository
    private lateinit var sharing: SharingRepository

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val base = (ServerUrl.parse(server.url("/").toString()) as ServerUrlResult.Ok).url
        api = OwuiApi({ AppSettings(server = base, httpAccepted = true) }, CookieJar.NO_COOKIES, OwuiApiTest.FakeTokens(), "test")
        val proxy = ProxyHandler(ProxyGate()) { ProbeResult.OK }
        folders = FolderRepository(api, proxy)
        chats = ChatRepository(api, proxy)
        sharing = SharingRepository(api, proxy)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun json(body: String, code: Int = 200) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    private fun body(request: RecordedRequest): JsonElement = OwuiJson.parseToJsonElement(request.body.readUtf8())

    private fun parsed(text: String): JsonElement = OwuiJson.parseToJsonElement(text)

    private val folderJson =
        "{\"id\":\"f1\",\"user_id\":\"u1\",\"name\":\"Work\",\"parent_id\":null," +
            "\"data\":{\"system_prompt\":\"Be brief.\",\"description\":\"Team notes\",\"model_ids\":[\"m1\"]," +
            "\"files\":[{\"type\":\"collection\",\"id\":\"k1\",\"name\":\"Handbook\"}],\"share_mode\":\"continue\"}," +
            "\"meta\":null,\"access_grants\":[{\"id\":\"g\",\"resource_type\":\"folder\",\"resource_id\":\"f1\"," +
            "\"principal_type\":\"user\",\"principal_id\":\"u2\",\"permission\":\"read\",\"created_at\":1}]," +
            "\"write_access\":true,\"is_expanded\":false,\"created_at\":1,\"updated_at\":2}"

    // ------------------------------------------------------------------ folders

    @Test
    fun readsFolderDetails() = runTest {
        server.enqueue(json(folderJson))
        val details = folders.folderDetails("f1")
        val r = server.takeRequest()
        assertEquals("GET", r.method)
        assertEquals("/api/v1/folders/f1", r.path)
        assertEquals("Bearer tkn", r.getHeader("Authorization"))
        assertEquals("Work", details.name)
        assertEquals(listOf(AccessGrantDto("user", "u2", "read")), details.accessGrants)
        val settings = FolderSettings.of(details)
        assertEquals("Be brief.", settings.systemPrompt)
        assertEquals("Team notes", settings.description)
        assertEquals(1, settings.files.size)
        assertEquals("Handbook", FolderSettings.label(settings.files[0]))
    }

    @Test
    fun savesFolderSettingsWithoutOtherKeys() = runTest {
        server.enqueue(json(folderJson))
        val files = listOf(JsonObject(mapOf("type" to JsonPrimitive("collection"), "id" to JsonPrimitive("k1"))))
        folders.saveFolderSettings("f1", "Projects", FolderSettings(description = "  Notes  ", systemPrompt = "Answer in English.", files = files))
        var r = server.takeRequest()
        assertEquals("POST", r.method)
        assertEquals("/api/v1/folders/f1/update", r.path)
        assertEquals(
            parsed(
                "{\"name\":\"Projects\",\"data\":{\"description\":\"Notes\",\"system_prompt\":\"Answer in English.\"," +
                    "\"files\":[{\"type\":\"collection\",\"id\":\"k1\"}]}}",
            ),
            body(r),
        )

        // An unchanged name is not sent; the server keeps it.
        server.enqueue(json(folderJson))
        folders.saveFolderSettings("f1", null, FolderSettings())
        r = server.takeRequest()
        assertEquals(parsed("{\"data\":{\"description\":\"\",\"system_prompt\":\"\",\"files\":[]}}"), body(r))
    }

    @Test
    fun setsFolderAccessAndShareMode() = runTest {
        server.enqueue(json(folderJson))
        val grants = listOf(AccessGrantDto("user", "u2", "read"), AccessGrantDto("group", "g1", "read"), AccessGrantDto("group", "g1", "write"))
        val saved = folders.setFolderAccess("f1", grants, ShareMode.ALLOW_REPLIES)
        var r = server.takeRequest()
        assertEquals("POST", r.method)
        assertEquals("/api/v1/folders/f1/access/update", r.path)
        assertEquals(
            parsed(
                "{\"access_grants\":[{\"principal_type\":\"user\",\"principal_id\":\"u2\",\"permission\":\"read\"}," +
                    "{\"principal_type\":\"group\",\"principal_id\":\"g1\",\"permission\":\"read\"}," +
                    "{\"principal_type\":\"group\",\"principal_id\":\"g1\",\"permission\":\"write\"}],\"share_mode\":\"continue\"}",
            ),
            body(r),
        )
        assertEquals("continue", saved.data?.str("share_mode"))

        // "Clone only" is an explicit null.
        server.enqueue(json(folderJson))
        folders.setFolderAccess("f1", emptyList(), ShareMode.CLONE_ONLY)
        r = server.takeRequest()
        assertEquals(parsed("{\"access_grants\":[],\"share_mode\":null}"), body(r))
    }

    @Test
    fun folderAccessOfOthersIsForbidden() = runTest {
        server.enqueue(json("{\"detail\":\"You do not have permission to access this resource.\"}", 403))
        try {
            folders.setFolderAccess("f1", emptyList(), ShareMode.CLONE_ONLY)
            fail("expected 403")
        } catch (e: ApiException.Http) {
            assertEquals(403, e.code)
        }
    }

    // ------------------------------------------------------------------ chat sharing

    @Test
    fun shareAccessSendsModeOnlyWhenKnown() = runTest {
        server.enqueue(json("{\"id\":\"s1\",\"access_grants\":[]}"))
        folders.setShareAccess("c1", listOf(AccessGrantDto("user", "u2", "read")), ShareMode.ALLOW_REPLIES)
        var r = server.takeRequest()
        assertEquals("/api/v1/chats/shared/c1/access/update", r.path)
        assertEquals(
            parsed("{\"access_grants\":[{\"principal_type\":\"user\",\"principal_id\":\"u2\",\"permission\":\"read\"}],\"share_mode\":\"continue\"}"),
            body(r),
        )

        server.enqueue(json("{\"id\":\"s1\",\"access_grants\":[]}"))
        folders.setShareAccess("c1", emptyList(), ShareMode.CLONE_ONLY)
        r = server.takeRequest()
        assertEquals(parsed("{\"access_grants\":[],\"share_mode\":null}"), body(r))

        // Unknown mode: the key is left out so that the server keeps its value.
        server.enqueue(json("{\"id\":\"s1\",\"access_grants\":[]}"))
        folders.setShareAccess("c1", emptyList(), null)
        r = server.takeRequest()
        assertEquals(parsed("{\"access_grants\":[]}"), body(r))
    }

    @Test
    fun readsShareModeOfALink() = runTest {
        server.enqueue(json("{\"id\":\"s1\",\"title\":\"T\",\"chat\":{\"title\":\"T\",\"share_mode\":\"continue\"}}"))
        assertEquals(ShareMode.ALLOW_REPLIES, folders.shareMode("s1"))
        val r = server.takeRequest()
        assertEquals("GET", r.method)
        assertEquals("/api/v1/chats/share/s1", r.path)

        server.enqueue(json("{\"id\":\"s1\",\"chat\":{\"title\":\"T\"}}"))
        assertEquals(ShareMode.CLONE_ONLY, folders.shareMode("s1"))

        // Refused or missing: unknown, never an error in the dialog.
        server.enqueue(json("{\"detail\":\"You do not have permission to access this resource.\"}", 401))
        assertNull(folders.shareMode("s1"))
        server.enqueue(json("{\"detail\":\"Not found\"}", 404))
        assertNull(folders.shareMode("s1"))
    }

    // ------------------------------------------------------------------ search snippets

    @Test
    fun searchSnippet() = runTest {
        server.enqueue(json("\"  ...the budget for Q3 is fixed...  \""))
        assertEquals("...the budget for Q3 is fixed...", folders.searchSnippet("c1", "budget q3", null))
        var r = server.takeRequest()
        assertEquals("GET", r.method)
        assertEquals("/api/v1/chats/c1/search/snippet?text=budget+q3", r.path)

        // With a tag filter the same text as the search goes along.
        server.enqueue(json("null"))
        assertNull(folders.searchSnippet("c1", "budget", "work"))
        r = server.takeRequest()
        assertEquals("/api/v1/chats/c1/search/snippet?text=" + java.net.URLEncoder.encode("tag:work budget", "UTF-8"), r.path)

        server.enqueue(json("\"   \""))
        assertNull(folders.searchSnippet("c1", "x", null))
        server.takeRequest()

        // Older servers: 404, which the list uses to stop asking.
        server.enqueue(json("{\"detail\":\"Not Found\"}", 404))
        try {
            folders.searchSnippet("c1", "x", null)
            fail("expected 404")
        } catch (e: ApiException.Http) {
            assertEquals(404, e.code)
        }
    }

    // ------------------------------------------------------------------ clone, unread, export, folder chats

    @Test
    fun clonesChat() = runTest {
        server.enqueue(json("{\"id\":\"c2\",\"title\":\"Clone of Plan\",\"chat\":{},\"folder_id\":\"f1\"}"))
        assertEquals("c2", chats.clone("c1", "Clone of Plan"))
        val r = server.takeRequest()
        assertEquals("POST", r.method)
        assertEquals("/api/v1/chats/c1/clone", r.path)
        assertEquals(parsed("{\"title\":\"Clone of Plan\"}"), body(r))

        server.enqueue(json("{\"id\":\"c3\",\"chat\":{}}"))
        chats.clone("c1", null)
        assertEquals(parsed("{}"), body(server.takeRequest()))
    }

    @Test
    fun cloneWithoutImportPermissionIsForbidden() = runTest {
        server.enqueue(json("{\"detail\":\"You do not have permission to access this resource.\"}", 403))
        try {
            chats.clone("c1", null)
            fail("expected 403")
        } catch (e: ApiException.Http) {
            assertEquals(403, e.code)
        }
    }

    @Test
    fun marksChatUnread() = runTest {
        server.enqueue(json("{\"chat_id\":\"c1\",\"last_read_at\":0,\"folder_id\":null,\"folder_unread_counts\":{}}"))
        chats.markUnread("c1")
        val r = server.takeRequest()
        assertEquals("POST", r.method)
        assertEquals("/api/v1/chats/c1/unread", r.path)
    }

    @Test
    fun chatListCarriesLastReadAt() = runTest {
        server.enqueue(json("[{\"id\":\"c1\",\"title\":\"A\",\"updated_at\":5,\"created_at\":1,\"last_read_at\":0},{\"id\":\"c2\",\"title\":\"B\",\"updated_at\":5,\"created_at\":1}]"))
        val list = folders.chatsPage(1, excludeFolderChats = false)
        assertEquals(0.0, list[0].lastReadAt)
        assertNull(list[1].lastReadAt)
        server.takeRequest()
    }

    @Test
    fun exportReadsTheStoredChat() = runTest {
        server.enqueue(json("{\"id\":\"c1\",\"title\":\"Plan\",\"chat\":{\"history\":{\"messages\":{},\"currentId\":null}},\"share_id\":null}"))
        val raw = chats.chatJson("c1")
        val r = server.takeRequest()
        assertEquals("GET", r.method)
        assertEquals("/api/v1/chats/c1", r.path)
        assertEquals("Plan", raw.str("title"))
        assertTrue(raw.containsKey("share_id"))
    }

    @Test
    fun newChatInFolderCarriesFolderId() = runTest {
        server.enqueue(json("{\"id\":\"c9\",\"title\":\"New Chat\",\"chat\":{},\"folder_id\":\"f1\"}"))
        chats.save(null, ChatTree(), null, listOf("m1"), folderId = "f1")
        var r = server.takeRequest()
        assertEquals("/api/v1/chats/new", r.path)
        val sent = body(r).jsonObject
        assertEquals(JsonPrimitive("f1"), sent["folder_id"])
        assertTrue(sent.containsKey("chat"))

        // Without a folder the key is not sent; updates never move a chat.
        server.enqueue(json("{\"id\":\"c9\",\"chat\":{}}"))
        chats.save(null, ChatTree(), null, listOf("m1"))
        r = server.takeRequest()
        assertFalse(body(r).jsonObject.containsKey("folder_id"))
        server.enqueue(json("{\"id\":\"c9\",\"chat\":{}}"))
        chats.save("c9", ChatTree(), null, listOf("m1"), folderId = "f1")
        r = server.takeRequest()
        assertEquals("/api/v1/chats/c9", r.path)
        assertFalse(body(r).jsonObject.containsKey("folder_id"))
    }

    @Test
    fun loadedChatKnowsItsFolder() = runTest {
        server.enqueue(json("{\"id\":\"c1\",\"title\":\"A\",\"chat\":{\"models\":[\"m1\"]},\"folder_id\":\"f1\"}"))
        assertEquals("f1", chats.loadChat("c1").folderId)
        server.takeRequest()
    }

    // ------------------------------------------------------------------ people

    @Test
    fun searchesUsers() = runTest {
        server.enqueue(json("{\"users\":[{\"id\":\"u2\",\"name\":\"Alex\",\"email\":\"alex@example.org\",\"role\":\"user\"}],\"total\":1}"))
        val users = sharing.searchUsers(" al ")
        var r = server.takeRequest()
        assertEquals("GET", r.method)
        assertEquals("/api/v1/users/search?page=1&query=al", r.path)
        assertEquals("alex@example.org", users.single().email)

        server.enqueue(json("{\"users\":[],\"total\":0}"))
        sharing.searchUsers("")
        r = server.takeRequest()
        assertEquals("/api/v1/users/search?page=1", r.path)
    }

    @Test
    fun listsShareGroups() = runTest {
        server.enqueue(json("[{\"id\":\"g1\",\"name\":\"Support\",\"description\":\"\",\"member_count\":4,\"user_id\":\"u1\"}]"))
        val groups = sharing.shareGroups()
        val r = server.takeRequest()
        assertEquals("/api/v1/groups/?share=true", r.path)
        assertEquals(4, groups.single().memberCount)
        // Known groups need no extra lookup.
        assertEquals(
            mapOf("group:g1" to PrincipalName("Support")),
            sharing.names(listOf(NamedAccess(PrincipalType.GROUP, "g1", write = false))),
        )
        assertEquals(1, server.requestCount)
    }

    @Test
    fun resolvesNamesOnceAndQuietly() = runTest {
        server.enqueue(json("{\"id\":\"u2\",\"name\":\"Alex\",\"email\":\"alex@example.org\"}"))
        server.enqueue(json("{\"id\":\"g2\",\"name\":\"Sales\",\"description\":\"\",\"member_count\":2}"))
        server.enqueue(json("{\"detail\":\"Not found\"}", 404))
        val entries = listOf(
            NamedAccess(PrincipalType.USER, "u2", write = true),
            NamedAccess(PrincipalType.GROUP, "g2", write = false),
            NamedAccess(PrincipalType.USER, "gone", write = false),
            NamedAccess(PrincipalType.TEAM, "t1", write = false),
        )
        val names = sharing.names(entries)
        assertEquals(PrincipalName("Alex", "alex@example.org"), names["user:u2"])
        assertEquals(PrincipalName("Sales"), names["group:g2"])
        assertFalse(names.containsKey("user:gone"))
        assertFalse(names.containsKey("team:t1"))
        assertEquals("/api/v1/users/u2/info", server.takeRequest().path)
        assertEquals("/api/v1/groups/id/g2/info", server.takeRequest().path)
        assertEquals("/api/v1/users/gone/info", server.takeRequest().path)

        // Cached: no new request for known names (the unknown one is asked again).
        server.enqueue(json("{\"detail\":\"Not found\"}", 404))
        sharing.names(entries)
        assertEquals(4, server.requestCount)
    }
}
