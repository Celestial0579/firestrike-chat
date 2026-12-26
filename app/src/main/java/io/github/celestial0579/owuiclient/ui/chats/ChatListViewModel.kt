// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.chats

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.celestial0579.owuiclient.AppContainer
import io.github.celestial0579.owuiclient.R
import io.github.celestial0579.owuiclient.data.api.ApiException
import io.github.celestial0579.owuiclient.data.api.str
import io.github.celestial0579.owuiclient.data.chat.AttachmentPayload
import io.github.celestial0579.owuiclient.data.chat.ChatExport
import io.github.celestial0579.owuiclient.data.chat.ExportFormat
import io.github.celestial0579.owuiclient.data.dto.AccessGrantDto
import io.github.celestial0579.owuiclient.data.dto.ChatListItem
import io.github.celestial0579.owuiclient.data.dto.FolderDto
import io.github.celestial0579.owuiclient.data.dto.GroupDto
import io.github.celestial0579.owuiclient.data.dto.TagDto
import io.github.celestial0579.owuiclient.data.dto.UserInfoDto
import io.github.celestial0579.owuiclient.data.repository.ChatSearch
import io.github.celestial0579.owuiclient.data.repository.FolderOwnership
import io.github.celestial0579.owuiclient.data.repository.FolderSettings
import io.github.celestial0579.owuiclient.data.repository.NamedGrants
import io.github.celestial0579.owuiclient.data.repository.PrincipalName
import io.github.celestial0579.owuiclient.data.repository.PrincipalType
import io.github.celestial0579.owuiclient.data.repository.ShareAccess
import io.github.celestial0579.owuiclient.data.repository.ShareMode
import io.github.celestial0579.owuiclient.data.repository.ShareVisibility
import io.github.celestial0579.owuiclient.ui.common.UiError
import io.github.celestial0579.owuiclient.ui.common.toUiError
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/** Views of the chat history, like the sections of the web app's sidebar. */
enum class HistoryTab { CHATS, FOLDERS, ARCHIVED }

/** Loaded chats of one folder (10 per server page). */
data class FolderChats(
    val items: List<ChatListItem> = emptyList(),
    val readonlyIds: Set<String> = emptySet(),
    val page: Int = 0,
    val hasMore: Boolean = false,
    val loading: Boolean = false,
)

/** Simple dialogs of the history screen; each shows at most one at a time. */
sealed interface HistoryDialog {
    data class DeleteChat(val item: ChatListItem) : HistoryDialog
    data class RenameChat(val item: ChatListItem) : HistoryDialog
    data class MoveChat(val item: ChatListItem) : HistoryDialog
    data class NewFolder(val parent: FolderDto?) : HistoryDialog
    data class RenameFolder(val folder: FolderDto) : HistoryDialog
    data class MoveFolder(val folder: FolderDto) : HistoryDialog
    data class DeleteFolder(val folder: FolderDto) : HistoryDialog
}

/** Tags dialog of one chat; [tags] is null while loading. */
data class TagEditState(
    val chat: ChatListItem,
    val tags: List<TagDto>? = null,
    val busy: Boolean = false,
    val error: UiError? = null,
)

/**
 * Share dialog of one chat. [grants] is null when the server has no access control for share
 * links (before 0.14: every signed-in user with the link can open it).
 */
data class ShareState(
    val chat: ChatListItem,
    val loading: Boolean = true,
    /** The share state was read from the server at least once. */
    val loaded: Boolean = false,
    val busy: Boolean = false,
    val shareId: String? = null,
    val url: String? = null,
    val grants: List<AccessGrantDto>? = null,
    /** "Clone only" or "Allow replies"; null while unknown (no link yet, or an older server). */
    val mode: ShareMode? = null,
    /** Names of the named users and groups, by [io.github.celestial0579.owuiclient.data.repository.NamedAccess.key]. */
    val names: Map<String, PrincipalName> = emptyMap(),
    val error: UiError? = null,
) {
    val visibility: ShareVisibility? get() = grants?.let { ShareAccess.visibility(it) }
}

/** Access dialog of a folder (owner only), like the web app's folder share modal. */
data class FolderShareState(
    val folder: FolderDto,
    val loading: Boolean = true,
    val busy: Boolean = false,
    val grants: List<AccessGrantDto> = emptyList(),
    val mode: ShareMode = ShareMode.CLONE_ONLY,
    val names: Map<String, PrincipalName> = emptyMap(),
    val error: UiError? = null,
)

/** Settings dialog of a folder: name, description, system prompt and knowledge. */
data class FolderSettingsState(
    val folder: FolderDto,
    val loading: Boolean = true,
    val busy: Boolean = false,
    /** The settings were read from the server; only then can they be saved. */
    val loaded: Boolean = false,
    val name: String = "",
    val settings: FolderSettings = FolderSettings(),
    /** Knowledge picker: null while closed, results of the current search otherwise. */
    val knowledge: List<JsonObject>? = null,
    val knowledgeLoading: Boolean = false,
    val error: UiError? = null,
)

/** Whose access list the people picker adds to. */
enum class PickerTarget { CHAT_SHARE, FOLDER_SHARE }

/** "Add people": users found by the server search and the groups the user may share with. */
data class PeoplePickerState(
    val target: PickerTarget,
    val query: String = "",
    val users: List<UserInfoDto> = emptyList(),
    val groups: List<GroupDto> = emptyList(),
    val loading: Boolean = true,
    val error: UiError? = null,
)

enum class ExportTarget { SAVE, SHARE }

