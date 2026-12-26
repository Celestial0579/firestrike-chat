// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.chats

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.celestial0579.owuiclient.R
import io.github.celestial0579.owuiclient.data.chat.ExportFormat
import io.github.celestial0579.owuiclient.data.dto.ChatListItem
import io.github.celestial0579.owuiclient.data.dto.FolderDto
import io.github.celestial0579.owuiclient.data.dto.TagDto
import io.github.celestial0579.owuiclient.data.repository.FolderEntry
import io.github.celestial0579.owuiclient.data.repository.FolderNode
import io.github.celestial0579.owuiclient.data.repository.FolderTree
import io.github.celestial0579.owuiclient.data.repository.NamedGrants
import io.github.celestial0579.owuiclient.data.repository.PrincipalType
import io.github.celestial0579.owuiclient.data.repository.ShareAccess
import io.github.celestial0579.owuiclient.data.repository.ShareMode
import io.github.celestial0579.owuiclient.data.repository.ShareVisibility
import io.github.celestial0579.owuiclient.data.repository.UnreadRule
import io.github.celestial0579.owuiclient.ui.common.appViewModel
import io.github.celestial0579.owuiclient.ui.common.text
import io.github.celestial0579.owuiclient.ui.components.ErrorBanner
import io.github.celestial0579.owuiclient.ui.theme.BrandShapes
import kotlin.math.roundToInt

/** Entries of a chat row's overflow menu. */
private enum class ChatAction(@param:StringRes val label: Int) {
    PIN(R.string.chats_pin),
    UNPIN(R.string.chats_unpin),
    RENAME(R.string.history_rename),
    MOVE(R.string.history_move_chat),
    TAGS(R.string.history_tags),
    SHARE(R.string.history_share),
    MARK_UNREAD(R.string.history_mark_unread),
    CLONE(R.string.history_clone),
    EXPORT(R.string.history_export),
    ARCHIVE(R.string.chats_archive),
    UNARCHIVE(R.string.history_unarchive),
    DELETE(R.string.action_delete),
}

private fun chatActions(pinned: Boolean, foldersEnabled: Boolean, unread: Boolean): List<ChatAction> {
    val list = ArrayList<ChatAction>()
    list.add(if (pinned) ChatAction.UNPIN else ChatAction.PIN)
    list.add(ChatAction.RENAME)
    if (foldersEnabled) list.add(ChatAction.MOVE)
    list.add(ChatAction.TAGS)
    list.add(ChatAction.SHARE)
    if (!unread) list.add(ChatAction.MARK_UNREAD)
    list.add(ChatAction.CLONE)
    list.add(ChatAction.EXPORT)
    list.add(ChatAction.ARCHIVE)
    list.add(ChatAction.DELETE)
    return list
}

private val ARCHIVED_ACTIONS: List<ChatAction> = listOf(ChatAction.UNARCHIVE, ChatAction.EXPORT, ChatAction.DELETE)

/** The unread marker: the chat was marked as unread and not opened in the app since. */
internal fun ChatListState.isUnread(item: ChatListItem): Boolean = UnreadRule.isUnread(item, viewedIds)

@StringRes
private fun tabLabel(tab: HistoryTab): Int = when (tab) {
    HistoryTab.CHATS -> R.string.history_tab_chats
    HistoryTab.FOLDERS -> R.string.history_tab_folders
    HistoryTab.ARCHIVED -> R.string.history_tab_archived
}

/** Indentation per folder level. */
private val INDENT_STEP: Dp = 16.dp

/** A chat row while it is dragged. */
private const val DRAGGED_ALPHA = 0.4f

@Composable
fun ChatListScreen(
    onOpenChat: (String) -> Unit,
    onNewChat: (folderId: String?) -> Unit,
    onSettings: () -> Unit,
) {
    val vm = appViewModel { ChatListViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val chooserTitle = stringResource(R.string.history_share_chooser)
    val exportChooserTitle = stringResource(R.string.history_export_chooser)
    val open: (String) -> Unit = { id ->
        vm.opened(id)
        onOpenChat(id)
    }

    // A fresh clone opens right away, like in the web app.
    LaunchedEffect(state.openChatId) {
        val id = state.openChatId ?: return@LaunchedEffect
        vm.chatOpened()
        open(id)
    }

    val notice = state.notice?.let { stringResource(it) }
    LaunchedEffect(notice) {
        if (notice != null) {
            vm.noticeShown()
            Toast.makeText(context, notice, Toast.LENGTH_SHORT).show()
        }
    }

    // Export: a document the user picks (no storage permission) or the share sheet.
    val saveJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ExportFormat.JSON.mimeType)) { vm.saveExport(it) }
    val saveMarkdown = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ExportFormat.MARKDOWN.mimeType)) { vm.saveExport(it) }
    val exportReady = state.export?.ready
    LaunchedEffect(exportReady) {
        val ready = exportReady ?: return@LaunchedEffect
        when (ready.target) {
            ExportTarget.SHARE -> vm.shareExport()
            ExportTarget.SAVE -> try {
                vm.documentPickerOpened()
                if (ready.format == ExportFormat.JSON) saveJson.launch(ready.fileName) else saveMarkdown.launch(ready.fileName)
            } catch (e: ActivityNotFoundException) {
                vm.saveExport(null)
                Toast.makeText(context, R.string.history_export_no_app, Toast.LENGTH_SHORT).show()
            }
        }
    }
    LaunchedEffect(state.exportToSend) {
        val item = state.exportToSend ?: return@LaunchedEffect
        vm.exportSent()
        openExportShareSheet(context, item, exportChooserTitle)
    }

    // Coming back from a chat or the background: refresh so new or renamed chats appear. Saveable:
    // the screen leaves composition while a chat is open, a plain remember would skip that refresh.
    var resumedOnce by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        if (resumedOnce) {
            vm.refreshAfterReturn()
        } else {
            resumedOnce = true
        }
        onPauseOrDispose { }
    }

    // A share link is ready: hand it to the Android share sheet once.
    LaunchedEffect(state.shareToSend) {
        val url = state.shareToSend ?: return@LaunchedEffect
        vm.shareSent()
        openShareSheet(context, url, chooserTitle)
    }

    ChatListContent(state = state, actions = vm, onOpenChat = open, onNewChat = onNewChat, onSettings = onSettings)

    HistoryDialogs(state, vm)
}

