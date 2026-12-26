// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.chat

import io.github.celestial0579.owuiclient.data.api.obj
import io.github.celestial0579.owuiclient.data.api.str
import io.github.celestial0579.owuiclient.data.dto.ModelDto
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Composer switches that go into the completion request. */
data class ComposerOptions(
    val webSearch: Boolean = false,
    val toolIds: List<String> = emptyList(),
    /** Server-managed mode only: the server generates images while answering. */
    val imageGeneration: Boolean = false,
    /** Server-managed mode only: the server runs the code interpreter while answering. */
    val codeInterpreter: Boolean = false,
) {
    val isEmpty: Boolean get() = !webSearch && toolIds.isEmpty() && !imageGeneration && !codeInterpreter
}

/** What an attachment is, for labels (derived from its `message.files` entry). */
enum class AttachmentKind { FILE, IMAGE, AUDIO, KNOWLEDGE, NOTE, CHAT, WEB }

/** One entry of `message.files` as the web UI stores it, read for display. */
data class MessageFile(val raw: JsonObject) {
    val kind: AttachmentKind get() = AttachmentPayload.kindOf(raw)
    val type: String? get() = raw.str("type")
    val id: String? get() = raw.str("id")
    val url: String? get() = raw.str("url")
    val contentType: String? get() = raw.str("content_type")
    val name: String get() = raw.str("name")?.takeIf { it.isNotBlank() } ?: raw.obj("meta")?.str("name") ?: ""
    val isImage: Boolean get() = type == "image" || AttachmentPayload.isRasterImage(contentType)

    /** Id of the server file behind an image, for `GET /api/v1/files/{id}/content`, or null. */
    val imageFileId: String?
        get() {
            val u = url ?: return null
            if (u.startsWith("data:") || u.startsWith("http://") || u.startsWith("https://")) return null
            val match = FILE_CONTENT_PATH.find(u)
            if (match != null) return match.groupValues[1]
            return u.takeIf { it.isNotBlank() && !it.contains('/') }
        }

    private companion object {
        val FILE_CONTENT_PATH = Regex("^/api/v1/files/([^/?#]+)/content")
    }
}

/**
 * Builds attachments exactly like the Open WebUI web UI (v0.14.3, `MessageInput.svelte` and
 * `Chat.svelte`):
 * - every attachment is stored in the user message's `files`;
 * - images (raster `content_type`) go into the message content as `image_url` parts whose url is
 *   the file id; the server loads the file and inlines it as base64 for the model;
 * - documents and knowledge bases go into the request's top-level `files` for retrieval;
 * - notes, earlier chats and web pages are retrieval items too (`type` "note", "chat", "text");
 *   the server reads the note or chat itself, a web page carries its fetched text;
 * - `context: "full"` ("use entire document") makes the server send the whole text instead of
 *   the best matching parts;
 * - the chat's top-level `files` lists the same retrieval items.
 */
object AttachmentPayload {
    /** Item types the web UI sends for retrieval (besides non-image uploads of type "file"). */
    private val RETRIEVAL_TYPES = setOf("doc", "text", "note", "canvas", "artifact", "chat", "folder", "collection")

    /** Same rule as the web UI's `isRasterImageContentType`. */
    fun isRasterImage(contentType: String?): Boolean {
        val base = contentType.orEmpty().substringBefore(';').trim().lowercase()
        return base.startsWith("image/") && base != "image/svg+xml"
    }

    /** Model capability like the web UI: a missing capability counts as supported. */
    fun modelCapability(model: ModelDto?, key: String): Boolean {
        val caps = model?.info?.meta?.capabilities as? JsonObject ?: return true
        val value = caps[key] as? JsonPrimitive ?: return true
        return value.booleanOrNull ?: true
    }

    /** Capability that must be explicitly on (the web UI's `isNativeMedia`). */
    fun modelCapabilityExplicit(model: ModelDto?, key: String): Boolean {
        val caps = model?.info?.meta?.capabilities as? JsonObject ?: return false
        return (caps[key] as? JsonPrimitive)?.booleanOrNull == true
    }

