// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.system

import androidx.core.app.NotificationCompat
import io.github.celestial0579.owuiclient.data.chat.ChatPayload
import io.github.celestial0579.owuiclient.data.voice.SpeechText

/** One message of the "answer ready" conversation notification; [sender] null = the user. */
data class ConversationLine(val sender: String?, val text: String, val timeMs: Long)

/** What the conversation notification of one chat shows. */
data class Conversation(val title: String, val lines: List<ConversationLine>)

/**
 * The last messages per chat that the notification shows, kept in memory only (nothing is
 * stored). A reply from the notification or the car is appended, the answer follows it.
 */
class ConversationStore(private val maxLines: Int = MAX_LINES) {
    private val chats = HashMap<String, Conversation>()

    /** An answer written in the app: the notification starts again with [lines]. */
    @Synchronized
    fun replace(chatId: String, title: String, lines: List<ConversationLine>): Conversation {
        val conversation = Conversation(title.ifBlank { ChatPayload.DEFAULT_TITLE }, lines.takeLast(maxLines))
        chats[chatId] = conversation
        return conversation
    }

    /** Adds [line] to the chat's messages; [title] replaces the known title when given. */
    @Synchronized
    fun append(chatId: String, line: ConversationLine, title: String? = null): Conversation {
        val old = chats[chatId]
        val name = title?.takeIf { it.isNotBlank() } ?: old?.title ?: ChatPayload.DEFAULT_TITLE
        val conversation = Conversation(name, (old?.lines.orEmpty() + line).takeLast(maxLines))
        chats[chatId] = conversation
        return conversation
    }

    @Synchronized
    fun clear(chatId: String) {
        chats.remove(chatId)
    }

    companion object {
        const val MAX_LINES = 6
    }
}

/** Message text for the notification: plain text (Android Auto reads it aloud), bounded. */
object ConversationText {
    const val MAX_CHARS = 2_000
    private val spaces = Regex("\\s+")

    fun of(markdown: String): String {
        // Answers that are only code would be empty as speech text: then the raw text is shown.
        val plain = SpeechText.clean(markdown).ifBlank { spaces.replace(markdown, " ").trim() }
        if (plain.length <= MAX_CHARS) return plain
        val space = plain.lastIndexOf(' ', MAX_CHARS - 1)
        val cut = if (space > MAX_CHARS / 2) space else MAX_CHARS - 1
        return plain.substring(0, cut).trimEnd() + "\u2026"
    }
}

/**
 * The two actions of the conversation notification as Android Auto expects them for messaging
 * apps: "Reply" with a text input and "Mark as read" (not shown on the phone). Neither opens
 * a screen; both go to [ReplyActionReceiver].
 */
enum class ConversationAction(
    val intentAction: String,
    val semanticAction: Int,
    /** Shown as a button on the phone (mark-as-read is an invisible action). */
    val visible: Boolean,
    /** Key of the text input, or null. */
    val remoteInputKey: String?,
) {
    REPLY(
        intentAction = "io.github.celestial0579.owuiclient.action.NOTIFICATION_REPLY",
        semanticAction = NotificationCompat.Action.SEMANTIC_ACTION_REPLY,
        visible = true,
        remoteInputKey = "reply_text",
    ),
    MARK_READ(
        intentAction = "io.github.celestial0579.owuiclient.action.NOTIFICATION_MARK_READ",
        semanticAction = NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ,
        visible = false,
        remoteInputKey = null,
    ),
    ;

    /** Android Auto runs both without opening the phone's screen. */
    val showsUserInterface: Boolean get() = false

    /** The system writes the typed or spoken text into the intent: only possible when mutable. */
    val mutable: Boolean get() = remoteInputKey != null

    /** Request code of this action's PendingIntent for [chatId], distinct per chat and action. */
    fun requestCode(chatId: String): Int = 31 * chatId.hashCode() + ordinal + 1

    companion object {
        fun fromIntentAction(action: String?): ConversationAction? = entries.firstOrNull { it.intentAction == action }
    }
}
