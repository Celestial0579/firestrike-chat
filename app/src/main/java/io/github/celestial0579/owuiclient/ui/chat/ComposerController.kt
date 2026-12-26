// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.chat

import android.net.Uri
import io.github.celestial0579.owuiclient.AppContainer
import io.github.celestial0579.owuiclient.R
import io.github.celestial0579.owuiclient.data.api.ApiException
import io.github.celestial0579.owuiclient.data.api.str
import io.github.celestial0579.owuiclient.data.auth.accountKey
import io.github.celestial0579.owuiclient.data.chat.AttachmentKind
import io.github.celestial0579.owuiclient.data.chat.AttachmentPayload
import io.github.celestial0579.owuiclient.data.chat.ComposerOptions
import io.github.celestial0579.owuiclient.data.dto.ComposerConfig
import io.github.celestial0579.owuiclient.data.dto.FileProcessStatus
import io.github.celestial0579.owuiclient.data.dto.ModelDto
import io.github.celestial0579.owuiclient.data.dto.ToolDto
import io.github.celestial0579.owuiclient.data.repository.AttachmentException
import io.github.celestial0579.owuiclient.data.repository.LocalUpload
import io.github.celestial0579.owuiclient.ui.common.UiError
import io.github.celestial0579.owuiclient.ui.common.toUiError
import java.io.File
import java.time.LocalDateTime
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

enum class AttachmentPhase { UPLOADING, PROCESSING, READY, FAILED }

/** One attachment in the composer, before the message is sent. */
data class ComposerAttachment(
    val itemId: String,
    val name: String,
    val phase: AttachmentPhase,
    val error: String? = null,
    /** The `message.files` entry once the attachment is ready. */
    val entry: JsonObject? = null,
    /** Small JPEG preview of an image. */
    val thumbnail: ByteArray? = null,
) {
    /** What it is (from the entry); null while it is still being uploaded. */
    val kind: AttachmentKind? get() = entry?.let { AttachmentPayload.kindOf(it) }

    /** "Use entire document" is on. */
    val fullContext: Boolean get() = entry?.let { AttachmentPayload.isFullContext(it) } == true

    /** Ready and of a kind that offers "use entire document". */
    val offersFullContext: Boolean
        get() = phase == AttachmentPhase.READY && entry?.let { AttachmentPayload.supportsFullContext(it) } == true

    // ByteArray has identity equality; compare attachments by id and state only.
    override fun equals(other: Any?): Boolean =
        other is ComposerAttachment && other.itemId == itemId && other.name == name && other.phase == phase &&
            other.error == error && other.entry == entry && other.thumbnail === thumbnail

    override fun hashCode(): Int = itemId.hashCode() * 31 + phase.hashCode()

    override fun toString(): String = "ComposerAttachment(phase=$phase, kind=$kind)"
}

enum class ComposerSheet { MENU, TOOLS, KNOWLEDGE, NOTES, CHATS, WEB_PAGE, DETAILS }

data class ComposerUiState(
    val attachments: List<ComposerAttachment> = emptyList(),
    val webSearch: Boolean = false,
    val toolIds: List<String> = emptyList(),
    val sheet: ComposerSheet? = null,
    /**
     * The server enables web search (`features.enable_web_search`); null = unknown: the config
     * an API key gets carries no switches, then the switch is offered and the server decides.
     */
    val serverWebSearch: Boolean? = false,
    val tools: List<ToolDto> = emptyList(),
    val toolsLoading: Boolean = false,
    val knowledge: List<JsonObject> = emptyList(),
    val knowledgeLoading: Boolean = false,
    val notes: List<JsonObject> = emptyList(),
    val notesLoading: Boolean = false,
    val chats: List<JsonObject> = emptyList(),
    val chatsLoading: Boolean = false,
    /** The server offers notes (false only when its config says so, `features.enable_notes`). */
    val serverNotes: Boolean = true,
    /** The admin always sends the entire text of attachments (`file.full_context`). */
    val serverFullContext: Boolean = false,
    /** The web page field held no valid http(s) address. */
    val webPageInvalid: Boolean = false,
    /** Attachment shown in the details sheet ([ComposerSheet.DETAILS]). */
    val detailsId: String? = null,
    // ---- server-managed mode only (the server runs these only with a socket session)
    val imageGeneration: Boolean = false,
    val codeInterpreter: Boolean = false,
    /** Server-managed mode is on and offered by the server. */
    val serverManaged: Boolean = false,
    /** `features.enable_image_generation` (sessions only). */
    val serverImageGeneration: Boolean = false,
    /** `features.enable_code_interpreter` (sessions only). */
    val serverCodeInterpreter: Boolean = false,
) {
    /** Uploads still running or failed: sending must wait (like the web UI). */
    val blocksSend: Boolean get() = attachments.any { it.phase != AttachmentPhase.READY }
    val hasReady: Boolean get() = attachments.any { it.phase == AttachmentPhase.READY }

    override fun toString(): String = "ComposerUiState(attachments=${attachments.size}, tools=${toolIds.size}, web=$webSearch)"
}

