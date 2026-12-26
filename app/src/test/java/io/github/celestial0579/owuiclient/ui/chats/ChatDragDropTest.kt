// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.chats

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import io.github.celestial0579.owuiclient.data.dto.ChatListItem
import io.github.celestial0579.owuiclient.data.dto.FolderDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatDragDropTest {
    private val folders = listOf(
        FolderDto("a", "Alpha"),
        FolderDto("b", "Beta", parentId = "a"),
        FolderDto("r", "Read only", writeAccess = false),
    )

    @Test
    fun hitTestPicksTheZoneUnderTheFinger() {
        val none = DropZone(null, 0f, 0f, 100f, 40f)
        val alpha = DropZone("a", 0f, 40f, 100f, 80f)
        assertEquals(none, DropZones.hit(listOf(none, alpha), 50f, 20f))
        assertEquals(alpha, DropZones.hit(listOf(none, alpha), 50f, 40f))
        assertNull(DropZones.hit(listOf(none, alpha), 150f, 20f))
    }

    @Test
    fun targetsAreWritableFoldersOtherThanTheOrigin() {
        val fromAlpha = DropZones.targets(folders, DragOrigin("a", known = true)).map { it.folder.id }
        assertEquals(listOf("b"), fromAlpha)
        val unknown = DropZones.targets(folders, DragOrigin(null, known = false)).map { it.folder.id }
        assertEquals(listOf("a", "b"), unknown)
        assertTrue(DropZones.offersNoFolder(DragOrigin("a", known = true)))
        assertTrue(DropZones.offersNoFolder(DragOrigin(null, known = false)))
        assertFalse(DropZones.offersNoFolder(DragOrigin(null, known = true)))
    }

    @Test
    fun dropCallsBackWithTheHoveredFolder() {
        val drops = ArrayList<Pair<String, String?>>()
        val drag = ChatDragState(mutableStateOf<(ChatListItem, String?) -> Unit>({ item, folderId -> drops.add(item.id to folderId) }))
        drag.zones["f-a"] = DropZone("a", 0f, 100f, 100f, 140f)
        drag.zones["none"] = DropZone(null, 0f, 140f, 100f, 180f)

        drag.start(ChatListItem("c1"), DragOrigin(null, known = true), Offset(10f, 10f))
        assertEquals("c1", drag.item?.id)
        assertNull(drag.hovered)
        drag.moveBy(Offset(0f, 100f))
        assertEquals("a", drag.hovered?.folderId)
        drag.end()
        assertNull(drag.item)
        assertEquals(listOf("c1" to "a"), drops)

        // Released outside every zone, or cancelled: nothing happens.
        drag.start(ChatListItem("c2"), DragOrigin(null, known = false), Offset(500f, 500f))
        drag.end()
        drag.start(ChatListItem("c3"), DragOrigin(null, known = false), Offset(10f, 150f))
        drag.cancel()
        assertEquals(1, drops.size)
    }
}
