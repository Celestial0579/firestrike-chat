// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.repository

import io.github.celestial0579.owuiclient.data.api.ApiException
import io.github.celestial0579.owuiclient.data.api.OwuiApi
import io.github.celestial0579.owuiclient.data.api.ProxyLoginRequiredException
import io.github.celestial0579.owuiclient.data.api.arr
import io.github.celestial0579.owuiclient.data.api.str
import io.github.celestial0579.owuiclient.data.api.stringOrNull
import io.github.celestial0579.owuiclient.data.auth.ProxyHandler
import io.github.celestial0579.owuiclient.data.chat.ChatPayload
import io.github.celestial0579.owuiclient.data.chat.ChatTree
import io.github.celestial0579.owuiclient.data.chat.TitleParser
import io.github.celestial0579.owuiclient.data.dto.ChatListItem
import io.github.celestial0579.owuiclient.data.dto.ChatResponse
import io.github.celestial0579.owuiclient.data.dto.ModelDto
import io.github.celestial0579.owuiclient.data.dto.ServerConfig
import io.github.celestial0579.owuiclient.data.sse.ChatStreamEvent
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class LoadedChat(
    val id: String,
    val title: String,
    val tree: ChatTree,
    val raw: JsonObject,
    val models: List<String>,
    /** Folder of the chat, or null. */
    val folderId: String? = null,
)

/** Chats, models and completions; every call goes through the forward-auth proxy handler. */
class ChatRepository(
    private val api: OwuiApi,
    private val proxy: ProxyHandler,
) {
    private val imageCache = ByteLruCache(maxBytes = IMAGE_CACHE_BYTES)
    private val imageMisses = ConcurrentHashMap.newKeySet<String>()

    suspend fun config(authenticated: Boolean): ServerConfig = proxy.run { api.getConfig(authenticated) }

    /** Visible models (hidden ones are filtered like in the web UI selector). */
    suspend fun models(): List<ModelDto> = proxy.run { api.models() }.filterNot { it.hidden }

    /**
     * Model avatar bytes or null. Only a definite "no image" answer is remembered; temporary
     * failures (offline, proxy login due, 401/403/5xx) are retried the next time.
     */
    suspend fun modelImage(modelId: String): ByteArray? {
        imageCache[modelId]?.let { return it }
        if (modelId in imageMisses) return null
        val bytes = try {
            api.modelImage(modelId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return null
        }
        if (bytes == null) imageMisses.add(modelId) else imageCache.put(modelId, bytes)
        return bytes
    }

    suspend fun listChats(page: Int): List<ChatListItem> = proxy.run { api.listChats(page) }

    suspend fun pinnedChats(): List<ChatListItem> = try {
        proxy.run { api.pinnedChats() }
    } catch (e: ApiException.Http) {
        emptyList() // older servers
    }

    suspend fun delete(id: String) = proxy.run { api.deleteChat(id) }

    suspend fun togglePin(id: String) = proxy.run { api.togglePin(id) }

    suspend fun toggleArchive(id: String) = proxy.run { api.toggleArchive(id) }

    /** Server-side copy of an own chat (same folder); returns the new chat id. */
    suspend fun clone(id: String, title: String?): String = proxy.run { api.cloneChat(id, title) }.id

    suspend fun markUnread(id: String) = proxy.run { api.markChatUnread(id) }

    /** The chat exactly as the server stores it (for the JSON and text export). */
    suspend fun chatJson(id: String): JsonObject = proxy.run { api.getChatJson(id) }

    suspend fun loadChat(id: String): LoadedChat {
        val r = proxy.run { api.getChat(id) }
        val chat = r.chat ?: JsonObject(emptyMap())
        val tree = ChatTree.fromHistory(chat["history"] as? JsonObject)
        val models = chat.arr("models")?.mapNotNull { it.stringOrNull }.orEmpty()
        return LoadedChat(r.id, r.title ?: chat.str("title") ?: ChatPayload.DEFAULT_TITLE, tree, chat, models, r.folderId)
    }

    /**
     * Streams an answer (direct mode). A proxy login before the first event is handled and retried once.
     * [extra]: further body keys (attachments, tools, web search; see AttachmentPayload.requestExtras).
     */
    fun streamReply(
        model: String,
        messages: List<JsonObject>,
        voice: Boolean = false,
        extra: JsonObject = JsonObject(emptyMap()),
    ): Flow<ChatStreamEvent> = flow {
        val body = buildJsonObject {
            put("model", model)
            put("stream", true)
            put("messages", JsonArray(messages))
            extra.forEach { (key, value) -> if (key != "features") put(key, value) }
            val features = LinkedHashMap<String, JsonElement>()
            (extra["features"] as? JsonObject)?.let { features.putAll(it) }
            // Call mode: the server adds its voice-mode system prompt (short, speakable answers).
            if (voice) features["voice"] = JsonPrimitive(true)
            if (features.isNotEmpty()) put("features", JsonObject(features))
        }
        var emitted = false
        try {
            api.streamCompletion(body).collect {
                emitted = true
                emit(it)
            }
        } catch (e: ProxyLoginRequiredException) {
            if (emitted) throw e
            proxy.handle(e)
            emitAll(api.streamCompletion(body))
        }
    }

    /**
     * Creates (chatId == null) or updates the chat on the server so it shows up in the web UI.
     * Updates send only the keys the app changes, so edits made elsewhere (title, tags, folder,
     * params) are not reverted. [folderId] places a new chat in that folder (ignored for updates).
     */
    suspend fun save(chatId: String?, tree: ChatTree, title: String?, models: List<String>, folderId: String? = null): ChatResponse {
        return if (chatId == null) {
            val body = ChatPayload.build(tree, title, models, System.currentTimeMillis(), folderId)
            proxy.run { api.createChat(body) }
        } else {
            val body = ChatPayload.update(tree, title, models)
            proxy.run { api.updateChat(chatId, body) }
        }
    }

    suspend fun generateTitle(model: String, chatId: String, tree: ChatTree): String? {
        val leaf = tree.currentId ?: return null
        val body = buildJsonObject {
            put("model", model)
            put("chat_id", chatId)
            put("messages", JsonArray(tree.completionMessages(leaf)))
        }
        return try {
            TitleParser.parse(proxy.run { api.generateTitleRaw(body) })
        } catch (e: ApiException) {
            null
        }
    }

    suspend fun setTitle(chatId: String, title: String) {
        proxy.run { api.updateChat(chatId, ChatPayload.titleOnly(title)) }
    }

    private companion object {
        const val IMAGE_CACHE_BYTES = 4L * 1024L * 1024L
    }
}

/** Small thread-safe LRU cache bounded by the total number of bytes it holds. */
internal class ByteLruCache(private val maxBytes: Long) {
    private val map = LinkedHashMap<String, ByteArray>(16, 0.75f, true)
    private var size = 0L

    @Synchronized
    operator fun get(key: String): ByteArray? = map[key]

    @Synchronized
    fun put(key: String, value: ByteArray) {
        if (value.size > maxBytes) return
        map.put(key, value)?.let { size -= it.size }
        size += value.size
        val iter = map.entries.iterator()
        while (size > maxBytes && iter.hasNext()) {
            val eldest = iter.next()
            if (eldest.key == key) continue
            size -= eldest.value.size
            iter.remove()
        }
    }
}
