// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.chat

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.celestial0579.owuiclient.AppContainer
import io.github.celestial0579.owuiclient.R
import io.github.celestial0579.owuiclient.data.api.ApiException
import io.github.celestial0579.owuiclient.data.chat.AttachmentPayload
import io.github.celestial0579.owuiclient.data.api.arr
import io.github.celestial0579.owuiclient.data.api.obj
import io.github.celestial0579.owuiclient.data.api.str
import io.github.celestial0579.owuiclient.data.api.stringOrNull
import io.github.celestial0579.owuiclient.data.chat.AnswerOutput
import io.github.celestial0579.owuiclient.data.chat.BranchPosition
import io.github.celestial0579.owuiclient.data.chat.ChatBranches
import io.github.celestial0579.owuiclient.data.chat.ChatMessage
import io.github.celestial0579.owuiclient.data.chat.ChatPayload
import io.github.celestial0579.owuiclient.data.chat.ChatTree
import io.github.celestial0579.owuiclient.data.chat.FolderContext
import io.github.celestial0579.owuiclient.data.chat.ComposerOptions
import io.github.celestial0579.owuiclient.data.chat.LiveMessage
import io.github.celestial0579.owuiclient.data.chat.LivePayload
import io.github.celestial0579.owuiclient.data.chat.MessageDetails
import io.github.celestial0579.owuiclient.data.chat.MessageFeedback
import io.github.celestial0579.owuiclient.data.dto.ModelDto
import io.github.celestial0579.owuiclient.data.socket.ChatSocketEvent
import io.github.celestial0579.owuiclient.data.sse.ChatStreamEvent
import io.github.celestial0579.owuiclient.data.voice.SearchCue
import io.github.celestial0579.owuiclient.data.voice.ChatByName
import io.github.celestial0579.owuiclient.data.voice.LastChat
import io.github.celestial0579.owuiclient.data.voice.TimerRequest
import io.github.celestial0579.owuiclient.data.voice.VoiceNote
import io.github.celestial0579.owuiclient.data.voice.VoiceCommand
import io.github.celestial0579.owuiclient.data.voice.VoiceCommands
import io.github.celestial0579.owuiclient.data.voice.VoiceSpeed
import io.github.celestial0579.owuiclient.data.voice.SentenceChunker
import io.github.celestial0579.owuiclient.data.voice.SpokenPrefix
import io.github.celestial0579.owuiclient.data.voice.SilenceDetector
import io.github.celestial0579.owuiclient.data.voice.SpeechQueue
import io.github.celestial0579.owuiclient.data.voice.Speaker
import io.github.celestial0579.owuiclient.data.voice.SplitMode
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import io.github.celestial0579.owuiclient.ui.common.UiError
import io.github.celestial0579.owuiclient.ui.common.toUiError
import io.github.celestial0579.owuiclient.system.CueTone
import io.github.celestial0579.owuiclient.system.LaunchRequest
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

data class ChatUiState(
    val chatId: String? = null,
    val title: String = "",
    /** Name of the folder a new chat starts in (shown until the chat has a title). */
    val folderName: String? = null,
    val messages: List<ChatMessage> = emptyList(),
    val models: List<ModelDto> = emptyList(),
    val selectedModel: ModelDto? = null,
    val input: String = "",
    val editingId: String? = null,
    val loading: Boolean = false,
    val streaming: Boolean = false,
    val error: UiError? = null,
    val showModelPicker: Boolean = false,
    // ---- voice (stage 2)
    val dictation: Dictation = Dictation.IDLE,
    /** Microphone level 0..1 while recording (dictation or call). */
    val micLevel: Float = 0f,
    /** Non-null while hands-free call mode is on. */
    val call: CallState? = null,
    /** Message currently read aloud (read-aloud button), or null. */
    val readingId: String? = null,
    /** An audio attachment is being recorded ("Record audio" in the "+" menu). */
    val audioRecording: Boolean = false,
    /** Length of that recording so far, in seconds. */
    val audioSeconds: Int = 0,
    /** The UI must ask for the microphone permission (then call [ChatViewModel.onMicPermission]). */
    val micPermissionNeeded: Boolean = false,
    /** The UI should ask once for the notification permission (Android 13+). */
    val notificationPermissionWanted: Boolean = false,
    // ---- server-managed chats
    /** The server's "Message rating" switch (`features.enable_message_rating`); off hides the thumbs. */
    val ratingEnabled: Boolean = true,
    /** Answers of this chat the server is writing for another device or session (live updates). */
    val remoteActive: Set<String> = emptySet(),
    /** A question of the server while it answers (tool approval, confirmation, input). */
    val interaction: LiveInteraction? = null,
) {
    override fun toString(): String = "ChatUiState(chatId=$chatId, messages=${messages.size}, streaming=$streaming)"
}

enum class Dictation { IDLE, RECORDING, TRANSCRIBING }

/**
 * A question the server asks while answering in server-managed mode (`confirmation`, for example
 * a tool approval, or `input`); answered with [ChatViewModel.answerInteraction].
 */
data class LiveInteraction(
    /** Text input (`input`) instead of a yes/no question. */
    val input: Boolean,
    val title: String?,
    val message: String?,
    /** Tool that waits for approval, if the question is about a tool call. */
    val toolName: String?,
    val placeholder: String?,
    val value: String,
) {
    override fun toString(): String = "LiveInteraction(input=$input)"
}

/** Call mode (also while the answer is spoken), dictation or an audio recording needs the microphone. */
private fun ChatUiState.usesMicrophone(): Boolean =
    (call != null && call.phase != CallPhase.PAUSED) || dictation == Dictation.RECORDING || audioRecording

enum class CallPhase { LISTENING, TRANSCRIBING, THINKING, SPEAKING, PAUSED }

data class CallState(val phase: CallPhase, val heard: String? = null)

/**
 * Chat screen logic. Answers are streamed in direct mode and the chat is then saved to the
 * server (`/api/v1/chats/new` or `/api/v1/chats/{id}`) with the same history structure the web
 * UI uses, so it appears there identically.
 */
