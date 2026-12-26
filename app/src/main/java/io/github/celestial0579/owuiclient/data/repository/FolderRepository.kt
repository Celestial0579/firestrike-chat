// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.repository

import io.github.celestial0579.owuiclient.data.api.ApiException
import io.github.celestial0579.owuiclient.data.api.OwuiApi
import io.github.celestial0579.owuiclient.data.auth.ProxyHandler
import io.github.celestial0579.owuiclient.data.dto.AccessGrantDto
import io.github.celestial0579.owuiclient.data.dto.ChatInfo
import io.github.celestial0579.owuiclient.data.dto.ChatListItem
import io.github.celestial0579.owuiclient.data.dto.FolderDetails
import io.github.celestial0579.owuiclient.data.dto.FolderDto
import io.github.celestial0579.owuiclient.data.dto.TagDto

/** One page of a folder's chats; [readonlyIds] are chats of other users in a shared folder. */
data class FolderChatPage(
    val chats: List<ChatListItem>,
    val readonlyIds: Set<String>,
    val hasMore: Boolean,
)

/**
 * Organising the chat history like the web app's sidebar: folders, tags, archive, server
 * search and share links. Every call goes through the forward-auth proxy handler.
 */
class FolderRepository(
    private val api: OwuiApi,
    private val proxy: ProxyHandler,
) {
    suspend fun folders(): List<FolderDto> = proxy.run { api.folders() }

    suspend fun createFolder(name: String, parentId: String?): FolderDto? =
        proxy.run { api.createFolder(name, parentId) }

    suspend fun renameFolder(id: String, name: String) {
        proxy.run { api.renameFolder(id, name) }
    }

    suspend fun moveFolder(id: String, parentId: String?) {
        proxy.run { api.moveFolder(id, parentId) }
    }

    suspend fun deleteFolder(id: String, deleteContents: Boolean) {
        proxy.run { api.deleteFolder(id, deleteContents) }
    }

    /** Settings and access grants of one folder (own or shared with the user). */
    suspend fun folderDetails(id: String): FolderDetails = proxy.run { api.folderDetails(id) }

    /**
     * Saves the fields of the web app's folder modal that the app edits. [name] null keeps the
     * name; the other settings (models, machine, share mode) are not sent and stay as they are.
     */
    suspend fun saveFolderSettings(id: String, name: String?, settings: FolderSettings) {
        proxy.run { api.updateFolder(id, name, settings.dataJson()) }
    }

    /** Replaces the folder's access grants and share mode (owner only); returns the stored state. */
    suspend fun setFolderAccess(id: String, grants: List<AccessGrantDto>, mode: ShareMode): FolderDetails =
        proxy.run { api.updateFolderAccess(id, grants, mode.wire) }

    /**
     * Chats directly in a folder, 10 per page, like the web sidebar. Servers before 0.14 have no
     * `/folders/{id}/shared/chats`; for them the older own-chats list is used.
     */
    suspend fun folderChats(folderId: String, page: Int): FolderChatPage {
        return try {
            val result = proxy.run { api.folderChats(folderId, page) }
            val chats = result.chats.map { ChatListItem(id = it.id, title = it.title, updatedAt = it.updatedAt, createdAt = it.createdAt) }
            FolderChatPage(
                chats = chats,
                readonlyIds = result.chats.filter { it.readonly }.map { it.id }.toSet(),
                hasMore = result.hasMore ?: (result.chats.size >= FOLDER_PAGE_SIZE),
            )
        } catch (e: ApiException.Http) {
            if (e.code != 404 && e.code != 405) throw e
            val chats = proxy.run { api.folderChatsLegacy(folderId, page) }
            FolderChatPage(chats = chats, readonlyIds = emptySet(), hasMore = chats.size >= FOLDER_PAGE_SIZE)
        }
    }

    /** Chat list page; [excludeFolderChats] hides chats that sit in a folder (web sidebar). */
    suspend fun chatsPage(page: Int, excludeFolderChats: Boolean): List<ChatListItem> = proxy.run {
        if (excludeFolderChats) api.listChatsOutsideFolders(page) else api.listChats(page)
    }

    suspend fun moveChat(chatId: String, folderId: String?) {
        proxy.run { api.moveChatToFolder(chatId, folderId) }
    }

    suspend fun allTags(): List<TagDto> = proxy.run { api.allTags() }

    suspend fun chatTags(chatId: String): List<TagDto> = proxy.run { api.chatTags(chatId) }

    suspend fun addTag(chatId: String, name: String): List<TagDto> = proxy.run { api.addChatTag(chatId, name) }

    suspend fun removeTag(chatId: String, name: String): List<TagDto> = proxy.run { api.removeChatTag(chatId, name) }

    /** Server search over titles and message text; [tagId] adds the web app's `tag:` filter. */
    suspend fun search(query: String, tagId: String?, page: Int): List<ChatListItem> {
        val text = ChatSearch.text(query, tagId)
        return proxy.run { api.searchChats(text, page) }
    }

    suspend fun archived(page: Int, query: String?): List<ChatListItem> = proxy.run { api.archivedChats(page, query) }

    /**
     * Text around the match of a search hit, null when only the title matched. Servers before
     * 0.14 have no snippet endpoint and answer 404 ([ApiException.Http]).
     */
    suspend fun searchSnippet(chatId: String, query: String, tagId: String?): String? {
        val text = ChatSearch.text(query, tagId)
        return proxy.run { api.searchSnippet(chatId, text) }?.trim()?.ifEmpty { null }
    }

    suspend fun chatInfo(chatId: String): ChatInfo = proxy.run { api.chatInfo(chatId) }

    /** Creates the share link or refreshes its snapshot; returns the share id. */
    suspend fun share(chatId: String): String? = proxy.run { api.shareChat(chatId) }.shareId

    suspend fun deleteShare(chatId: String) {
        proxy.run { api.deleteShareLink(chatId) }
    }

    /** Access grants of the share, or null when the server has no access control for shares (before 0.14). */
    suspend fun shareAccess(chatId: String): List<AccessGrantDto>? = try {
        proxy.run { api.shareAccess(chatId) }
    } catch (e: ApiException.Http) {
        if (e.code == 404 || e.code == 405) null else throw e
    }

    /** Replaces the share's access grants; [mode] null keeps the share mode stored on the server. */
    suspend fun setShareAccess(chatId: String, grants: List<AccessGrantDto>, mode: ShareMode? = null) {
        proxy.run { api.updateShareAccess(chatId, grants, setShareMode = mode != null, shareMode = mode?.wire) }
    }

    /**
     * Share mode of an existing share link, or null when the server does not tell (older
     * servers, or the share endpoint refuses the link with 401/403/404).
     */
    suspend fun shareMode(shareId: String): ShareMode? = try {
        ShareMode.fromWire(proxy.run { api.sharedChatMode(shareId) })
    } catch (e: ApiException.Http) {
        null
    } catch (e: ApiException.Unauthorized) {
        null
    }

    fun shareUrl(shareId: String): String = api.shareUrl(shareId)

    companion object {
        /** Page size of the folder chat lists on the server. */
        const val FOLDER_PAGE_SIZE = 10

        /** Page size of the chat list, search and archive on the server. */
        const val LIST_PAGE_SIZE = 60
    }
}