    /** Audio or video the selected model takes as is (uploaded without text extraction). */
    fun isNativeMedia(model: ModelDto?, contentType: String?): Boolean {
        val base = contentType.orEmpty().substringBefore(';').trim().lowercase()
        val capability = when {
            base.startsWith("audio/") -> "audio_input"
            base.startsWith("video/") -> "video_input"
            else -> return false
        }
        return modelCapabilityExplicit(model, capability)
    }

    /**
     * The `files` entry for an uploaded file, shaped like the web UI's file item after
     * `uploadFileHandler` (`type`, `file`, `id`, `url`, `name`, `collection_name`, `status`,
     * `size`, `error`, `itemId`, `content_type`).
     * @param uploaded the server's answer to the upload.
     * @param processStatus final `{status, error}` of background processing, or null.
     */
    fun uploadedFileEntry(
        uploaded: JsonObject,
        name: String,
        size: Long,
        itemId: String,
        processStatus: JsonObject? = null,
    ): JsonObject {
        val id = uploaded.str("id").orEmpty()
        val file = if (processStatus != null) JsonObject(uploaded + ("data" to processStatus)) else uploaded
        val meta = uploaded.obj("meta")
        val collectionName = meta?.str("collection_name")?.takeIf { it.isNotEmpty() }
            ?: uploaded.str("collection_name")?.takeIf { it.isNotEmpty() }
        val contentType = meta?.str("content_type")?.takeIf { it.isNotEmpty() }
            ?: uploaded.str("content_type")?.takeIf { it.isNotEmpty() }
        return buildJsonObject {
            put("type", "file")
            put("file", file)
            put("id", id)
            put("url", id)
            put("name", name)
            if (collectionName != null) put("collection_name", collectionName)
            put("status", "uploaded")
            put("size", size)
            put("error", "")
            put("itemId", itemId)
            if (contentType != null) put("content_type", contentType)
        }
    }

    /** A knowledge base attached like the web UI: `{type: "collection", ...item, status: "processed"}`. */
    fun collectionEntry(item: JsonObject): JsonObject {
        val map = LinkedHashMap<String, JsonElement>()
        map["type"] = JsonPrimitive("collection")
        map.putAll(item)
        map["status"] = JsonPrimitive("processed")
        return JsonObject(map)
    }

    /**
     * A note picked in the library picker: the web UI keeps `{id, type: "note", name: title,
     * updated_at}` and adds `status: "processed"` (`InputMenu/Library.svelte`, `onSelect`).
     */
    fun noteEntry(note: JsonObject): JsonObject {
        val map = LinkedHashMap<String, JsonElement>()
        note["id"]?.let { map["id"] = it }
        map["type"] = JsonPrimitive("note")
        note["title"]?.let { map["name"] = it }
        note["updated_at"]?.let { map["updated_at"] = it }
        map["status"] = JsonPrimitive("processed")
        return JsonObject(map)
    }

    /**
     * An earlier chat picked in the chat picker: the chat list item itself plus `type: "chat"`,
     * `name: title` and `status: "processed"` (`InputMenu/Chats.svelte`). The server rebuilds the
     * chat's current branch as text when it answers.
     */
    fun chatEntry(chat: JsonObject): JsonObject {
        val map = LinkedHashMap<String, JsonElement>(chat)
        map.remove("snippet")
        map["type"] = JsonPrimitive("chat")
        val title = chat["title"]
        if (title != null) map["name"] = title else map.remove("name")
        map["status"] = JsonPrimitive("processed")
        return JsonObject(map)
    }