/** An export that is ready: the screen asks for a document ([ExportTarget.SAVE]) or opens the share sheet. */
data class ExportReady(val format: ExportFormat, val target: ExportTarget, val fileName: String, val text: String)

data class ExportState(
    val chat: ChatListItem,
    val busy: Boolean = false,
    val error: UiError? = null,
    /** Prepared, not yet handed to the document picker or the share sheet. */
    val ready: ExportReady? = null,
    /** Handed to the document picker; written when it returns a document. */
    val awaitingDocument: ExportReady? = null,
)

/** Content for the Android share sheet: a file ([uri]) or plain [text]. */
data class ShareSheetItem(val mimeType: String, val subject: String, val uri: Uri? = null, val text: String? = null)

data class ChatListState(
    val tab: HistoryTab = HistoryTab.CHATS,
    val pinned: List<ChatListItem> = emptyList(),
    val chats: List<ChatListItem> = emptyList(),
    val query: String = "",
    val tagFilter: TagDto? = null,
    val tags: List<TagDto> = emptyList(),
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val endReached: Boolean = false,
    val error: UiError? = null,
    /** False when the server has folders switched off for this user (403) or has none (older servers). */
    val foldersEnabled: Boolean = true,
    val folders: List<FolderDto> = emptyList(),
    val expanded: Set<String> = emptySet(),
    val folderChats: Map<String, FolderChats> = emptyMap(),
    val archived: List<ChatListItem> = emptyList(),
    val archivedEndReached: Boolean = false,
    val dialog: HistoryDialog? = null,
    val tagEdit: TagEditState? = null,
    val share: ShareState? = null,
    /** A share link waiting to be handed to the Android share sheet. */
    val shareToSend: String? = null,
    val folderShare: FolderShareState? = null,
    val folderSettings: FolderSettingsState? = null,
    val picker: PeoplePickerState? = null,
    val export: ExportState? = null,
    /** An export waiting to be handed to the Android share sheet. */
    val exportToSend: ShareSheetItem? = null,
    /** Short confirmation to show once (string resource). */
    val notice: Int? = null,
    /** A chat to open once (for example a fresh clone). */
    val openChatId: String? = null,
    /** Folders of the signed-in user (only they can be shared). */
    val ownedFolderIds: Set<String> = emptySet(),
    /** Chats opened in the app since it started; their "unread" marker is hidden. */
    val viewedIds: Set<String> = emptySet(),
    /** Matching text of search hits, by chat id (only while [query] is not blank). */
    val snippets: Map<String, String> = emptyMap(),
    /** Changes when the lists should show their top (newest chats) once, see [ListTop]. */
    val listTop: String = "",
) {
    /** The chat list shows server search results instead of the plain list. */
    val searching: Boolean get() = query.isNotBlank() || tagFilter != null

    val visibleTabs: List<HistoryTab>
        get() = if (foldersEnabled) HistoryTab.entries.toList() else listOf(HistoryTab.CHATS, HistoryTab.ARCHIVED)
}

class ChatListViewModel(private val c: AppContainer) : ViewModel(), ChatListActions {
    private val _state = MutableStateFlow(ChatListState())
    val state: StateFlow<ChatListState> = _state.asStateFlow()
    private var page = 0
    private var archivedPage = 0
    private var loadJob: Job? = null
    private var searchJob: Job? = null
    private var foldersLoadedOnce = false
    private var snippetJob: Job? = null
    private val snippetRequested = HashSet<String>()
    private var snippetsSupported = true
    /** Search text the snippets belong to; a new search starts over. */
    private var snippetKey: String? = null
    private var pickerJob: Job? = null
    private val top = ListTop(UUID.randomUUID().toString())

    init {
        reload(ListJump.ALWAYS)
    }

    // ------------------------------------------------------------------ loading

    /** Pull to refresh and "retry": the list shows its newest chats afterwards. */
    override fun refresh() = reload(ListJump.ALWAYS)

    /** Back from a chat or the background: to the top only if new or changed chats lead the list. */
    fun refreshAfterReturn() = reload(ListJump.IF_HEAD_CHANGED)

    private fun reload(jump: ListJump) {
        loadJob?.cancel()
        top.start(jump, _state.value)
        _state.update { it.copy(refreshing = true, loadingMore = false, error = null) }
        loadJob = viewModelScope.launch {
            try {
                // Own scope: a failing child must surface here as an exception, not cancel the
                // launch and reach the uncaught-exception handler.
                val tags: List<TagDto>? = coroutineScope {
                    val tagsDeferred: Deferred<List<TagDto>?> = async { loadTagsQuietly() }
                    val folders = loadFolders()
                    applyFolders(folders)
                    when (_state.value.tab) {
                        HistoryTab.CHATS -> loadChatsFirstPage(folders != null)
                        HistoryTab.ARCHIVED -> loadArchivedFirstPage()
                        HistoryTab.FOLDERS -> Unit
                    }
                    tagsDeferred.await()
                }
                val token = top.finish(_state.value)
                _state.update { st ->
                    st.copy(
                        refreshing = false,
                        tags = tags?.sortedBy { t -> t.name.lowercase() } ?: st.tags,
                        listTop = token ?: st.listTop,
                    )
                }
                if (_state.value.tab == HistoryTab.FOLDERS) reloadExpandedFolders()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                top.failed()
                _state.update { it.copy(refreshing = false, error = e.toUiError()) }
            }
        }
    }