/**
 * What the history screen asks of its ViewModel. Implemented by [ChatListViewModel]; the
 * screenshot tests pass a fake, because [ChatListContent] must render without the app container.
 */
interface ChatListActions {
    fun refresh()
    fun loadMore()
    fun selectTab(tab: HistoryTab)
    fun onQuery(q: String)
    fun setTagFilter(tag: TagDto?)
    fun dismissError()
    fun toggleFolder(folder: FolderDto)
    fun loadMoreFolderChats(folderId: String)
    fun askNewFolder(parent: FolderDto?)
    fun askRenameFolder(folder: FolderDto)
    fun askMoveFolder(folder: FolderDto)
    fun askDeleteFolder(folder: FolderDto)
    fun askDelete(item: ChatListItem)
    fun askRename(item: ChatListItem)
    fun askMoveChat(item: ChatListItem)
    fun togglePin(item: ChatListItem)
    fun toggleArchive(item: ChatListItem)
    fun openTags(item: ChatListItem)
    fun openShare(item: ChatListItem)
    fun markUnread(item: ChatListItem)
    fun cloneChat(item: ChatListItem, title: String)
    fun openExport(item: ChatListItem)
    fun dropChat(item: ChatListItem, folderId: String?)
    fun openFolderSettings(folder: FolderDto)
    fun openFolderShare(folder: FolderDto)
}

/** The history screen without its ViewModel: tabs, search, tag filter and the lists. Dialogs stay in [ChatListScreen]. */
@Composable
internal fun ChatListContent(
    state: ChatListState,
    actions: ChatListActions,
    onOpenChat: (String) -> Unit,
    onNewChat: (folderId: String?) -> Unit,
    onSettings: () -> Unit,
) {
    val res = LocalResources.current
    val untitled = stringResource(R.string.chat_untitled)
    val onAction: (ChatAction, ChatListItem) -> Unit = { action, item ->
        when (action) {
            ChatAction.PIN, ChatAction.UNPIN -> actions.togglePin(item)
            ChatAction.RENAME -> actions.askRename(item)
            ChatAction.MOVE -> actions.askMoveChat(item)
            ChatAction.TAGS -> actions.openTags(item)
            ChatAction.SHARE -> actions.openShare(item)
            ChatAction.MARK_UNREAD -> actions.markUnread(item)
            ChatAction.CLONE -> actions.cloneChat(item, res.getString(R.string.history_clone_title, item.title?.ifBlank { null } ?: untitled))
            ChatAction.EXPORT -> actions.openExport(item)
            ChatAction.ARCHIVE, ChatAction.UNARCHIVE -> actions.toggleArchive(item)
            ChatAction.DELETE -> actions.askDelete(item)
        }
    }
    val drag = rememberChatDragState(actions::dropChat)
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    var searchFocused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current

    Box(Modifier.fillMaxSize().onGloballyPositioned { rootOrigin = it.positionInRoot() }) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(R.string.chats_title)) },
                    actions = {
                        IconButton(onClick = onSettings) {
                            Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.settings_title))
                        }
                    },
                )
            },
            floatingActionButton = {
                ExtendedFloatingActionButton(
                    onClick = { onNewChat(null) },
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text(stringResource(R.string.chats_new)) },
                    shape = BrandShapes.square,
                )
            },
        ) { padding ->
            Column(Modifier.padding(padding).fillMaxSize()) {
                val tabs = state.visibleTabs
                TabRow(selectedTabIndex = tabs.indexOf(state.tab).coerceAtLeast(0)) {
                    for (tab in tabs) {
                        Tab(
                            selected = tab == state.tab,
                            onClick = { actions.selectTab(tab) },
                            text = { Text(stringResource(tabLabel(tab)), maxLines = 1) },
                        )
                    }
                }
                if (state.tab != HistoryTab.FOLDERS) {
                    SearchField(state, onQuery = actions::onQuery, onFocus = { searchFocused = it })
                }
                if (state.tab == HistoryTab.CHATS) {
                    val chips = TagSuggest.chips(state.tags, state.query, searchFocused, state.tagFilter)
                    TagRow(
                        chips,
                        onPick = { tag ->
                            // The typed text was the search for the tag: the filter replaces it.
                            actions.onQuery("")
                            actions.setTagFilter(tag)
                            focusManager.clearFocus()
                        },
                        onClear = { actions.setTagFilter(null) },
                    )
                }
                state.error?.let { ErrorBanner(it, onDismiss = actions::dismissError, onRetry = actions::refresh) }
                PullToRefreshBox(
                    isRefreshing = state.refreshing,
                    onRefresh = actions::refresh,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    when (state.tab) {
                        HistoryTab.CHATS -> ChatsTab(state, onOpenChat, onAction, drag, onLoadMore = actions::loadMore)
                        HistoryTab.FOLDERS -> FoldersTab(state, actions, onOpenChat, onNewChat, onAction, drag)
                        HistoryTab.ARCHIVED -> ArchivedTab(state, onOpenChat, onAction, onLoadMore = actions::loadMore)
                    }
                }
            }
        }
        if (drag.item != null) DropOverlay(state.folders, drag, rootOrigin)
    }
}

