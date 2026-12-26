// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.chats

/** Whether a reload of the chat lists should show the top (newest chats) afterwards. */
enum class ListJump {
    /** Own change while scrolled (rename, pin, delete, move, tags): the position stays. */
    KEEP,

    /** Back from a chat or from the background: to the top only if the newest entries changed. */
    IF_HEAD_CHANGED,

    /** First load, pull to refresh, tab, search or tag change: always to the top. */
    ALWAYS,
}

/**
 * Decides when the chat lists jump to the top. The lists keep their scroll position by item key,
 * so a new or changed chat that lands above the first visible row stays hidden unless the list is
 * scrolled back on purpose. A reload that replaces a running one keeps the stronger wish and the
 * head from before the first of them.
 *
 * The view model calls [start] when a reload begins and [finish] when it has loaded; [finish]
 * returns a new token when the list should jump. The screen scrolls to the top once per token.
 */
class ListTop(private val instance: String) {
    private var pending = ListJump.KEEP
    private var before: List<String>? = null
    private var count = 0

    fun start(jump: ListJump, state: ChatListState) {
        if (jump.ordinal > pending.ordinal) pending = jump
        if (before == null) before = head(state)
    }

    /** The reload failed: nothing jumps, the next reload starts over. */
    fun failed() {
        pending = ListJump.KEEP
        before = null
    }

    /** The reload is done; a new token if the list should show its top, else null. */
    fun finish(state: ChatListState): String? {
        val jump = shouldJump(pending, before, head(state))
        failed()
        if (!jump) return null
        count++
        return "$instance-$count"
    }

    companion object {
        /** The rows at the top of the visible tab, in order. */
        fun head(state: ChatListState): List<String> = when (state.tab) {
            HistoryTab.CHATS -> {
                val pinned = if (state.searching) emptyList() else state.pinned.map { "p-" + it.id }
                pinned + state.chats.take(1).map { "c-" + it.id }
            }
            HistoryTab.ARCHIVED -> state.archived.take(1).map { "a-" + it.id }
            HistoryTab.FOLDERS -> state.folders.map { "f-" + it.id }
        } + listOf("t-" + state.tab.name, "q-" + state.query.trim(), "g-" + (state.tagFilter?.id ?: ""))

        fun shouldJump(jump: ListJump, before: List<String>?, after: List<String>): Boolean = when (jump) {
            ListJump.ALWAYS -> true
            ListJump.IF_HEAD_CHANGED -> before != after
            ListJump.KEEP -> false
        }
    }
}
