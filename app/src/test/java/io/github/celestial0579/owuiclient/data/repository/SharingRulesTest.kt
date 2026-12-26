// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.repository

import io.github.celestial0579.owuiclient.data.dto.AccessGrantDto
import io.github.celestial0579.owuiclient.data.dto.ChatListItem
import io.github.celestial0579.owuiclient.data.dto.FolderDetails
import io.github.celestial0579.owuiclient.data.dto.FolderDto
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SharingRulesTest {
    private val anyone = AccessGrantDto("anyone", "*", "read")
    private val users = AccessGrantDto("user", "*", "read")

    @Test
    fun namedEntriesSkipWildcardsAndMergeWrite() {
        val grants = listOf(
            users,
            AccessGrantDto("user", "u1", "read"),
            AccessGrantDto("group", "g1", "read"),
            AccessGrantDto("group", "g1", "write"),
            AccessGrantDto("team", "t1", "read"),
            AccessGrantDto("robot", "r1", "read"),
        )
        assertEquals(
            listOf(
                NamedAccess(PrincipalType.USER, "u1", write = false),
                NamedAccess(PrincipalType.GROUP, "g1", write = true),
                NamedAccess(PrincipalType.TEAM, "t1", write = false),
            ),
            NamedGrants.entries(grants),
        )
    }

    @Test
    fun addRemoveAndWriteLikeTheWebApp() {
        val start = listOf(anyone)
        val withRead = NamedGrants.add(start, PrincipalType.USER, "u1", write = false)
        assertEquals(listOf(anyone, AccessGrantDto("user", "u1", "read")), withRead)
        // Present already: unchanged.
        assertEquals(withRead, NamedGrants.add(withRead, PrincipalType.USER, "u1", write = true))
        // Wildcards are not principals.
        assertEquals(start, NamedGrants.add(start, PrincipalType.USER, "*", write = false))

        val withWrite = NamedGrants.add(start, PrincipalType.GROUP, "g1", write = true)
        assertEquals(listOf(anyone, AccessGrantDto("group", "g1", "read"), AccessGrantDto("group", "g1", "write")), withWrite)

        val readOnly = NamedGrants.setWrite(withWrite, PrincipalType.GROUP, "g1", write = false)
        assertEquals(listOf(anyone, AccessGrantDto("group", "g1", "read")), readOnly)
        val writeAgain = NamedGrants.setWrite(readOnly, PrincipalType.GROUP, "g1", write = true)
        assertEquals(withWrite, writeAgain)
        // Write without a read grant adds both.
        assertEquals(
            listOf(AccessGrantDto("user", "u2", "read"), AccessGrantDto("user", "u2", "write")),
            NamedGrants.setWrite(emptyList(), PrincipalType.USER, "u2", write = true),
        )

        assertEquals(start, NamedGrants.remove(withWrite, PrincipalType.GROUP, "g1"))
        assertTrue(NamedGrants.has(withWrite, PrincipalType.GROUP, "g1"))
        assertFalse(NamedGrants.has(withWrite, PrincipalType.USER, "g1"))
    }

    @Test
    fun shareModeWire() {
        assertEquals(ShareMode.ALLOW_REPLIES, ShareMode.fromWire("continue"))
        assertEquals(ShareMode.CLONE_ONLY, ShareMode.fromWire(null))
        assertEquals(ShareMode.CLONE_ONLY, ShareMode.fromWire("something"))
        assertEquals(null, ShareMode.CLONE_ONLY.wire)
    }

    @Test
    fun ownFoldersByUserId() {
        val own = FolderDto("f1", "Mine", userId = "me")
        val sharedByMe = FolderDto("f2", "Shared", userId = "me", ownerName = "Kim")
        val sharedWithMe = FolderDto("f3", "Team", userId = "other", ownerName = "Lee")
        assertEquals(setOf("f1", "f2"), FolderOwnership.ownedIds(listOf(own, sharedByMe, sharedWithMe), myName = null))
    }

    @Test
    fun ownFoldersByNameWhenAllAreShared() {
        val sharedByMe = FolderDto("f2", "Shared", userId = "me", ownerName = "Kim")
        val sharedByMe2 = FolderDto("f4", "Shared too", userId = "me", ownerName = "Kim")
        val sharedWithMe = FolderDto("f3", "Team", userId = "other", ownerName = "Lee")
        assertEquals(setOf("f2", "f4"), FolderOwnership.ownedIds(listOf(sharedWithMe, sharedByMe, sharedByMe2), myName = "Kim"))
        assertEquals(emptySet<String>(), FolderOwnership.ownedIds(listOf(sharedWithMe, sharedByMe), myName = null))
    }

    @Test
    fun folderSettingsRoundTrip() {
        val kb = JsonObject(mapOf("type" to JsonPrimitive("collection"), "id" to JsonPrimitive("k1"), "name" to JsonPrimitive("Handbook")))
        val file = JsonObject(
            mapOf(
                "type" to JsonPrimitive("file"),
                "id" to JsonPrimitive("x1"),
                "file" to JsonObject(mapOf("filename" to JsonPrimitive("notes.pdf"))),
            ),
        )
        val details = FolderDetails(
            id = "f1",
            name = "Work",
            data = JsonObject(
                mapOf(
                    "system_prompt" to JsonPrimitive("Be brief."),
                    "files" to JsonArray(listOf(kb, file, JsonPrimitive("junk"))),
                    "model_ids" to JsonArray(listOf(JsonPrimitive("m1"))),
                ),
            ),
        )
        val settings = FolderSettings.of(details)
        assertEquals("", settings.description)
        assertEquals("Be brief.", settings.systemPrompt)
        assertEquals(listOf(kb, file), settings.files)
        assertEquals("Handbook", FolderSettings.label(kb))
        assertEquals("notes.pdf", FolderSettings.label(file))
        assertEquals("x9", FolderSettings.label(JsonObject(mapOf("id" to JsonPrimitive("x9")))))
        // Only the edited keys go back; the server keeps model_ids and the rest.
        assertEquals(setOf("description", "system_prompt", "files"), settings.dataJson().keys)
        assertTrue(FolderSettings.sameEntry(kb, JsonObject(mapOf("type" to JsonPrimitive("collection"), "id" to JsonPrimitive("k1")))))
        assertFalse(FolderSettings.sameEntry(kb, file))
        assertEquals(FolderSettings(), FolderSettings.of(FolderDetails(id = "f2")))
    }

    @Test
    fun unreadOnlyAfterMarkingUntilOpened() {
        val marked = ChatListItem(id = "c1", lastReadAt = 0.0, updatedAt = 10.0)
        val read = ChatListItem(id = "c2", lastReadAt = 5.0, updatedAt = 10.0)
        val older = ChatListItem(id = "c3")
        assertTrue(UnreadRule.isUnread(marked, emptySet()))
        assertFalse(UnreadRule.isUnread(marked, setOf("c1")))
        assertFalse(UnreadRule.isUnread(read, emptySet()))
        assertFalse(UnreadRule.isUnread(older, emptySet()))
    }
}
