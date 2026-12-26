// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatBranchesTest {

    private fun msg(id: String, parent: String?, role: String = "assistant") =
        ChatMessage(id = id, parentId = parent, childrenIds = emptyList(), role = role, content = id, timestamp = 0)

    /**
     * u1 -> a1 (first answer) -> u2 -> a3
     *    -> a2 (regenerated)
     * plus a second root u0 (edited first message).
     */
    private fun tree(): ChatTree = ChatTree()
        .add(msg("u1", null, "user"))
        .add(msg("a1", "u1"))
        .add(msg("u2", "a1", "user"))
        .add(msg("a3", "u2"))
        .add(msg("a2", "u1"))
        .add(msg("u0", null, "user"))

    @Test
    fun siblingsAndPositions() {
        val t = tree()
        assertEquals(listOf("a1", "a2"), ChatBranches.siblings(t, "a2"))
        assertEquals(BranchPosition(2, 2), ChatBranches.position(t, "a2"))
        assertEquals(BranchPosition(1, 2), ChatBranches.position(t, "a1"))
        assertNull(ChatBranches.position(t, "a3"))
        // Root messages are siblings of each other (edited first message).
        assertEquals(listOf("u1", "u0"), ChatBranches.siblings(t, "u0"))
        assertEquals(BranchPosition(1, 2), ChatBranches.position(t, "u1"))
    }

    @Test
    fun previousSiblingGoesToItsDeepestLeaf() {
        val t = tree().copy(currentId = "a2")
        val switched = ChatBranches.switchTo(t, "a2", -1)
        assertEquals("a3", switched?.currentId)
        assertEquals(listOf("u1", "a1", "u2", "a3"), switched?.branch()?.map { it.id })
        // Next from a1 is a2 (a leaf itself).
        assertEquals("a2", ChatBranches.switchTo(t, "a1", 1)?.currentId)
    }

    @Test
    fun switchingIsClampedLikeTheWebApp() {
        val t = tree().copy(currentId = "a2")
        assertNull(ChatBranches.switchTo(t, "a2", 1))
        assertNull(ChatBranches.switchTo(t, "a1", -1))
        assertNull(ChatBranches.switchTo(t, "a3", 1))
        assertNull(ChatBranches.switchTo(t, "missing", 1))
    }

    @Test
    fun deepestLeafFollowsTheLastChild() {
        val t = tree()
        assertEquals("a3", ChatBranches.deepestLeaf(t, "a1"))
        // u1 has children a1 and a2: the last child (a2) wins.
        assertEquals("a2", ChatBranches.deepestLeaf(t, "u1"))
    }

    @Test
    fun positionsOfTheVisibleBranch() {
        val t = tree().copy(currentId = "a3")
        val positions = ChatBranches.positions(t, t.branch())
        assertEquals(mapOf("u1" to BranchPosition(1, 2), "a1" to BranchPosition(1, 2)), positions)
    }

    @Test
    fun currentIdIsSavedInTheHistory() {
        val t = ChatBranches.switchTo(tree().copy(currentId = "a2"), "a2", -1)!!
        val history = t.toHistoryJson()
        assertEquals("a3", (history["currentId"] as kotlinx.serialization.json.JsonPrimitive).content)
        // Round trip keeps the chosen branch.
        assertEquals("a3", ChatTree.fromHistory(history).currentId)
    }
}
