// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.repository

import io.github.celestial0579.owuiclient.data.dto.AccessGrantDto
import io.github.celestial0579.owuiclient.data.dto.FolderDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderTreeTest {
    private fun f(id: String, name: String, parent: String? = null) = FolderDto(id = id, name = name, parentId = parent)

    private val folders = listOf(
        f("b", "beta"),
        f("a", "Alpha"),
        f("a2", "zulu", parent = "a"),
        f("a1", "Kilo", parent = "a"),
        f("a1x", "deep", parent = "a1"),
        f("orphan", "Orphan", parent = "missing"),
    )

    private fun ids(nodes: List<FolderNode>) = nodes.map { it.folder.id }

    @Test
    fun collapsedShowsTopLevelSortedByName() {
        val nodes = FolderTree.flatten(folders, expanded = emptySet())
        assertEquals(listOf("a", "b", "orphan"), ids(nodes))
        assertTrue(nodes[0].hasChildren)
        assertFalse(nodes[1].hasChildren)
        assertTrue(nodes.all { it.depth == 0 })
    }

    @Test
    fun expandedShowsChildrenWithDepth() {
        val nodes = FolderTree.flatten(folders, expanded = setOf("a", "a1"))
        assertEquals(listOf("a", "a1", "a1x", "a2", "b", "orphan"), ids(nodes))
        assertEquals(listOf(0, 1, 2, 1, 0, 0), nodes.map { it.depth })
    }

    @Test
    fun childOfCollapsedParentStaysHidden() {
        // a1 is expanded but its parent a is not: nothing below a is shown.
        val nodes = FolderTree.flatten(folders, expanded = setOf("a1"))
        assertEquals(listOf("a", "b", "orphan"), ids(nodes))
    }

    @Test
    fun expandAllForPickers() {
        val nodes = FolderTree.flatten(folders, expanded = emptySet(), expandAll = true)
        assertEquals(6, nodes.size)
        assertEquals(2, nodes.single { it.folder.id == "a1x" }.depth)
    }

    @Test
    fun cyclesAndSelfParentsDoNotLoseOrRepeatFolders() {
        val cyclic = listOf(f("x", "X", parent = "y"), f("y", "Y", parent = "x"), f("s", "Self", parent = "s"))
        val nodes = FolderTree.flatten(cyclic, expanded = setOf("x", "y", "s"))
        assertEquals(setOf("x", "y", "s"), ids(nodes).toSet())
        assertEquals(3, nodes.size)
        assertEquals("s", nodes.first().folder.id)
    }

    @Test
    fun entriesPutChatsAfterSubfolders() {
        val rows = FolderTree.entries(folders, expanded = setOf("a", "a1", "b"))
        val text = rows.map {
            when (it) {
                is FolderEntry.Folder -> it.node.folder.id + (if (it.expanded) "+" else "")
                is FolderEntry.Chats -> "chats:" + it.folder.id + "@" + it.depth
            }
        }
        assertEquals(
            listOf("a+", "a1+", "a1x", "chats:a1@2", "a2", "chats:a@1", "b+", "chats:b@1", "orphan"),
            text,
        )
    }

    @Test
    fun subtreeContainsFolderAndAllDescendants() {
        assertEquals(setOf("a", "a1", "a2", "a1x"), FolderTree.subtree(folders, "a"))
        assertEquals(setOf("b"), FolderTree.subtree(folders, "b"))
    }

    @Test
    fun searchTextUsesTagSyntax() {
        assertEquals("tag:work hello", ChatSearch.text(" hello ", "work"))
        assertEquals("tag:work", ChatSearch.text("", "work"))
        assertEquals("hello", ChatSearch.text("hello", null))
        assertEquals("", ChatSearch.text(" ", ""))
    }

    @Test
    fun shareVisibilityFollowsWildcardGrants() {
        val group = AccessGrantDto("group", "g1", "read")
        assertEquals(ShareVisibility.PRIVATE, ShareAccess.visibility(listOf(group)))
        assertEquals(ShareVisibility.USERS, ShareAccess.visibility(listOf(group, AccessGrantDto("user", "*", "read"))))
        assertEquals(
            ShareVisibility.ANYONE,
            ShareAccess.visibility(listOf(AccessGrantDto("user", "*", "read"), AccessGrantDto("anyone", "*", "read"))),
        )

        val start = listOf(group, AccessGrantDto("user", "*", "read"), AccessGrantDto("user", "*", "write"))
        assertEquals(listOf(group, AccessGrantDto("anyone", "*", "read")), ShareAccess.withVisibility(start, ShareVisibility.ANYONE))
        assertEquals(listOf(group), ShareAccess.withVisibility(start, ShareVisibility.PRIVATE))
        assertEquals(listOf(group, AccessGrantDto("user", "*", "read")), ShareAccess.withVisibility(listOf(group), ShareVisibility.USERS))
        assertEquals(listOf(NamedAccess(PrincipalType.GROUP, "g1", write = false)), NamedGrants.entries(start))
    }
}
