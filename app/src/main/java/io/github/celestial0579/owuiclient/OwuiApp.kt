// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient

import android.app.Application
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import io.github.celestial0579.owuiclient.system.LaunchRequest
import io.github.celestial0579.owuiclient.system.ReplyService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class OwuiApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        registerActivityLifecycleCallbacks(container.appState)
        container.appState.onPausedWhileBusy = { ReplyService.start(this) }
        container.notifier.createChannels()
        container.wakeWordNotifier.createChannels()
        publishShortcuts()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { container.voice.clearCache() }
    }

    /** Long-press on the app icon: "New chat" and "Talk". Built at runtime so that the debug
     * build (different application id) gets working shortcuts too. */
    private fun publishShortcuts() {
        val sm = getSystemService(ShortcutManager::class.java) ?: return
        val shortcuts = listOf(
            ShortcutInfo.Builder(this, LaunchRequest.SHORTCUT_VOICE)
                .setShortLabel(getString(R.string.shortcut_voice))
                .setLongLabel(getString(R.string.shortcut_voice_long))
                .setIcon(Icon.createWithResource(this, R.drawable.ic_shortcut_mic))
                .setIntent(
                    LaunchRequest.intent(this, LaunchRequest.ACTION_VOICE)
                        .putExtra(LaunchRequest.EXTRA_SHORTCUT_ID, LaunchRequest.SHORTCUT_VOICE),
                )
                .build(),
            ShortcutInfo.Builder(this, LaunchRequest.SHORTCUT_NEW_CHAT)
                .setShortLabel(getString(R.string.shortcut_new_chat))
                .setIcon(Icon.createWithResource(this, R.drawable.ic_shortcut_chat))
                .setIntent(
                    LaunchRequest.intent(this, LaunchRequest.ACTION_NEW_CHAT)
                        .putExtra(LaunchRequest.EXTRA_SHORTCUT_ID, LaunchRequest.SHORTCUT_NEW_CHAT),
                )
                .build(),
        )
        try {
            sm.dynamicShortcuts = shortcuts
        } catch (e: IllegalStateException) {
            // rate limited by the launcher: the existing shortcuts stay
        } catch (e: IllegalArgumentException) {
            // too many shortcuts for this launcher
        }
    }
}