/** The "+" menu switch and the active chip above the input share this one switch. */
internal fun ComposerUiState.withWebSearchToggled(): ComposerUiState = copy(webSearch = !webSearch)

/**
 * The model's default features after a model change, merged like its default tools
 * ([mergeToolDefaults]): defaults switch on, the user can switch them off for the chat.
 */
internal fun ComposerUiState.withFeatureDefaults(oldDefaults: List<String>, newDefaults: List<String>): ComposerUiState {
    val current = listOfNotNull(
        "web_search".takeIf { webSearch },
        "image_generation".takeIf { imageGeneration },
        "code_interpreter".takeIf { codeInterpreter },
    )
    val merged = mergeToolDefaults(current, oldDefaults, newDefaults)
    return copy(
        webSearch = "web_search" in merged,
        imageGeneration = "image_generation" in merged,
        codeInterpreter = "code_interpreter" in merged,
    )
}

/**
 * Switches the request carries: each only while still offered for the selected model. In voice
 * mode (call, wake word, hands-free) web search is always asked for when offered: the server's
 * filter decides whether a search is needed. The switch itself does not change.
 */
internal fun ComposerUiState.toOptions(
    webSearchOffered: Boolean,
    imageGenerationOffered: Boolean,
    codeInterpreterOffered: Boolean,
    voice: Boolean = false,
): ComposerOptions = ComposerOptions(
    webSearch = (webSearch || voice) && webSearchOffered,
    toolIds = toolIds,
    imageGeneration = imageGeneration && imageGenerationOffered,
    codeInterpreter = codeInterpreter && codeInterpreterOffered,
)

/** What the chat screen asks of the composer; implemented by [ComposerController], faked in screenshot tests. */
interface ComposerActions {
    fun openMenu()
    fun openTools()
    fun toggleWebSearch()
    fun toggleImageGeneration()
    fun toggleCodeInterpreter()
    fun remove(itemId: String)

    /** Tap on an attachment chip: details with "use entire document" (when it offers it). */
    fun openDetails(itemId: String)
}

/**
 * State and actions of the composer's "+" menu: attachments (upload, processing, removal; notes,
 * earlier chats, web pages, audio recordings; "use entire document"), web search, tools and
 * knowledge bases. Owned by [ChatViewModel]; [onError] shows a banner. [currentChatId] is left
 * out of the chat picker.
 */
