// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.chat

import android.content.ActivityNotFoundException
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.celestial0579.owuiclient.R
import io.github.celestial0579.owuiclient.data.api.str
import io.github.celestial0579.owuiclient.data.chat.AttachmentKind
import io.github.celestial0579.owuiclient.data.chat.AttachmentPayload
import io.github.celestial0579.owuiclient.data.chat.ChatMessage
import io.github.celestial0579.owuiclient.data.chat.MessageFile
import io.github.celestial0579.owuiclient.data.dto.ModelDto
import io.github.celestial0579.owuiclient.data.dto.ToolDto
import io.github.celestial0579.owuiclient.ui.common.LocalAppContainer
import io.github.celestial0579.owuiclient.ui.theme.BrandShapes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

/** The "+" button at the start of the input bar. */
@Composable
fun ComposerPlusButton(enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp)) {
        Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.composer_attach))
    }
}

/**
 * Chips above the input bar: attachments with their upload state and a remove button, and the
 * active switches (web search, tools). Tapping a document chip opens its details
 * ("use entire document").
 */
@Composable
fun ComposerChips(
    state: ComposerUiState,
    webSearchOffered: Boolean,
    onRemove: (String) -> Unit,
    onOpenDetails: (String) -> Unit,
    onWebSearchOff: () -> Unit,
    onOpenTools: () -> Unit,
    imageGenerationOffered: Boolean = false,
    codeInterpreterOffered: Boolean = false,
    onImageGenerationOff: () -> Unit = {},
    onCodeInterpreterOff: () -> Unit = {},
) {
    val showWeb = state.webSearch && webSearchOffered
    val showImage = state.imageGeneration && imageGenerationOffered
    val showCode = state.codeInterpreter && codeInterpreterOffered
    if (state.attachments.isEmpty() && !showWeb && !showImage && !showCode && state.toolIds.isEmpty()) return
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(start = 12.dp, end = 12.dp, top = 6.dp),
    ) {
        state.attachments.forEach { attachment ->
            AttachmentChip(
                attachment,
                onRemove = { onRemove(attachment.itemId) },
                onOpen = if (attachment.offersFullContext) {
                    { onOpenDetails(attachment.itemId) }
                } else {
                    null
                },
            )
        }
        if (showWeb) {
            SwitchChip(
                label = stringResource(R.string.composer_web_search),
                icon = { Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = onWebSearchOff,
                closeLabel = stringResource(R.string.composer_remove, stringResource(R.string.composer_web_search)),
            )
        }
        if (showImage) {
            SwitchChip(
                label = stringResource(R.string.composer_image_generation),
                icon = { Icon(painterResource(R.drawable.ic_photo), contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = onImageGenerationOff,
                closeLabel = stringResource(R.string.composer_remove, stringResource(R.string.composer_image_generation)),
            )
        }
        if (showCode) {
            SwitchChip(
                label = stringResource(R.string.composer_code_interpreter),
                icon = { Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = onCodeInterpreterOff,
                closeLabel = stringResource(R.string.composer_remove, stringResource(R.string.composer_code_interpreter)),
            )
        }
        if (state.toolIds.isNotEmpty()) {
            SwitchChip(
                label = stringResource(R.string.composer_tools_count, state.toolIds.size),
                icon = { Icon(Icons.Filled.Build, contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = onOpenTools,
                closeLabel = null,
            )
        }
    }
}

@Composable
private fun AttachmentChip(attachment: ComposerAttachment, onRemove: () -> Unit, onOpen: (() -> Unit)?) {
    val failed = attachment.phase == AttachmentPhase.FAILED
    val openLabel = stringResource(R.string.composer_full_context)
    Surface(
        color = if (failed) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (failed) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        shape = MaterialTheme.shapes.small,
        modifier = if (onOpen != null) Modifier.clickable(onClickLabel = openLabel, onClick = onOpen) else Modifier,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 6.dp)) {
            val thumb = attachment.thumbnail
            if (thumb != null) {
                BytesImage(thumb, size = 36.dp)
                Spacer(Modifier.width(8.dp))
            }
            Column(Modifier.widthIn(max = 180.dp).padding(vertical = 6.dp)) {
                Text(
                    attachment.name.ifBlank { stringResource(R.string.attachment_file) },
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (attachment.phase == AttachmentPhase.UPLOADING || attachment.phase == AttachmentPhase.PROCESSING) {
                        CircularProgressIndicator(Modifier.size(10.dp), strokeWidth = 1.5.dp)
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        phaseLabel(attachment),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = onRemove, modifier = Modifier.size(36.dp)) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = stringResource(R.string.composer_remove, attachment.name),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun phaseLabel(attachment: ComposerAttachment): String = when (attachment.phase) {
    AttachmentPhase.UPLOADING -> stringResource(R.string.attachment_uploading)
    AttachmentPhase.PROCESSING -> stringResource(R.string.attachment_processing)
    AttachmentPhase.FAILED -> attachment.error?.takeIf { it.isNotBlank() } ?: stringResource(R.string.attachment_failed)
    AttachmentPhase.READY -> {
        val kind = kindLabel(attachment.kind)
        if (attachment.fullContext) stringResource(R.string.attachment_full_context, kind) else kind
    }
}

@Composable
private fun kindLabel(kind: AttachmentKind?): String = stringResource(
    when (kind) {
        AttachmentKind.IMAGE -> R.string.attachment_image
        AttachmentKind.AUDIO -> R.string.attachment_audio
        AttachmentKind.KNOWLEDGE -> R.string.attachment_knowledge
        AttachmentKind.NOTE -> R.string.attachment_note
        AttachmentKind.CHAT -> R.string.attachment_chat
        AttachmentKind.WEB -> R.string.attachment_web
        AttachmentKind.FILE, null -> R.string.attachment_file
    },
)

@Composable
private fun SwitchChip(label: String, icon: @Composable () -> Unit, onClick: () -> Unit, closeLabel: String?) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.heightIn(min = 36.dp).padding(horizontal = 10.dp),
        ) {
            icon()
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            if (closeLabel != null) {
                Spacer(Modifier.width(4.dp))
                Icon(Icons.Filled.Close, contentDescription = closeLabel, modifier = Modifier.size(16.dp))
            }
        }
    }
}

/**
 * Pickers (photo picker, camera, documents) and the composer's bottom sheets. Pickers need no
 * permission: the system pickers grant access to the chosen files only. [onRecordAudio] starts
 * the audio recording (the chat screen owns the microphone and its permission).
 */
@Composable
fun ComposerSheets(state: ComposerUiState, controller: ComposerController, model: ModelDto?, onRecordAudio: () -> Unit) {
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PICKED)) { uris: List<Uri> ->
        controller.addUris(uris)
    }
    val documentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        controller.addUris(uris)
    }
    var cameraUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken: Boolean ->
        controller.onCameraResult(taken, cameraUri)
        cameraUri = null
    }

    when (state.sheet) {
        ComposerSheet.MENU -> ModalBottomSheet(onDismissRequest = controller::closeSheet, shape = BrandShapes.square) {
            ComposerMenu(
                state = state,
                webSearchOffered = controller.webSearchOffered(model),
                onPhotos = {
                    controller.closeSheet()
                    try {
                        photoPicker.launch(
                            PickVisualMediaRequest.Builder()
                                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                .build(),
                        )
                    } catch (e: ActivityNotFoundException) {
                        documentPicker.launch(arrayOf("image/*"))
                    }
                },
                onCamera = {
                    val target = controller.cameraTarget()
                    if (target != null) {
                        cameraUri = target
                        try {
                            camera.launch(target)
                        } catch (e: ActivityNotFoundException) {
                            cameraUri = null
                            controller.onCameraUnavailable()
                        }
                    }
                },
                onFiles = {
                    controller.closeSheet()
                    try {
                        documentPicker.launch(arrayOf("*/*"))
                    } catch (e: ActivityNotFoundException) {
                        controller.onPickerUnavailable()
                    }
                },
                onRecordAudio = onRecordAudio,
                onKnowledge = { controller.openKnowledge() },
                onNotes = { controller.openNotes() },
                onChats = { controller.openChats() },
                onWebPage = { controller.openWebPage() },
                onWebSearch = { controller.toggleWebSearch() },
                onTools = { controller.openTools() },
                imageGenerationOffered = controller.imageGenerationOffered(model),
                codeInterpreterOffered = controller.codeInterpreterOffered(model),
                onImageGeneration = { controller.toggleImageGeneration() },
                onCodeInterpreter = { controller.toggleCodeInterpreter() },
            )
        }
        ComposerSheet.TOOLS -> ModalBottomSheet(onDismissRequest = controller::closeSheet, shape = BrandShapes.square) {
            SheetTitle(stringResource(R.string.composer_tools))
            if (state.toolsLoading && state.tools.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                }
            } else if (state.tools.isEmpty()) {
                Text(stringResource(R.string.composer_no_tools), modifier = Modifier.padding(16.dp))
            }
            LazyColumn {
                items(state.tools, key = { it.id }) { tool -> ToolRow(tool, selected = tool.id in state.toolIds, onToggle = { controller.toggleTool(tool.id) }) }
                item(key = "bottom-space") { Spacer(Modifier.height(16.dp)) }
            }
        }
        ComposerSheet.KNOWLEDGE -> ModalBottomSheet(onDismissRequest = controller::closeSheet, shape = BrandShapes.square) {
            SearchPickerContent(
                title = stringResource(R.string.composer_knowledge),
                searchHint = stringResource(R.string.composer_knowledge_search),
                emptyText = stringResource(R.string.composer_no_knowledge),
                results = state.knowledge,
                loading = state.knowledgeLoading,
                nameKey = "name",
                showDescription = true,
                icon = { Icon(Icons.AutoMirrored.Filled.List, contentDescription = null) },
                onSearch = controller::searchKnowledge,
                onPick = controller::attachKnowledge,
            )
        }
        ComposerSheet.NOTES -> ModalBottomSheet(onDismissRequest = controller::closeSheet, shape = BrandShapes.square) {
            SearchPickerContent(
                title = stringResource(R.string.composer_notes),
                searchHint = stringResource(R.string.composer_notes_search),
                emptyText = stringResource(R.string.composer_no_notes),
                results = state.notes,
                loading = state.notesLoading,
                nameKey = "title",
                showDescription = false,
                icon = { Icon(painterResource(R.drawable.ic_note), contentDescription = null) },
                onSearch = controller::searchNotes,
                onPick = controller::attachNote,
            )
        }
        ComposerSheet.CHATS -> ModalBottomSheet(onDismissRequest = controller::closeSheet, shape = BrandShapes.square) {
            SearchPickerContent(
                title = stringResource(R.string.composer_chats),
                searchHint = stringResource(R.string.composer_chats_search),
                emptyText = stringResource(R.string.composer_no_chats),
                results = state.chats,
                loading = state.chatsLoading,
                nameKey = "title",
                showDescription = false,
                icon = { Icon(painterResource(R.drawable.ic_chat), contentDescription = null) },
                onSearch = controller::searchChats,
                onPick = controller::attachChat,
            )
        }
        ComposerSheet.WEB_PAGE -> ModalBottomSheet(onDismissRequest = controller::closeSheet, shape = BrandShapes.square) {
            WebPageSheetContent(invalid = state.webPageInvalid, onAttach = controller::attachWebPages)
        }
        ComposerSheet.DETAILS -> {
            val attachment = state.attachments.find { it.itemId == state.detailsId }
            if (attachment != null) {
                ModalBottomSheet(onDismissRequest = controller::closeSheet, shape = BrandShapes.square) {
                    AttachmentDetailsContent(
                        attachment = attachment,
                        serverFullContext = state.serverFullContext,
                        onFullContext = { on -> controller.setFullContext(attachment.itemId, on) },
                    )
                }
            }
        }
        null -> Unit
    }
}

