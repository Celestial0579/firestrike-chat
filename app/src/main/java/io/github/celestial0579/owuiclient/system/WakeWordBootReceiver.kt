// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.celestial0579.owuiclient.OwuiApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * After a reboot or an app update the wake word is not listening any more, and Android does not
 * allow a microphone foreground service to start from here. If the wake word is switched on,
 * this only posts a "resume listening" notification; its tap opens the app, which starts it.
 */
class WakeWordBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val container = (context.applicationContext as OwuiApp).container
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                // Only the settings are read here (no credentials).
                val settings = container.settings.load()
                if (settings.wakeWordEnabled && container.wakeWord.available) {
                    container.wakeWordNotifier.resume()
                }
            } finally {
                pending.finish()
            }
        }
    }
}
