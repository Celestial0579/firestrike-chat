// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.chat

import io.github.celestial0579.owuiclient.data.api.OwuiJson
import io.github.celestial0579.owuiclient.data.api.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Builds the `ChatForm` body for `POST /api/v1/chats/new` and `POST /api/v1/chats/{id}`. */
object ChatPayload {
    const val DEFAULT_TITLE = "New Chat"

    /**
     * Full chat object for `POST /api/v1/chats/new`.
     * @param title title, or null for [DEFAULT_TITLE].
     * @param folderId folder the new chat is created in (ChatForm `folder_id`), or null.
     */
    fun build(
        tree: ChatTree,
        title: String?,
        models: List<String>,
        timestampMs: Long,
        folderId: String? = null,
    ): JsonObject {
        val chat = buildJsonObject {
            put("id", "")
            put("title", title ?: DEFAULT_TITLE)
            put("models", JsonArray(models.map { JsonPrimitive(it) }))
            put("params", JsonObject(emptyMap()))
            put("files", AttachmentPayload.chatFiles(tree))
            put("tags", JsonArray(emptyList()))
            put("timestamp", timestampMs)
            put("history", tree.toHistoryJson())
            put("messages", JsonArray(tree.branch().map { it.toJson() }))
        }
        return buildJsonObject {
            put("chat", chat)
            if (folderId != null) put("folder_id", folderId)
        }
    }

    /**
     * Body for `POST /api/v1/chats/{id}`. The server patches top-level keys of the stored chat
     * (`{**stored, **chat}`), so only the keys the app changed are sent: a rename, tag or
     * folder change made in the web UI after the chat was opened in the app stays intact.
     * @param title new title, or null to leave the stored one untouched.
     */
    fun update(tree: ChatTree, title: String?, models: List<String>): JsonObject {
        val chat = buildJsonObject {
            if (title != null) put("title", title)
            put("models", JsonArray(models.map { JsonPrimitive(it) }))
            put("history", tree.toHistoryJson())
            put("messages", JsonArray(tree.branch().map { it.toJson() }))
            // Like the web UI's chatFiles; omitted when empty so files added elsewhere stay.
            val files = AttachmentPayload.chatFiles(tree)
            if (files.isNotEmpty()) put("files", files)
        }
        return buildJsonObject { put("chat", chat) }
    }

    /** Body that only changes the title (top-level keys are patched by the server). */
    fun titleOnly(title: String): JsonObject = buildJsonObject {
        put("chat", buildJsonObject { put("title", title) })
    }
}

/** Parses the title-generation answer like the web UI: JSON `{"title": "..."}` inside the text. */
object TitleParser {
    private val THINK = Regex("(?s)<think>.*?</think>|<details[^>]*>.*?</details>")

    fun parse(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val text = THINK.replace(raw, "").trim()
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start >= 0 && end > start) {
            val candidate = text.substring(start, end + 1)
            for (c in listOf(candidate, candidate.replace('\'', '"'))) {
                val t = try {
                    (OwuiJson.parseToJsonElement(c) as? JsonObject)?.str("title")
                } catch (e: IllegalArgumentException) {
                    null
                }
                if (!t.isNullOrBlank()) return clean(t)
            }
            return null
        }
        return clean(text)
    }

    private fun clean(t: String): String? =
        t.lineSequence().firstOrNull { it.isNotBlank() }
            ?.trim()
            ?.trim('"', '\'', '*', '#', ' ')
            ?.take(80)
            ?.takeIf { it.isNotBlank() }
}

/**
 * Parses the tag-generation answer like the web app's generateTags: quotes are normalised, the
 * JSON object between the first `{` and the last `}` is read and its `tags` list returned.
 */
object TagsParser {
    private val QUOTES = Regex("['\u2018\u2019`]")

    fun parse(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val text = QUOTES.replace(raw, "\"")
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return emptyList()
        val obj = try {
            OwuiJson.parseToJsonElement(text.substring(start, end + 1)) as? JsonObject
        } catch (e: IllegalArgumentException) {
            null
        } ?: return emptyList()
        return (obj["tags"] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(MAX_TAGS)
    }

    private const val MAX_TAGS = 10
}