/** While a chat is dragged: the folder panel at the bottom and the chat title under the finger. */
@Composable
private fun DropOverlay(folders: List<FolderDto>, drag: ChatDragState, rootOrigin: Offset) {
    val item = drag.item ?: return
    val origin = drag.origin
    val targets = remember(folders, origin) { DropZones.targets(folders, origin) }
    val hovered = drag.hovered
    Box(Modifier.fillMaxSize()) {
        Surface(
            shape = BrandShapes.square,
            tonalElevation = 6.dp,
            shadowElevation = 6.dp,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
        ) {
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
                Text(
                    stringResource(R.string.history_drop_hint),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                if (DropZones.offersNoFolder(origin)) {
                    DropTarget(stringResource(R.string.history_move_no_folder), null, depth = 0, drag = drag, active = hovered != null && hovered.folderId == null)
                }
                for (node in targets) {
                    DropTarget(
                        label = node.folder.name.ifBlank { node.folder.id },
                        folderId = node.folder.id,
                        depth = node.depth,
                        drag = drag,
                        active = hovered?.folderId == node.folder.id,
                    )
                }
            }
        }
        Surface(
            shape = BrandShapes.square,
            tonalElevation = 8.dp,
            shadowElevation = 8.dp,
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.offset {
                IntOffset(
                    (drag.pointer.x - rootOrigin.x).roundToInt() + GHOST_OFFSET_PX,
                    (drag.pointer.y - rootOrigin.y).roundToInt() - GHOST_OFFSET_PX * 3,
                )
            },
        ) {
            Text(
                item.title?.ifBlank { null } ?: stringResource(R.string.chat_untitled),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.widthIn(max = 240.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}

/** Offset of the dragged title from the finger, so that the finger does not hide it. */
private const val GHOST_OFFSET_PX = 24

@Composable
private fun DropTarget(label: String, folderId: String?, depth: Int, drag: ChatDragState, active: Boolean) {
    val key = folderId?.let { "f-$it" } ?: "none"
    DisposableEffect(key) {
        onDispose { drag.zones.remove(key) }
    }
    Text(
        label,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.bodyLarge,
        color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { coords ->
                val r = coords.boundsInRoot()
                drag.zones[key] = DropZone(folderId, r.left, r.top, r.right, r.bottom)
            }
            .background(if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
            .padding(start = 16.dp + INDENT_STEP * depth, end = 16.dp, top = 12.dp, bottom = 12.dp),
    )
}

private fun openExportShareSheet(context: Context, item: ShareSheetItem, title: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = item.mimeType
        putExtra(Intent.EXTRA_SUBJECT, item.subject)
        val uri = item.uri
        if (uri != null) {
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(item.subject, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } else {
            putExtra(Intent.EXTRA_TEXT, item.text.orEmpty())
        }
    }
    val chooser = Intent.createChooser(send, title)
    if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(chooser)
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, R.string.history_export_no_app, Toast.LENGTH_SHORT).show()
    }
}

private fun openShareSheet(context: Context, url: String, title: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, url)
    }
    val chooser = Intent.createChooser(send, title)
    if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(chooser)
    } catch (e: ActivityNotFoundException) {
        // No app can receive text; the link stays visible in the share dialog.
    }
}

@Composable
private fun SearchField(state: ChatListState, onQuery: (String) -> Unit, onFocus: (Boolean) -> Unit) {
    // A field that leaves the screen (folders tab) sends no focus change of its own.
    DisposableEffect(Unit) { onDispose { onFocus(false) } }
    val clear: (@Composable () -> Unit)? = if (state.query.isNotEmpty()) {
        {
            IconButton(onClick = { onQuery("") }) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.history_close))
            }
        }
    } else {
        null
    }
    OutlinedTextField(
        value = state.query,
        onValueChange = onQuery,
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = clear,
        placeholder = {
            Text(stringResource(if (state.tab == HistoryTab.ARCHIVED) R.string.history_search_archived else R.string.chats_search))
        },
        singleLine = true,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .onFocusChanged { onFocus(it.isFocused) },
        shape = BrandShapes.square,
    )
}

