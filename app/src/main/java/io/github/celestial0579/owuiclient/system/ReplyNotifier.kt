// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.system

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import io.github.celestial0579.owuiclient.MainActivity
import io.github.celestial0579.owuiclient.R

/**
 * Local notifications only: nothing is pushed through Google or any other service.
 *
 * A finished answer is posted as a messaging conversation (question and answer) with "Reply"
 * and "Mark as read" actions, so that Android Auto can read it aloud while driving and send a
 * spoken reply into the chat (see [ReplyActionReceiver]).
 */
class ReplyNotifier(private val context: Context) {
    private val conversations = ConversationStore()

    fun createChannels() {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_REPLIES, context.getString(R.string.notify_channel_replies), NotificationManager.IMPORTANCE_DEFAULT),
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_PROGRESS, context.getString(R.string.notify_channel_progress), NotificationManager.IMPORTANCE_LOW),
        )
    }

    fun canNotify(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /** "Answer ready" for [chatId] after an answer written in the app; tapping it opens the chat. */
    fun replyFinished(chatId: String, title: String, question: String?, modelName: String, answer: String) {
        val now = System.currentTimeMillis()
        val lines = listOfNotNull(
            question?.takeIf { it.isNotBlank() }?.let { ConversationLine(null, ConversationText.of(it), now) },
            ConversationLine(modelName, ConversationText.of(answer), now),
        )
        post(chatId, conversations.replace(chatId, title, lines), silent = false)
    }

    /** The user replied in the notification: shown right away (Android waits for the update). */
    fun replySent(chatId: String, text: String) {
        val line = ConversationLine(null, ConversationText.of(text), System.currentTimeMillis())
        post(chatId, conversations.append(chatId, line), silent = true)
    }

    /** The answer to a reply from the notification. */
    fun replyAnswered(chatId: String, title: String, modelName: String, answer: String) {
        val line = ConversationLine(modelName, ConversationText.of(answer), System.currentTimeMillis())
        post(chatId, conversations.append(chatId, line, title), silent = false)
    }

    /** A reply from the notification could not be sent or answered. */
    fun replyFailed(chatId: String, title: String?) {
        val line = ConversationLine(
            context.getString(R.string.app_name),
            context.getString(R.string.notify_reply_failed),
            System.currentTimeMillis(),
        )
        post(chatId, conversations.append(chatId, line, title), silent = false)
    }

    /** "Mark as read" (Android Auto): the conversation is removed. */
    fun markRead(chatId: String) {
        conversations.clear(chatId)
        NotificationManagerCompat.from(context).cancel(TAG_REPLY, chatId.hashCode())
    }

    private fun post(chatId: String, conversation: Conversation, silent: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val last = conversation.lines.lastOrNull() ?: return
        val user = Person.Builder().setName(context.getString(R.string.notify_person_you)).setKey(PERSON_USER).build()
        val style = NotificationCompat.MessagingStyle(user)
            .setConversationTitle(conversation.title)
            .setGroupConversation(false)
        conversation.lines.forEach { line ->
            val name = line.sender
            // null = sent by the user of the style.
            val sender = if (name == null) null else Person.Builder().setName(name).setKey(PERSON_MODEL + name).setBot(true).build()
            style.addMessage(NotificationCompat.MessagingStyle.Message(line.text, line.timeMs, sender))
        }
        val open = LaunchRequest.intent(context, LaunchRequest.ACTION_OPEN_CHAT).putExtra(LaunchRequest.EXTRA_CHAT_ID, chatId)
        val openPi = PendingIntent.getActivity(
            context,
            chatId.hashCode(),
            open,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(context, CHANNEL_REPLIES)
            .setSmallIcon(R.drawable.ic_stat_chat)
            .setContentTitle(context.getString(R.string.notify_reply_ready, conversation.title))
            .setContentText(last.text)
            .setStyle(style)
            .setContentIntent(openPi)
            .setAutoCancel(true)
            .setSilent(silent)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
        ConversationAction.entries.forEach { kind ->
            val action = action(kind, chatId)
            if (kind.visible) builder.addAction(action) else builder.addInvisibleAction(action)
        }
        NotificationManagerCompat.from(context).notify(TAG_REPLY, chatId.hashCode(), builder.build())
    }

    private fun action(kind: ConversationAction, chatId: String): NotificationCompat.Action {
        val intent = Intent(context, ReplyActionReceiver::class.java)
            .setAction(kind.intentAction)
            .putExtra(LaunchRequest.EXTRA_CHAT_ID, chatId)
        // The reply text is filled in by the system, which needs a mutable PendingIntent.
        val mutability = when {
            !kind.mutable -> PendingIntent.FLAG_IMMUTABLE
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> PendingIntent.FLAG_MUTABLE
            else -> 0
        }
        val pi = PendingIntent.getBroadcast(context, kind.requestCode(chatId), intent, mutability or PendingIntent.FLAG_UPDATE_CURRENT)
        val label = context.getString(if (kind == ConversationAction.REPLY) R.string.notify_action_reply else R.string.notify_action_mark_read)
        val builder = NotificationCompat.Action.Builder(R.drawable.ic_stat_chat, label, pi)
            .setSemanticAction(kind.semanticAction)
            .setShowsUserInterface(kind.showsUserInterface)
            .setAllowGeneratedReplies(false)
        kind.remoteInputKey?.let { key ->
            builder.addRemoteInput(RemoteInput.Builder(key).setLabel(label).build())
        }
        return builder.build()
    }

    fun progressNotification() = NotificationCompat.Builder(context, CHANNEL_PROGRESS)
        .setSmallIcon(R.drawable.ic_stat_chat)
        .setContentTitle(context.getString(R.string.notify_reply_running))
        .setOngoing(true)
        .setSilent(true)
        .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        .setContentIntent(
            PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        .build()

    companion object {
        const val CHANNEL_REPLIES = "replies"
        const val CHANNEL_PROGRESS = "progress"
        const val TAG_REPLY = "reply"
        const val PROGRESS_ID = 1
        private const val PERSON_USER = "user"
        private const val PERSON_MODEL = "model:"
    }
}