    /** Folder list, or null when folders are not available for this user. */
    private suspend fun loadFolders(): List<FolderDto>? = try {
        c.folders.folders()
    } catch (e: ApiException.Http) {
        if (e.code == 403 || e.code == 404 || e.code == 405) null else throw e
    }

    private fun applyFolders(folders: List<FolderDto>?) {
        val firstLoad = !foldersLoadedOnce && folders != null
        if (folders != null) foldersLoadedOnce = true
        _state.update { st ->
            val list = folders.orEmpty()
            val ids = list.map { it.id }.toSet()
            // The server remembers which folders were open in the web app; use that once.
            val expanded = if (firstLoad) list.filter { it.isExpanded }.map { it.id }.toSet() else st.expanded.filter { it in ids }.toSet()
            st.copy(
                foldersEnabled = folders != null,
                folders = list,
                ownedFolderIds = FolderOwnership.ownedIds(list, c.credentials.current?.userName),
                expanded = expanded,
                folderChats = st.folderChats.filterKeys { it in expanded },
                tab = if (folders == null && st.tab == HistoryTab.FOLDERS) HistoryTab.CHATS else st.tab,
            )
        }
    }

    private suspend fun loadTagsQuietly(): List<TagDto>? = try {
        c.folders.allTags()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private suspend fun loadChatsFirstPage(foldersAvailable: Boolean) {
        val s = _state.value
        if (s.searching) {
            // Pinned chats are still loaded: the row menus need to know them (search results
            // carry no pinned flag), but the screen does not show the pinned section.
            val (first, pinned) = coroutineScope {
                val pinnedDeferred = async { c.chats.pinnedChats() }
                c.folders.search(s.query, s.tagFilter?.id, 1) to pinnedDeferred.await()
            }
            page = 1
            val key = ChatSearch.text(s.query, s.tagFilter?.id)
            if (key != snippetKey) {
                snippetKey = key
                resetSnippets()
            }
            _state.update {
                it.copy(pinned = pinned, chats = first.distinctBy { item -> item.id }, endReached = first.isEmpty())
            }
            loadSnippets(first)
        } else {
            val (first, pinned) = coroutineScope {
                val pinnedDeferred = async { c.chats.pinnedChats() }
                // With folders, chats inside a folder are shown there (web sidebar); without
                // folder support every chat stays in the list.
                c.folders.chatsPage(1, excludeFolderChats = foldersAvailable) to pinnedDeferred.await()
            }
            val pinnedIds = pinned.map { it.id }.toSet()
            page = 1
            _state.update {
                it.copy(
                    pinned = pinned,
                    chats = first.filterNot { item -> item.id in pinnedIds }.distinctBy { item -> item.id },
                    endReached = first.isEmpty(),
                )
            }
        }
    }

    private suspend fun loadArchivedFirstPage() {
        val first = c.folders.archived(1, _state.value.query)
        archivedPage = 1
        _state.update { it.copy(archived = first.distinctBy { item -> item.id }, archivedEndReached = first.isEmpty()) }
    }

    private fun resetSnippets() {
        snippetJob?.cancel()
        snippetRequested.clear()
        _state.update { it.copy(snippets = emptyMap()) }
    }

    /**
     * The text around the match of each search hit, like the web app's search: from the list
     * when the server sends it, otherwise one small request per hit (four at a time).
     */
    private fun loadSnippets(items: List<ChatListItem>) {
        val s = _state.value
        val query = s.query.trim()
        if (query.isEmpty()) return
        val inline = items.mapNotNull { item -> item.snippet?.trim()?.takeIf { it.isNotEmpty() }?.let { item.id to it } }.toMap()
        if (inline.isNotEmpty()) _state.update { it.copy(snippets = it.snippets + inline) }
        if (!snippetsSupported) return
        val missing = items.filter { it.id !in inline && snippetRequested.add(it.id) }
        if (missing.isEmpty()) return
        val tagId = s.tagFilter?.id
        val previous = snippetJob
        snippetJob = viewModelScope.launch {
            previous?.join()
            try {
                for (chunk in missing.chunked(SNIPPET_PARALLEL)) {
                    val found = coroutineScope {
                        chunk.map { item -> async { item.id to c.folders.searchSnippet(item.id, query, tagId) } }.awaitAll()
                    }
                    val map = found.mapNotNull { (id, text) -> text?.let { id to it } }.toMap()
                    if (map.isNotEmpty()) _state.update { st -> if (st.query.trim() == query) st.copy(snippets = st.snippets + map) else st }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException.Http) {
                // Servers before 0.14 have no snippet endpoint: stop asking.
                if (e.code == 404 || e.code == 405) snippetsSupported = false
            } catch (e: Exception) {
                // Snippets are a bonus; the results stay usable without them.
            }
        }
    }

    override fun loadMore() {
        val s = _state.value
        if (s.refreshing || s.loadingMore) return
        when (s.tab) {
            HistoryTab.CHATS -> if (s.endReached || page == 0) return
            HistoryTab.ARCHIVED -> if (s.archivedEndReached || archivedPage == 0) return
            HistoryTab.FOLDERS -> return
        }
        _state.update { it.copy(loadingMore = true) }
        loadJob = viewModelScope.launch {
            try {
                if (s.tab == HistoryTab.ARCHIVED) {
                    val next = c.folders.archived(archivedPage + 1, s.query)
                    archivedPage += 1
                    _state.update { st ->
                        val known = st.archived.map { it.id }.toSet()
                        val fresh = next.filterNot { it.id in known }
                        st.copy(archived = st.archived + fresh, loadingMore = false, archivedEndReached = fresh.isEmpty())
                    }
                } else {
                    val next = if (s.searching) {
                        c.folders.search(s.query, s.tagFilter?.id, page + 1)
                    } else {
                        c.folders.chatsPage(page + 1, excludeFolderChats = s.foldersEnabled)
                    }
                    page += 1
                    _state.update { st ->
                        // Search results include pinned chats; the plain list shows them separately.
                        val known = (if (s.searching) st.chats else st.chats + st.pinned).map { it.id }.toSet()
                        val fresh = next.filterNot { it.id in known }
                        st.copy(chats = st.chats + fresh, loadingMore = false, endReached = fresh.isEmpty())
                    }
                    if (s.searching) loadSnippets(next)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loadingMore = false, error = e.toUiError()) }
            }
        }
    }

    override fun selectTab(tab: HistoryTab) {
        if (_state.value.tab == tab) return
        searchJob?.cancel()
        _state.update { it.copy(tab = tab, chats = emptyList(), archived = emptyList()) }
        page = 0
        archivedPage = 0
        reload(ListJump.ALWAYS)
    }

    /** Server search, debounced while typing. */
    override fun onQuery(q: String) {
        _state.update { it.copy(query = q) }
        searchJob?.cancel()
        if (_state.value.tab == HistoryTab.FOLDERS) return
        searchJob = viewModelScope.launch {
            delay(SEARCH_DEBOUNCE_MS)
            reload(ListJump.ALWAYS)
        }
    }

    /** Filter by a tag (the web app's `tag:` search); null clears it. */
    override fun setTagFilter(tag: TagDto?) {
        searchJob?.cancel()
        _state.update { it.copy(tagFilter = tag, tab = HistoryTab.CHATS) }
        reload(ListJump.ALWAYS)
    }

    override fun dismissError() = _state.update { it.copy(error = null) }

    // ------------------------------------------------------------------ folders

    override fun toggleFolder(folder: FolderDto) {
        val open = folder.id in _state.value.expanded
        _state.update { st -> st.copy(expanded = if (open) st.expanded - folder.id else st.expanded + folder.id) }
        if (!open && _state.value.folderChats[folder.id] == null) loadFolderChats(folder.id, reset = true)
    }

    override fun loadMoreFolderChats(folderId: String) = loadFolderChats(folderId, reset = false)

    private fun reloadExpandedFolders() {
        for (id in _state.value.expanded) loadFolderChats(id, reset = true)
    }

    private fun loadFolderChats(folderId: String, reset: Boolean) {
        val current = _state.value.folderChats[folderId] ?: FolderChats()
        if (current.loading) return
        val nextPage = if (reset) 1 else current.page + 1
        _state.update { st -> st.copy(folderChats = st.folderChats + (folderId to current.copy(loading = true))) }
        viewModelScope.launch {
            try {
                val result = c.folders.folderChats(folderId, nextPage)
                _state.update { st ->
                    val before = st.folderChats[folderId] ?: FolderChats()
                    val baseItems = if (reset) emptyList() else before.items
                    val known = baseItems.map { it.id }.toSet()
                    val merged = baseItems + result.chats.filterNot { it.id in known }
                    val readonly = (if (reset) emptySet() else before.readonlyIds) + result.readonlyIds
                    val loaded = FolderChats(
                        items = merged,
                        readonlyIds = readonly,
                        page = nextPage,
                        hasMore = result.hasMore && result.chats.isNotEmpty(),
                        loading = false,
                    )
                    st.copy(folderChats = st.folderChats + (folderId to loaded))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { st ->
                    val before = st.folderChats[folderId] ?: FolderChats()
                    st.copy(folderChats = st.folderChats + (folderId to before.copy(loading = false)), error = e.toUiError())
                }
            }
        }
    }

    override fun askNewFolder(parent: FolderDto?) = _state.update { it.copy(dialog = HistoryDialog.NewFolder(parent)) }

    override fun askRenameFolder(folder: FolderDto) = _state.update { it.copy(dialog = HistoryDialog.RenameFolder(folder)) }

    override fun askMoveFolder(folder: FolderDto) = _state.update { it.copy(dialog = HistoryDialog.MoveFolder(folder)) }

    override fun askDeleteFolder(folder: FolderDto) = _state.update { it.copy(dialog = HistoryDialog.DeleteFolder(folder)) }

    fun createFolder(name: String) {
        val d = _state.value.dialog as? HistoryDialog.NewFolder ?: return
        val clean = name.trim()
        if (clean.isEmpty()) return
        closeDialog()
        val parentId = d.parent?.id
        if (parentId != null) _state.update { it.copy(expanded = it.expanded + parentId) }
        mutate { c.folders.createFolder(clean, parentId) }
    }

    fun renameFolder(name: String) {
        val d = _state.value.dialog as? HistoryDialog.RenameFolder ?: return
        val clean = name.trim()
        if (clean.isEmpty()) return
        closeDialog()
        if (clean == d.folder.name) return
        mutate { c.folders.renameFolder(d.folder.id, clean) }
    }

    fun moveFolder(parentId: String?) {
        val d = _state.value.dialog as? HistoryDialog.MoveFolder ?: return
        closeDialog()
        if (parentId == d.folder.parentId) return
        mutate { c.folders.moveFolder(d.folder.id, parentId) }
    }

    fun deleteFolder(deleteContents: Boolean) {
        val d = _state.value.dialog as? HistoryDialog.DeleteFolder ?: return
        closeDialog()
        mutate { c.folders.deleteFolder(d.folder.id, deleteContents) }
    }

    // ------------------------------------------------------------------ chat actions

    fun closeDialog() = _state.update { it.copy(dialog = null) }

    override fun askDelete(item: ChatListItem) = _state.update { it.copy(dialog = HistoryDialog.DeleteChat(item)) }

    fun confirmDelete() {
        val d = _state.value.dialog as? HistoryDialog.DeleteChat ?: return
        closeDialog()
        mutate { c.chats.delete(d.item.id) }
    }

    override fun askRename(item: ChatListItem) = _state.update { it.copy(dialog = HistoryDialog.RenameChat(item)) }

    fun rename(title: String) {
        val d = _state.value.dialog as? HistoryDialog.RenameChat ?: return
        val clean = title.trim()
        if (clean.isEmpty()) return
        closeDialog()
        if (clean == d.item.title) return
        mutate { c.chats.setTitle(d.item.id, clean) }
    }

    override fun askMoveChat(item: ChatListItem) = _state.update { it.copy(dialog = HistoryDialog.MoveChat(item)) }

    fun moveChat(folderId: String?) {
        val d = _state.value.dialog as? HistoryDialog.MoveChat ?: return
        closeDialog()
        if (folderId != null) _state.update { it.copy(expanded = it.expanded + folderId) }
        mutate { c.folders.moveChat(d.item.id, folderId) }
    }

    override fun togglePin(item: ChatListItem) = mutate { c.chats.togglePin(item.id) }

    /** Archive or, in the archive view, unarchive (the server toggles). */
    override fun toggleArchive(item: ChatListItem) = mutate { c.chats.toggleArchive(item.id) }

    /** Drag and drop: moves [item] into [folderId] (null: out of any folder) without asking. */
    override fun dropChat(item: ChatListItem, folderId: String?) {
        if (folderId != null) _state.update { it.copy(expanded = it.expanded + folderId) }
        mutate { c.folders.moveChat(item.id, folderId) }
    }

    /** Server-side copy (needs the "import chats" permission); the copy opens right away like in the web app. */
    override fun cloneChat(item: ChatListItem, title: String) {
        viewModelScope.launch {
            try {
                val id = c.chats.clone(item.id, title.trim().ifEmpty { null })
                _state.update { it.copy(openChatId = id) }
                reload(ListJump.KEEP)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.toUiError()) }
            }
        }
    }