/** The active tag filter (removable) and, while searching, matching tags ([TagSuggest]). */
@Composable
private fun TagRow(chips: TagChips, onPick: (TagDto) -> Unit, onClear: () -> Unit) {
    val active = chips.active
    if (active == null && chips.suggestions.isEmpty()) return
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (active != null) {
            item(key = "tag-active") {
                val label = TagSuggest.label(active)
                FilterChip(
                    selected = true,
                    onClick = onClear,
                    label = { Text(label, maxLines = 1) },
                    trailingIcon = {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = stringResource(R.string.history_tag_filter_remove, label),
                        )
                    },
                    shape = BrandShapes.square,
                )
            }
        }
        items(chips.suggestions, key = { "tag-" + it.id }) { tag ->
            FilterChip(
                selected = false,
                onClick = { onPick(tag) },
                label = { Text(TagSuggest.label(tag), maxLines = 1) },
                shape = BrandShapes.square,
            )
        }
    }
}

/**
 * Shows the top of the list once for every new [ListTop] token. The handled token is saved with
 * the screen, so coming back without a new token keeps the position.
 */
@Composable
private fun JumpToTop(listState: LazyListState, token: String) {
    var handled by rememberSaveable { mutableStateOf(token) }
    LaunchedEffect(token) {
        if (token != handled) {
            listState.scrollToItem(0)
            handled = token
        }
    }
}

/** Asks for the next page when the list is scrolled close to its end. */
@Composable
private fun LoadMoreEffect(listState: LazyListState, itemCount: Int, onLoadMore: () -> Unit) {
    val nearEnd by remember(listState) {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= listState.layoutInfo.totalItemsCount - 5
        }
    }
    LaunchedEffect(nearEnd, itemCount) { if (nearEnd && itemCount > 0) onLoadMore() }
}

@Composable
private fun CenteredHint(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ChatsTab(
    state: ChatListState,
    onOpenChat: (String) -> Unit,
    onAction: (ChatAction, ChatListItem) -> Unit,
    drag: ChatDragState,
    onLoadMore: () -> Unit,
) {
    val listState = rememberLazyListState()
    JumpToTop(listState, state.listTop)
    LoadMoreEffect(listState, state.chats.size, onLoadMore)
    val searching = state.searching
    val pinned = if (searching) emptyList() else state.pinned
    val pinnedIds = remember(state.pinned) { state.pinned.map { it.id }.toSet() }
    val chats = state.chats
    Box(Modifier.fillMaxSize()) {
        if (!state.refreshing && pinned.isEmpty() && chats.isEmpty()) {
            CenteredHint(stringResource(if (searching) R.string.history_no_results else R.string.chats_empty))
        }
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            if (pinned.isNotEmpty()) {
                item(key = "pinned-header") { SectionHeader(stringResource(R.string.chats_pinned)) }
                items(pinned, key = { "p-" + it.id }) { item ->
                    val unread = state.isUnread(item)
                    ChatRow(
                        item,
                        pinned = true,
                        chatActions(true, state.foldersEnabled, unread),
                        onOpenChat,
                        onAction,
                        unread = unread,
                        drag = drag.takeIf { state.foldersEnabled },
                        dragOrigin = DragOrigin(null, known = false),
                    )
                }
                item(key = "all-header") { SectionHeader(stringResource(R.string.chats_all)) }
            }
            // Search hits can sit in any folder; the plain list holds only chats outside folders.
            val origin = DragOrigin(null, known = !searching)
            val showSnippets = searching && state.query.isNotBlank()
            items(chats, key = { "c-" + it.id }) { item ->
                val isPinned = item.id in pinnedIds
                val unread = state.isUnread(item)
                ChatRow(
                    item,
                    pinned = isPinned,
                    chatActions(isPinned, state.foldersEnabled, unread),
                    onOpenChat,
                    onAction,
                    unread = unread,
                    snippet = if (showSnippets) state.snippets[item.id] else null,
                    drag = drag.takeIf { state.foldersEnabled },
                    dragOrigin = origin,
                )
            }
            if (state.loadingMore) {
                item(key = "more") { ProgressRow() }
            }
            item(key = "fab-space") { Box(Modifier.padding(40.dp)) }
        }
    }
}

@Composable
private fun ArchivedTab(
    state: ChatListState,
    onOpenChat: (String) -> Unit,
    onAction: (ChatAction, ChatListItem) -> Unit,
    onLoadMore: () -> Unit,
) {
    val listState = rememberLazyListState()
    JumpToTop(listState, state.listTop)
    LoadMoreEffect(listState, state.archived.size, onLoadMore)
    Box(Modifier.fillMaxSize()) {
        if (!state.refreshing && state.archived.isEmpty()) {
            CenteredHint(
                stringResource(if (state.query.isNotBlank()) R.string.history_no_results else R.string.history_archived_empty),
            )
        }
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            items(state.archived, key = { "a-" + it.id }) { item ->
                ChatRow(item, pinned = false, ARCHIVED_ACTIONS, onOpenChat, onAction)
            }
            if (state.loadingMore) {
                item(key = "more") { ProgressRow() }
            }
            item(key = "fab-space") { Box(Modifier.padding(40.dp)) }
        }
    }
}

