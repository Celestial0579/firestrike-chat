// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.system

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import io.github.celestial0579.owuiclient.OwuiApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Keeps the app alive for a few minutes while an answer is still being written after the user
 * left the app (Android "short service", no special permission). Stops itself when all answers
 * are done or when Android's time limit for short services ends.
 */
class ReplyService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val container = (application as OwuiApp).container
        val notification = container.notifier.progressNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(ReplyNotifier.PROGRESS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE)
        } else {
            startForeground(ReplyNotifier.PROGRESS_ID, notification)
        }
        scope.launch {
            container.appState.activeReplies.first { it == 0 }
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int) {
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        fun start(context: Context) {
            try {
                context.startForegroundService(Intent(context, ReplyService::class.java))
            } catch (e: IllegalStateException) {
                // Not allowed right now (app already in the background): the answer may still
                // finish while the process lives.
            } catch (e: SecurityException) {
                // same
            }
        }
    }
}
