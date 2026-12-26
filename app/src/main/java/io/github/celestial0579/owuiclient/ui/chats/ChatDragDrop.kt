// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.chats

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import io.github.celestial0579.owuiclient.data.dto.ChatListItem
import io.github.celestial0579.owuiclient.data.dto.FolderDto
import io.github.celestial0579.owuiclient.data.repository.FolderNode
import io.github.celestial0579.owuiclient.data.repository.FolderTree

/** Where a dragged chat comes from: its folder, if the list knows it ([known] false for search and pinned rows). */
data class DragOrigin(val folderId: String?, val known: Boolean)

/** A drop target in root coordinates; [folderId] null is "no folder". */
data class DropZone(val folderId: String?, val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun contains(x: Float, y: Float): Boolean = x >= left && x <= right && y >= top && y <= bottom
}

object DropZones {
    /** The zone under the finger; the last registered one wins when zones overlap. */
    fun hit(zones: Collection<DropZone>, x: Float, y: Float): DropZone? = zones.lastOrNull { it.contains(x, y) }

    /** Folders a chat can be dropped into: writable ones, not the one it is already in. */
    fun targets(folders: List<FolderDto>, origin: DragOrigin): List<FolderNode> =
        FolderTree.flatten(folders, emptySet(), expandAll = true)
            .filter { it.folder.writeAccess != false && !(origin.known && it.folder.id == origin.folderId) }

    /** "No folder" is offered unless the chat is known to be outside every folder already. */
    fun offersNoFolder(origin: DragOrigin): Boolean = !origin.known || origin.folderId != null
}

/**
 * Long-press drag of a chat row onto the folder panel that appears while dragging. Rows report
 * the finger in root coordinates; targets register their bounds in [zones].
 */
class ChatDragState internal constructor(private val onDrop: State<(ChatListItem, String?) -> Unit>) {
    var item by mutableStateOf<ChatListItem?>(null)
        private set
    var origin by mutableStateOf(DragOrigin(null, known = false))
        private set
    var pointer by mutableStateOf(Offset.Zero)
        private set
    val zones = mutableStateMapOf<String, DropZone>()

    val hovered: DropZone? get() = if (item == null) null else DropZones.hit(zones.values, pointer.x, pointer.y)

    fun start(chat: ChatListItem, from: DragOrigin, at: Offset) {
        origin = from
        pointer = at
        item = chat
    }

    fun moveBy(delta: Offset) {
        if (item != null) pointer += delta
    }

    fun end() {
        val chat = item
        val target = hovered
        item = null
        if (chat != null && target != null) onDrop.value(chat, target.folderId)
    }

    fun cancel() {
        item = null
    }
}

@Composable
fun rememberChatDragState(onDrop: (ChatListItem, String?) -> Unit): ChatDragState {
    val latest = rememberUpdatedState(onDrop)
    return remember { ChatDragState(latest) }
}
