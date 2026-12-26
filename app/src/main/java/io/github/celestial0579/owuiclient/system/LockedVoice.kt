// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.system

import io.github.celestial0579.owuiclient.R
import io.github.celestial0579.owuiclient.data.chat.AnswerOutput
import io.github.celestial0579.owuiclient.data.chat.AttachmentPayload
import io.github.celestial0579.owuiclient.data.chat.ChatMessage
import io.github.celestial0579.owuiclient.data.chat.ChatTree
import io.github.celestial0579.owuiclient.data.dto.ModelDto
import io.github.celestial0579.owuiclient.data.repository.ChatRepository
import io.github.celestial0579.owuiclient.data.sse.ChatStreamEvent
import io.github.celestial0579.owuiclient.ui.chat.modelToolIds
import io.github.celestial0579.owuiclient.ui.common.toUiError
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * What voice mode may do on the locked phone (setting, Tim 1226 05:52 "einstellbar in stufen").
 * Only levels the app can enforce: there is no "read only" level, because a server tool the app
 * enables can always read and write, and the server runs it without asking the app.
 */
enum class LockLevel(val value: Int) {
    /** Only the "tap to talk" notification; unlock to talk. */
    OFF(0),

    /** Questions and web search: no tools, no memories, no built-in tools of the server. */
    ANSWERS(1),

    /** Also the model's default tools (they can read and write). */
    TOOLS(2),
    ;

    companion object {
        val DEFAULT = ANSWERS

        fun of(value: Int?): LockLevel = entries.find { it.value == value } ?: DEFAULT

        /** Raising the level needs the device check (PIN, pattern, fingerprint); lowering does not. */
        fun needsCheck(from: LockLevel, to: LockLevel): Boolean = to.value > from.value
    }
}

/** The model that answers on the locked phone (setting, Tim 1226 06:04). */
object LockedModel {
    /** The chosen model; when it is gone or none is chosen: the last used one, else the first. */
    fun pick(models: List<ModelDto>, lockModelId: String?, lastModelId: String?): ModelDto? =
        lockModelId?.let { id -> models.find { it.id == id } }
            ?: lastModelId?.let { id -> models.find { it.id == id } }
            ?: models.firstOrNull()

    /** Every change needs the device check: another model can do more (smart home, tools). */
    fun needsCheck(from: String?, to: String?): Boolean = from != to
}

/** How a heard wake word starts voice mode. */
enum class WakeStart {
    /** Phone locked or screen off: voice only, inside the listening service, no screen at all. */
    LOCKED,

    /** The app is on screen: its voice mode opens. */
    IN_APP,

    /** Unlocked, app in the background, "display over other apps" allowed: open the screen. */
    OPEN_SCREEN,

    /** Otherwise: the "tap to talk" notification. */
    NOTIFY,
}

/**
 * Voice mode on a locked phone (0.5.6). Android does not let a background app open its screen
 * over the lock screen reliably (background activity starts are blocked when the app has no
 * task, even with "display over other apps"), so the conversation runs in the microphone
 * foreground service that already listens for the wake word: no screen, nothing to unlock.
 *
 * Privacy: nothing of the app is shown. Each wake word starts a new chat; the request is a plain
 * completion without the server's live connection, so the server adds no built-in tools (notes,
 * memories, knowledge, chats). No memory, no tools; web search only when the model allows it.
 * The model's default tools only at [LockLevel.TOOLS].
 */
object LockedVoicePolicy {
    fun start(level: LockLevel, locked: Boolean, screenOn: Boolean, foreground: Boolean, canOpenFromBackground: Boolean, signedIn: Boolean): WakeStart = when {
        !signedIn -> WakeStart.NOTIFY
        locked || !screenOn -> if (level == LockLevel.OFF) WakeStart.NOTIFY else WakeStart.LOCKED
        foreground -> WakeStart.IN_APP
        canOpenFromBackground -> WakeStart.OPEN_SCREEN
        else -> WakeStart.NOTIFY
    }

    /**
     * Request keys of a question on the locked phone. Never files, never memories: Open WebUI
     * adds the saved memories only when the request asks for them (`features.memory`, read in
     * 0.14.3 `utils/middleware.py:2780`, `:2794`, `utils/memory.py:325`); the app says "no"
     * explicitly, at every level, so that a later server default cannot turn them on.
     */
    fun extras(model: ModelDto, level: LockLevel): JsonObject = buildJsonObject {
        if (level == LockLevel.TOOLS) {
            val ids = modelToolIds(model)
            if (ids.isNotEmpty()) put("tool_ids", JsonArray(ids.map { JsonPrimitive(it) }))
        }
        put(
            "features",
            buildJsonObject {
                put("memory", false)
                if (AttachmentPayload.modelCapability(model, "web_search")) put("web_search", true)
            },
        )
    }
}