    fun chatOpened() = _state.update { it.copy(openChatId = null) }

    override fun markUnread(item: ChatListItem) {
        _state.update { it.copy(viewedIds = it.viewedIds - item.id) }
        mutate { c.chats.markUnread(item.id) }
    }

    /**
     * The chat was opened in the app. The app cannot mark a chat as read on the server (the web
     * app does that over its live connection), so the marker is hidden locally.
     */
    fun opened(chatId: String) = _state.update { it.copy(viewedIds = it.viewedIds + chatId) }

    fun noticeShown() = _state.update { it.copy(notice = null) }

    private fun mutate(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
                reload(ListJump.KEEP)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.toUiError()) }
            }
        }
    }

    // ------------------------------------------------------------------ tags

    override fun openTags(item: ChatListItem) {
        _state.update { it.copy(tagEdit = TagEditState(item)) }
        tagCall(item.id) { c.folders.chatTags(item.id) }
    }

    fun addTag(name: String) {
        val edit = _state.value.tagEdit ?: return
        val clean = name.trim()
        if (clean.isEmpty() || edit.busy) return
        tagCall(edit.chat.id) { c.folders.addTag(edit.chat.id, clean) }
    }

    fun removeTag(tag: TagDto) {
        val edit = _state.value.tagEdit ?: return
        if (edit.busy) return
        tagCall(edit.chat.id) { c.folders.removeTag(edit.chat.id, tag.name) }
    }

    private fun tagCall(chatId: String, block: suspend () -> List<TagDto>) {
        _state.update { st -> st.copy(tagEdit = st.tagEdit?.copy(busy = true, error = null)) }
        viewModelScope.launch {
            try {
                val tags = block()
                _state.update { st ->
                    val edit = st.tagEdit
                    if (edit == null || edit.chat.id != chatId) st else st.copy(tagEdit = edit.copy(tags = tags, busy = false))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { st ->
                    val edit = st.tagEdit
                    if (edit == null || edit.chat.id != chatId) st else st.copy(tagEdit = edit.copy(busy = false, error = e.toUiError()))
                }
            }
        }
    }

    /** Closing the tags dialog reloads the tag list (new or unused tags) and the filtered list. */
    fun closeTags() {
        _state.update { it.copy(tagEdit = null) }
        reload(ListJump.KEEP)
    }

    // ------------------------------------------------------------------ sharing

    override fun openShare(item: ChatListItem) {
        _state.update { it.copy(share = ShareState(item)) }
        shareCall(item.id) { st ->
            val info = c.folders.chatInfo(item.id)
            val grants = c.folders.shareAccess(item.id)
            val shareId = info.shareId
            // A new link starts as "clone only"; for an existing one an unknown mode (null) is
            // never sent back, so the server keeps it.
            val mode = when {
                grants == null -> null
                shareId == null -> ShareMode.CLONE_ONLY
                else -> c.folders.shareMode(shareId)
            }
            val names = grants?.let { c.sharing.names(NamedGrants.entries(it)) }.orEmpty()
            st.copy(
                loading = false,
                loaded = true,
                shareId = shareId,
                url = shareId?.let { c.folders.shareUrl(it) },
                grants = grants,
                mode = mode,
                names = names,
            )
        }
    }

    /** "Clone only" or "Allow replies" for the share link (the web app's "Sharing mode"). */
    fun setShareMode(mode: ShareMode) {
        val share = _state.value.share ?: return
        val grants = share.grants ?: return
        if (share.busy || share.loading || share.mode == mode) return
        saveShareGrants(grants, mode)
    }

    /** Removes a named user or group from the share. */
    fun removeShareAccess(type: PrincipalType, id: String) {
        val share = _state.value.share ?: return
        val grants = share.grants ?: return
        if (share.busy || share.loading) return
        saveShareGrants(NamedGrants.remove(grants, type, id), share.mode)
    }

    /** Stores [grants] (and [mode] when known); like the web app the link is created first. */
    private fun saveShareGrants(grants: List<AccessGrantDto>, mode: ShareMode?) {
        val share = _state.value.share ?: return
        shareCall(share.chat.id) { st ->
            val shareId: String = st.shareId ?: (c.folders.share(st.chat.id) ?: throw ApiException.NotOpenWebUi())
            c.folders.setShareAccess(st.chat.id, grants, mode)
            val names = c.sharing.names(NamedGrants.entries(grants))
            st.copy(shareId = shareId, url = c.folders.shareUrl(shareId), grants = grants, mode = mode ?: st.mode, names = names)
        }
    }

    /** Creates the link (or refreshes its snapshot, like "Update and Copy Link") and opens the share sheet. */
    fun sendShareLink() {
        val share = _state.value.share ?: return
        if (share.busy || share.loading || !share.loaded) return
        shareCall(share.chat.id) { st ->
            val shareId = c.folders.share(st.chat.id) ?: throw ApiException.NotOpenWebUi()
            val url = c.folders.shareUrl(shareId)
            _state.update { it.copy(shareToSend = url) }
            st.copy(shareId = shareId, url = url)
        }
    }

    fun setShareVisibility(visibility: ShareVisibility) {
        val share = _state.value.share ?: return
        val grants = share.grants ?: return
        if (share.busy || share.loading || share.visibility == visibility) return
        shareCall(share.chat.id) { st ->
            // Like the web app: the link must exist before its audience is set.
            val shareId: String = st.shareId ?: (c.folders.share(st.chat.id) ?: throw ApiException.NotOpenWebUi())
            val next = ShareAccess.withVisibility(grants, visibility)
            c.folders.setShareAccess(st.chat.id, next, st.mode)
            st.copy(shareId = shareId, url = c.folders.shareUrl(shareId), grants = next)
        }
    }

    fun deleteShareLink() {
        val share = _state.value.share ?: return
        if (share.busy || share.loading || share.shareId == null) return
        shareCall(share.chat.id) { st ->
            c.folders.deleteShare(st.chat.id)
            // The server removes all access grants together with the link (and its mode).
            st.copy(shareId = null, url = null, grants = st.grants?.let { emptyList() }, mode = st.grants?.let { ShareMode.CLONE_ONLY }, names = emptyMap())
        }
    }

    private fun shareCall(chatId: String, block: suspend (ShareState) -> ShareState) {
        val start = _state.value.share ?: return
        _state.update { st -> st.copy(share = st.share?.copy(busy = true, error = null)) }
        viewModelScope.launch {
            try {
                val next = block(start)
                _state.update { st ->
                    val current = st.share
                    if (current == null || current.chat.id != chatId) st else st.copy(share = next.copy(busy = false, loading = false, error = null))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { st ->
                    val current = st.share
                    if (current == null || current.chat.id != chatId) st else st.copy(share = current.copy(busy = false, loading = false, error = e.toUiError()))
                }
            }
        }
    }

    fun closeShare() = _state.update { it.copy(share = null, picker = it.picker?.takeIf { p -> p.target != PickerTarget.CHAT_SHARE }) }

    fun shareSent() = _state.update { it.copy(shareToSend = null) }

    // ------------------------------------------------------------------ folder sharing

    override fun openFolderShare(folder: FolderDto) {
        _state.update { it.copy(folderShare = FolderShareState(folder)) }
        folderShareCall(folder.id) { st ->
            val details = c.folders.folderDetails(folder.id)
            val names = c.sharing.names(NamedGrants.entries(details.accessGrants))
            st.copy(
                loading = false,
                grants = details.accessGrants,
                mode = ShareMode.fromWire(details.data?.str("share_mode")),
                names = names,
            )
        }
    }

    fun setFolderShareMode(mode: ShareMode) {
        val fs = _state.value.folderShare ?: return
        if (fs.busy || fs.loading || fs.mode == mode) return
        saveFolderAccess(fs.grants, mode)
    }

    fun removeFolderAccess(type: PrincipalType, id: String) {
        val fs = _state.value.folderShare ?: return
        if (fs.busy || fs.loading) return
        saveFolderAccess(NamedGrants.remove(fs.grants, type, id), fs.mode)
    }

    /** Read only, or read and write (add chats, rename, change settings). */
    fun setFolderWrite(type: PrincipalType, id: String, write: Boolean) {
        val fs = _state.value.folderShare ?: return
        if (fs.busy || fs.loading) return
        saveFolderAccess(NamedGrants.setWrite(fs.grants, type, id, write), fs.mode)
    }

    private fun saveFolderAccess(grants: List<AccessGrantDto>, mode: ShareMode) {
        val fs = _state.value.folderShare ?: return
        folderShareCall(fs.folder.id) { st ->
            val saved = c.folders.setFolderAccess(st.folder.id, grants, mode)
            val stored = saved.accessGrants
            val names = c.sharing.names(NamedGrants.entries(stored))
            st.copy(grants = stored, mode = saved.data?.str("share_mode")?.let { ShareMode.fromWire(it) } ?: mode, names = names)
        }
    }

    private fun folderShareCall(folderId: String, block: suspend (FolderShareState) -> FolderShareState) {
        val start = _state.value.folderShare ?: return
        _state.update { st -> st.copy(folderShare = st.folderShare?.copy(busy = true, error = null)) }
        viewModelScope.launch {
            try {
                val next = block(start)
                _state.update { st ->
                    val current = st.folderShare
                    if (current == null || current.folder.id != folderId) st else st.copy(folderShare = next.copy(busy = false, loading = false, error = null))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { st ->
                    val current = st.folderShare
                    if (current == null || current.folder.id != folderId) st else st.copy(folderShare = current.copy(busy = false, loading = false, error = e.toUiError()))
                }
            }
        }
    }

    fun closeFolderShare() {
        _state.update { it.copy(folderShare = null, picker = it.picker?.takeIf { p -> p.target != PickerTarget.FOLDER_SHARE }) }
        reload(ListJump.KEEP)
    }

    // ------------------------------------------------------------------ people picker

    fun openPicker(target: PickerTarget) {
        pickerJob?.cancel()
        _state.update { it.copy(picker = PeoplePickerState(target)) }
        pickerJob = viewModelScope.launch {
            try {
                val (groups, users) = coroutineScope {
                    val groupsDeferred = async { c.sharing.shareGroups() }
                    val usersDeferred = async { c.sharing.searchUsers("") }
                    groupsDeferred.await() to usersDeferred.await()
                }
                _state.update { st -> st.copy(picker = st.picker?.copy(groups = groups, users = users, loading = false)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { st -> st.copy(picker = st.picker?.copy(loading = false, error = e.toUiError())) }
            }
        }
    }

    /** Server search for users, debounced while typing; groups are filtered on the device. */
    fun onPickerQuery(query: String) {
        _state.update { st -> st.copy(picker = st.picker?.copy(query = query, loading = true, error = null)) }
        pickerJob?.cancel()
        pickerJob = viewModelScope.launch {
            delay(PICKER_DEBOUNCE_MS)
            try {
                val users = c.sharing.searchUsers(query)
                _state.update { st -> st.copy(picker = st.picker?.copy(users = users, loading = false)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { st -> st.copy(picker = st.picker?.copy(loading = false, error = e.toUiError())) }
            }
        }
    }

    fun pickUser(user: UserInfoDto) {
        c.sharing.remember(user)
        pick(PrincipalType.USER, user.id)
    }

    fun pickGroup(group: GroupDto) = pick(PrincipalType.GROUP, group.id)

    /** Chats are shared read-only; folders get read and write like the web app's default. */
    private fun pick(type: PrincipalType, id: String) {
        val picker = _state.value.picker ?: return
        closePicker()
        when (picker.target) {
            PickerTarget.CHAT_SHARE -> {
                val share = _state.value.share ?: return
                val grants = share.grants ?: return
                if (NamedGrants.has(grants, type, id)) return
                saveShareGrants(NamedGrants.add(grants, type, id, write = false), share.mode)
            }
            PickerTarget.FOLDER_SHARE -> {
                val fs = _state.value.folderShare ?: return
                if (NamedGrants.has(fs.grants, type, id)) return
                saveFolderAccess(NamedGrants.add(fs.grants, type, id, write = true), fs.mode)
            }
        }
    }

    fun closePicker() {
        pickerJob?.cancel()
        _state.update { it.copy(picker = null) }
    }

    // ------------------------------------------------------------------ folder settings

    override fun openFolderSettings(folder: FolderDto) {
        _state.update { it.copy(folderSettings = FolderSettingsState(folder)) }
        settingsCall(folder.id) { st ->
            val details = c.folders.folderDetails(folder.id)
            st.copy(loaded = true, name = details.name.ifBlank { folder.name }, settings = FolderSettings.of(details))
        }
    }

    /** Saves name, description and system prompt with the knowledge list of the dialog. */
    fun saveFolderSettings(name: String, description: String, systemPrompt: String) {
        val fs = _state.value.folderSettings ?: return
        val clean = name.trim()
        if (!fs.loaded || fs.busy || clean.isEmpty()) return
        val settings = fs.settings.copy(description = description, systemPrompt = systemPrompt)
        settingsCall(fs.folder.id) { st ->
            c.folders.saveFolderSettings(st.folder.id, clean.takeIf { it != st.name }, settings)
            _state.update { it.copy(folderSettings = null) }
            reload(ListJump.KEEP)
            st
        }
    }

    fun removeFolderKnowledge(entry: JsonObject) = _state.update { st ->
        val fs = st.folderSettings ?: return@update st
        st.copy(folderSettings = fs.copy(settings = fs.settings.copy(files = fs.settings.files.filterNot { FolderSettings.sameEntry(it, entry) })))
    }

    /** Opens the knowledge picker or runs a new search in it. */
    fun searchFolderKnowledge(query: String) {
        val fs = _state.value.folderSettings ?: return
        _state.update { st -> st.copy(folderSettings = st.folderSettings?.let { it.copy(knowledge = it.knowledge.orEmpty(), knowledgeLoading = true) }) }
        pickerJob?.cancel()
        pickerJob = viewModelScope.launch {
            if (query.isNotBlank()) delay(PICKER_DEBOUNCE_MS)
            try {
                val items = c.attachments.knowledge(query)
                _state.update { st ->
                    val current = st.folderSettings
                    if (current == null || current.folder.id != fs.folder.id) st else st.copy(folderSettings = current.copy(knowledge = items, knowledgeLoading = false))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { st -> st.copy(folderSettings = st.folderSettings?.copy(knowledgeLoading = false, error = e.toUiError())) }
            }
        }
    }

    /** Adds a knowledge base like the web app: `{type: "collection", ...item}`; closes the picker. */
    fun addFolderKnowledge(item: JsonObject) = _state.update { st ->
        val fs = st.folderSettings ?: return@update st
        val entry = AttachmentPayload.collectionEntry(item)
        val files = if (fs.settings.files.any { FolderSettings.sameEntry(it, entry) }) fs.settings.files else fs.settings.files + entry
        st.copy(folderSettings = fs.copy(settings = fs.settings.copy(files = files), knowledge = null, knowledgeLoading = false))
    }

    fun closeFolderKnowledge() = _state.update { st -> st.copy(folderSettings = st.folderSettings?.copy(knowledge = null, knowledgeLoading = false)) }

    private fun settingsCall(folderId: String, block: suspend (FolderSettingsState) -> FolderSettingsState) {
        val start = _state.value.folderSettings ?: return
        _state.update { st -> st.copy(folderSettings = st.folderSettings?.copy(busy = true, error = null)) }
        viewModelScope.launch {
            try {
                val next = block(start)
                _state.update { st ->
                    val current = st.folderSettings
                    if (current == null || current.folder.id != folderId) st else st.copy(folderSettings = next.copy(busy = false, loading = false, error = null))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { st ->
                    val current = st.folderSettings
                    if (current == null || current.folder.id != folderId) st else st.copy(folderSettings = current.copy(busy = false, loading = false, error = e.toUiError()))
                }
            }
        }
    }

    fun closeFolderSettings() {
        pickerJob?.cancel()
        _state.update { it.copy(folderSettings = null) }
    }

    // ------------------------------------------------------------------ export

    override fun openExport(item: ChatListItem) = _state.update { it.copy(export = ExportState(item)) }

    /** Loads the chat from the server and prepares the file; [fallbackName] names untitled chats. */
    fun export(format: ExportFormat, target: ExportTarget, fallbackName: String) {
        val ex = _state.value.export ?: return
        if (ex.busy) return
        _state.update { st -> st.copy(export = st.export?.copy(busy = true, error = null)) }
        viewModelScope.launch {
            try {
                val chat = c.chats.chatJson(ex.chat.id)
                val text = ChatExport.render(chat, format)
                val title = chat.str("title") ?: ex.chat.title
                val ready = ExportReady(format, target, ChatExport.fileName(title, format, fallbackName), text)
                _state.update { st ->
                    val current = st.export
                    if (current != null && current.chat.id == ex.chat.id) st.copy(export = current.copy(busy = false, ready = ready)) else st
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { st -> st.copy(export = st.export?.copy(busy = false, error = e.toUiError())) }
            }
        }
    }

    /** The screen opens the document picker for the prepared export (once, also across rotation). */
    fun documentPickerOpened() = _state.update { st ->
        st.copy(export = st.export?.let { it.copy(ready = null, awaitingDocument = it.ready) })
    }

    /** The document picker returned [uri] (null: cancelled or no picker app). */
    fun saveExport(uri: Uri?) {
        val ready = _state.value.export?.awaitingDocument ?: return
        if (uri == null) {
            _state.update { st -> st.copy(export = st.export?.copy(awaitingDocument = null)) }
            return
        }
        _state.update { st -> st.copy(export = st.export?.copy(busy = true, awaitingDocument = null)) }
        viewModelScope.launch {
            try {
                c.exportFiles.write(uri, ready.text)
                _state.update { it.copy(export = null, notice = R.string.history_export_saved) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { st -> st.copy(export = st.export?.copy(busy = false, error = UiError(R.string.history_export_failed))) }
            }
        }
    }

    /** Short text goes to the share sheet as text, everything else as a file. */
    fun shareExport() {
        val ready = _state.value.export?.ready ?: return
        _state.update { st -> st.copy(export = st.export?.copy(busy = true, ready = null)) }
        viewModelScope.launch {
            try {
                val subject = ready.fileName.substringBeforeLast('.')
                val item = if (ready.format == ExportFormat.MARKDOWN && ready.text.length <= MAX_SHARE_TEXT) {
                    ShareSheetItem("text/plain", subject, text = ready.text)
                } else {
                    ShareSheetItem(ready.format.mimeType, subject, uri = c.exportFiles.shareable(ready.fileName, ready.text))
                }
                _state.update { it.copy(export = null, exportToSend = item) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { st -> st.copy(export = st.export?.copy(busy = false, error = UiError(R.string.history_export_failed))) }
            }
        }
    }

    fun exportSent() = _state.update { it.copy(exportToSend = null) }

    fun closeExport() = _state.update { it.copy(export = null) }

    private companion object {
        const val SEARCH_DEBOUNCE_MS = 350L
        const val PICKER_DEBOUNCE_MS = 300L
        const val SNIPPET_PARALLEL = 4

        /** Longer Markdown exports are shared as a file (intent extras are limited in size). */
        const val MAX_SHARE_TEXT = 100_000
    }
}