class ComposerController(
    private val c: AppContainer,
    private val scope: CoroutineScope,
    private val selectedModel: () -> ModelDto?,
    private val currentChatId: () -> String?,
    private val onError: (UiError) -> Unit,
) : ComposerActions {
    private val _state = MutableStateFlow(ComposerUiState())
    val state: StateFlow<ComposerUiState> = _state.asStateFlow()

    private val jobs = HashMap<String, Job>()
    private var cameraFile: File? = null
    private var knowledgeJob: Job? = null
    private var notesJob: Job? = null
    private var chatsJob: Job? = null

    /** Defaults of the model the tool selection was last merged for ([onModel]). */
    private var modelDefaults: List<String> = emptyList()
    private var featureDefaults: List<String> = emptyList()
    private var modelDefaultsFor: String? = null

    // The server's switches depend on the account: read again after sign-in or an account
    // switch, and after a failed first read (offline at start, proxy login due, ...).
    private val configLoader = ComposerConfigLoader(
        scope = scope,
        accounts = c.credentials.state.map { it.accountKey() },
        load = { fresh -> c.attachments.configOrNull(fresh) },
        reset = { c.attachments.reset() },
        apply = { config -> scope.launch { applyConfig(config) } },
        complete = { config -> config.features != null },
    )

    init {
        configLoader.start()
    }

    private suspend fun applyConfig(config: ComposerConfig) {
        val serverManaged = try {
            c.live.enabled()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
        _state.update {
            it.copy(
                serverWebSearch = serverWebSearchSwitch(config.features != null, config.features?.enableWebSearch),
                serverManaged = serverManaged,
                serverImageGeneration = config.features?.enableImageGeneration == true,
                serverCodeInterpreter = config.features?.enableCodeInterpreter == true,
                serverNotes = config.features?.enableNotes != false,
                serverFullContext = config.file?.fullContext == true,
            )
        }
        loadTools(showErrors = false)
    }

    /**
     * The chat's model changed (first model of the chat included): merge its default tools into
     * the selection like the web UI; the user can deselect them.
     */
    fun onModel(model: ModelDto?) {
        if (model?.id == modelDefaultsFor) return
        val next = modelToolIds(model)
        val old = modelDefaults
        val nextFeatures = modelFeatureIds(model)
        val oldFeatures = featureDefaults
        modelDefaults = next
        featureDefaults = nextFeatures
        modelDefaultsFor = model?.id
        _state.update { s ->
            // Like the web UI: only defaults the user can select (once the tool list is known).
            val merged = mergeToolDefaults(s.toolIds, old, next)
            s.copy(toolIds = if (s.tools.isEmpty()) merged else merged.filter { id -> s.tools.any { it.id == id } })
                .withFeatureDefaults(oldFeatures, nextFeatures)
        }
    }

    // ------------------------------------------------------------------ sheets

    override fun openMenu() {
        _state.update { it.copy(sheet = ComposerSheet.MENU) }
        configLoader.retryNow()
        if (_state.value.tools.isEmpty() && !_state.value.toolsLoading) {
            scope.launch { loadTools(showErrors = false) }
        }
    }

    override fun openTools() {
        _state.update { it.copy(sheet = ComposerSheet.TOOLS) }
        scope.launch { loadTools(showErrors = true) }
    }

    /** The picker sheets run their first search themselves (see SearchPickerContent). */
    fun openKnowledge() {
        _state.update { it.copy(sheet = ComposerSheet.KNOWLEDGE, knowledgeLoading = true) }
    }

    fun openNotes() {
        _state.update { it.copy(sheet = ComposerSheet.NOTES, notesLoading = true) }
    }

    fun openChats() {
        _state.update { it.copy(sheet = ComposerSheet.CHATS, chatsLoading = true) }
    }

    fun openWebPage() {
        _state.update { it.copy(sheet = ComposerSheet.WEB_PAGE, webPageInvalid = false) }
    }

    override fun openDetails(itemId: String) {
        val attachment = _state.value.attachments.find { it.itemId == itemId } ?: return
        if (!attachment.offersFullContext) return
        _state.update { it.copy(sheet = ComposerSheet.DETAILS, detailsId = itemId) }
    }

    fun closeSheet() = _state.update { it.copy(sheet = null, detailsId = null) }

    private suspend fun loadTools(showErrors: Boolean) {
        _state.update { it.copy(toolsLoading = true) }
        try {
            val tools = c.attachments.tools()
            _state.update { s -> s.copy(tools = tools, toolsLoading = false, toolIds = s.toolIds.filter { id -> tools.any { it.id == id } }) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(toolsLoading = false) }
            if (showErrors) onError(e.toUiError())
        }
    }

    // ------------------------------------------------------------------ switches

    /** Web search can be offered: server switch on or unknown (API key) and the model does not refuse it. */
    fun webSearchOffered(model: ModelDto?): Boolean =
        webSearchAvailable(_state.value.serverWebSearch, AttachmentPayload.modelCapability(model, "web_search"))

    override fun toggleWebSearch() = _state.update { it.withWebSearchToggled() }

    /** Image generation while answering: server-managed mode, server switch, model capability. */
    fun imageGenerationOffered(model: ModelDto?): Boolean {
        val s = _state.value
        return s.serverManaged && s.serverImageGeneration && AttachmentPayload.modelCapability(model, "image_generation")
    }

    /** Code interpreter while answering: server-managed mode, server switch, model capability. */
    fun codeInterpreterOffered(model: ModelDto?): Boolean {
        val s = _state.value
        return s.serverManaged && s.serverCodeInterpreter && AttachmentPayload.modelCapability(model, "code_interpreter")
    }

    override fun toggleImageGeneration() = _state.update { it.copy(imageGeneration = !it.imageGeneration) }

    override fun toggleCodeInterpreter() = _state.update { it.copy(codeInterpreter = !it.codeInterpreter) }

    fun toggleTool(id: String) = _state.update { s ->
        s.copy(toolIds = if (id in s.toolIds) s.toolIds - id else s.toolIds + id)
    }

    /** What the next completion request carries (web search only if still offered for [model]). */
    /** What the next request carries; [voice]: voice mode, web search on whenever offered. */
    fun options(model: ModelDto?, voice: Boolean = false): ComposerOptions {
        return _state.value.toOptions(
            webSearchOffered = webSearchOffered(model),
            imageGenerationOffered = imageGenerationOffered(model),
            codeInterpreterOffered = codeInterpreterOffered(model),
            voice = voice,
        )
    }

    // ------------------------------------------------------------------ knowledge

    fun searchKnowledge(query: String) {
        knowledgeJob?.cancel()
        _state.update { it.copy(knowledgeLoading = true) }
        knowledgeJob = scope.launch {
            try {
                val items = c.attachments.knowledge(query)
                _state.update { it.copy(knowledge = items, knowledgeLoading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(knowledgeLoading = false) }
                onError(e.toUiError())
            }
        }
    }

    fun attachKnowledge(item: JsonObject) = attachReady(AttachmentPayload.collectionEntry(item))

    // ------------------------------------------------------------------ notes and chats

    fun searchNotes(query: String) {
        notesJob?.cancel()
        _state.update { it.copy(notesLoading = true) }
        notesJob = scope.launch {
            try {
                val items = c.attachmentSources.notes(query)
                _state.update { it.copy(notes = items, notesLoading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(notesLoading = false) }
                onError(e.toUiError())
            }
        }
    }

    /** The web UI offers notes only when every selected model takes file uploads. */
    fun attachNote(item: JsonObject) {
        if (!AttachmentPayload.modelCapability(selectedModel(), "file_upload")) {
            closeSheet()
            onError(UiError(R.string.error_attachment_no_upload))
            return
        }
        attachReady(AttachmentPayload.noteEntry(item))
    }

    fun searchChats(query: String) {
        chatsJob?.cancel()
        _state.update { it.copy(chatsLoading = true) }
        chatsJob = scope.launch {
            try {
                val items = c.attachmentSources.chats(query, excludeId = currentChatId())
                _state.update { it.copy(chats = items, chatsLoading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(chatsLoading = false) }
                onError(e.toUiError())
            }
        }
    }

    fun attachChat(item: JsonObject) = attachReady(AttachmentPayload.chatEntry(item))

    /** Adds a server item that needs no upload; an item already attached is not added twice. */
    private fun attachReady(entry: JsonObject) {
        val id = entry.str("id") ?: return
        _state.update { s ->
            val exists = s.attachments.any { it.entry?.str("id") == id }
            if (exists) {
                s.copy(sheet = null)
            } else {
                val attachment = ComposerAttachment(
                    itemId = UUID.randomUUID().toString(),
                    name = entry.str("name")?.takeIf { it.isNotBlank() } ?: id,
                    phase = AttachmentPhase.READY,
                    entry = entry,
                )
                s.copy(attachments = s.attachments + attachment, sheet = null)
            }
        }
    }

    // ------------------------------------------------------------------ web pages

    /**
     * Attaches the addresses in [text] (one per line); the server fetches each page. Keeps the
     * sheet open with a hint when no line is a valid http(s) address.
     */
    fun attachWebPages(text: String) {
        val urls = AttachmentPayload.parseUrls(text)
        if (urls.isEmpty()) {
            _state.update { it.copy(webPageInvalid = true) }
            return
        }
        _state.update { it.copy(sheet = null, webPageInvalid = false) }
        urls.forEach { startWebPage(it) }
    }

    private fun startWebPage(url: String) {
        val itemId = UUID.randomUUID().toString()
        val placeholder = ComposerAttachment(itemId = itemId, name = url, phase = AttachmentPhase.UPLOADING)
        _state.update { it.copy(attachments = it.attachments + placeholder) }
        jobs[itemId] = scope.launch {
            try {
                val entry = c.attachmentSources.webPage(url)
                update(itemId) { it.copy(name = entry.str("name")?.takeIf { n -> n.isNotBlank() } ?: url, phase = AttachmentPhase.READY, entry = entry) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(itemId, UiError(R.string.error_web_page, detail = detailOf(e.toUiError())))
            } finally {
                jobs.remove(itemId)
            }
        }
    }

    // ------------------------------------------------------------------ entire document

    fun setFullContext(itemId: String, on: Boolean) = update(itemId) { a ->
        val entry = a.entry
        if (entry == null || !a.offersFullContext) a else a.copy(entry = AttachmentPayload.withFullContext(entry, on))
    }

    // ------------------------------------------------------------------ files

    /** Picked photos or documents. */
    fun addUris(uris: List<Uri>) {
        _state.update { it.copy(sheet = null) }
        if (uris.isEmpty()) return
        scope.launch {
            if (!roomFor(uris.size)) return@launch
            uris.forEach { uri ->
                startUpload(uri.lastPathSegment.orEmpty().substringAfterLast('/'), cleanup = null) {
                    c.attachments.read(uri, c.attachments.config())
                }
            }
        }
    }

    /**
     * A finished microphone recording: uploaded like the web UI's "Record" (a file named
     * `Recording-<date time>.m4a`, transcribed by the server unless the model takes audio).
     */
    fun addRecording(file: File) {
        val name = AttachmentPayload.recordingName(LocalDateTime.now())
        scope.launch {
            if (!roomFor(1)) {
                file.delete()
                return@launch
            }
            startUpload(name, cleanup = file) { c.attachments.recording(file, name, c.attachments.config()) }
        }
    }

    /** Checks the server's "files per message" limit for [count] more; shows the error itself. */
    private suspend fun roomFor(count: Int): Boolean {
        val maxFiles = c.attachments.config().file?.maxFiles
        if (maxFiles != null && _state.value.attachments.size + count > maxFiles) {
            onError(UiError(R.string.error_attachment_too_many, code = maxFiles))
            return false
        }
        return true
    }

    /** Content URI the camera app writes the photo to, or null when none can be created. */
    fun cameraTarget(): Uri? {
        _state.update { it.copy(sheet = null) }
        c.attachments.discardCameraFile(cameraFile)
        return try {
            val (file, uri) = c.attachments.newCameraTarget()
            cameraFile = file
            uri
        } catch (e: Exception) {
            cameraFile = null
            onError(UiError(R.string.error_attachment_read))
            null
        }
    }

    fun onCameraResult(taken: Boolean, uri: Uri?) {
        val file = cameraFile
        cameraFile = null
        if (!taken || uri == null || file == null || file.length() <= 0L) {
            c.attachments.discardCameraFile(file)
            return
        }
        scope.launch {
            if (!roomFor(1)) {
                c.attachments.discardCameraFile(file)
                return@launch
            }
            startUpload(file.name, cleanup = file) { c.attachments.read(uri, c.attachments.config()) }
        }
    }

    fun onCameraUnavailable() {
        c.attachments.discardCameraFile(cameraFile)
        cameraFile = null
        onError(UiError(R.string.error_camera_unavailable))
    }

    fun onPickerUnavailable() {
        onError(UiError(R.string.error_picker_unavailable))
    }

    override fun remove(itemId: String) {
        jobs.remove(itemId)?.cancel()
        _state.update { s ->
            val closeDetails = s.detailsId == itemId
            s.copy(
                attachments = s.attachments.filterNot { it.itemId == itemId },
                sheet = if (closeDetails) null else s.sheet,
                detailsId = if (closeDetails) null else s.detailsId,
            )
        }
    }

    /** Ready attachments as `message.files` entries; clears the composer's attachment list. */
    fun takeReadyFiles(): List<JsonObject> {
        val ready = _state.value.attachments.filter { it.phase == AttachmentPhase.READY }.mapNotNull { it.entry }
        _state.update { it.copy(attachments = emptyList()) }
        return ready
    }

    /**
     * Uploads what [read] prepares, shown as [placeholderName] until then. [cleanup] (camera photo,
     * recording) is deleted afterwards, also when the upload is cancelled before it was read.
     */
    private fun startUpload(placeholderName: String, cleanup: File?, read: suspend () -> LocalUpload) {
        val itemId = UUID.randomUUID().toString()
        val placeholder = ComposerAttachment(itemId = itemId, name = placeholderName, phase = AttachmentPhase.UPLOADING)
        _state.update { it.copy(attachments = it.attachments + placeholder) }
        jobs[itemId] = scope.launch {
            var local: LocalUpload? = null
            try {
                val prepared = read()
                local = prepared
                update(itemId) { it.copy(name = prepared.name, thumbnail = prepared.thumbnail) }
                val model = selectedModel()
                if (prepared.isImage && !AttachmentPayload.modelCapability(model, "vision")) {
                    fail(itemId, UiError(R.string.error_attachment_no_vision))
                    return@launch
                }
                if (!prepared.isImage && !AttachmentPayload.modelCapability(model, "file_upload")) {
                    fail(itemId, UiError(R.string.error_attachment_no_upload))
                    return@launch
                }
                // Images and media the model takes as is are only stored; documents are indexed.
                val process = !prepared.isImage && !AttachmentPayload.isNativeMedia(model, prepared.mimeType)
                val uploaded = c.attachments.upload(prepared, process)
                val fileId = uploaded.str("id")?.takeIf { it.isNotBlank() } ?: throw ApiException.NotOpenWebUi()
                prepared.thumbnail?.let { c.attachments.rememberThumbnail(fileId, it) }

                var processStatus: JsonObject? = null
                val pending = (uploaded["data"] as? JsonObject)?.str("status")
                if (process && pending != null) {
                    update(itemId) { it.copy(phase = AttachmentPhase.PROCESSING) }
                    val result = c.attachments.awaitProcessing(fileId)
                    processStatus = buildJsonObject {
                        put("status", result.status)
                        put("error", result.error)
                    }
                    if (result.status == FileProcessStatus.STATUS_FAILED) {
                        // Kept like the web UI (status "error"): it blocks sending until removed.
                        update(itemId) { it.copy(phase = AttachmentPhase.FAILED, error = result.error?.take(MAX_ERROR_CHARS)) }
                        return@launch
                    }
                }
                val entry = AttachmentPayload.uploadedFileEntry(uploaded, prepared.name, prepared.size, itemId, processStatus)
                update(itemId) { it.copy(phase = AttachmentPhase.READY, entry = entry) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: AttachmentException.TooLarge) {
                fail(itemId, UiError(R.string.error_attachment_too_large, code = e.maxMb))
            } catch (e: AttachmentException.Empty) {
                fail(itemId, UiError(R.string.error_attachment_empty))
            } catch (e: AttachmentException) {
                fail(itemId, UiError(R.string.error_attachment_read))
            } catch (e: Exception) {
                val cause = e.toUiError()
                fail(itemId, UiError(R.string.error_attachment_upload, detail = detailOf(cause)))
            } finally {
                c.attachments.discard(local)
                cleanup?.delete()
                jobs.remove(itemId)
            }
        }
    }

    private fun detailOf(error: UiError): String? = error.detail?.takeIf { it.isNotBlank() } ?: error.code?.let { "HTTP $it" }

    /** Upload errors remove the attachment and show a banner (the web UI shows a toast). */
    private fun fail(itemId: String, error: UiError) {
        _state.update { s -> s.copy(attachments = s.attachments.filterNot { it.itemId == itemId }) }
        onError(error)
    }

    private fun update(itemId: String, transform: (ComposerAttachment) -> ComposerAttachment) {
        _state.update { s -> s.copy(attachments = s.attachments.map { if (it.itemId == itemId) transform(it) else it }) }
    }

    fun clear() {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        c.attachments.discardCameraFile(cameraFile)
        cameraFile = null
    }

    private companion object {
        const val MAX_ERROR_CHARS = 300
    }
}
