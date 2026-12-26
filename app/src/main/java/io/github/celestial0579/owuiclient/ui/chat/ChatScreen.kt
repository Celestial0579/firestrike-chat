// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.chat

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import io.github.celestial0579.owuiclient.data.voice.SpeechText
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.celestial0579.owuiclient.R
import io.github.celestial0579.owuiclient.data.chat.BranchPosition
import io.github.celestial0579.owuiclient.data.chat.ChatMessage
import io.github.celestial0579.owuiclient.data.chat.MessageDetails
import io.github.celestial0579.owuiclient.data.chat.MessageFeedback
import io.github.celestial0579.owuiclient.data.chat.MessageSources
import io.github.celestial0579.owuiclient.data.dto.ModelDto
import io.github.celestial0579.owuiclient.ui.common.appViewModel
import io.github.celestial0579.owuiclient.ui.components.ErrorBanner
import io.github.celestial0579.owuiclient.ui.components.ModelAvatar
import io.github.celestial0579.owuiclient.ui.theme.BrandShapes

@Composable
fun ChatScreen(chatId: String?, startCall: Boolean, folderId: String?, onBack: () -> Unit) {
    val key = "chat-" + (chatId ?: "new") + (if (startCall) "-call" else "") + (folderId?.let { "-in-$it" } ?: "")
    val vm = appViewModel(key = key) { ChatViewModel(it, chatId, folderId) }
    val state by vm.state.collectAsStateWithLifecycle()
    val composer by vm.composer.state.collectAsStateWithLifecycle()
    val branches by vm.branches.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    // Server-managed chats: the live connection stays open while the chat is on screen.
    LifecycleStartEffect(vm) {
        vm.onVisible(true)
        onStopOrDispose { vm.onVisible(false) }
    }
    // Message sheets: sources (message id + number to open), rating comment, answer details.
    var sourcesSheet by remember { mutableStateOf<Pair<String, Int?>?>(null) }
    var rateSheet by remember { mutableStateOf<String?>(null) }
    var infoSheet by remember { mutableStateOf<String?>(null) }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.onMicPermission(it) }
    LaunchedEffect(state.micPermissionNeeded) {
        if (state.micPermissionNeeded) micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        vm.onNotificationPermissionAsked()
    }
    LaunchedEffect(state.notificationPermissionWanted) {
        if (state.notificationPermissionWanted) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                vm.onNotificationPermissionAsked()
            }
        }
    }
    // Started from the assistant gesture, tile, widget or shortcut: call mode right away (once).
    var callStarted by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(startCall) {
        if (startCall && !callStarted) {
            callStarted = true
            vm.startCall()
        }
    }

    // Newest message at the bottom (reverse layout keeps it anchored while it grows).
    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) listState.animateScrollToItem(0)
    }

    ChatContent(
        state = state,
        composer = composer,
        branches = branches,
        webSearchOffered = vm.composer.webSearchOffered(state.selectedModel),
        imageGenerationOffered = vm.composer.imageGenerationOffered(state.selectedModel),
        codeInterpreterOffered = vm.composer.codeInterpreterOffered(state.selectedModel),
        actions = vm,
        composerActions = vm.composer,
        listState = listState,
        onBack = onBack,
        onRated = { messageId -> rateSheet = messageId },
        onSources = { messageId, number -> sourcesSheet = messageId to number },
        onInfo = { messageId -> infoSheet = messageId },
    )

    ComposerSheets(composer, vm.composer, state.selectedModel, onRecordAudio = vm::startAudioRecording)
    sourcesSheet?.let { (messageId, number) ->
        val message = state.messages.find { it.id == messageId }
        val citations = message?.let { MessageSources.fromMessage(it.raw) }.orEmpty()
        if (citations.isNotEmpty()) {
            CitationSheet(citations = citations, selected = number, onDismiss = { sourcesSheet = null })
        }
    }
    rateSheet?.let { messageId ->
        val message = state.messages.find { it.id == messageId }
        if (message != null && MessageFeedback.rating(message.raw) != null) {
            RateCommentSheet(
                message = message,
                onSave = { reason, comment, detail ->
                    vm.saveRatingDetails(messageId, reason, comment, detail)
                    rateSheet = null
                },
                onDismiss = { rateSheet = null },
            )
        }
    }
    infoSheet?.let { messageId ->
        val message = state.messages.find { it.id == messageId }
        if (message != null) {
            val modelId = message.model.orEmpty()
            val name = message.modelName ?: state.models.find { it.id == modelId }?.displayName ?: modelId
            MessageInfoSheet(message = message, modelName = name, onDismiss = { infoSheet = null })
        }
    }

    state.interaction?.let { interaction ->
        InteractionDialog(interaction, onAnswer = { ok, text -> vm.answerInteraction(ok, text) })
    }

    if (state.showModelPicker) {
        ModelPickerSheet(
            models = state.models,
            selectedId = state.selectedModel?.id,
            onSelect = vm::selectModel,
            onDismiss = { vm.showModelPicker(false) },
        )
    }
}