/** The server calls a locked-phone conversation needs. */
interface LockedBackend {
    suspend fun models(): List<ModelDto>

    fun stream(model: String, messages: List<JsonObject>, extra: JsonObject): Flow<ChatStreamEvent>

    /** Saves a new chat; returns its id. */
    suspend fun create(tree: ChatTree, models: List<String>): String

    suspend fun update(chatId: String, tree: ChatTree, models: List<String>)
}

class ChatLockedBackend(private val chats: ChatRepository) : LockedBackend {
    override suspend fun models(): List<ModelDto> = chats.models()

    // Sent as a voice message (`features.voice`): the server answers short and speakable.
    override fun stream(model: String, messages: List<JsonObject>, extra: JsonObject): Flow<ChatStreamEvent> =
        chats.streamReply(model, messages, voice = true, extra = extra)

    override suspend fun create(tree: ChatTree, models: List<String>): String = chats.save(null, tree, null, models).id

    override suspend fun update(chatId: String, tree: ChatTree, models: List<String>) {
        chats.save(chatId, tree, null, models)
    }
}

/**
 * One conversation on the locked phone: a new chat that only knows its own questions and
 * answers. It is saved on the server like any chat, so it can be read after unlocking.
 */
class LockedConversation(
    private val backend: LockedBackend,
    /** Model used last in the app; else the first visible one. */
    private val lastModelId: () -> String?,
    /** Setting "model on a locked phone"; null = the last used one. */
    private val lockModelId: () -> String? = { null },
    /** Setting "on a locked phone" ([LockLevel]). */
    private val level: () -> LockLevel,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    private val nowSeconds: () -> Long = { System.currentTimeMillis() / 1000 },
) {
    private var tree = ChatTree()
    private var model: ModelDto? = null

    /** Why the last [ask] gave no answer: the shown error text (string resource), or null. */
    var lastError: Int? = null
        private set

    /** Server id once the chat was saved; null before (or when saving failed). */
    var chatId: String? = null
        private set

    /** Asks [text]; [onText] gets the answer text while it streams. True when an answer came. */
    suspend fun ask(text: String, onText: (String) -> Unit): Boolean {
        lastError = null
        val message = text.trim()
        if (message.isEmpty()) return false
        val m = model ?: try {
            chooseModel(backend.models())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            lastError = e.toUiError().messageRes
            return false
        } ?: return false
        model = m

        val user = ChatMessage(
            id = newId(),
            parentId = tree.currentId,
            childrenIds = emptyList(),
            role = "user",
            content = message,
            model = m.id,
            timestamp = nowSeconds(),
        )
        val assistant = ChatMessage(
            id = newId(),
            parentId = user.id,
            childrenIds = emptyList(),
            role = "assistant",
            content = "",
            model = m.id,
            modelName = m.displayName,
            timestamp = nowSeconds(),
            done = false,
        )
        tree = tree.add(user).add(assistant)
        val history = AttachmentPayload.completionMessages(tree, user.id)
        val extras = LockedVoicePolicy.extras(m, level())

        val answer = AnswerOutput(idSeed = assistant.id.replace("-", ""))
        var error: String? = null
        var usage: JsonObject? = null
        var sources: JsonArray? = null
        try {
            backend.stream(m.id, history, extras).collect { event ->
                when (event) {
                    is ChatStreamEvent.Delta -> {
                        answer.onReasoning(event.reasoning)
                        answer.onContent(event.content)
                        if (event.content.isNotEmpty()) onText(event.content)
                    }
                    is ChatStreamEvent.Error -> error = event.message
                    is ChatStreamEvent.Usage -> usage = event.usage
                    is ChatStreamEvent.Other -> if (sources == null) sources = event.raw["sources"] as? JsonArray
                    else -> Unit
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: e.javaClass.simpleName
            lastError = e.toUiError().messageRes
        }

        val extra = buildMap<String, JsonElement> {
            usage?.let { put("usage", it) }
            sources?.let { put("sources", it) }
        }
        tree = tree.update(assistant.id) {
            it.copy(
                content = answer.finalContent(),
                done = true,
                error = error,
                raw = answer.applyTo(if (extra.isEmpty()) it.raw else JsonObject(it.raw + extra), done = true),
            )
        }
        save(m)
        val ok = error == null && answer.finalContent().isNotBlank()
        if (!ok && lastError == null) lastError = R.string.error_stream
        return ok
    }

    private suspend fun save(m: ModelDto) {
        try {
            val id = chatId
            if (id == null) chatId = backend.create(tree, listOf(m.id)) else backend.update(id, tree, listOf(m.id))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Not saved: the answer was still spoken; the next turn tries again.
        }
    }

    // The one place that picks the model on the locked phone.
    private fun chooseModel(models: List<ModelDto>): ModelDto? = LockedModel.pick(models, lockModelId(), lastModelId())
}