    /**
     * Valid web addresses from the "attach web page" field, one per line, without duplicates
     * (the web UI's `AttachWebpageModal`: trimmed, http or https only).
     */
    fun parseUrls(text: String): List<String> =
        text.split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.toHttpUrlOrNull() != null }
            .distinct()

    /**
     * The `files` entry for a web page after `POST /api/v1/retrieval/process/url`, built like the
     * web UI's `uploadWeb` (`Chat.svelte`): a page or video becomes `type: "text"` with the
     * fetched text in `file.data.content` and `context: "full"`; an image or file behind the URL
     * becomes an uploaded `image` or `file` entry.
     */
    fun webEntry(url: String, response: JsonObject): JsonObject {
        val map = LinkedHashMap<String, JsonElement>()
        val name = response["name"].orNull() ?: JsonPrimitive(url)
        map["type"] = JsonPrimitive("text")
        map["name"] = name
        response["collection_name"]?.let { map["collection_name"] = it }
        map["status"] = JsonPrimitive("uploaded")
        map["context"] = JsonPrimitive("full")
        map["url"] = JsonPrimitive(url)
        map["error"] = JsonPrimitive("")
        val kind = response.str("type")
        val file = response["file"] as? JsonObject
        if ((kind == "image" || kind == "file") && file != null) {
            val meta = file.obj("meta")
            val id = file["id"] ?: JsonNull
            map["type"] = JsonPrimitive(kind)
            map["file"] = file
            map["id"] = id
            map["url"] = JsonPrimitive(file.str("id").orEmpty())
            meta?.get("content_type")?.let { map["content_type"] = it }
            meta?.get("size")?.let { map["size"] = it }
            if (kind == "file") {
                val collection = response["collection_name"].orNull()
                    ?: meta?.get("collection_name").orNull()
                    ?: file["collection_name"]
                if (collection != null) map["collection_name"] = collection else map.remove("collection_name")
            }
        } else {
            map["file"] = buildJsonObject {
                put("data", buildJsonObject { put("content", response["content"] ?: JsonNull) })
                put(
                    "meta",
                    buildJsonObject {
                        put("name", name)
                        put("source", response["url"].orNull() ?: JsonPrimitive(url))
                    },
                )
            }
        }
        return JsonObject(map)
    }

    /**
     * Name of a recorded audio attachment, like the web UI's `Recording-YYYY-MM-DD HH-mm-ss.<ext>`
     * (the app records AAC in an MPEG-4 container: `.m4a`).
     */
    fun recordingName(time: LocalDateTime): String =
        "Recording-" + RECORDING_TIME.format(time) + ".m4a"

    /**
     * Upload `metadata` like the web UI: audio and video carry the speech-to-text language, so
     * the server transcribes them in that language; other files send none.
     */
    fun uploadMetadata(mimeType: String, language: String?): JsonObject? {
        val base = mimeType.substringBefore(';').trim().lowercase()
        if (!base.startsWith("audio/") && !base.startsWith("video/")) return null
        val lang = language?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return buildJsonObject { put("language", lang) }
    }

    /**
     * Attachments that offer "use entire document" (the web UI's `FileContextSwitch`): uploaded
     * documents (not images), web pages and knowledge bases that are not external.
     */
    fun supportsFullContext(entry: JsonObject): Boolean = when (entry.str("type")) {
        "file" -> !isRasterImage(entry.str("content_type"))
        "text" -> true
        "collection" -> entry.obj("meta")?.str("source") != "external"
        else -> false
    }

    fun isFullContext(entry: JsonObject): Boolean = entry.str("context") == "full"

    /** Sets `context: "full"`, or removes it (the web UI sets it to undefined). */
    fun withFullContext(entry: JsonObject, on: Boolean): JsonObject =
        if (on) JsonObject(entry + ("context" to JsonPrimitive("full"))) else JsonObject(entry - "context")

    /** Kind of a `files` entry for labels. */
    fun kindOf(entry: JsonObject): AttachmentKind = when (entry.str("type")) {
        "collection" -> AttachmentKind.KNOWLEDGE
        "note" -> AttachmentKind.NOTE
        "chat" -> AttachmentKind.CHAT
        "text" -> AttachmentKind.WEB
        else -> when {
            isImageEntry(entry) -> AttachmentKind.IMAGE
            entry.str("content_type").orEmpty().trim().lowercase().startsWith("audio/") -> AttachmentKind.AUDIO
            else -> AttachmentKind.FILE
        }
    }

    private fun JsonElement?.orNull(): JsonElement? = this?.takeUnless { it is JsonNull }

    private val RECORDING_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm-ss", Locale.ROOT)

    /** Raw `files` of a message. */
    fun filesOf(message: ChatMessage): List<JsonObject> =
        (message.raw["files"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

    fun isImageEntry(entry: JsonObject): Boolean =
        entry.str("type") == "image" || isRasterImage(entry.str("content_type"))

    /** Items the web UI sends for retrieval: documents, knowledge bases, notes, chats, folders. */
    fun isRetrievalEntry(entry: JsonObject): Boolean {
        val type = entry.str("type") ?: return false
        return RETRIEVAL_TYPES.contains(type) || (type == "file" && !isRasterImage(entry.str("content_type")))
    }

    /** User message object with its attachments (or without, when [files] is empty). */
    fun withFiles(raw: JsonObject, files: List<JsonObject>): JsonObject =
        if (files.isEmpty()) JsonObject(raw - "files") else JsonObject(raw + ("files" to JsonArray(files)))

    /**
     * OpenAI-style `messages` for a completion that answers [upToId]. Like
     * [ChatTree.completionMessages], but a user message with images becomes
     * `[{type: text}, {type: image_url, image_url: {url}}...]` (the web UI's format), and user
     * messages that only carry attachments are kept.
     */
    fun completionMessages(tree: ChatTree, upToId: String): List<JsonObject> =
        tree.branch(upToId)
            .filter { m ->
                (m.isUser || m.isAssistant || m.role == "system") && m.error == null &&
                    (m.content.isNotBlank() || (m.isUser && filesOf(m).isNotEmpty()))
            }
            .map { m ->
                val images = if (m.isUser) filesOf(m).filter { isImageEntry(it) && !it.str("url").isNullOrBlank() } else emptyList()
                buildJsonObject {
                    put("role", m.role)
                    if (images.isEmpty()) {
                        put("content", m.content)
                    } else {
                        put(
                            "content",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put("type", "text")
                                        put("text", m.content)
                                    },
                                )
                                images.forEach { image ->
                                    add(
                                        buildJsonObject {
                                            put("type", "image_url")
                                            put("image_url", buildJsonObject { put("url", image.str("url").orEmpty()) })
                                        },
                                    )
                                }
                            },
                        )
                    }
                }
            }

    /**
     * Top-level request `files`: the retrieval items of every user message on the branch up to
     * [upToId], without duplicates (the web UI's `chatFiles` plus the new message's items).
     */
    fun requestFiles(tree: ChatTree, upToId: String): List<JsonObject> =
        tree.branch(upToId)
            .filter { it.isUser }
            .flatMap { filesOf(it) }
            .filter { isRetrievalEntry(it) }
            .distinct()

    /** The chat's top-level `files` (retrieval items of the current branch). */
    fun chatFiles(tree: ChatTree): JsonArray {
        val leaf = tree.currentId ?: return JsonArray(emptyList())
        return JsonArray(requestFiles(tree, leaf))
    }

    /**
     * Extra keys for `POST /api/chat/completions`: `files`, `tool_ids` and `features`
     * (`web_search`, and in server-managed mode `image_generation` / `code_interpreter`) as the
     * web UI sends them. In direct mode ([legacyFunctionCalling], no socket session) the server
     * only runs web search and tools in its prompt-based mode, so `params.function_calling` is
     * set to "legacy" while either is in use (the server strips it before calling the model).
     * Server-managed answers leave it out, so tools use the model's native function calling.
     */
    fun requestExtras(
        tree: ChatTree,
        upToId: String,
        options: ComposerOptions,
        legacyFunctionCalling: Boolean = true,
    ): JsonObject {
        val files = requestFiles(tree, upToId)
        return buildJsonObject {
            if (files.isNotEmpty()) put("files", JsonArray(files))
            if (options.toolIds.isNotEmpty()) put("tool_ids", JsonArray(options.toolIds.map { JsonPrimitive(it) }))
            if (options.webSearch || options.imageGeneration || options.codeInterpreter) {
                put(
                    "features",
                    buildJsonObject {
                        if (options.webSearch) put("web_search", true)
                        if (options.imageGeneration) put("image_generation", true)
                        if (options.codeInterpreter) put("code_interpreter", true)
                    },
                )
            }
            if (legacyFunctionCalling && !options.isEmpty) put("params", buildJsonObject { put("function_calling", "legacy") })
        }
    }
}