/**
 * What the chat screen asks of its ViewModel. Implemented by [ChatViewModel]; the screenshot
 * tests pass a fake, because [ChatContent] must render without the app container.
 */
interface ChatActions {
    fun load()
    fun onInput(text: String)
    fun dismissError()
    fun showModelPicker(show: Boolean)
    fun startEdit(messageId: String)
    fun cancelEdit()
    fun stop()
    fun send()
    fun regenerate()
    fun showSibling(messageId: String, step: Int)
    fun continueResponse()
    fun rate(messageId: String, rating: Int)
    fun toggleReadAloud(messageId: String)
    fun startDictation(hold: Boolean)
    fun finishDictation(send: Boolean)
    fun cancelDictation()
    fun stopAudioRecording()
    fun cancelAudioRecording()
    fun startCall()
    fun endCall()
    fun callTap()
}

/**
 * The chat screen without its ViewModel: top bar, messages, composer chips, input bar and the
 * call overlay. Sheets and permission requests stay in [ChatScreen]; [onRated], [onSources] and
 * [onInfo] open them.
 */
@Composable
internal fun ChatContent(
    state: ChatUiState,
    composer: ComposerUiState,
    branches: Map<String, BranchPosition>,
    webSearchOffered: Boolean,
    actions: ChatActions,
    composerActions: ComposerActions,
    listState: LazyListState,
    onBack: () -> Unit,
    onRated: (messageId: String) -> Unit,
    onSources: (messageId: String, number: Int?) -> Unit,
    onInfo: (messageId: String) -> Unit,
    imageGenerationOffered: Boolean = false,
    codeInterpreterOffered: Boolean = false,
) {
    val context = LocalContext.current
    Box(Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                        }
                    },
                    title = {
                        Column {
                            Text(
                                state.title.ifBlank {
                                    state.folderName?.let { stringResource(R.string.chat_new_in_folder, it) }
                                        ?: stringResource(R.string.chat_new_title)
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.clickable(enabled = !state.streaming) { actions.showModelPicker(true) },
                            ) {
                                Text(
                                    state.selectedModel?.displayName ?: stringResource(R.string.chat_select_model),
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Icon(Icons.Filled.ArrowDropDown, contentDescription = stringResource(R.string.chat_select_model))
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = actions::startCall, enabled = !state.loading && state.call == null && !state.audioRecording) {
                            Icon(Icons.Filled.Call, contentDescription = stringResource(R.string.voice_call_start))
                        }
                    },
                )
            },
        ) { padding ->
            Column(
                Modifier
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .imePadding()
                    .fillMaxSize(),
            ) {
                if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                state.error?.let { ErrorBanner(it, onDismiss = actions::dismissError, onRetry = if (state.messages.isEmpty()) actions::load else null) }
                val messages = state.messages
                val lastUserId = messages.lastOrNull { it.isUser }?.id
                val lastId = messages.lastOrNull()?.id
                LazyColumn(
                    state = listState,
                    reverseLayout = true,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(messages.asReversed(), key = { it.id }) { message ->
                        if (message.isUser) {
                            UserMessage(
                                message,
                                canEdit = message.id == lastUserId && !state.streaming,
                                onEdit = { actions.startEdit(message.id) },
                                onCopy = { copyToClipboard(context, message.content) },
                                branch = branches[message.id],
                                branchEnabled = !state.streaming,
                                onSibling = { step -> actions.showSibling(message.id, step) },
                            )
                        } else {
                            AssistantMessage(
                                message,
                                models = state.models,
                                isLast = message.id == lastId,
                                // Also answers the server writes for another device (live updates).
                                streaming = (state.streaming && message.id == lastId) || message.id in state.remoteActive,
                                reading = state.readingId == message.id,
                                onCopy = { copyToClipboard(context, MessageDetails.answerText(message)) },
                                onRegenerate = actions::regenerate,
                                onReadAloud = { actions.toggleReadAloud(message.id) },
                                actions = MessageActions(
                                    branch = branches[message.id],
                                    busy = state.streaming,
                                    rating = state.ratingEnabled,
                                    onSibling = { step -> actions.showSibling(message.id, step) },
                                    onContinue = actions::continueResponse,
                                    onRate = { rating ->
                                        actions.rate(message.id, rating)
                                        onRated(message.id)
                                    },
                                    onSources = { number -> onSources(message.id, number) },
                                    onInfo = { onInfo(message.id) },
                                ),
                            )
                        }
                    }
                    if (messages.isEmpty() && !state.loading) {
                        item(key = "empty") {
                            Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                Text(stringResource(R.string.chat_empty_hint), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
                if (state.editingId != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    ) {
                        Text(
                            stringResource(R.string.chat_editing),
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = actions::cancelEdit, shape = BrandShapes.square) { Text(stringResource(R.string.action_cancel)) }
                    }
                }
                ComposerChips(
                    state = composer,
                    webSearchOffered = webSearchOffered,
                    onRemove = composerActions::remove,
                    onOpenDetails = composerActions::openDetails,
                    onWebSearchOff = composerActions::toggleWebSearch,
                    onOpenTools = composerActions::openTools,
                    imageGenerationOffered = imageGenerationOffered,
                    codeInterpreterOffered = codeInterpreterOffered,
                    onImageGenerationOff = composerActions::toggleImageGeneration,
                    onCodeInterpreterOff = composerActions::toggleCodeInterpreter,
                )
                InputBar(
                    text = state.input,
                    hasAttachments = composer.hasReady,
                    onPlus = composerActions::openMenu,
                    streaming = state.streaming,
                    enabled = !state.loading,
                    onText = actions::onInput,
                    onSend = actions::send,
                    onStop = actions::stop,
                    dictation = state.dictation,
                    level = state.micLevel,
                    onMicStart = { actions.startDictation(hold = false) },
                    onMicFinish = actions::finishDictation,
                    onMicCancel = actions::cancelDictation,
                    audioRecording = state.audioRecording,
                    audioSeconds = state.audioSeconds,
                    onAudioStop = actions::stopAudioRecording,
                    onAudioCancel = actions::cancelAudioRecording,
                )
            }
        }

        state.call?.let { call ->
            CallOverlay(
                call = call,
                level = state.micLevel,
                answer = state.messages.lastOrNull()?.takeIf { it.isAssistant }?.content.orEmpty(),
                onTap = actions::callTap,
                onEnd = actions::endCall,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UserMessage(
    message: ChatMessage,
    canEdit: Boolean,
    onEdit: () -> Unit,
    onCopy: () -> Unit,
    branch: BranchPosition?,
    branchEnabled: Boolean,
    onSibling: (Int) -> Unit,
) {
    Column(horizontalAlignment = Alignment.End, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        MessageAttachments(message, Modifier.padding(bottom = 4.dp))
        if (message.content.isNotEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.widthIn(max = 560.dp),
            ) {
                SelectionContainer {
                    Text(message.content, modifier = Modifier.padding(12.dp))
                }
            }
        }
        // Wraps instead of clipping at large font scales.
        FlowRow(horizontalArrangement = Arrangement.End) {
            if (branch != null) {
                BranchNav(branch, onPrevious = { onSibling(-1) }, onNext = { onSibling(1) }, enabled = branchEnabled)
            }
            TextButton(onClick = onCopy, shape = BrandShapes.square) { Text(stringResource(R.string.action_copy)) }
            if (canEdit) TextButton(onClick = onEdit, shape = BrandShapes.square) { Text(stringResource(R.string.action_edit)) }
        }
    }
}

/** Per-answer actions and navigation (sources, rating, alternatives, continue, details). */
private class MessageActions(
    val branch: BranchPosition?,
    val busy: Boolean,
    /** The server allows message ratings. */
    val rating: Boolean,
    val onSibling: (Int) -> Unit,
    val onContinue: () -> Unit,
    val onRate: (Int) -> Unit,
    val onSources: (Int?) -> Unit,
    val onInfo: () -> Unit,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AssistantMessage(
    message: ChatMessage,
    models: List<ModelDto>,
    isLast: Boolean,
    streaming: Boolean,
    reading: Boolean,
    onCopy: () -> Unit,
    onRegenerate: () -> Unit,
    onReadAloud: () -> Unit,
    actions: MessageActions,
) {
    val modelId = message.model.orEmpty()
    val name = message.modelName ?: models.find { it.id == modelId }?.displayName ?: modelId
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ModelAvatar(modelId = modelId, name = name, size = 24.dp)
            Spacer(Modifier.width(8.dp))
            Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (streaming) {
                Spacer(Modifier.width(8.dp))
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
            }
        }
        // Keyed by identity: every change of a message creates a new raw object, and a deep
        // equals over large stored messages on every streamed chunk would be wasted work.
        val rawKey = System.identityHashCode(message.raw)
        val statusLines = remember(rawKey) { MessageDetails.statusLines(message.raw) }
        StatusLines(statusLines)
        val blocks = remember(rawKey, message.content) { MessageDetails.blocks(message) }
        val citations = remember(rawKey) { MessageSources.fromMessage(message.raw) }
        val citationNumbers = remember(citations) { citations.map { it.number }.toSet() }
        AnswerBlocks(blocks, citationNumbers, onCitation = { number -> actions.onSources(number) })
        val images = remember(rawKey) { MessageDetails.imageUrls(message.raw) }
        images.forEach { url -> AnswerImage(url = url, alt = "", modifier = Modifier.padding(top = 4.dp)) }
        CitationChips(citations, onOpen = { number -> actions.onSources(number) })
        message.error?.let { err ->
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.padding(top = 4.dp),
            ) {
                Text(err.take(500), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(8.dp))
            }
        }
        if (!streaming) {
            // Wraps into a second line when the actions do not fit (narrow screen, long labels,
            // large font scale), so every action stays visible and reachable.
            FlowRow(modifier = Modifier.fillMaxWidth()) {
                val branch = actions.branch
                if (branch != null) {
                    BranchNav(branch, onPrevious = { actions.onSibling(-1) }, onNext = { actions.onSibling(1) }, enabled = !actions.busy)
                }
                if (message.content.isNotEmpty()) TextButton(onClick = onCopy, shape = BrandShapes.square) { Text(stringResource(R.string.action_copy)) }
                if (message.content.isNotEmpty()) {
                    TextButton(onClick = onReadAloud, shape = BrandShapes.square) {
                        Text(stringResource(if (reading) R.string.voice_read_stop else R.string.voice_read_aloud))
                    }
                }
                if (isLast) TextButton(onClick = onRegenerate, shape = BrandShapes.square) { Text(stringResource(R.string.action_regenerate)) }
                if (isLast && message.content.isNotBlank()) {
                    TextButton(onClick = actions.onContinue, enabled = !actions.busy, shape = BrandShapes.square) { Text(stringResource(R.string.msg_continue)) }
                }
                if (message.done && actions.rating) {
                    RatingButtons(rating = MessageFeedback.rating(message.raw), enabled = !actions.busy, onRate = actions.onRate)
                }
                if (hasUsage(message)) InfoButton(onClick = actions.onInfo)
            }
        }
    }
}

/**
 * Bottom bar: microphone, then the text field, the recording meter or the "recognizing" note.
 * While an audio attachment is recorded, the recording bar (length, level, cancel, stop) takes
 * the place of the text field.
 */
@Composable
private fun InputBar(
    text: String,
    hasAttachments: Boolean,
    onPlus: () -> Unit,
    streaming: Boolean,
    enabled: Boolean,
    onText: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    dictation: Dictation,
    level: Float,
    onMicStart: () -> Unit,
    onMicFinish: (send: Boolean) -> Unit,
    onMicCancel: () -> Unit,
    audioRecording: Boolean,
    audioSeconds: Int,
    onAudioStop: () -> Unit,
    onAudioCancel: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.Bottom,
        modifier = Modifier.fillMaxWidth().padding(8.dp),
    ) {
        ComposerPlusButton(enabled = enabled && !streaming && dictation == Dictation.IDLE && !audioRecording, onClick = onPlus)
        // Always the same composable instance, so that push-to-talk survives the state change.
        MicButton(
            enabled = enabled && !streaming && !audioRecording,
            dictation = dictation,
            onStart = onMicStart,
            onFinish = onMicFinish,
            onCancel = onMicCancel,
        )
        Spacer(Modifier.width(8.dp))
        when {
            audioRecording -> AudioRecordingBar(
                seconds = audioSeconds,
                level = level,
                onStop = onAudioStop,
                onCancel = onAudioCancel,
                modifier = Modifier.weight(1f),
            )
            dictation == Dictation.IDLE -> {
                OutlinedTextField(
                    value = text,
                    onValueChange = onText,
                    placeholder = { Text(stringResource(R.string.chat_input_hint)) },
                    maxLines = 6,
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                    shape = BrandShapes.square,
                )
                Spacer(Modifier.width(8.dp))
                if (streaming) {
                    FilledIconButton(onClick = onStop, shape = BrandShapes.square) {
                        // Stop symbol: a filled square (no extra icon dependency needed).
                        Box(
                            Modifier
                                .size(14.dp)
                                .background(MaterialTheme.colorScheme.onPrimary, RectangleShape),
                        )
                    }
                } else {
                    FilledIconButton(onClick = onSend, enabled = enabled && (text.isNotBlank() || hasAttachments), shape = BrandShapes.square) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.action_send))
                    }
                }
            }
            dictation == Dictation.RECORDING -> {
                Column(Modifier.weight(1f).height(48.dp), verticalArrangement = Arrangement.Center) {
                    Text(stringResource(R.string.voice_recording), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                    Spacer(Modifier.height(6.dp))
                    LevelBar(level)
                }
                IconButton(onClick = onMicCancel) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.voice_discard))
                }
                FilledIconButton(onClick = { onMicFinish(false) }, shape = BrandShapes.square) {
                    Icon(Icons.Filled.Check, contentDescription = stringResource(R.string.voice_done))
                }
            }
            else -> Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f).height(48.dp),
            ) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.voice_transcribing), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** Recording bar of an audio attachment: length so far, microphone level, cancel and stop. */