/** Search text in the web app's syntax. */
object ChatSearch {
    fun text(query: String, tagId: String?): String {
        val parts = ArrayList<String>(2)
        if (!tagId.isNullOrBlank()) parts.add("tag:" + tagId)
        val q = query.trim()
        if (q.isNotEmpty()) parts.add(q)
        return parts.joinToString(" ")
    }
}

/** A folder in the flattened tree; [depth] 0 is the top level. */
data class FolderNode(
    val folder: FolderDto,
    val depth: Int,
    val hasChildren: Boolean,
)

/** One row of the folder view, see [FolderTree.entries]. */
sealed interface FolderEntry {
    data class Folder(val node: FolderNode, val expanded: Boolean) : FolderEntry

    /** Slot for the chats directly in [folder], indented to [depth]. */
    data class Chats(val folder: FolderDto, val depth: Int) : FolderEntry
}

/** Nesting of the flat folder list from the server (parent_id), safe against cycles and orphans. */
object FolderTree {
    private val BY_NAME: Comparator<FolderDto> = Comparator { a, b -> String.CASE_INSENSITIVE_ORDER.compare(a.name, b.name) }

    /** Folders whose parent is missing from the list (or cyclic) are shown at the top level. */
    fun children(folders: List<FolderDto>): Map<String?, List<FolderDto>> {
        val ids = folders.map { it.id }.toSet()
        val byParent = LinkedHashMap<String?, MutableList<FolderDto>>()
        for (f in folders) {
            val parent = f.parentId?.takeIf { it in ids && it != f.id }
            byParent.getOrPut(parent) { ArrayList() }.add(f)
        }
        return byParent.mapValues { (_, list) -> list.sortedWith(BY_NAME) }
    }