class ChatViewModel(
    private val c: AppContainer,
    initialChatId: String?,
    initialFolderId: String? = null,
) : ViewModel(), ChatActions {

    private val _state = MutableStateFlow(ChatUiState(chatId = initialChatId))
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    /** "+" menu of the input bar: attachments, web search, tools, knowledge bases. */
    val composer = ComposerController(
        c = c,
        scope = viewModelScope,
        selectedModel = { _state.value.selectedModel },
        currentChatId = { _state.value.chatId },
        onError = { error -> _state.update { it.copy(error = error) } },
    )
    private val _branches = MutableStateFlow<Map<String, BranchPosition>>(emptyMap())

    /** Messages of the visible branch that have alternatives ("< 2/3 >"), by message id. */
    val branches: StateFlow<Map<String, BranchPosition>> = _branches.asStateFlow()

    /** Serializes saves started by message actions (branch switch, rating). */
    private val persistMutex = Mutex()

    private var tree = ChatTree()
    private var chatId: String? = initialChatId

    /**
     * Folder of the chat: a new chat is created in it, and every answer carries it so that the
     * server applies the folder's system prompt and knowledge (see [FolderContext]).
     */
    private var folderId: String? = if (initialChatId == null) initialFolderId else null
    private var streamJob: Job? = null

    /** Stop was pressed for the running answer (server-managed: stop it on the server too). */
    private var stopRequested = false

    // ---- server-managed chats
    /** The own answer being written on the server; its events are routed to [LiveTurn.inbox]. */
    private class LiveTurn(val assistantId: String, var chatId: String?) {
        val inbox = Channel<ChatSocketEvent>(Channel.UNLIMITED)
    }

    private var liveTurn: LiveTurn? = null

    /** Holds the live connection while the chat screen is visible. */
    private val visibleLease = Any()
    private var reloadJob: Job? = null
    private var interactionAck: ((JsonElement) -> Unit)? = null

    // ---- voice
    private val speech = SpeechQueue(
        scope = viewModelScope,
        synthesizer = { text -> c.voice.synthesize(text, c.settings.current.ttsVoice) },
        speaker = object : Speaker {
            override suspend fun play(clip: File) = c.audioPlayer.play(clip)

            override suspend fun speakOnDevice(text: String) {
                c.deviceTts.speak(text)
            }

            override fun onStart() = c.audioPlayer.acquireFocus()

            override fun onIdle() = c.audioPlayer.releaseFocus()
        },
    )
    private var levelJob: Job? = null
    private var dictationJob: Job? = null
    private var callJob: Job? = null
    private val callListenDone = AtomicBoolean(false)

    /** What to do once the microphone permission has been granted. */
    private enum class MicIntent { DICTATION, PUSH_TO_TALK, CALL, AUDIO_ATTACHMENT }

    /** When the audio attachment recording started ([SystemClock.elapsedRealtime]). */
    private var audioStartedAt = 0L

    private var micIntent: MicIntent? = null

    /** Dictation waits for the wake word service to release the microphone. */
    private var dictationStarting = false

    init {
        load()
        // Default tools of the chat's model are preselected (and swapped when the model changes).
        viewModelScope.launch {
            _state.map { it.selectedModel }.distinctUntilChanged { a, b -> a?.id == b?.id }.collect { composer.onModel(it) }
        }
        // Server-managed chats: events of this chat (own answers, other devices, questions).
        viewModelScope.launch { c.live.events.collect { onLiveEvent(it) } }
        viewModelScope.launch {
            c.audioPlayer.interrupted.collect { lost ->
                val phase = _state.value.call?.phase
                if (lost && (phase == CallPhase.THINKING || phase == CallPhase.SPEAKING)) onAudioInterrupted()
            }
        }
        viewModelScope.launch {
            val rating = c.attachments.config().features?.enableMessageRating != false
            _state.update { it.copy(ratingEnabled = rating) }
        }
        // The on-device wake word pauses while call mode or dictation is on, and listens again after.
        viewModelScope.launch {
            _state.map { it.usesMicrophone() }.distinctUntilChanged().collect { busy ->
                c.wakeWord.voiceSession(this@ChatViewModel, busy)
            }
        }
        // Bluetooth/wired headset button: taken only while voice mode or dictation is on.
        viewModelScope.launch {
            _state.map { it.wantsHeadsetButton() }.distinctUntilChanged().collect { wanted ->
                if (wanted) c.headset.attach(this@ChatViewModel) { onHeadsetButton() } else c.headset.detach(this@ChatViewModel)
            }
        }
        // A reply from the notification (for example Android Auto) changed this chat on the server.
        viewModelScope.launch {
            c.chatUpdates.changed.collect { id ->
                val s = _state.value
                if (id == chatId && !s.streaming && s.call == null && s.dictation == Dictation.IDLE) load()
            }
        }
        viewModelScope.launch {
            speech.speaking.collect { speaking ->
                _state.update { s ->
                    val call = s.call
                    s.copy(
                        // Only cleared when speech really ended (the flow is conflated).
                        readingId = if (speaking || speech.speaking.value) s.readingId else null,
                        call = if (call != null && speaking && call.phase == CallPhase.THINKING) call.copy(phase = CallPhase.SPEAKING) else call,
                    )
                }
            }
        }
    }

    override fun load() {
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                val models = c.chats.models()
                var chatModels = emptyList<String>()
                var title = ""
                val id = chatId
                if (id != null) {
                    val loaded = c.chats.loadChat(id)
                    tree = loaded.tree
                    title = loaded.title
                    chatModels = loaded.models
                    folderId = loaded.folderId
                } else {
                    folderId?.let { fid -> loadFolderName(fid) }
                }
                val selected = chatModels.firstNotNullOfOrNull { mid -> models.find { it.id == mid } }
                    ?: c.settings.current.lastModelId?.let { mid -> models.find { it.id == mid } }
                    ?: models.firstOrNull()
                _state.update {
                    it.copy(
                        loading = false,
                        models = models,
                        selectedModel = it.selectedModel ?: selected,
                        title = title,
                        messages = visible(),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.toUiError()) }
            }
        }
    }

    /** The folder name for the title of a new chat; the chat works without it. */
    private fun loadFolderName(folderId: String) {
        viewModelScope.launch {
            try {
                val name = c.folders.folderDetails(folderId).name
                if (name.isNotBlank()) _state.update { it.copy(folderName = name) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Only the title placeholder is missing.
            }
        }
    }

    override fun onInput(text: String) = _state.update { it.copy(input = text) }

    override fun dismissError() = _state.update { it.copy(error = null) }

    override fun showModelPicker(show: Boolean) = _state.update { it.copy(showModelPicker = show) }

    fun selectModel(model: ModelDto) {
        _state.update { it.copy(selectedModel = model, showModelPicker = false) }
        viewModelScope.launch { c.settings.setLastModel(model.id) }
    }

    override fun startEdit(messageId: String) {
        val m = tree.messages[messageId] ?: return
        if (!m.isUser || _state.value.streaming) return
        _state.update { it.copy(editingId = messageId, input = m.content) }
    }

    override fun cancelEdit() = _state.update { it.copy(editingId = null, input = "") }

    override fun stop() {
        if (_state.value.streaming) stopRequested = true
        streamJob?.cancel()
    }

    override fun send() = sendText(_state.value.input, voice = false, fromInput = true)

    /** [fromInput]: the text comes from the input field (clears it, honours editing). */
    private fun sendText(raw: String, voice: Boolean, fromInput: Boolean) {
        val s = _state.value
        val editingId = if (fromInput) s.editingId else null
        val text = raw.trim()
        val pending = if (fromInput) composer.state.value else null
        // An edit keeps the attachments of the edited message, like the web UI.
        val editedFiles = editingId?.let { id -> tree.messages[id]?.let { AttachmentPayload.filesOf(it) } }.orEmpty()
        val hasFiles = editedFiles.isNotEmpty() || pending?.hasReady == true
        if ((text.isEmpty() && !hasFiles) || s.streaming || s.loading) return
        if (pending != null && pending.blocksSend) {
            _state.update { it.copy(error = UiError(R.string.error_attachment_busy)) }
            return
        }
        val model = s.selectedModel ?: run {
            _state.update { it.copy(error = UiError(R.string.chat_no_model)) }
            return
        }
        val newFiles: List<JsonObject> = if (fromInput) composer.takeReadyFiles() else emptyList()
        val files: List<JsonObject> = (editedFiles + newFiles).distinct()
        // Editing creates a sibling of the edited message (a new branch), like the web UI.
        val parentId = editingId?.let { tree.messages[it]?.parentId } ?: if (editingId != null) null else tree.currentId
        val user = ChatMessage(
            id = UUID.randomUUID().toString(),
            parentId = parentId,
            childrenIds = emptyList(),
            role = "user",
            content = text,
            model = model.id,
            timestamp = nowSeconds(),
            raw = AttachmentPayload.withFiles(JsonObject(emptyMap()), files),
        )
        tree = tree.add(user)
        _state.update { if (fromInput) it.copy(input = "", editingId = null) else it }
        askForNotificationsOnce()
        generate(user.id, model, voice)
    }

    /** New answer for the last user message (sibling of the current answer). */
    override fun regenerate() {
        val s = _state.value
        if (s.streaming) return
        val model = s.selectedModel ?: return
        val last = tree.branch().lastOrNull() ?: return
        val userId = if (last.isAssistant) last.parentId else last.id
        if (userId == null) return
        generate(userId, model, voice = _state.value.call != null)
    }

    private fun generate(userId: String, model: ModelDto, voice: Boolean) {
        val assistant = ChatMessage(
            id = UUID.randomUUID().toString(),
            parentId = userId,
            childrenIds = emptyList(),
            role = "assistant",
            content = "",
            model = model.id,
            modelName = model.displayName,
            timestamp = nowSeconds(),
            done = false,
        )
        tree = tree.add(assistant)
        val options = composer.options(model, voice)
        stopRequested = false
        _state.update { it.copy(streaming = true, error = null, messages = visible()) }

        // Read the answer aloud while it is written: in call mode, or when switched on.
        val speak = voice || c.settings.current.readAloud
        if (speak) speech.stop()

        c.appState.replyStarted()
        var replyCounted = true
        val replyDone = {
            if (replyCounted) {
                replyCounted = false
                c.appState.replyFinished()
            }
        }
        viewModelScope.launch {
            try {
                generateBody(assistant, model, userId, options, continuing = false, voice, speak, replyDone)
            } finally {
                replyDone()
            }
        }
    }

    /**
     * Writes the answer [assistant] to the messages up to [upToId]: server-managed when the live
     * connection is available (see [generateLive]), otherwise in direct mode ([generateDirect]).
     */
    private suspend fun generateBody(
        assistant: ChatMessage,
        model: ModelDto,
        upToId: String,
        options: ComposerOptions,
        continuing: Boolean,
        voice: Boolean,
        speak: Boolean,
        replyDone: () -> Unit,
    ) {
        val user = assistant.parentId?.let { tree.messages[it] }?.takeIf { it.isUser }
        val lease = Any()
        val sessionId = if (user != null) liveSession(lease) else null
        if (stopRequested) {
            // Stopped while the live connection was being opened: nothing was sent.
            if (sessionId != null) c.live.release(lease)
            replyDone()
            withContext(NonCancellable) {
                tree = tree.update(assistant.id) { it.copy(done = true) }
                _state.update { it.copy(streaming = false, messages = visible()) }
                withTimeoutOrNull(SAVE_TIMEOUT_MS) { save(model) }
            }
            return
        }
        if (sessionId != null && user != null) {
            try {
                generateLive(assistant, user, model, upToId, options, continuing, voice, speak, replyDone, sessionId)
            } finally {
                c.live.release(lease)
            }
            return
        }
        // Image generation and the code interpreter run only in server-managed mode.
        val direct = options.copy(imageGeneration = false, codeInterpreter = false)
        generateDirect(
            assistant,
            model,
            AttachmentPayload.completionMessages(tree, upToId),
            AttachmentPayload.requestExtras(tree, upToId, direct),
            voice,
            speak,
            replyDone,
        )
    }

    /** Live session id, or null for direct mode (switched off, not offered, no connection). */
    private suspend fun liveSession(lease: Any): String? = try {
        c.live.session(lease)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private suspend fun generateDirect(
        assistant: ChatMessage,
        model: ModelDto,
        history: List<JsonObject>,
        extras: JsonObject,
        voice: Boolean,
        speak: Boolean,
        replyDone: () -> Unit,
    ): Unit = coroutineScope {
        val chunker = if (speak) SentenceChunker(splitMode()) else null
        val cue = newSearchCue(voice)
        val cueJob = cue?.let { watchSilence(it) }
        // Collects text and reasoning; for "continue" it appends to the stored answer.
        val existing = tree.messages[assistant.id]
        val answer = AnswerOutput(
            baseContent = existing?.content.orEmpty(),
            baseOutput = existing?.raw?.arr("output"),
            idSeed = assistant.id.replace("-", ""),
        )
        var streamError: String? = null
        var failure: Exception? = null
        var cancelled = false
        // Stored with the answer like the web UI does (message.usage / message.sources).
        var usage: JsonObject? = null
        var sources: JsonArray? = null
        val job = launch {
            try {
                c.chats.streamReply(model.id, history, voice, FolderContext.withFolder(extras, folderId)).collect { event ->
                    when (event) {
                        is ChatStreamEvent.Delta -> if (event.content.isNotEmpty() || event.reasoning.isNotEmpty()) {
                            answer.onReasoning(event.reasoning)
                            answer.onContent(event.content)
                            if (event.content.isNotEmpty()) {
                                cue?.onContent(event.content)
                                chunker?.feed(event.content)?.let { pieces -> speakPieces(pieces, assistant.id) }
                            }
                            tree = tree.update(assistant.id) {
                                it.copy(content = answer.streamedContent, raw = answer.applyTo(it.raw, done = false))
                            }
                            _state.update { it.copy(messages = visible()) }
                        }
                        is ChatStreamEvent.Error -> streamError = event.message
                        is ChatStreamEvent.Usage -> usage = event.usage
                        is ChatStreamEvent.Other -> if (sources == null) {
                            (event.raw["sources"] as? JsonArray)?.let { found ->
                                sources = found
                                // Shown while the answer is still written (citation chips).
                                tree = tree.update(assistant.id) { it.copy(raw = JsonObject(it.raw + ("sources" to found))) }
                                _state.update { it.copy(messages = visible()) }
                            }
                        }
                        else -> Unit
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = e
            }
        }
        streamJob = job
        try {
            job.join()
        } catch (e: CancellationException) {
            job.cancel()
            cancelled = true
        }
        if (job.isCancelled) cancelled = true
        cueJob?.cancel()
        streamJob = null
        // The rest of the answer is spoken before "streaming" ends, so that call mode waits for it.
        if (chunker != null && !cancelled && failure == null) speakPieces(chunker.finish(), assistant.id)
        replyDone()
        val isNew = chatId == null
        // Saving the (possibly partial) answer survives leaving the screen, but is bounded
        // so that a proxy login nobody completes cannot keep this coroutine alive forever.
        val savedId = withContext(NonCancellable) {
            val storedError = streamError ?: failure?.message
            val extra = buildMap<String, JsonElement> {
                usage?.let { put("usage", it) }
                sources?.let { put("sources", it) }
            }
            tree = tree.update(assistant.id) {
                it.copy(
                    content = answer.finalContent(),
                    done = true,
                    error = storedError,
                    raw = answer.applyTo(if (extra.isEmpty()) it.raw else JsonObject(it.raw + extra), done = true),
                )
            }
            _state.update {
                it.copy(
                    streaming = false,
                    messages = visible(),
                    error = failure?.toUiError() ?: streamError?.let { msg -> UiError(R.string.error_stream, detail = msg.take(300)) },
                )
            }
            withTimeoutOrNull(SAVE_TIMEOUT_MS) { save(model) }
        }
        // Title generation sends the chat again and is skipped once the user left the screen.
        if (isNew && savedId != null && currentCoroutineContext().isActive) {
            generateTitle(model, savedId)
        }
        if (savedId != null && !cancelled && !c.appState.isForeground && c.settings.current.notifyReplies) {
            c.notifier.replyFinished(
                chatId = savedId,
                title = _state.value.title.ifBlank { ChatPayload.DEFAULT_TITLE },
                question = assistant.parentId?.let { tree.messages[it] }?.takeIf { it.isUser }?.content,
                modelName = model.displayName,
                answer = answer.finalContent(),
            )
        }
    }

    // ================================================================ server-managed answers

    /**
     * Server-managed answer (like the web app's socket mode): the server stores the user message
     * and the answer, runs tools (native function calling), image generation and the code
     * interpreter, and sends the answer as socket events (see [LiveMessage]). Afterwards the
     * stored chat is loaded again, so the app shows exactly what the server saved.
     */
    private suspend fun generateLive(
        assistant: ChatMessage,
        user: ChatMessage,
        model: ModelDto,
        upToId: String,
        options: ComposerOptions,
        continuing: Boolean,
        voice: Boolean,
        speak: Boolean,
        replyDone: () -> Unit,
        sessionId: String,
    ): Unit = coroutineScope {
        val chunker = if (speak) SentenceChunker(splitMode()) else null
        val cue = newSearchCue(voice)
        val cueJob = cue?.let { watchSilence(it) }
        val turn = LiveTurn(assistant.id, chatId)
        liveTurn = turn
        val isNew = chatId == null
        // A continued answer is read aloud from where it was (visible characters, see SpokenPrefix).
        var spoken = if (continuing) MessageDetails.answerText(assistant) else ""
        var started = false
        var failure: Exception? = null
        val extras = AttachmentPayload.requestExtras(tree, upToId, options, legacyFunctionCalling = false)
        val body = LivePayload.completionBody(user, assistant.id, chatId, model.id, sessionId, extras, voice, continuing)
        val job = launch {
            try {
                val start = c.live.start(body)
                start.error?.let { throw ApiException.Stream(it) }
                started = true
                start.chatId?.let { adoptChatId(it, turn) }
                var lastSequence = Long.MIN_VALUE
                var idleRounds = 0
                while (true) {
                    val event = withTimeoutOrNull(LIVE_IDLE_MS) { turn.inbox.receive() }
                    if (event == null) {
                        // Nothing heard for a while (connection gap?): the stored answer tells.
                        if (liveTurnDoneOnServer(turn) || ++idleRounds >= LIVE_MAX_IDLE_ROUNDS) break
                        continue
                    }
                    idleRounds = 0
                    event.chatId?.let { adoptChatId(it, turn) }
                    if (event.type == EVENT_TITLE) {
                        applyTitle(event)
                        continue
                    }
                    if (event.type in LiveMessage.COMPLETION_TYPES) {
                        val sequence = LiveMessage.sequence(event.data)
                        if (sequence != null) {
                            if (sequence <= lastSequence) continue
                            lastSequence = sequence
                        }
                    }
                    tree = tree.update(assistant.id) { LiveMessage.apply(it, event.type, event.data) }
                    if (cue != null) {
                        if (event.type == "status") cue.onStatus(event.data as? JsonObject)?.let(::giveCue)
                        cue.onContent(tree.messages[assistant.id]?.content.orEmpty())
                    }
                    if (chunker != null) {
                        // Visible answer only (no hidden items, no reasoning), like the screen shows it.
                        val text = tree.messages[assistant.id]?.let { MessageDetails.answerText(it) }.orEmpty()
                        val rest = SpokenPrefix.rest(spoken, text)
                        if (rest.isNotBlank()) {
                            speakPieces(chunker.feed(rest), assistant.id)
                            spoken = text
                        }
                    }
                    _state.update { it.copy(messages = visible()) }
                    if (LiveMessage.isFinal(event.type, event.data)) break
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = e
            }
        }
        streamJob = job
        try {
            job.join()
        } catch (e: CancellationException) {
            // The screen was left: the server keeps writing the answer and stores it.
            job.cancel()
        }
        val cancelled = job.isCancelled
        cueJob?.cancel()
        streamJob = null
        liveTurn = null
        if (chunker != null && !cancelled && failure == null) speakPieces(chunker.finish(), assistant.id)
        replyDone()
        val stopOnServer = cancelled && stopRequested
        val savedId = withContext(NonCancellable) {
            val serverChat = turn.chatId ?: chatId
            if (stopOnServer && serverChat != null) {
                withTimeoutOrNull(SAVE_TIMEOUT_MS) { ignoreFailure { c.live.cancel(serverChat) } }
            }
            val failed = failure
            if (failed != null) {
                tree = tree.update(assistant.id) { it.copy(done = true, error = it.error ?: failed.message ?: "Error") }
            }
            // Once started, the server owns the turn (it keeps writing even when the screen is
            // left): show its stored copy and never save over it. Not started: save like direct mode.
            if (started) withTimeoutOrNull(SAVE_TIMEOUT_MS) { syncLiveTurn(assistant.id) }
            tree = tree.update(assistant.id) { if (it.done) it else it.copy(done = true) }
            _state.update {
                it.copy(
                    streaming = false,
                    messages = visible(),
                    error = failed?.toUiError(),
                )
            }
            if (started) chatId else withTimeoutOrNull(SAVE_TIMEOUT_MS) { save(model) }
        }
        if (isNew && savedId != null && !started && currentCoroutineContext().isActive) {
            // Not started on the server: no server-side title either.
            generateTitle(model, savedId)
        }
        if (savedId != null && !cancelled && failure == null && !c.appState.isForeground && c.settings.current.notifyReplies) {
            val text = tree.messages[assistant.id]?.let { MessageDetails.answerText(it) }.orEmpty()
            c.notifier.replyFinished(
                chatId = savedId,
                title = _state.value.title.ifBlank { ChatPayload.DEFAULT_TITLE },
                question = assistant.parentId?.let { tree.messages[it] }?.takeIf { it.isUser }?.content,
                modelName = model.displayName,
                answer = text,
            )
        }
    }

    /** The server named the chat (new chats) or it is known already. */
    private fun adoptChatId(id: String, turn: LiveTurn) {
        if (turn.chatId == null) turn.chatId = id
        if (chatId == null && turn.chatId == id) {
            chatId = id
            _state.update { it.copy(chatId = id) }
        }
    }

    /** True when the server stored the turn's answer as finished (then shown). */
    private suspend fun liveTurnDoneOnServer(turn: LiveTurn): Boolean {
        val id = turn.chatId ?: chatId ?: return false
        val stored = try {
            c.chats.loadChat(id).tree.messages[turn.assistantId]
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } ?: return false
        if (!stored.done) return false
        tree = tree.update(turn.assistantId) { stored.copy(childrenIds = it.childrenIds) }
        _state.update { it.copy(messages = visible()) }
        return true
    }

    /**
     * Loads the stored chat after a server-managed answer. The local copy stays when the server
     * cannot be reached or has not stored the answer's text yet (it is still being written).
     */
    private suspend fun syncLiveTurn(assistantId: String) {
        val id = chatId ?: return
        val loaded = try {
            c.chats.loadChat(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return
        }
        val stored = loaded.tree.messages[assistantId] ?: return
        val local = tree.messages[assistantId]
        if (stored.content.isBlank() && stored.raw["output"] == null && local != null && local.content.isNotBlank()) return
        tree = loaded.tree.copy(currentId = assistantId)
        _state.update { it.copy(title = loaded.title, messages = visible()) }
    }

    private suspend fun ignoreFailure(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // best effort
        }
    }

    // ---- events of the open chat

    /** Holds the live connection while the screen is visible (started/stopped by the screen). */
    fun onVisible(visible: Boolean) {
        if (visible) c.live.hold(visibleLease) else c.live.release(visibleLease)
    }

    private fun onLiveEvent(event: ChatSocketEvent) {
        if (event.shared) return
        val turn = liveTurn
        if (event.type in LiveMessage.INTERACTION_TYPES) {
            val ours = (turn != null && event.messageId == turn.assistantId) || (event.chatId != null && event.chatId == chatId)
            if (ours) showInteraction(event)
            return
        }
        if (turn != null && event.messageId == turn.assistantId) {
            turn.inbox.trySend(event)
            return
        }
        val id = chatId ?: return
        if (event.chatId != id) return
        when (event.type) {
            EVENT_TITLE -> applyTitle(event)
            "chat:messages", "chat:reload" -> scheduleReload()
            "chat:active" -> if ((event.dataObject?.get("active") as? JsonPrimitive)?.booleanOrNull == false) scheduleReload()
            in LiveMessage.MESSAGE_TYPES -> onRemoteMessageEvent(event)
            else -> Unit
        }
    }

    /** Last `sequence` per answer written elsewhere (skips repeated events). */
    private val remoteSequences = HashMap<String, Long>()

    /** Live update of an answer written elsewhere (another device or browser tab). */
    private fun onRemoteMessageEvent(event: ChatSocketEvent) {
        val messageId = event.messageId ?: return
        if (event.isInternal || _state.value.streaming) return // the own answer reloads the chat when it ends
        if (tree.messages[messageId] == null) {
            scheduleReload()
            return
        }
        // Repeated streamed events (reconnect, replay) are skipped like in the own answer.
        if (event.type in LiveMessage.COMPLETION_TYPES) {
            val sequence = LiveMessage.sequence(event.data)
            if (sequence != null) {
                val last = remoteSequences[messageId]
                if (last != null && sequence <= last) return
                remoteSequences[messageId] = sequence
            }
        }
        tree = tree.update(messageId) { LiveMessage.apply(it, event.type, event.data) }
        val final = LiveMessage.isFinal(event.type, event.data)
        _state.update {
            it.copy(
                messages = visible(),
                remoteActive = if (final) it.remoteActive - messageId else it.remoteActive + messageId,
            )
        }
        if (final) {
            remoteSequences.remove(messageId) // a later regeneration counts from 1 again
            scheduleReload()
        }
    }

    private fun applyTitle(event: ChatSocketEvent) {
        val title = (event.data.stringOrNull ?: event.dataObject?.str("title"))?.trim()
        if (!title.isNullOrEmpty()) _state.update { it.copy(title = title) }
    }

    /** Loads the stored chat again (debounced); skipped while an own answer is written. */
    private fun scheduleReload() {
        if (chatId == null) return
        reloadJob?.cancel()
        reloadJob = viewModelScope.launch {
            delay(RELOAD_DEBOUNCE_MS)
            val id = chatId ?: return@launch
            if (_state.value.streaming) return@launch
            val loaded = try {
                c.chats.loadChat(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@launch
            }
            if (_state.value.streaming || chatId != id) return@launch
            tree = loaded.tree
            _state.update { s ->
                s.copy(
                    title = loaded.title,
                    messages = visible(),
                    remoteActive = s.remoteActive.filter { loaded.tree.messages[it]?.done == false }.toSet(),
                )
            }
        }
    }

    // ---- questions of the server

    private fun showInteraction(event: ChatSocketEvent) {
        val ack = event.ack ?: return
        if (event.type == "execute") {
            // The web app runs JavaScript in the browser here; the app has nothing to run it in.
            ack(JsonNull)
            return
        }
        interactionAck?.invoke(JsonPrimitive(false))
        val data = event.dataObject
        val tool = data?.obj("tool_call")
        interactionAck = ack
        _state.update {
            it.copy(
                interaction = LiveInteraction(
                    input = event.type == "input",
                    title = data?.str("title")?.takeIf { t -> t.isNotBlank() },
                    message = data?.str("message")?.takeIf { m -> m.isNotBlank() },
                    toolName = tool?.obj("function")?.str("name") ?: tool?.str("name"),
                    placeholder = data?.str("placeholder")?.takeIf { p -> p.isNotBlank() },
                    value = data?.str("value").orEmpty(),
                ),
            )
        }
        // In voice mode the question is read out and answered by voice (0.6.0).
        val asked = _state.value.interaction
        if (_state.value.call != null && asked != null) {
            interactionVoice?.cancel()
            interactionVoice = viewModelScope.launch { answerByVoice(asked, ack) }
        }
    }

    private var interactionVoice: Job? = null

    /**
     * Reads the server's question and listens for the answer. Only an explicit spoken "ja"
     * approves; anything else, also unclear speech or silence, is "no". A spoken text input is
     * read back and sent only after a "ja". Tapping the dialog still works and ends this.
     */
    private suspend fun answerByVoice(asked: LiveInteraction, ack: (JsonElement) -> Unit) {
        speech.stop()
        say(InteractionSpeech.question(asked, c.text(R.string.voice_ask_tool), c.text(if (asked.input) R.string.voice_ask_input else R.string.voice_ask_yes_no)))
        if (interactionAck !== ack) return
        val heard = listenOnce()
        if (interactionAck !== ack) return
        if (!asked.input) {
            val yes = heard != null && VoiceCommands.isYes(heard)
            answerInteraction(yes, "", fromVoice = true)
            say(c.text(if (yes) R.string.voice_ask_approved else R.string.voice_ask_declined))
            return
        }
        if (heard.isNullOrBlank()) {
            answerInteraction(false, "", fromVoice = true)
            say(c.text(R.string.voice_ask_declined))
            return
        }
        say(c.text(R.string.voice_ask_read_back, heard))
        if (interactionAck !== ack) return
        val confirm = listenOnce()
        if (interactionAck !== ack) return
        val yes = confirm != null && VoiceCommands.isYes(confirm)
        answerInteraction(yes, heard, fromVoice = true)
        say(c.text(if (yes) R.string.voice_ask_sent else R.string.voice_ask_declined))
    }

    /** One spoken sentence as text; null when nothing was said or it failed. */
    private suspend fun listenOnce(): String? {
        c.wakeWord.awaitMicFree()
        CueTone.play(CueTone.LISTEN)
        val file = c.voice.newRecordingFile()
        try {
            c.recorder.start(file)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return null
        }
        val detector = SilenceDetector()
        var result: SilenceDetector.State
        try {
            while (true) {
                delay(LEVEL_INTERVAL_MS)
                result = detector.feed(c.recorder.amplitude(), SystemClock.elapsedRealtime())
                if (result == SilenceDetector.State.DONE || result == SilenceDetector.State.NO_SPEECH || result == SilenceDetector.State.TOO_LONG) break
            }
        } catch (e: CancellationException) {
            c.recorder.cancel()
            throw e
        }
        if (result == SilenceDetector.State.NO_SPEECH) {
            c.recorder.cancel()
            return null
        }
        val recorded = c.recorder.stop() ?: return null
        return try {
            c.voice.transcribe(recorded).takeIf { it.isNotBlank() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } finally {
            recorded.delete()
        }
    }

    /** Answer to [ChatUiState.interaction]: [confirmed] (yes/no) and, for input questions, [text]. */
    fun answerInteraction(confirmed: Boolean, text: String, fromVoice: Boolean = false) {
        val ack = interactionAck ?: return
        interactionAck = null
        // Tapped in the dialog: stop reading the question / listening for the answer.
        if (!fromVoice) {
            interactionVoice?.cancel()
            interactionVoice = null
            c.recorder.cancel()
        }
        val input = _state.value.interaction?.input == true
        _state.update { it.copy(interaction = null) }
        ack(if (confirmed && input) JsonPrimitive(text) else JsonPrimitive(confirmed))
    }

    // ================================================================ message actions

    /** "< n/m >": shows the previous ([step] -1) or next (+1) alternative of [messageId]. */
    override fun showSibling(messageId: String, step: Int) {
        if (_state.value.streaming) return
        val switched = ChatBranches.switchTo(tree, messageId, step) ?: return
        tree = switched
        _state.update { it.copy(messages = visible(), editingId = null) }
        persistTree()
    }

    /**
     * "Continue response" like the web app: the last answer is sent as the last message and the
     * model's continuation is appended to it.
     */
    override fun continueResponse() {
        continueAnswer(voice = false)
    }

    /** Continues the last answer; false when there is none. In voice mode it is spoken. */
    private fun continueAnswer(voice: Boolean): Boolean {
        val s = _state.value
        if (s.streaming || s.loading) return false
        val last = tree.branch().lastOrNull() ?: return false
        if (!last.isAssistant || last.content.isBlank()) return false
        val model = s.models.find { it.id == last.model } ?: s.selectedModel ?: return false
        tree = tree.update(last.id) { it.copy(done = false, error = null) }
        val assistant = tree.messages[last.id] ?: return false
        // Same attachments, tools and web search as a normal send, so the continuation sees the same context.
        val options = composer.options(model, voice)
        if (voice) speech.stop()
        stopRequested = false
        _state.update { it.copy(streaming = true, error = null, messages = visible()) }
        c.appState.replyStarted()
        var replyCounted = true
        val replyDone = {
            if (replyCounted) {
                replyCounted = false
                c.appState.replyFinished()
            }
        }
        viewModelScope.launch {
            try {
                generateBody(assistant, model, last.id, options, continuing = true, voice = voice, speak = voice, replyDone = replyDone)
            } finally {
                replyDone()
            }
        }
        return true
    }

    /** Thumbs up (1) or down (-1); the comment form follows with [saveRatingDetails]. */
    override fun rate(messageId: String, rating: Int) {
        val m = tree.messages[messageId] ?: return
        if (!m.isAssistant || _state.value.streaming || (rating != 1 && rating != -1)) return
        submitFeedback(messageId, MessageFeedback.withRating(MessageFeedback.annotation(m.raw), rating), withTags = true)
    }

    /** Reason, comment and the optional 1-10 rating of the comment form. */
    fun saveRatingDetails(messageId: String, reason: String?, comment: String, detailRating: Int?) {
        val m = tree.messages[messageId] ?: return
        if (!m.isAssistant || _state.value.streaming) return
        submitFeedback(
            messageId,
            MessageFeedback.withDetails(MessageFeedback.annotation(m.raw), reason, comment.trim(), detailRating),
            withTags = false,
        )
    }

    /**
     * Stores [annotation] like the web app's feedbackHandler: snapshot of the stored chat,
     * feedback entry created or updated, then `annotation` + `feedbackId` saved in the chat.
     * [withTags] (a thumbs rating): tags are generated once by the server and added to both.
     */
    private fun submitFeedback(messageId: String, annotation: JsonObject, withTags: Boolean) {
        tree = tree.update(messageId) { it.copy(raw = JsonObject(it.raw + ("annotation" to annotation))) }
        _state.update { it.copy(messages = visible()) }
        val id = chatId ?: return
        val model = _state.value.selectedModel
        viewModelScope.launch {
            // Set when tags should be generated for this rating: (feedback id, rated model).
            var tagging: Pair<String, String>? = null
            persistMutex.withLock {
                try {
                    val snapshot = c.messages.chatSnapshot(id)
                    val message = tree.messages[messageId]
                    if (message != null) {
                        // The newest annotation (a later comment may have changed it meanwhile).
                        val current = MessageFeedback.annotation(message.raw) ?: annotation
                        val ratedModelId = message.raw.str("selectedModelId") ?: message.model
                        val baseModelId = _state.value.models.find { it.id == ratedModelId }?.info?.baseModelId
                        val form = MessageFeedback.form(tree, messageId, current, id, snapshot, baseModelId)
                        val saved = c.messages.submitFeedback(message.raw.str("feedbackId"), form)
                        tree = tree.update(messageId) { it.copy(raw = JsonObject(it.raw + ("feedbackId" to JsonPrimitive(saved.id)))) }
                        _state.update { it.copy(messages = visible()) }
                        if (withTags && ratedModelId != null && !MessageFeedback.hasTags(current) && message.content.isNotBlank()) {
                            tagging = saved.id to ratedModelId
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val cause = e.toUiError()
                    _state.update { it.copy(error = UiError(R.string.msg_feedback_failed, detail = cause.detail)) }
                }
                if (model != null) {
                    withTimeoutOrNull(SAVE_TIMEOUT_MS) { save(model) }
                }
                Unit
            }
            val (feedbackId, ratedModelId) = tagging ?: return@launch
            // Like the web app: tags for the rated answer, generated once by the server's task
            // model (outside the lock: it can take a while) and stored in the annotation.
            val tags = withTimeoutOrNull(TAGS_TIMEOUT_MS) {
                c.messages.feedbackTags(ratedModelId, tree.completionMessages(messageId), id)
            } ?: return@launch
            persistMutex.withLock {
                try {
                    val latest = tree.messages[messageId]?.let { MessageFeedback.annotation(it.raw) } ?: return@withLock
                    if (MessageFeedback.hasTags(latest)) return@withLock
                    val tagged = MessageFeedback.withTags(latest, tags)
                    tree = tree.update(messageId) { it.copy(raw = JsonObject(it.raw + ("annotation" to tagged))) }
                    _state.update { it.copy(messages = visible()) }
                    val ratedBase = _state.value.models.find { it.id == ratedModelId }?.info?.baseModelId
                    val snapshot = c.messages.chatSnapshot(id)
                    c.messages.submitFeedback(feedbackId, MessageFeedback.form(tree, messageId, tagged, id, snapshot, ratedBase))
                    if (model != null) withTimeoutOrNull(SAVE_TIMEOUT_MS) { save(model) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Tags are a bonus: the rating itself is stored already.
                }
                Unit
            }
        }
    }

    /** Saves the tree (for example the new `currentId` after a branch switch) like the web app's updateChat. */
    private fun persistTree() {
        if (chatId == null) return
        val model = _state.value.selectedModel ?: return
        viewModelScope.launch {
            persistMutex.withLock {
                withTimeoutOrNull(SAVE_TIMEOUT_MS) { save(model) }
                Unit
            }
        }
    }

    // ================================================================ voice

    private suspend fun splitMode(): SplitMode = try {
        c.voice.support().splitMode
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        SplitMode.PUNCTUATION
    }

    /** Read-aloud button of an answer: starts reading, or stops when it is already reading. */
    override fun toggleReadAloud(messageId: String) {
        if (_state.value.readingId == messageId) {
            speech.stop()
            _state.update { it.copy(readingId = null) }
            return
        }
        val m = tree.messages[messageId] ?: return
        viewModelScope.launch {
            val chunker = SentenceChunker(splitMode())
            val pieces = chunker.feed(m.content) + chunker.finish()
            // stop, mark and enqueue in one step: the "speaking" flow then never shows a gap.
            speech.stop()
            speakPieces(pieces, messageId)
        }
    }

    /** "Ich suche kurz" / tone while a voice answer is still silent (setting, on by default). */
    private fun newSearchCue(voice: Boolean): SearchCue? =
        if (voice && c.settings.current.voiceSearchCue) SearchCue(SystemClock.elapsedRealtime()) else null

    private fun CoroutineScope.watchSilence(cue: SearchCue): Job = launch {
        while (cue.pending) {
            delay(CUE_TICK_MS)
            cue.tick(SystemClock.elapsedRealtime())?.let(::giveCue)
        }
    }

    private fun giveCue(cue: SearchCue.Cue) = when (cue) {
        SearchCue.Cue.SAY -> speech.enqueue(c.text(R.string.voice_search_cue))
        SearchCue.Cue.TONE -> CueTone.play(CueTone.WAIT)
    }

    private fun speakPieces(pieces: List<String>, messageId: String) {
        if (pieces.isEmpty()) return
        pieces.forEach(speech::enqueue)
        if (_state.value.readingId != messageId) _state.update { it.copy(readingId = messageId) }
    }

    fun stopSpeaking() {
        speech.stop()
        _state.update { it.copy(readingId = null) }
    }

    /** Microphone button pressed: [hold] = push-to-talk (sends on release). */
    override fun startDictation(hold: Boolean) {
        val s = _state.value
        if (s.dictation != Dictation.IDLE || s.call != null || s.loading || s.audioRecording || dictationStarting) return
        if (!c.recorder.hasPermission()) {
            micIntent = if (hold) MicIntent.PUSH_TO_TALK else MicIntent.DICTATION
            _state.update { it.copy(micPermissionNeeded = true) }
            return
        }
        speech.stop()
        c.wakeWord.voiceSession(this, true)
        if (!c.wakeWord.capturing.value) {
            beginDictation()
            return
        }
        // The wake word service still has the microphone (released within about 0.1 s).
        dictationStarting = true
        viewModelScope.launch {
            try {
                c.wakeWord.awaitMicFree()
            } finally {
                dictationStarting = false
            }
            beginDictation()
        }
    }

    private fun beginDictation() {
        try {
            c.recorder.start(c.voice.newRecordingFile())
        } catch (e: Exception) {
            c.wakeWord.voiceSession(this, false)
            _state.update { it.copy(error = UiError(R.string.voice_mic_failed)) }
            return
        }
        _state.update { it.copy(dictation = Dictation.RECORDING) }
        startLevelMeter()
    }

    /** Stops dictation and transcribes; [send] sends right away (push-to-talk or auto-send). */
    override fun finishDictation(send: Boolean) {
        if (_state.value.dictation != Dictation.RECORDING) return
        stopLevelMeter()
        val file = c.recorder.stop()
        if (file == null) {
            _state.update { it.copy(dictation = Dictation.IDLE, error = UiError(R.string.voice_nothing_heard)) }
            return
        }
        _state.update { it.copy(dictation = Dictation.TRANSCRIBING) }
        dictationJob = viewModelScope.launch {
            try {
                val text = c.voice.transcribe(file)
                if (text.isBlank()) {
                    _state.update { it.copy(dictation = Dictation.IDLE, error = UiError(R.string.voice_nothing_heard)) }
                    return@launch
                }
                val merged = listOf(_state.value.input.trim(), text).filter { it.isNotEmpty() }.joinToString(" ")
                _state.update { it.copy(dictation = Dictation.IDLE, input = merged) }
                if (send || c.settings.current.voiceAutoSend) send()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val cause = e.toUiError()
                _state.update { it.copy(dictation = Dictation.IDLE, error = UiError(R.string.voice_stt_failed, detail = cause.detail)) }
            } finally {
                file.delete()
            }
        }
    }

    override fun cancelDictation() {
        stopLevelMeter()
        c.recorder.cancel()
        dictationJob?.cancel()
        _state.update { it.copy(dictation = Dictation.IDLE) }
    }

    /** Result of the microphone permission request started by [ChatUiState.micPermissionNeeded]. */
    fun onMicPermission(granted: Boolean) {
        val intent = micIntent
        micIntent = null
        _state.update { it.copy(micPermissionNeeded = false) }
        if (!granted) {
            _state.update { it.copy(error = UiError(R.string.voice_permission_denied)) }
            return
        }
        when (intent) {
            MicIntent.DICTATION -> startDictation(hold = false)
            MicIntent.PUSH_TO_TALK -> startDictation(hold = false) // the finger is gone: tap mode
            MicIntent.CALL -> startCall()
            MicIntent.AUDIO_ATTACHMENT -> startAudioRecording()
            null -> Unit
        }
    }

    // ---- audio attachment ("Record audio" in the "+" menu, like the web UI's "Record")

    /** Records the microphone into a file that is attached (not transcribed into the input). */
    fun startAudioRecording() {
        composer.closeSheet()
        val s = _state.value
        if (s.audioRecording || s.dictation != Dictation.IDLE || s.call != null || s.loading || dictationStarting) return
        if (!c.recorder.hasPermission()) {
            micIntent = MicIntent.AUDIO_ATTACHMENT
            _state.update { it.copy(micPermissionNeeded = true) }
            return
        }
        speech.stop()
        c.wakeWord.voiceSession(this, true)
        if (!c.wakeWord.capturing.value) {
            beginAudioRecording()
            return
        }
        // The wake word service still has the microphone (released within about 0.1 s).
        dictationStarting = true
        viewModelScope.launch {
            try {
                c.wakeWord.awaitMicFree()
            } finally {
                dictationStarting = false
            }
            beginAudioRecording()
        }
    }

    private fun beginAudioRecording() {
        try {
            c.recorder.start(c.voice.newRecordingFile())
        } catch (e: Exception) {
            c.wakeWord.voiceSession(this, false)
            _state.update { it.copy(error = UiError(R.string.voice_mic_failed)) }
            return
        }
        audioStartedAt = SystemClock.elapsedRealtime()
        _state.update { it.copy(audioRecording = true, audioSeconds = 0) }
        startLevelMeter()
    }

    /** Stop button of the recording bar: the recording becomes an attachment. */
    override fun stopAudioRecording() {
        if (!_state.value.audioRecording) return
        stopLevelMeter()
        val file = c.recorder.stop()
        _state.update { it.copy(audioRecording = false, audioSeconds = 0) }
        if (file == null) {
            _state.update { it.copy(error = UiError(R.string.voice_nothing_heard)) }
            return
        }
        composer.addRecording(file)
    }

    /** Cancel button of the recording bar: the recording is discarded. */
    override fun cancelAudioRecording() {
        if (!_state.value.audioRecording) return
        stopLevelMeter()
        c.recorder.cancel()
        _state.update { it.copy(audioRecording = false, audioSeconds = 0) }
    }

    // ---- hands-free call mode

    override fun startCall() {
        if (_state.value.call != null && _state.value.call?.phase != CallPhase.PAUSED) return
        resumeJob?.cancel()
        if (!c.recorder.hasPermission()) {
            micIntent = MicIntent.CALL
            _state.update { it.copy(micPermissionNeeded = true) }
            return
        }
        if (_state.value.dictation != Dictation.IDLE) cancelDictation()
        cancelAudioRecording()
        callJob?.cancel()
        _state.update { it.copy(call = CallState(CallPhase.LISTENING)) }
        callJob = viewModelScope.launch { callLoop() }
    }

    override fun endCall() {
        callJob?.cancel()
        callJob = null
        interactionVoice?.cancel()
        interactionVoice = null
        resumeJob?.cancel()
        resumeJob = null
        stopLevelMeter()
        c.recorder.cancel()
        speech.stop()
        _state.update { it.copy(call = null, micLevel = 0f) }
    }

    /**
     * Tap in call mode: while listening = "I am done speaking", while the answer is written or
     * spoken = interrupt and listen again, when paused = continue.
     */
    override fun callTap() {
        when (_state.value.call?.phase) {
            CallPhase.LISTENING -> callListenDone.set(true)
            CallPhase.THINKING -> stop()
            CallPhase.SPEAKING -> {
                stop()
                speech.stop()
            }
            CallPhase.PAUSED -> startCall()
            CallPhase.TRANSCRIBING, null -> Unit
        }
    }

    private fun setCall(phase: CallPhase, heard: String? = _state.value.call?.heard) {
        _state.update { if (it.call == null) it else it.copy(call = CallState(phase, heard)) }
    }

    private suspend fun callLoop() {
        var quietRounds = 0
        while (currentCoroutineContext().isActive && _state.value.call != null) {
            // 1. listen until the user stops speaking
            setCall(CallPhase.LISTENING)
            callListenDone.set(false)
            // The wake word service must have released the microphone first.
            c.wakeWord.voiceSession(this, true)
            c.wakeWord.awaitMicFree()
            try {
                c.recorder.start(c.voice.newRecordingFile())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = UiError(R.string.voice_mic_failed)) }
                say(c.text(SpokenErrors.of(R.string.voice_mic_failed)))
                setCall(CallPhase.PAUSED)
                return
            }
            val detector = SilenceDetector()
            var result: SilenceDetector.State
            try {
                while (true) {
                    delay(LEVEL_INTERVAL_MS)
                    result = detector.feed(c.recorder.amplitude(), SystemClock.elapsedRealtime())
                    _state.update { it.copy(micLevel = detector.level) }
                    if (callListenDone.getAndSet(false)) {
                        result = SilenceDetector.State.DONE
                        break
                    }
                    if (result == SilenceDetector.State.DONE || result == SilenceDetector.State.NO_SPEECH || result == SilenceDetector.State.TOO_LONG) break
                }
            } catch (e: CancellationException) {
                c.recorder.cancel()
                throw e
            }
            _state.update { it.copy(micLevel = 0f) }
            if (result == SilenceDetector.State.NO_SPEECH) {
                c.recorder.cancel()
                if (++quietRounds >= MAX_QUIET_ROUNDS) {
                    setCall(CallPhase.PAUSED)
                    return
                }
                continue
            }
            quietRounds = 0
            val file = c.recorder.stop() ?: continue

            // 2. speech to text
            setCall(CallPhase.TRANSCRIBING)
            val text = try {
                c.voice.transcribe(file)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val cause = e.toUiError()
                _state.update { it.copy(error = UiError(R.string.voice_stt_failed, detail = cause.detail)) }
                // Not the server's reason: spoken is only what failed (network, sign-in, speech).
                say(c.text(SpokenErrors.of(if (cause.messageRes == R.string.error_unknown) R.string.voice_stt_failed else cause.messageRes)))
                setCall(CallPhase.PAUSED)
                return
            } finally {
                file.delete()
            }
            if (text.isBlank()) continue

            // 3. the app's own commands ("stopp", "nochmal", ...): answered here, not sent
            val confirming = pendingConfirm
            if (confirming != null) {
                pendingConfirm = null
                setCall(CallPhase.SPEAKING, heard = text)
                if (VoiceCommands.isYes(text)) {
                    if (!runCommand(confirming, confirmed = true)) return
                } else {
                    say(c.text(R.string.voice_cmd_cancelled))
                }
                continue
            }
            val command = VoiceCommands.parse(text)
            if (command != null) {
                setCall(CallPhase.SPEAKING, heard = text)
                if (!runCommand(command, confirmed = false)) return
                continue
            }
            val name = ChatByName.parse(text)
            if (name != null) {
                setCall(CallPhase.SPEAKING, heard = text)
                if (!openChatByName(name)) return
                continue
            }
            val note = VoiceNote.parse(text)
            if (note != null) {
                setCall(CallPhase.SPEAKING, heard = text)
                saveNoteByVoice(note)
                continue
            }
            val timer = TimerRequest.parse(text)
            if (timer != null) {
                setCall(CallPhase.SPEAKING, heard = text)
                val length = describeDuration(timer)
                if (c.setTimer(timer, c.text(R.string.app_name))) {
                    say(c.text(R.string.voice_timer_set, length))
                } else {
                    say(c.text(R.string.voice_timer_no_clock))
                }
                continue
            }

            // 4. answer (spoken while it is written, see generate())
            setCall(CallPhase.THINKING, heard = text)
            sendText(text, voice = true, fromInput = false)
            if (!_state.value.streaming) {
                // Not sent (no model, still loading): stop instead of looping.
                setCall(CallPhase.PAUSED)
                return
            }
            _state.first { !it.streaming }
            speech.awaitIdle()
            val failed = _state.value.error
            // Saving can fail after a spoken answer: that is shown, but voice mode goes on.
            if (failed != null && failed.messageRes != R.string.error_save_failed) {
                // The answer failed: say so instead of listening again in silence.
                say(c.text(SpokenErrors.of(failed.messageRes)))
                setCall(CallPhase.PAUSED)
                return
            }
        }
    }

    private fun describeDuration(seconds: Int): String = listOfNotNull(
        (seconds / 3600).takeIf { it > 0 }?.let { c.plural(R.plurals.voice_hours, it) },
        (seconds % 3600 / 60).takeIf { it > 0 }?.let { c.plural(R.plurals.voice_minutes, it) },
        (seconds % 60).takeIf { it > 0 }?.let { c.plural(R.plurals.voice_seconds, it) },
    ).joinToString(" ")

    /**
     * "Öffne den Chat Urlaub": searches the server, lets the user pick by voice when several fit,
     * and opens the chat in voice mode only after a spoken "ja". False when it opened one.
     */
    private suspend fun openChatByName(name: String): Boolean {
        val found = try {
            c.folders.search(name, tagId = null, page = 1).filter { it.id != chatId }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            say(c.text(SpokenErrors.of(e.toUiError().messageRes)))
            return true
        }
        val titles = found.take(ChatByName.MAX_CHOICES).map { it.title?.takeIf { t -> t.isNotBlank() } ?: c.text(R.string.voice_cmd_untitled) }
        val index = when (titles.size) {
            0 -> {
                say(c.text(R.string.voice_chat_not_found, name))
                return true
            }
            1 -> 0
            else -> {
                say(c.text(R.string.voice_chat_choose, titles.joinToString(", ")))
                val answer = listenOnce()
                answer?.let { ChatByName.choose(it, titles) } ?: run {
                    say(c.text(R.string.voice_cmd_cancelled))
                    return true
                }
            }
        }
        say(c.text(R.string.voice_chat_open_confirm, titles[index]))
        val yes = listenOnce()?.let { VoiceCommands.isYes(it) } == true
        if (!yes) {
            say(c.text(R.string.voice_cmd_cancelled))
            return true
        }
        endCall()
        c.launches.post(LaunchRequest.VoiceInChat(found[index].id))
        return false
    }

    /** "Notiz: ...": read back, saved only after a spoken "ja". */
    private suspend fun saveNoteByVoice(text: String) {
        say(c.text(R.string.voice_note_confirm, text))
        val yes = listenOnce()?.let { VoiceCommands.isYes(it) } == true
        if (!yes) {
            say(c.text(R.string.voice_cmd_cancelled))
            return
        }
        try {
            c.attachmentSources.createNote(text)
            say(c.text(R.string.voice_note_saved))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val forbidden = (e as? ApiException.Http)?.code.let { it == 403 || it == 401 }
            say(c.text(if (forbidden) R.string.voice_note_not_allowed else SpokenErrors.of(e.toUiError().messageRes)))
        }
    }

    private var resumeJob: Job? = null

    /**
     * A call or another app took the sound: voice mode pauses; an answer still being written
     * stops there (it is saved as far as it got). After the call it asks "Weiter?": "ja"
     * continues the stopped answer, or reads a finished one again, and then listens on;
     * anything else stays paused.
     */
    private fun onAudioInterrupted() {
        c.audioPlayer.clearInterrupted()
        val wasWriting = _state.value.streaming
        callJob?.cancel()
        callJob = null
        c.recorder.cancel()
        if (wasWriting) stop()
        speech.stop()
        setCall(CallPhase.PAUSED)
        resumeJob?.cancel()
        resumeJob = viewModelScope.launch {
            delay(RESUME_CHECK_MS)
            var waited = 0L
            while (c.audioPlayer.inCall() && waited < RESUME_MAX_WAIT_MS) {
                delay(RESUME_CHECK_MS)
                waited += RESUME_CHECK_MS
            }
            if (_state.value.call?.phase != CallPhase.PAUSED) return@launch
            delay(RESUME_CHECK_MS)
            say(c.text(R.string.voice_resume_ask))
            val heard = listenOnce()
            if (_state.value.call?.phase != CallPhase.PAUSED) return@launch
            if (heard == null || !VoiceCommands.isYes(heard)) return@launch
            _state.first { !it.streaming }
            if (wasWriting && continueAnswer(voice = true)) {
                _state.first { !it.streaming }
                speech.awaitIdle()
            } else {
                val last = tree.branch().lastOrNull { it.isAssistant && it.content.isNotBlank() }
                if (last != null) {
                    val chunker = SentenceChunker(splitMode())
                    speakPieces(chunker.feed(last.content) + chunker.finish(), last.id)
                    speech.awaitIdle()
                }
            }
            startCall()
        }
    }

    /** A command waiting for a spoken "ja" (switching chats). */
    private var pendingConfirm: VoiceCommand? = null

    private suspend fun say(text: String) {
        speech.enqueue(text)
        speech.awaitIdle()
    }

    /** Runs a voice command; false when voice mode stops (paused, ended or left). */
    private suspend fun runCommand(command: VoiceCommand, confirmed: Boolean): Boolean {
        when (command) {
            VoiceCommand.STOP -> {
                setCall(CallPhase.PAUSED)
                return false
            }
            VoiceCommand.END -> {
                endCall()
                return false
            }
            VoiceCommand.CONTINUE -> {
                setCall(CallPhase.THINKING)
                if (!continueAnswer(voice = true)) {
                    say(c.text(R.string.voice_cmd_nothing))
                } else {
                    _state.first { !it.streaming }
                    speech.awaitIdle()
                }
            }
            VoiceCommand.AGAIN -> {
                val last = tree.branch().lastOrNull { it.isAssistant && it.content.isNotBlank() }
                if (last == null) {
                    say(c.text(R.string.voice_cmd_nothing))
                } else {
                    val chunker = SentenceChunker(splitMode())
                    speakPieces(chunker.feed(last.content) + chunker.finish(), last.id)
                    speech.awaitIdle()
                }
            }
            VoiceCommand.NEW_CHAT -> {
                if (!confirmed) {
                    pendingConfirm = VoiceCommand.NEW_CHAT
                    say(c.text(R.string.voice_cmd_new_chat_confirm))
                } else {
                    // A new chat screen in voice mode; back returns to this chat.
                    endCall()
                    c.launches.post(LaunchRequest.Voice)
                    return false
                }
            }
            VoiceCommand.LAST_CHAT -> {
                val hasMessages = tree.messages.isNotEmpty()
                if (hasMessages && !confirmed) {
                    pendingConfirm = VoiceCommand.LAST_CHAT
                    say(c.text(R.string.voice_cmd_last_chat_confirm))
                } else {
                    val recent = try {
                        c.chats.listChats(1)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        say(c.text(SpokenErrors.of(e.toUiError().messageRes)))
                        return true
                    }
                    val id = LastChat.pick(recent.map { it.id }, chatId)
                    if (id == null) {
                        say(c.text(R.string.voice_cmd_no_last_chat))
                    } else {
                        val title = recent.first { it.id == id }.title?.takeIf { it.isNotBlank() } ?: c.text(R.string.voice_cmd_untitled)
                        say(c.text(R.string.voice_cmd_opening, title))
                        endCall()
                        c.launches.post(LaunchRequest.VoiceInChat(id))
                        return false
                    }
                }
            }
            VoiceCommand.HELP -> say(c.text(R.string.voice_cmd_help))
            VoiceCommand.STATUS -> {
                val model = _state.value.selectedModel?.displayName ?: c.text(R.string.voice_cmd_no_model)
                say(c.text(R.string.voice_cmd_status, model))
            }
            VoiceCommand.LOUDER, VoiceCommand.QUIETER -> {
                c.adjustVolume(up = command == VoiceCommand.LOUDER)
                say(c.text(if (command == VoiceCommand.LOUDER) R.string.voice_cmd_louder else R.string.voice_cmd_quieter))
            }
            VoiceCommand.FASTER, VoiceCommand.SLOWER -> {
                val speed = VoiceSpeed.step(c.settings.current.voiceSpeed, faster = command == VoiceCommand.FASTER)
                c.settings.setVoiceSpeed(speed)
                say(c.text(R.string.voice_cmd_speed, (speed * 100).toInt()))
            }
        }
        return true
    }

    private fun startLevelMeter() {
        levelJob?.cancel()
        levelJob = viewModelScope.launch {
            while (true) {
                delay(LEVEL_INTERVAL_MS)
                val level = (c.recorder.amplitude() / 12_000f).coerceIn(0f, 1f)
                val seconds = ((SystemClock.elapsedRealtime() - audioStartedAt) / 1000L).toInt()
                _state.update { it.copy(micLevel = level, audioSeconds = if (it.audioRecording) seconds else 0) }
            }
        }
    }

    private fun stopLevelMeter() {
        levelJob?.cancel()
        levelJob = null
        _state.update { it.copy(micLevel = 0f) }
    }

    private fun onHeadsetButton() {
        when (_state.value.headsetCommand()) {
            HeadsetCommand.CALL_TAP -> callTap()
            HeadsetCommand.FINISH_DICTATION -> finishDictation(send = false)
            HeadsetCommand.NONE -> Unit
        }
    }

    // ---- notifications

    private fun askForNotificationsOnce() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) return
        val settings = c.settings.current
        if (!settings.notifyReplies || settings.notificationAsked || c.notifier.canNotify()) return
        _state.update { it.copy(notificationPermissionWanted = true) }
    }

    fun onNotificationPermissionAsked() {
        _state.update { it.copy(notificationPermissionWanted = false) }
        viewModelScope.launch { c.settings.setNotificationAsked() }
    }

    override fun onCleared() {
        interactionAck?.invoke(JsonPrimitive(false))
        interactionAck = null
        c.live.release(visibleLease)
        composer.clear()
        callJob?.cancel()
        levelJob?.cancel()
        val s = _state.value
        if (s.dictation == Dictation.RECORDING || s.call != null || s.audioRecording) c.recorder.cancel()
        speech.stop()
        c.wakeWord.voiceSession(this, false)
        c.headset.detach(this)
        super.onCleared()
    }

    /** Saves the chat; returns its id, or null after a failure (shown to the user). */
    private suspend fun save(model: ModelDto): String? = try {
        val response = c.chats.save(chatId, tree, null, listOf(model.id), folderId)
        chatId = response.id
        _state.update { it.copy(chatId = response.id, title = response.title ?: it.title) }
        response.id
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val cause = e.toUiError()
        _state.update { it.copy(error = UiError(R.string.error_save_failed, detail = cause.detail)) }
        null
    }

    private suspend fun generateTitle(model: ModelDto, id: String) {
        try {
            val title = c.chats.generateTitle(model.id, id, tree)
            if (title != null && title != ChatPayload.DEFAULT_TITLE) {
                c.chats.setTitle(id, title)
                _state.update { it.copy(title = title) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val cause = e.toUiError()
            _state.update { it.copy(error = UiError(R.string.error_save_failed, detail = cause.detail)) }
        }
    }

    private fun visible(): List<ChatMessage> {
        val list = tree.branch().filter { it.isUser || it.isAssistant }
        _branches.value = ChatBranches.positions(tree, list)
        return list
    }

    private fun nowSeconds(): Long = System.currentTimeMillis() / 1000

    private companion object {
        const val SAVE_TIMEOUT_MS = 15_000L

        /** Server-managed: without events for this long, the stored answer is checked. */
        const val LIVE_IDLE_MS = 20_000L
        const val CUE_TICK_MS = 250L
        const val RESUME_CHECK_MS = 1_000L
        const val RESUME_MAX_WAIT_MS = 30 * 60 * 1000L

        /** Server-managed: gives up waiting after this many silent rounds (about 5 minutes). */
        const val LIVE_MAX_IDLE_ROUNDS = 15
        const val RELOAD_DEBOUNCE_MS = 500L
        const val TAGS_TIMEOUT_MS = 60_000L
        const val EVENT_TITLE = "chat:title"
        const val LEVEL_INTERVAL_MS = 100L

        /** Call mode pauses after this many listening rounds without speech (about 30 s). */
        const val MAX_QUIET_ROUNDS = 2
    }
}
