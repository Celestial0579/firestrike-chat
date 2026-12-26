// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.chats

import io.github.celestial0579.owuiclient.data.dto.ChatListItem
import io.github.celestial0579.owuiclient.data.dto.FolderDto
import io.github.celestial0579.owuiclient.data.dto.TagDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** When the chat lists show their top again (0.5.5: overview started in the middle). */
class ListTopTest {
    private fun chats(vararg ids: String) = ids.map { ChatListItem(it, title = it) }
    private val list = ChatListState(chats = chats("c3", "c2", "c1"))

    /** One reload: start with [before], finish with [after]. */
    private fun run(top: ListTop, jump: ListJump, before: ChatListState, after: ChatListState): String? {
        top.start(jump, before)
        return top.finish(after)
    }

    @Test
    fun firstLoadPullToRefreshAndFilterAlwaysGoToTheTop() {
        val top = ListTop("x")
        assertNotNull(run(top, ListJump.ALWAYS, ChatListState(), list)) // app start, also after process restart
        assertNotNull(run(top, ListJump.ALWAYS, list, list)) // pull to refresh without anything new
    }

    @Test
    fun backFromAChatWithANewChatOnTopGoesToTheTop() {
        // The bug: the list kept the first visible key ("c3"), the new chat landed above the view.
        val top = ListTop("x")
        val withNew = list.copy(chats = chats("c4", "c3", "c2", "c1"))
        assertNotNull(run(top, ListJump.IF_HEAD_CHANGED, list, withNew))
    }

    @Test
    fun backFromAChatThatMovedUpGoesToTheTop() {
        val top = ListTop("x")
        val moved = list.copy(chats = chats("c1", "c3", "c2"))
        assertNotNull(run(top, ListJump.IF_HEAD_CHANGED, list, moved))
    }

    @Test
    fun backWithNothingNewKeepsThePosition() {
        val top = ListTop("x")
        assertNull(run(top, ListJump.IF_HEAD_CHANGED, list, list))
        // a change further down (another device renamed an old chat) does not move the view
        assertNull(run(top, ListJump.IF_HEAD_CHANGED, list, list.copy(chats = chats("c3", "c1", "c2"))))
    }

    @Test
    fun newPinnedChatOrNewPinOrderCountsAsNewHead() {
        val top = ListTop("x")
        val pinned = list.copy(pinned = chats("p1", "p2"))
        assertNotNull(run(top, ListJump.IF_HEAD_CHANGED, list, pinned))
        assertNotNull(run(top, ListJump.IF_HEAD_CHANGED, pinned, pinned.copy(pinned = chats("p2", "p1"))))
    }

    @Test
    fun ownChangesWhileScrolledKeepThePosition() {
        val top = ListTop("x")
        // rename/pin/delete reload the list, even if the renamed chat moves to the top
        assertNull(run(top, ListJump.KEEP, list, list.copy(chats = chats("c1", "c3", "c2"))))
        assertNull(run(top, ListJump.KEEP, list, list.copy(pinned = chats("c2"), chats = chats("c3", "c1"))))
        assertNull(run(top, ListJump.KEEP, list, list.copy(chats = chats("c3", "c1"))))
    }

    @Test
    fun aReloadThatReplacesARunningOneKeepsTheStrongerWishAndTheOldHead() {
        val top = ListTop("x")
        val withNew = list.copy(chats = chats("c4", "c3", "c2", "c1"))
        // pull to refresh, then a pin reload cancels it: still to the top
        top.start(ListJump.ALWAYS, list)
        assertNotNull(run(top, ListJump.KEEP, list, list))
        // back from a chat, then a reload of the tags dialog: head compared with the first start
        top.start(ListJump.IF_HEAD_CHANGED, list)
        assertNotNull(run(top, ListJump.KEEP, withNew, withNew))
    }

    @Test
    fun aFailedReloadDoesNotJumpAndStartsOver() {
        val top = ListTop("x")
        top.start(ListJump.ALWAYS, list)
        top.failed()
        assertNull(run(top, ListJump.KEEP, list, list))
    }

    @Test
    fun tabSearchAndTagAreOnTheHead() {
        val base = ListTop.head(list)
        assertNotEquals(base, ListTop.head(list.copy(tab = HistoryTab.ARCHIVED)))
        assertNotEquals(base, ListTop.head(list.copy(query = "zug")))
        assertNotEquals(base, ListTop.head(list.copy(tagFilter = TagDto("t"))))
        // while searching the pinned section is hidden, so it is not part of the head
        val searching = list.copy(query = "zug")
        assertEquals(ListTop.head(searching), ListTop.head(searching.copy(pinned = chats("p1"))))
    }

    @Test
    fun archivedAndFolderTabsHaveTheirOwnHead() {
        val archived = ChatListState(tab = HistoryTab.ARCHIVED, archived = chats("a2", "a1"))
        val top = ListTop("x")
        assertNotNull(run(top, ListJump.IF_HEAD_CHANGED, archived, archived.copy(archived = chats("a3", "a2", "a1"))))
        assertNull(run(top, ListJump.IF_HEAD_CHANGED, archived, archived.copy(archived = chats("a2"))))
        val folders = ChatListState(tab = HistoryTab.FOLDERS, folders = listOf(FolderDto("f1", "A")))
        assertNotNull(run(top, ListJump.IF_HEAD_CHANGED, folders, folders.copy(folders = listOf(FolderDto("f0", "0"), FolderDto("f1", "A")))))
    }

    @Test
    fun everyJumpGetsANewTokenAndTokensDifferBetweenInstances() {
        val top = ListTop("x")
        val first = run(top, ListJump.ALWAYS, list, list)
        val second = run(top, ListJump.ALWAYS, list, list)
        assertNotEquals(first, second)
        // after a process restart the saved "handled" token of the old instance never matches
        assertNotEquals(first, run(ListTop("y"), ListJump.ALWAYS, list, list))
    }
}