/**
 * Entries of the "+" menu sheet: photos, camera, files, audio recording, knowledge, notes,
 * earlier chats, web pages, web search and tools. Kept apart from the sheet and the pickers so
 * that screenshot tests can render it. Notes are left out when the server has them switched off.
 */
@Composable
internal fun ComposerMenu(
    state: ComposerUiState,
    webSearchOffered: Boolean,
    onPhotos: () -> Unit,
    onCamera: () -> Unit,
    onFiles: () -> Unit,
    onRecordAudio: () -> Unit,
    onKnowledge: () -> Unit,
    onNotes: () -> Unit,
    onChats: () -> Unit,
    onWebPage: () -> Unit,
    onWebSearch: () -> Unit,
    onTools: () -> Unit,
    imageGenerationOffered: Boolean = false,
    codeInterpreterOffered: Boolean = false,
    onImageGeneration: () -> Unit = {},
    onCodeInterpreter: () -> Unit = {},
) {
    // The menu can be taller than the sheet on small screens.
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        MenuItem(stringResource(R.string.composer_photos), R.drawable.ic_photo, onClick = onPhotos)
        MenuItem(stringResource(R.string.composer_camera), R.drawable.ic_camera, onClick = onCamera)
        MenuItem(stringResource(R.string.composer_files), R.drawable.ic_attach, onClick = onFiles)
        MenuItem(stringResource(R.string.composer_record_audio), R.drawable.ic_mic, onClick = onRecordAudio)
        ListItem(
            modifier = Modifier.clickable { onKnowledge() },
            leadingContent = { Icon(Icons.AutoMirrored.Filled.List, contentDescription = null) },
            headlineContent = { Text(stringResource(R.string.composer_knowledge)) },
        )
        if (state.serverNotes) {
            MenuItem(stringResource(R.string.composer_notes), R.drawable.ic_note, onClick = onNotes)
        }
        MenuItem(stringResource(R.string.composer_chats), R.drawable.ic_chat, onClick = onChats)
        MenuItem(stringResource(R.string.composer_web_page), R.drawable.ic_web, onClick = onWebPage)
        if (webSearchOffered) {
            ListItem(
                modifier = Modifier.clickable { onWebSearch() },
                leadingContent = { Icon(Icons.Filled.Search, contentDescription = null) },
                headlineContent = { Text(stringResource(R.string.composer_web_search)) },
                supportingContent = { Text(stringResource(R.string.composer_web_search_hint)) },
                trailingContent = { Switch(checked = state.webSearch, onCheckedChange = { onWebSearch() }) },
            )
        }
        if (imageGenerationOffered) {
            ListItem(
                modifier = Modifier.clickable { onImageGeneration() },
                leadingContent = { Icon(painterResource(R.drawable.ic_photo), contentDescription = null) },
                headlineContent = { Text(stringResource(R.string.composer_image_generation)) },
                supportingContent = { Text(stringResource(R.string.composer_image_generation_hint)) },
                trailingContent = { Switch(checked = state.imageGeneration, onCheckedChange = { onImageGeneration() }) },
            )
        }
        if (codeInterpreterOffered) {
            ListItem(
                modifier = Modifier.clickable { onCodeInterpreter() },
                leadingContent = { Icon(Icons.Filled.PlayArrow, contentDescription = null) },
                headlineContent = { Text(stringResource(R.string.composer_code_interpreter)) },
                supportingContent = { Text(stringResource(R.string.composer_code_interpreter_hint)) },
                trailingContent = { Switch(checked = state.codeInterpreter, onCheckedChange = { onCodeInterpreter() }) },
            )
        }
        if (state.tools.isNotEmpty()) {
            ListItem(
                modifier = Modifier.clickable { onTools() },
                leadingContent = { Icon(Icons.Filled.Build, contentDescription = null) },
                headlineContent = {
                    Text(
                        if (state.toolIds.isEmpty()) {
                            stringResource(R.string.composer_tools)
                        } else {
                            stringResource(R.string.composer_tools_count, state.toolIds.size)
                        },
                    )
                },
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun MenuItem(label: String, @DrawableRes icon: Int, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = { Icon(painterResource(icon), contentDescription = null) },
        headlineContent = { Text(label) },
    )
}

@Composable
private fun SheetTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun ToolRow(tool: ToolDto, selected: Boolean, onToggle: () -> Unit) {
    val description = tool.description
    ListItem(
        modifier = Modifier.clickable(onClick = onToggle),
        headlineContent = { Text(tool.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = if (description != null) {
            { Text(description, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        } else {
            null
        },
        trailingContent = { Switch(checked = selected, onCheckedChange = { onToggle() }) },
    )
}

/**
 * Search field and result list of a picker sheet (knowledge bases, notes, chats). The first
 * search runs when the sheet opens; typing searches again after a short pause.
 */
@Composable
private fun SearchPickerContent(
    title: String,
    searchHint: String,
    emptyText: String,
    results: List<JsonObject>,
    loading: Boolean,
    nameKey: String,
    showDescription: Boolean,
    icon: @Composable () -> Unit,
    onSearch: (String) -> Unit,
    onPick: (JsonObject) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(query) {
        if (query.isNotEmpty()) delay(SEARCH_DEBOUNCE_MS)
        onSearch(query)
    }
    SheetTitle(title)
    OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        singleLine = true,
        placeholder = { Text(searchHint) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = BrandShapes.square,
    )
    if (loading && results.isEmpty()) {
        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        }
    } else if (results.isEmpty()) {
        Text(emptyText, modifier = Modifier.padding(16.dp))
    }
    LazyColumn {
        items(results, key = { it.str("id") ?: it.hashCode().toString() }) { item ->
            PickerRow(
                name = item.str(nameKey)?.takeIf { it.isNotBlank() } ?: item.str("id").orEmpty(),
                description = if (showDescription) item.str("description")?.takeIf { it.isNotBlank() } else null,
                icon = icon,
                onClick = { onPick(item) },
            )
        }
        item(key = "bottom-space") { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun PickerRow(name: String, description: String?, icon: @Composable () -> Unit, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = icon,
        headlineContent = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = if (description != null) {
            { Text(description, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        } else {
            null
        },
    )
}

/** Address field for "attach web page": one address per line, the server fetches each page. */
@Composable
private fun WebPageSheetContent(invalid: Boolean, onAttach: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    SheetTitle(stringResource(R.string.composer_web_page))
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        placeholder = { Text(stringResource(R.string.composer_web_page_hint)) },
        minLines = 2,
        maxLines = 6,
        isError = invalid,
        supportingText = { Text(stringResource(if (invalid) R.string.composer_web_page_invalid else R.string.composer_web_page_note)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = BrandShapes.square,
    )
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.End) {
        Button(onClick = { onAttach(text) }, enabled = text.isNotBlank(), shape = BrandShapes.square) {
            Text(stringResource(R.string.composer_web_page_attach))
        }
    }
    Spacer(Modifier.height(16.dp))
}

/** Details of an attachment in the composer: kind and the "use entire document" switch. */
@Composable
private fun AttachmentDetailsContent(attachment: ComposerAttachment, serverFullContext: Boolean, onFullContext: (Boolean) -> Unit) {
    val kind = kindLabel(attachment.kind)
    SheetTitle(attachment.name.ifBlank { kind })
    Text(
        kind,
        style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
    // The admin can make the whole text the rule for every attachment; the switch then shows it.
    val checked = serverFullContext || attachment.fullContext
    ListItem(
        modifier = Modifier.clickable(enabled = !serverFullContext) { onFullContext(!attachment.fullContext) },
        headlineContent = { Text(stringResource(R.string.composer_full_context)) },
        supportingContent = {
            Text(
                stringResource(
                    when {
                        serverFullContext -> R.string.composer_full_context_forced
                        checked -> R.string.composer_full_context_on
                        else -> R.string.composer_full_context_off
                    },
                ),
            )
        },
        trailingContent = { Switch(checked = checked, onCheckedChange = onFullContext, enabled = !serverFullContext) },
    )
    Spacer(Modifier.height(16.dp))
}

/** Attachments of a sent user message: image thumbnails and name chips, like the web UI. */
@Composable
fun MessageAttachments(message: ChatMessage, modifier: Modifier = Modifier) {
    val files = remember(message.raw) { AttachmentPayload.filesOf(message).map { MessageFile(it) } }
    if (files.isEmpty()) return
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
        modifier = modifier.horizontalScroll(rememberScrollState()),
    ) {
        files.forEach { file ->
            if (file.isImage) {
                RemoteThumbnail(file, size = 96.dp)
            } else {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    shape = MaterialTheme.shapes.small,
                ) {
                    Column(Modifier.widthIn(max = 200.dp).padding(horizontal = 10.dp, vertical = 6.dp)) {
                        Text(
                            file.name.ifBlank { stringResource(R.string.attachment_file) },
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(kindLabel(file.kind), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteThumbnail(file: MessageFile, size: Dp) {
    // Previews and screenshot tests have no app container: they show inline (data:) images only.
    val inspection = LocalInspectionMode.current
    val container = if (inspection) null else LocalAppContainer.current
    val initial = remember(file.raw) { if (inspection) inlineThumbnail(file) else null }
    val bitmap by produceState(initialValue = initial, file.raw) {
        if (container != null) {
            value = withContext(Dispatchers.IO) { container.attachments.thumbnail(file)?.let { decodeThumbnail(it) } }
        }
    }
    val image = bitmap
    if (image != null) {
        Image(
            bitmap = image,
            contentDescription = file.name.ifBlank { null },
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size).clip(MaterialTheme.shapes.small),
        )
    } else {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.size(size),
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(6.dp)) {
                Text(
                    file.name.ifBlank { stringResource(R.string.attachment_image) },
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun BytesImage(bytes: ByteArray, size: Dp) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, bytes) {
        value = withContext(Dispatchers.IO) { decodeThumbnail(bytes) }
    }
    val image = bitmap
    if (image != null) {
        Image(
            bitmap = image,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size).clip(MaterialTheme.shapes.small),
        )
    } else {
        Spacer(Modifier.size(size))
    }
}

/** An image sent inline as a data: URL, decoded without the app container (previews only). */
private fun inlineThumbnail(file: MessageFile): ImageBitmap? {
    val url = file.url.orEmpty()
    if (!url.startsWith("data:image/")) return null
    val bytes = try {
        Base64.decode(url.substringAfter(','), Base64.DEFAULT)
    } catch (e: IllegalArgumentException) {
        return null
    }
    return decodeThumbnail(bytes)
}

/** Thumbnails are small JPEGs made by the app (at most a few hundred pixels). */
private fun decodeThumbnail(bytes: ByteArray): ImageBitmap? = try {
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
} catch (e: IllegalArgumentException) {
    null
} catch (e: OutOfMemoryError) {
    null
}

private const val MAX_PICKED = 10
private const val SEARCH_DEBOUNCE_MS = 300L