@Composable
private fun FoldersTab(
    state: ChatListState,
    vm: ChatListActions,
    onOpenChat: (String) -> Unit,
    onNewChat: (folderId: String?) -> Unit,
    onAction: (ChatAction, ChatListItem) -> Unit,
    drag: ChatDragState,
) {
    val entries = remember(state.folders, state.expanded) { FolderTree.entries(state.folders, state.expanded) }
    val pinnedIds = remember(state.pinned) { state.pinned.map { it.id }.toSet() }
    val listState = rememberLazyListState()
    JumpToTop(listState, state.listTop)
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
        item(key = "new-folder") {
            ListItem(
                modifier = Modifier.clickable { vm.askNewFolder(null) },
                headlineContent = { Text(stringResource(R.string.history_folder_new)) },
                leadingContent = { Icon(Icons.Filled.Add, contentDescription = null) },
            )
        }
        if (!state.refreshing && state.folders.isEmpty()) {
            item(key = "folders-empty") {
                Text(
                    stringResource(R.string.history_folders_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
        for (entry in entries) {
            when (entry) {
                is FolderEntry.Folder -> {
                    val node: FolderNode = entry.node
                    val open: Boolean = entry.expanded
                    item(key = "f-" + node.folder.id) {
                        FolderRow(
                            node = node,
                            expanded = open,
                            owned = node.folder.id in state.ownedFolderIds,
                            onToggle = { vm.toggleFolder(node.folder) },
                            onNewChat = { onNewChat(node.folder.id) },
                            onNewSubfolder = { vm.askNewFolder(node.folder) },
                            onSettings = { vm.openFolderSettings(node.folder) },
                            onShare = { vm.openFolderShare(node.folder) },
                            onRename = { vm.askRenameFolder(node.folder) },
                            onMove = { vm.askMoveFolder(node.folder) },
                            onDelete = { vm.askDeleteFolder(node.folder) },
                        )
                    }
                }
                is FolderEntry.Chats -> {
                    val folderId: String = entry.folder.id
                    val indent: Dp = INDENT_STEP * entry.depth
                    val loaded: FolderChats? = state.folderChats[folderId]
                    val chats: List<ChatListItem> = loaded?.items.orEmpty()
                    val readonly: Set<String> = loaded?.readonlyIds.orEmpty()
                    items(chats, key = { "fc-" + folderId + "-" + it.id }) { item ->
                        val isPinned = item.id in pinnedIds
                        val own = item.id !in readonly
                        val unread = state.isUnread(item)
                        val actions = if (own) chatActions(isPinned, true, unread) else emptyList()
                        ChatRow(
                            item,
                            pinned = isPinned,
                            actions,
                            onOpenChat,
                            onAction,
                            indent = indent,
                            unread = unread,
                            drag = drag.takeIf { own },
                            dragOrigin = DragOrigin(folderId, known = true),
                        )
                    }
                    if (loaded == null || loaded.loading) {
                        item(key = "fl-$folderId") { ProgressRow() }
                    } else if (loaded.hasMore) {
                        item(key = "fm-$folderId") {
                            TextButton(
                                onClick = { vm.loadMoreFolderChats(folderId) },
                                modifier = Modifier.padding(start = indent + 8.dp),
                                shape = BrandShapes.square,
                            ) { Text(stringResource(R.string.history_load_more)) }
                        }
                    } else if (chats.isEmpty()) {
                        item(key = "fe-$folderId") {
                            Text(
                                stringResource(R.string.history_folder_empty),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(start = indent + 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
                            )
                        }
                    }
                }
            }
        }
        item(key = "fab-space") { Box(Modifier.padding(40.dp)) }
    }
}

@Composable
internal fun ProgressRow() {
    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun FolderRow(
    node: FolderNode,
    expanded: Boolean,
    owned: Boolean,
    onToggle: () -> Unit,
    onNewChat: () -> Unit,
    onNewSubfolder: () -> Unit,
    onSettings: () -> Unit,
    onShare: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val folder = node.folder
    val owner = folder.ownerName
    val canWrite = folder.writeAccess != false
    ListItem(
        modifier = Modifier.clickable { onToggle() }.padding(start = INDENT_STEP * node.depth),
        headlineContent = {
            Text(folder.name.ifBlank { folder.id }, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        supportingContent = if (!owner.isNullOrBlank()) {
            { Text(stringResource(R.string.history_folder_shared_by, owner.orEmpty()), style = MaterialTheme.typography.bodySmall) }
        } else {
            null
        },
        leadingContent = {
            if (expanded) {
                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = stringResource(R.string.history_collapse))
            } else {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.history_expand))
            }
        },
        trailingContent = if (canWrite) {
            {
                Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.history_folder_options))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.history_folder_new_chat)) },
                            onClick = {
                                menu = false
                                onNewChat()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.history_folder_new_sub)) },
                            onClick = {
                                menu = false
                                onNewSubfolder()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.history_folder_settings)) },
                            onClick = {
                                menu = false
                                onSettings()
                            },
                        )
                        if (owned) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.history_folder_share)) },
                                onClick = {
                                    menu = false
                                    onShare()
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.history_rename)) },
                            onClick = {
                                menu = false
                                onRename()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.history_folder_move)) },
                            onClick = {
                                menu = false
                                onMove()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_delete)) },
                            onClick = {
                                menu = false
                                onDelete()
                            },
                        )
                    }
                }
            }
        } else {
            null
        },
    )
}

