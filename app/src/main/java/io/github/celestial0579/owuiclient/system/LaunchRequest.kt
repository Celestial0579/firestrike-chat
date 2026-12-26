// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.system

import android.content.Context
import android.content.Intent
import io.github.celestial0579.owuiclient.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What an outside entry point (assistant gesture, tile, widget, shortcut, notification) asked for. */
sealed class LaunchRequest {
    /** New chat, hands-free call mode starts right away. */
    data object Voice : LaunchRequest()

    data object NewChat : LaunchRequest()

    data class OpenChat(val id: String) : LaunchRequest()

    /** A chat in voice mode ("weiter im letzten Chat"). */
    data class VoiceInChat(val id: String) : LaunchRequest()

    /** App settings (wake word tile without microphone permission). */
    data object Settings : LaunchRequest()

    companion object {
        const val ACTION_VOICE = "io.github.celestial0579.owuiclient.action.VOICE"
        const val ACTION_NEW_CHAT = "io.github.celestial0579.owuiclient.action.NEW_CHAT"
        const val ACTION_OPEN_CHAT = "io.github.celestial0579.owuiclient.action.OPEN_CHAT"
        const val ACTION_SETTINGS = "io.github.celestial0579.owuiclient.action.SETTINGS"
        const val EXTRA_CHAT_ID = "chat_id"
        const val EXTRA_SHORTCUT_ID = "shortcut_id"
        const val SHORTCUT_VOICE = "voice"
        const val SHORTCUT_NEW_CHAT = "new_chat"

        /** Id of the app shortcut that sent [intent], only for the app's own shortcut ids. */
        fun shortcutId(intent: Intent?): String? =
            intent?.getStringExtra(EXTRA_SHORTCUT_ID)?.takeIf { it == SHORTCUT_VOICE || it == SHORTCUT_NEW_CHAT }

        /** Maps an incoming intent; null for a normal start from the launcher. */
        fun from(intent: Intent?): LaunchRequest? = when (intent?.action) {
            ACTION_VOICE, Intent.ACTION_ASSIST, Intent.ACTION_VOICE_COMMAND -> Voice
            ACTION_NEW_CHAT -> NewChat
            ACTION_OPEN_CHAT -> intent?.getStringExtra(EXTRA_CHAT_ID)?.takeIf { it.isNotBlank() }?.let { OpenChat(it) }
            ACTION_SETTINGS -> Settings
            else -> null
        }

        /** Explicit intent into the app (never leaves the package). */
        fun intent(context: Context, action: String): Intent =
            Intent(context, MainActivity::class.java)
                .setAction(action)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }
}

/** Holds the latest launch request until the UI has handled it. */
class LaunchRequests {
    private val _pending = MutableStateFlow<LaunchRequest?>(null)
    val pending: StateFlow<LaunchRequest?> = _pending.asStateFlow()

    fun post(request: LaunchRequest) {
        _pending.value = request
    }

    fun consume(request: LaunchRequest) {
        _pending.compareAndSet(request, null)
    }
}