@Composable
private fun AudioRecordingBar(seconds: Int, level: Float, onStop: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val stopLabel = stringResource(R.string.audio_recording_stop)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        Column(Modifier.weight(1f).height(48.dp), verticalArrangement = Arrangement.Center) {
            Text(
                stringResource(R.string.audio_recording, seconds / 60, seconds % 60),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            LevelBar(level)
        }
        IconButton(onClick = onCancel) {
            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.voice_discard))
        }
        FilledIconButton(
            onClick = onStop,
            shape = BrandShapes.square,
            modifier = Modifier.semantics { contentDescription = stopLabel },
        ) {
            Box(
                Modifier
                    .size(14.dp)
                    .background(MaterialTheme.colorScheme.onPrimary, RectangleShape),
            )
        }
    }
}

@Composable
private fun ModelPickerSheet(
    models: List<ModelDto>,
    selectedId: String?,
    onSelect: (ModelDto) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, shape = BrandShapes.square) {
        Text(
            stringResource(R.string.chat_select_model),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        if (models.isEmpty()) {
            Text(stringResource(R.string.chat_no_models), modifier = Modifier.padding(16.dp))
        }
        LazyColumn {
            items(models, key = { it.id }) { model ->
                val description = model.description
                ListItem(
                    modifier = Modifier.clickable { onSelect(model) },
                    leadingContent = { ModelAvatar(modelId = model.id, name = model.displayName, size = 36.dp) },
                    headlineContent = { Text(model.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = if (description != null) {
                        { Text(description, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    } else {
                        null
                    },
                    trailingContent = if (model.id == selectedId) {
                        { Icon(Icons.Filled.Check, contentDescription = null) }
                    } else {
                        null
                    },
                )
            }
            item(key = "bottom-space") { Spacer(Modifier.padding(16.dp)) }
        }
    }
}

/**
 * Microphone: tap = start dictation (tap again or "done" to stop), hold = push-to-talk
 * (release sends the message).
 */
@Composable
private fun MicButton(
    enabled: Boolean,
    dictation: Dictation,
    onStart: () -> Unit,
    onFinish: (send: Boolean) -> Unit,
    onCancel: () -> Unit,
) {
    val current by rememberUpdatedState(dictation)
    val start by rememberUpdatedState(onStart)
    val finish by rememberUpdatedState(onFinish)
    val cancel by rememberUpdatedState(onCancel)
    val label = stringResource(R.string.voice_mic)
    val color = if (dictation == Dictation.RECORDING) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondaryContainer
    Surface(
        color = if (enabled) color else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (dictation == Dictation.RECORDING) MaterialTheme.colorScheme.onTertiary else MaterialTheme.colorScheme.onSecondaryContainer,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier
            .size(48.dp)
            .semantics {
                contentDescription = label
                role = Role.Button
                onClick {
                    if (current == Dictation.RECORDING) finish(false) else start()
                    true
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(onPress = {
                    when (current) {
                        Dictation.RECORDING -> if (tryAwaitRelease()) finish(false)
                        Dictation.IDLE -> {
                            val pressedAt = System.currentTimeMillis()
                            start()
                            val released = tryAwaitRelease()
                            if (System.currentTimeMillis() - pressedAt >= HOLD_TO_TALK_MS) {
                                if (released) finish(true) else cancel()
                            }
                            // A short tap keeps recording until the next tap.
                        }
                        Dictation.TRANSCRIBING -> Unit
                    }
                })
            },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_mic), contentDescription = null)
        }
    }
}

@Composable
private fun LevelBar(level: Float, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(6.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(level.coerceIn(0.02f, 1f))
                .background(MaterialTheme.colorScheme.tertiary),
        )
    }
}

/** Hands-free call mode: listen, answer, speak, listen again. Tap anywhere to steer it. */
@Composable
private fun CallOverlay(call: CallState, level: Float, answer: String, onTap: () -> Unit, onEnd: () -> Unit) {
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    BackHandler(onBack = onEnd)
    val status = when (call.phase) {
        CallPhase.LISTENING -> R.string.voice_call_listening
        CallPhase.TRANSCRIBING -> R.string.voice_transcribing
        CallPhase.THINKING -> R.string.voice_call_thinking
        CallPhase.SPEAKING -> R.string.voice_call_speaking
        CallPhase.PAUSED -> R.string.voice_call_paused
    }
    val hint = when (call.phase) {
        CallPhase.LISTENING -> R.string.voice_call_hint_listening
        CallPhase.THINKING, CallPhase.SPEAKING -> R.string.voice_call_hint_interrupt
        CallPhase.PAUSED -> R.string.voice_call_hint_paused
        CallPhase.TRANSCRIBING -> null
    }
    val spoken = remember(answer) { SpeechText.clean(answer).takeLast(ANSWER_PREVIEW_CHARS) }
    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures(onTap = { onTap() }) },
    ) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Spacer(Modifier.weight(1f))
            Text(stringResource(R.string.voice_call_title), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(stringResource(status), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            if (call.phase == CallPhase.LISTENING) LevelBar(level, Modifier.widthIn(max = 280.dp))
            if (call.phase == CallPhase.TRANSCRIBING || call.phase == CallPhase.THINKING) {
                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
            }
            call.heard?.let {
                Text(
                    stringResource(R.string.voice_call_you_said, it),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (spoken.isNotBlank() && (call.phase == CallPhase.THINKING || call.phase == CallPhase.SPEAKING)) {
                Text(spoken, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, maxLines = 8, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.weight(1f))
            hint?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center) }
            Button(onClick = onEnd, modifier = Modifier.fillMaxWidth().widthIn(max = 360.dp), shape = BrandShapes.square) {
                Text(stringResource(R.string.voice_call_end))
            }
        }
    }
}