@Composable
private fun ChatRow(
    item: ChatListItem,
    pinned: Boolean,
    actions: List<ChatAction>,
    onOpen: (String) -> Unit,
    onAction: (ChatAction, ChatListItem) -> Unit,
    indent: Dp = 0.dp,
    unread: Boolean = false,
    snippet: String? = null,
    /** Long-press drag onto a folder; null where chats cannot be moved. */
    drag: ChatDragState? = null,
    dragOrigin: DragOrigin = DragOrigin(null, known = false),
) {
    var menu by remember { mutableStateOf(false) }
    val updatedAt = item.updatedAt
    val unreadLabel = stringResource(R.string.chats_unread)
    var rowOrigin by remember { mutableStateOf(Offset.Zero) }
    val haptics = LocalHapticFeedback.current
    val dragModifier = if (drag != null) {
        Modifier
            .onGloballyPositioned { rowOrigin = it.positionInRoot() }
            .pointerInput(item.id, drag, dragOrigin) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { offset ->
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        drag.start(item, dragOrigin, rowOrigin + offset)
                    },
                    onDragEnd = { drag.end() },
                    onDragCancel = { drag.cancel() },
                    onDrag = { change, amount ->
                        change.consume()
                        drag.moveBy(amount)
                    },
                )
            }
    } else {
        Modifier
    }
    if (drag != null) {
        // A row that leaves the list (refresh) while it is dragged ends the drag without a drop.
        DisposableEffect(drag, item.id) {
            onDispose { if (drag.item?.id == item.id) drag.cancel() }
        }
    }
    val dragged = drag?.item?.id == item.id
    ListItem(
        modifier = dragModifier.clickable { onOpen(item.id) }.padding(start = indent).alpha(if (dragged) DRAGGED_ALPHA else 1f),
        headlineContent = {
            Text(
                item.title?.ifBlank { null } ?: stringResource(R.string.chat_untitled),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = if (unread) FontWeight.Bold else null,
            )
        },
        supportingContent = if (updatedAt != null || snippet != null) {
            {
                Column {
                    if (snippet != null) {
                        Text(snippet, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    if (updatedAt != null) {
                        Text(
                            DateUtils.getRelativeTimeSpanString(updatedAt.toLong() * 1000).toString(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            null
        },
        leadingContent = if (pinned || unread) {
            {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (unread) {
                        // Square, like every brand element; announced as "unread".
                        Box(
                            Modifier
                                .size(8.dp)
                                .background(MaterialTheme.colorScheme.primary)
                                .semantics { contentDescription = unreadLabel },
                        )
                        if (pinned) Spacer(Modifier.width(8.dp))
                    }
                    if (pinned) Icon(Icons.Filled.Star, contentDescription = stringResource(R.string.chats_pinned))
                }
            }
        } else {
            null
        },
        trailingContent = if (actions.isNotEmpty()) {
            {
                Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.chats_more))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        for (action in actions) {
                            DropdownMenuItem(
                                text = { Text(stringResource(action.label)) },
                                onClick = {
                                    menu = false
                                    onAction(action, item)
                                },
                            )
                        }
                    }
                }
            }
        } else {
            null
        },
    )
}

// ---------------------------------------------------------------------- dialogs

@Composable
private fun HistoryDialogs(state: ChatListState, vm: ChatListViewModel) {
    when (val d = state.dialog) {
        null -> Unit
        is HistoryDialog.DeleteChat -> AlertDialog(
            onDismissRequest = vm::closeDialog,
            title = { Text(stringResource(R.string.chats_delete_title)) },
            text = { Text(stringResource(R.string.chats_delete_text, d.item.title ?: "")) },
            confirmButton = { TextButton(onClick = vm::confirmDelete, shape = BrandShapes.square) { Text(stringResource(R.string.action_delete)) } },
            dismissButton = { TextButton(onClick = vm::closeDialog, shape = BrandShapes.square) { Text(stringResource(R.string.action_cancel)) } },
            shape = BrandShapes.square,
        )
        is HistoryDialog.RenameChat -> TextInputDialog(
            title = stringResource(R.string.history_rename_chat),
            label = stringResource(R.string.history_chat_title),
            initial = d.item.title.orEmpty(),
            confirmLabel = stringResource(R.string.history_save),
            onConfirm = vm::rename,
            onDismiss = vm::closeDialog,
        )
        is HistoryDialog.MoveChat -> FolderPickerDialog(
            title = stringResource(R.string.history_move_chat),
            folders = state.folders,
            excluded = emptySet(),
            noneLabel = stringResource(R.string.history_move_no_folder),
            onPick = vm::moveChat,
            onDismiss = vm::closeDialog,
        )
        is HistoryDialog.NewFolder -> TextInputDialog(
            title = stringResource(if (d.parent == null) R.string.history_folder_new else R.string.history_folder_new_sub),
            label = stringResource(R.string.history_folder_name),
            initial = "",
            confirmLabel = stringResource(R.string.history_create),
            onConfirm = vm::createFolder,
            onDismiss = vm::closeDialog,
        )
        is HistoryDialog.RenameFolder -> TextInputDialog(
            title = stringResource(R.string.history_folder_rename),
            label = stringResource(R.string.history_folder_name),
            initial = d.folder.name,
            confirmLabel = stringResource(R.string.history_save),
            onConfirm = vm::renameFolder,
            onDismiss = vm::closeDialog,
        )
        is HistoryDialog.MoveFolder -> FolderPickerDialog(
            title = stringResource(R.string.history_folder_move),
            folders = state.folders,
            excluded = FolderTree.subtree(state.folders, d.folder.id),
            noneLabel = stringResource(R.string.history_move_top_level),
            onPick = vm::moveFolder,
            onDismiss = vm::closeDialog,
        )
        is HistoryDialog.DeleteFolder -> DeleteFolderDialog(
            folder = d.folder,
            onConfirm = vm::deleteFolder,
            onDismiss = vm::closeDialog,
        )
    }

    val tagEdit = state.tagEdit
    if (tagEdit != null) {
        TagsDialog(
            edit = tagEdit,
            allTags = state.tags,
            onAdd = vm::addTag,
            onRemove = vm::removeTag,
            onDismiss = vm::closeTags,
        )
    }

    val share = state.share
    if (share != null) {
        ShareDialog(
            share = share,
            onSend = vm::sendShareLink,
            onVisibility = vm::setShareVisibility,
            onMode = vm::setShareMode,
            onRemoveAccess = vm::removeShareAccess,
            onAddPeople = { vm.openPicker(PickerTarget.CHAT_SHARE) },
            onDeleteLink = vm::deleteShareLink,
            onDismiss = vm::closeShare,
        )
    }

    val folderShare = state.folderShare
    if (folderShare != null) {
        FolderShareDialog(
            share = folderShare,
            onMode = vm::setFolderShareMode,
            onWrite = vm::setFolderWrite,
            onRemove = vm::removeFolderAccess,
            onAddPeople = { vm.openPicker(PickerTarget.FOLDER_SHARE) },
            onDismiss = vm::closeFolderShare,
        )
    }

    val folderSettings = state.folderSettings
    if (folderSettings != null) {
        FolderSettingsDialog(
            edit = folderSettings,
            onSave = vm::saveFolderSettings,
            onRemoveKnowledge = vm::removeFolderKnowledge,
            onSearchKnowledge = vm::searchFolderKnowledge,
            onAddKnowledge = vm::addFolderKnowledge,
            onCloseKnowledge = vm::closeFolderKnowledge,
            onDismiss = vm::closeFolderSettings,
        )
    }

    val picker = state.picker
    if (picker != null) {
        PeoplePickerDialog(
            picker = picker,
            onQuery = vm::onPickerQuery,
            onUser = vm::pickUser,
            onGroup = vm::pickGroup,
            onDismiss = vm::closePicker,
        )
    }

    val export = state.export
    if (export != null) {
        val fallback = stringResource(R.string.history_export_fallback_name)
        ExportDialog(
            export = export,
            onExport = { format, target -> vm.export(format, target, fallback) },
            onDismiss = vm::closeExport,
        )
    }
}

@Composable
private fun TextInputDialog(
    title: String,
    label: String,
    initial: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(label) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = BrandShapes.square,
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank(), shape = BrandShapes.square) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss, shape = BrandShapes.square) { Text(stringResource(R.string.action_cancel)) } },
        shape = BrandShapes.square,
    )
}

