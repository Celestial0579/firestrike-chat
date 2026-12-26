// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import io.github.celestial0579.owuiclient.AppContainer
import io.github.celestial0579.owuiclient.OwuiApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * "Reply" and "Mark as read" of the "answer ready" notification, on the phone or in Android
 * Auto. Not exported: only the app's own PendingIntents reach it.
 */
class ReplyActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val kind = ConversationAction.fromIntentAction(intent.action) ?: return
        val chatId = intent.getStringExtra(LaunchRequest.EXTRA_CHAT_ID)?.takeIf { it.isNotBlank() } ?: return
        val container = (context.applicationContext as OwuiApp).container
        when (kind) {
            ConversationAction.MARK_READ -> container.notifier.markRead(chatId)
            ConversationAction.REPLY -> {
                val key = kind.remoteInputKey ?: return
                val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(key)?.toString()?.trim()
                if (text.isNullOrEmpty()) return
                container.notificationReplies.send(chatId, text)
            }
        }
    }
}

/**
 * Runs replies from the notification while the app may be in the background: the process is
 * kept alive by the short [ReplyService] (allowed after a tap on a notification action), the
 * answer is posted to the same conversation, and an open chat screen reloads the chat.
 */
class NotificationReplies(private val context: Context, private val c: AppContainer) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val reply = BackgroundReply(ChatReplyBackend(c.chats), lastModelId = { c.settings.current.lastModelId })

    fun send(chatId: String, text: String) {
        c.notifier.replySent(chatId, text)
        c.appState.replyStarted()
        ReplyService.start(context)
        scope.launch {
            try {
                // Bounded: a proxy login nobody completes (no window opens in the background)
                // must not keep the reply waiting forever.
                val result = withTimeoutOrNull(REPLY_TIMEOUT_MS) {
                    // The process may just have been started for this broadcast.
                    c.init()
                    reply.send(chatId, text)
                }
                when (result) {
                    is BackgroundReply.Result.Answered -> c.notifier.replyAnswered(chatId, result.title, result.modelName, result.answer)
                    is BackgroundReply.Result.Failed -> c.notifier.replyFailed(chatId, result.title)
                    null -> c.notifier.replyFailed(chatId, null)
                }
                c.chatUpdates.notifyChanged(chatId)
            } finally {
                c.appState.replyFinished()
            }
        }
    }

    private companion object {
        /** Inside Android's limit for short foreground services (about 3 minutes). */
        const val REPLY_TIMEOUT_MS = 150_000L
    }
}