private const val HOLD_TO_TALK_MS = 450L
private const val ANSWER_PREVIEW_CHARS = 600

/**
 * A question of the server while it answers (server-managed mode): approve a tool call or
 * another action, or enter a text. Dismissing counts as "no".
 */
@Composable
private fun InteractionDialog(interaction: LiveInteraction, onAnswer: (confirmed: Boolean, text: String) -> Unit) {
    var text by rememberSaveable(interaction) { mutableStateOf(interaction.value) }
    val tool = interaction.toolName
    val title = interaction.title ?: when {
        tool != null -> stringResource(R.string.live_tool_approval_title)
        interaction.input -> stringResource(R.string.live_input_title)
        else -> stringResource(R.string.live_confirm_title)
    }
    AlertDialog(
        onDismissRequest = { onAnswer(false, "") },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val message = interaction.message ?: tool?.let { stringResource(R.string.live_tool_approval_text, it) }
                if (message != null) {
                    Text(message, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()))
                }
                if (interaction.input) {
                    val hint = interaction.placeholder
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        placeholder = if (hint != null) {
                            { Text(hint) }
                        } else {
                            null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = BrandShapes.square,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onAnswer(true, text) }, shape = BrandShapes.square) {
                Text(stringResource(if (interaction.input) R.string.live_input_submit else R.string.live_confirm_allow))
            }
        },
        dismissButton = {
            TextButton(onClick = { onAnswer(false, "") }, shape = BrandShapes.square) {
                Text(stringResource(if (interaction.input) R.string.action_cancel else R.string.live_confirm_deny))
            }
        },
        shape = BrandShapes.square,
    )
}