@Composable
private fun FolderPickerDialog(
    title: String,
    folders: List<FolderDto>,
    excluded: Set<String>,
    noneLabel: String,
    onPick: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val nodes = remember(folders, excluded) {
        FolderTree.flatten(folders, emptySet(), expandAll = true)
            .filter { it.folder.id !in excluded && it.folder.writeAccess != false }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                PickerRow(noneLabel, depth = 0) { onPick(null) }
                for (node in nodes) {
                    PickerRow(node.folder.name.ifBlank { node.folder.id }, depth = node.depth) { onPick(node.folder.id) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss, shape = BrandShapes.square) { Text(stringResource(R.string.action_cancel)) } },
        shape = BrandShapes.square,
    )
}

@Composable
private fun PickerRow(label: String, depth: Int, onClick: () -> Unit) {
    Text(
        label,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = INDENT_STEP * depth, top = 12.dp, bottom = 12.dp),
    )
}

@Composable
private fun DeleteFolderDialog(folder: FolderDto, onConfirm: (Boolean) -> Unit, onDismiss: () -> Unit) {
    var deleteContents by remember(folder.id) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.history_folder_delete_title)) },
        text = {
            Column {
                Text(stringResource(R.string.history_folder_delete_text, folder.name))
                Spacer(Modifier.size(12.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(value = deleteContents, role = Role.Checkbox, onValueChange = { deleteContents = it }),
                ) {
                    Checkbox(checked = deleteContents, onCheckedChange = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.history_folder_delete_contents), style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(deleteContents) }, shape = BrandShapes.square) { Text(stringResource(R.string.action_delete)) } },
        dismissButton = { TextButton(onClick = onDismiss, shape = BrandShapes.square) { Text(stringResource(R.string.action_cancel)) } },
        shape = BrandShapes.square,
    )
}