    /**
     * Depth-first list of the visible folders: children of a folder appear only when its id is in
     * [expanded] (or [expandAll]). Folders that are only reachable through a cycle are appended
     * at the top level so that none gets lost.
     */
    fun flatten(folders: List<FolderDto>, expanded: Set<String>, expandAll: Boolean = false): List<FolderNode> {
        val tree = children(folders)
        val out = ArrayList<FolderNode>()
        val seen = HashSet<String>()

        fun visit(f: FolderDto, depth: Int, visible: Boolean) {
            if (!seen.add(f.id)) return
            val kids = tree[f.id].orEmpty()
            if (visible) out.add(FolderNode(f, depth, kids.isNotEmpty()))
            val open = visible && (expandAll || f.id in expanded)
            for (k in kids) visit(k, depth + 1, open)
        }

        for (root in tree[null].orEmpty()) visit(root, 0, true)
        val rest = folders.filter { it.id !in seen }.sortedWith(BY_NAME)
        for (f in rest) visit(f, 0, true)
        return out
    }

    /**
     * Rows of the folder view: each visible folder, and after the subfolders of every expanded
     * folder a [FolderEntry.Chats] slot for its chats (the web sidebar shows subfolders first).
     */
    fun entries(folders: List<FolderDto>, expanded: Set<String>): List<FolderEntry> {
        val out = ArrayList<FolderEntry>()
        val open = ArrayList<FolderNode>()
        for (node in flatten(folders, expanded)) {
            while (open.isNotEmpty() && open[open.size - 1].depth >= node.depth) {
                val done = open.removeAt(open.size - 1)
                out.add(FolderEntry.Chats(done.folder, done.depth + 1))
            }
            val isOpen = node.folder.id in expanded
            out.add(FolderEntry.Folder(node, isOpen))
            if (isOpen) open.add(node)
        }
        while (open.isNotEmpty()) {
            val done = open.removeAt(open.size - 1)
            out.add(FolderEntry.Chats(done.folder, done.depth + 1))
        }
        return out
    }

    /** [id] and every folder below it (a folder cannot be moved into these). */
    fun subtree(folders: List<FolderDto>, id: String): Set<String> {
        val tree = children(folders)
        val result = LinkedHashSet<String>()
        val stack = ArrayDeque<String>()
        stack.addLast(id)
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            if (!result.add(current)) continue
            for (child in tree[current].orEmpty()) stack.addLast(child.id)
        }
        return result
    }
}

/** Who can open a share link, as the web app's access control offers it. */
enum class ShareVisibility {
    /** Only the owner (and administrators, if the server allows them access to chats). */
    PRIVATE,

    /** Every signed-in user of the server who has the link (grant user:* read). */
    USERS,

    /** Anyone with the link, without signing in (grant anyone:* read). */
    ANYONE,
}

object ShareAccess {
    private const val WILDCARD = "*"

    fun visibility(grants: List<AccessGrantDto>): ShareVisibility = when {
        grants.any { it.principalType == "anyone" && it.principalId == WILDCARD && it.permission == "read" } -> ShareVisibility.ANYONE
        grants.any { it.principalType == "user" && it.principalId == WILDCARD && it.permission == "read" } -> ShareVisibility.USERS
        else -> ShareVisibility.PRIVATE
    }

    /** Same rule as the web app: drop every wildcard grant, then add the one for [visibility]. */
    fun withVisibility(grants: List<AccessGrantDto>, visibility: ShareVisibility): List<AccessGrantDto> {
        val kept = grants.filterNot { (it.principalType == "user" || it.principalType == "anyone") && it.principalId == WILDCARD }
        return when (visibility) {
            ShareVisibility.PRIVATE -> kept
            ShareVisibility.USERS -> kept + AccessGrantDto("user", WILDCARD, "read")
            ShareVisibility.ANYONE -> kept + AccessGrantDto("anyone", WILDCARD, "read")
        }
    }
}
