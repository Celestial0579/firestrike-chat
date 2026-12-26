// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.system

import io.github.celestial0579.owuiclient.data.chat.AnswerOutput
import io.github.celestial0579.owuiclient.data.chat.AttachmentPayload
import io.github.celestial0579.owuiclient.data.chat.ChatMessage
import io.github.celestial0579.owuiclient.data.chat.ChatTree
import io.github.celestial0579.owuiclient.data.chat.ComposerOptions
import io.github.celestial0579.owuiclient.data.dto.ModelDto
import io.github.celestial0579.owuiclient.data.repository.ChatRepository
import io.github.celestial0579.owuiclient.data.repository.LoadedChat
import io.github.celestial0579.owuiclient.data.sse.ChatStreamEvent
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** The server calls a reply from the notification (or the car) needs. */
interface ReplyBackend {
    suspend fun loadChat(id: String): LoadedChat

    suspend fun models(): List<ModelDto>

    fun stream(model: String, messages: List<JsonObject>, voice: Boolean, extra: JsonObject): Flow<ChatStreamEvent>

    suspend fun save(chatId: String, tree: ChatTree, models: List<String>)
}

class ChatReplyBackend(private val chats: ChatRepository) : ReplyBackend {
    override suspend fun loadChat(id: String): LoadedChat = chats.loadChat(id)

    override suspend fun models(): List<ModelDto> = chats.models()

    override fun stream(model: String, messages: List<JsonObject>, voice: Boolean, extra: JsonObject): Flow<ChatStreamEvent> =
        chats.streamReply(model, messages, voice, extra)

    override suspend fun save(chatId: String, tree: ChatTree, models: List<String>) {
        chats.save(chatId, tree, null, models)
    }
}

/**
 * Sends a reply typed or spoken in the "answer ready" notification (for example in Android
 * Auto) into its chat without the chat screen: loads the chat from the server, adds the message
 * and the streamed answer like the chat screen does, and saves the chat. The request is sent
 * as a voice message (`features.voice`), so the server answers short and speakable.
 */
class BackgroundReply(
    private val backend: ReplyBackend,
    /** Model used last in the app, when the chat names none that still exists. */
    private val lastModelId: () -> String?,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    private val nowSeconds: () -> Long = { System.currentTimeMillis() / 1000 },
) {
    sealed interface Result {
        data class Answered(val title: String, val modelName: String, val answer: String) : Result

        /** Not sent or not answered; [title] when the chat could be loaded. */
        data class Failed(val title: String?) : Result
    }

    suspend fun send(chatId: String, text: String): Result {
        val message = text.trim()
        if (message.isEmpty()) return Result.Failed(null)
        val loaded = try {
            backend.loadChat(chatId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return Result.Failed(null)
        }
        val model = try {
            chooseModel(loaded.models, backend.models())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } ?: return Result.Failed(loaded.title)

        val user = ChatMessage(
            id = newId(),
            parentId = loaded.tree.currentId,
            childrenIds = emptyList(),
            role = "user",
            content = message,
            model = model.id,
            timestamp = nowSeconds(),
        )
        val assistant = ChatMessage(
            id = newId(),
            parentId = user.id,
            childrenIds = emptyList(),
            role = "assistant",
            content = "",
            model = model.id,
            modelName = model.displayName,
            timestamp = nowSeconds(),
            done = false,
        )
        var tree = loaded.tree.add(user).add(assistant)
        val history = AttachmentPayload.completionMessages(tree, user.id)
        // Files of earlier messages stay in the context; no tools or web search from the car.
        val extras = AttachmentPayload.requestExtras(tree, user.id, ComposerOptions())

        val answer = AnswerOutput(idSeed = assistant.id.replace("-", ""))
        var streamError: String? = null
        var failure: String? = null
        var usage: JsonObject? = null
        var sources: JsonArray? = null
        try {
            backend.stream(model.id, history, voice = true, extra = extras).collect { event ->
                when (event) {
                    is ChatStreamEvent.Delta -> {
                        answer.onReasoning(event.reasoning)
                        answer.onContent(event.content)
                    }
                    is ChatStreamEvent.Error -> streamError = event.message
                    is ChatStreamEvent.Usage -> usage = event.usage
                    is ChatStreamEvent.Other -> if (sources == null) sources = event.raw["sources"] as? JsonArray
                    else -> Unit
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = e.message ?: e.javaClass.simpleName
        }

        val error = streamError ?: failure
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
        try {
            backend.save(chatId, tree, listOf(model.id))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return Result.Failed(loaded.title)
        }
        val content = answer.finalContent()
        if (error != null || content.isBlank()) return Result.Failed(loaded.title)
        return Result.Answered(loaded.title, model.displayName, content)
    }

    /** The chat's own model, then the last used one, then the first visible one (like the chat screen). */
    private fun chooseModel(chatModels: List<String>, models: List<ModelDto>): ModelDto? =
        chatModels.firstNotNullOfOrNull { id -> models.find { it.id == id } }
            ?: lastModelId()?.let { id -> models.find { it.id == id } }
            ?: models.firstOrNull()
}

/** Chats changed outside the chat screen (a reply from the notification); open screens reload them. */
class ChatUpdates {
    private val _changed = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val changed: SharedFlow<String> = _changed.asSharedFlow()

    fun notifyChanged(chatId: String) {
        _changed.tryEmit(chatId)
    }
}