@Composable
private fun TagsDialog(
    edit: TagEditState,
    allTags: List<TagDto>,
    onAdd: (String) -> Unit,
    onRemove: (TagDto) -> Unit,
    onDismiss: () -> Unit,
) {
    var newTag by remember(edit.chat.id) { mutableStateOf("") }
    val current = edit.tags
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.history_tags_title)) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                Text(
                    edit.chat.title?.ifBlank { null } ?: stringResource(R.string.chat_untitled),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.size(8.dp))
                if (current == null) {
                    ProgressRow()
                } else if (current.isEmpty()) {
                    Text(stringResource(R.string.history_tags_none), style = MaterialTheme.typography.bodyMedium)
                } else {
                    for (tag in current) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text(tag.name.ifBlank { tag.id }, modifier = Modifier.weight(1f))
                            IconButton(onClick = { onRemove(tag) }, enabled = !edit.busy) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.history_tag_remove, tag.name.ifBlank { tag.id }),
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.size(8.dp))
                OutlinedTextField(
                    value = newTag,
                    onValueChange = { newTag = it },
                    label = { Text(stringResource(R.string.history_tag_new)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = BrandShapes.square,
                )
                TextButton(
                    onClick = {
                        onAdd(newTag)
                        newTag = ""
                    },
                    enabled = newTag.isNotBlank() && !edit.busy && current != null,
                    shape = BrandShapes.square,
                ) { Text(stringResource(R.string.history_tag_add)) }
                if (current != null) {
                    val currentIds = current.map { it.id }.toSet()
                    val others = allTags.filter { it.id !in currentIds }
                    if (others.isNotEmpty()) {
                        Text(
                            stringResource(R.string.history_tag_suggestions),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                        )
                        for (tag in others) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !edit.busy) { onAdd(tag.name.ifBlank { tag.id }) }
                                    .padding(vertical = 8.dp),
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(tag.name.ifBlank { tag.id })
                            }
                        }
                    }
                }
                val error = edit.error
                if (error != null) {
                    Text(error.text(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, shape = BrandShapes.square) { Text(stringResource(R.string.history_close)) } },
        shape = BrandShapes.square,
    )
}

@Composable
private fun ShareDialog(
    share: ShareState,
    onSend: () -> Unit,
    onVisibility: (ShareVisibility) -> Unit,
    onMode: (ShareMode) -> Unit,
    onRemoveAccess: (PrincipalType, String) -> Unit,
    onAddPeople: () -> Unit,
    onDeleteLink: () -> Unit,
    onDismiss: () -> Unit,
) {
    var confirmDelete by remember(share.chat.id) { mutableStateOf(false) }
    val enabled = !share.loading && !share.busy && share.loaded
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.history_share_title)) },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                Text(
                    share.chat.title?.ifBlank { null } ?: stringResource(R.string.chat_untitled),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.history_share_intro), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.size(12.dp))
                if (share.loading) {
                    ProgressRow()
                } else if (share.loaded) {
                    val url = share.url
                    if (url != null) {
                        SelectionContainer {
                            Text(url, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    } else {
                        Text(stringResource(R.string.history_share_not_shared), style = MaterialTheme.typography.bodyMedium)
                    }
                    Spacer(Modifier.size(12.dp))
                    val grants = share.grants
                    if (grants == null) {
                        Text(stringResource(R.string.history_share_legacy), style = MaterialTheme.typography.bodySmall)
                    } else {
                        val current = ShareAccess.visibility(grants)
                        Text(
                            stringResource(R.string.history_share_who),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        VisibilityOption(
                            selected = current == ShareVisibility.PRIVATE,
                            enabled = enabled,
                            label = stringResource(R.string.history_share_private),
                            hint = stringResource(R.string.history_share_private_hint),
                            onClick = { onVisibility(ShareVisibility.PRIVATE) },
                        )
                        VisibilityOption(
                            selected = current == ShareVisibility.USERS,
                            enabled = enabled,
                            label = stringResource(R.string.history_share_users),
                            hint = stringResource(R.string.history_share_users_hint),
                            onClick = { onVisibility(ShareVisibility.USERS) },
                        )
                        VisibilityOption(
                            selected = current == ShareVisibility.ANYONE,
                            enabled = enabled,
                            label = stringResource(R.string.history_share_anyone),
                            hint = stringResource(R.string.history_share_anyone_hint),
                            onClick = { onVisibility(ShareVisibility.ANYONE) },
                        )
                        Spacer(Modifier.size(12.dp))
                        NamedAccessList(
                            entries = NamedGrants.entries(grants),
                            names = share.names,
                            enabled = enabled,
                            showWrite = false,
                            onWrite = { _, _, _ -> },
                            onRemove = onRemoveAccess,
                            onAdd = onAddPeople,
                        )
                        val mode = share.mode
                        if (mode != null) {
                            Spacer(Modifier.size(12.dp))
                            ShareModeOptions(mode = mode, enabled = enabled, onMode = onMode)
                        }
                    }
                    if (share.shareId != null) {
                        TextButton(onClick = { confirmDelete = true }, enabled = enabled, shape = BrandShapes.square) {
                            Text(stringResource(R.string.history_share_delete))
                        }
                    }
                }
                if (share.busy) ProgressRow()
                val error = share.error
                if (error != null) {
                    Text(error.text(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onSend, enabled = enabled, shape = BrandShapes.square) { Text(stringResource(R.string.history_share_send)) }
        },
        dismissButton = { TextButton(onClick = onDismiss, shape = BrandShapes.square) { Text(stringResource(R.string.history_close)) } },
        shape = BrandShapes.square,
    )

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.history_share_delete_title)) },
            text = { Text(stringResource(R.string.history_share_delete_text)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        onDeleteLink()
                    },
                    shape = BrandShapes.square,
                ) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }, shape = BrandShapes.square) { Text(stringResource(R.string.action_cancel)) } },
            shape = BrandShapes.square,
        )
    }
}

@Composable
internal fun VisibilityOption(selected: Boolean, enabled: Boolean, label: String, hint: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 6.dp),
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Spacer(Modifier.width(8.dp))
        Column {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(hint, style = MaterialTheme.typography.bodySmall)
        }
    }
}
