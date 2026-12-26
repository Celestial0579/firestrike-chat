// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.chat

/** Position of a message among its siblings (alternatives from regenerate or edit), 1-based. */
data class BranchPosition(val index: Int, val count: Int)

/**
 * Sibling navigation like the web app's `showPreviousMessage` / `showNextMessage`
 * (src/lib/components/chat/Messages.svelte): the sibling is chosen from the parent's
 * `childrenIds` (root messages: every message without parent, in history order), and
 * `currentId` moves to its deepest descendant (`getDeepestChildId`, always the last child).
 */
object ChatBranches {

    fun siblings(tree: ChatTree, messageId: String): List<String> {
        val message = tree.messages[messageId] ?: return emptyList()
        val parentId = message.parentId
        val parent = if (parentId != null) tree.messages[parentId] else null
        return if (parent != null) {
            parent.childrenIds.filter { it in tree.messages }
        } else {
            tree.messages.values.filter { it.parentId == null || it.parentId !in tree.messages }.map { it.id }
        }
    }

    /** Position of [messageId], or null when it has no siblings. */
    fun position(tree: ChatTree, messageId: String): BranchPosition? {
        val siblings = siblings(tree, messageId)
        if (siblings.size <= 1) return null
        val index = siblings.indexOf(messageId)
        if (index < 0) return null
        return BranchPosition(index + 1, siblings.size)
    }

    /** Positions of every message of [branch] that has siblings. */
    fun positions(tree: ChatTree, branch: List<ChatMessage>): Map<String, BranchPosition> {
        val out = LinkedHashMap<String, BranchPosition>()
        for (m in branch) position(tree, m.id)?.let { out[m.id] = it }
        return out
    }

    /** Follows the last child down to a leaf. */
    fun deepestLeaf(tree: ChatTree, messageId: String): String {
        var id = messageId
        val seen = HashSet<String>()
        while (seen.add(id)) {
            val next = tree.messages[id]?.childrenIds?.lastOrNull { it in tree.messages } ?: break
            id = next
        }
        return id
    }

    /**
     * Tree showing the sibling [step] places away from [messageId] (clamped like the web app),
     * or null when nothing changes.
     */
    fun switchTo(tree: ChatTree, messageId: String, step: Int): ChatTree? {
        val siblings = siblings(tree, messageId)
        val index = siblings.indexOf(messageId)
        if (index < 0 || siblings.size <= 1) return null
        val target = siblings[(index + step).coerceIn(0, siblings.size - 1)]
        if (target == messageId) return null
        return tree.copy(currentId = deepestLeaf(tree, target))
    }
}
