// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.chat

import io.github.celestial0579.owuiclient.data.api.OwuiJson
import io.github.celestial0579.owuiclient.data.api.obj
import io.github.celestial0579.owuiclient.data.api.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** Export formats of a chat, like the web app's "Export chat (.json)" and "Plain text (.txt)". */
enum class ExportFormat(val mimeType: String, val extension: String) {
    /** The stored chat as the web app exports it (`[chat]`), so it can be imported again. */
    JSON("application/json", "json"),

    /** The visible branch as Markdown: `### USER` / `### ASSISTANT` sections. */
    MARKDOWN("text/markdown", "md"),
}

object ChatExport {
    /** Longest file name stem (without extension). */
    private const val MAX_NAME = 80
    private val UNSAFE = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]+")

    /** [chat] is the object of `GET /api/v1/chats/{id}` (id, title, chat, ...). */
    fun render(chat: JsonObject, format: ExportFormat): String = when (format) {
        ExportFormat.JSON -> OwuiJson.encodeToString(JsonArray.serializer(), JsonArray(listOf(chat)))
        ExportFormat.MARKDOWN -> markdown(chat)
    }

    /**
     * Like the web app's text export: one `### ROLE` section per message of the current branch,
     * answers without reasoning and tool blocks. The title comes first as a heading.
     */
    fun markdown(chat: JsonObject): String {
        val body = chat.obj("chat")
        val title = chat.str("title") ?: body?.str("title")
        val tree = ChatTree.fromHistory(body?.obj("history"))
        val out = StringBuilder()
        if (!title.isNullOrBlank()) out.append("# ").append(title.trim()).append("\n\n")
        for (m in tree.branch()) {
            if (!m.isUser && !m.isAssistant) continue
            val text = if (m.isAssistant) MessageDetails.answerText(m) else m.content.trim()
            out.append("### ").append(m.role.uppercase()).append('\n').append(text).append("\n\n")
        }
        return out.toString().trim() + "\n"
    }

    /** File name for the export: the chat title without characters file systems refuse. */
    fun fileName(title: String?, format: ExportFormat, fallback: String): String {
        val clean = UNSAFE.replace(title.orEmpty(), " ").replace(Regex("\\s+"), " ").trim().trim('.')
        val stem = clean.ifEmpty { fallback }.take(MAX_NAME).trim()
        return "chat-" + stem + "." + format.extension
    }
}
