// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.system

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.github.celestial0579.owuiclient.MainActivity
import io.github.celestial0579.owuiclient.R

/** Notifications of the wake word: listening (ongoing), "heard - tap to talk" and "resume listening". */
class WakeWordNotifier(private val context: Context) {

    fun createChannels() {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_LISTENING, context.getString(R.string.notify_channel_wakeword), NotificationManager.IMPORTANCE_LOW),
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ALERTS, context.getString(R.string.notify_channel_wakeword_alerts), NotificationManager.IMPORTANCE_HIGH),
        )
    }

    /** Ongoing notification of [WakeWordService]: tap opens the app, "Stop" switches the wake word off. */
    fun listening(phrase: String?): Notification {
        val stop = PendingIntent.getService(
            context,
            REQUEST_STOP,
            Intent(context, WakeWordService::class.java).setAction(WakeWordService.ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(context, CHANNEL_LISTENING)
            .setSmallIcon(R.drawable.ic_tile_mic)
            .setContentTitle(
                if (phrase == null) context.getString(R.string.wakeword_listening) else context.getString(R.string.wakeword_listening_for, phrase),
            )
            .setContentText(context.getString(R.string.wakeword_listening_text))
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openApp(REQUEST_OPEN, Intent(context, MainActivity::class.java)))
            .addAction(0, context.getString(R.string.wakeword_action_stop), stop)
            .build()
    }

    /** The wake word was heard while the app was not visible: Android does not let a background
     * app open its screen, so the user taps to start voice mode. */
    fun heard(phrase: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_tile_mic)
            .setContentTitle(context.getString(R.string.wakeword_heard, phrase))
            .setContentText(context.getString(R.string.wakeword_heard_text))
            .setContentIntent(openApp(REQUEST_VOICE, LaunchRequest.intent(context, LaunchRequest.ACTION_VOICE)))
            .setAutoCancel(true)
            .setTimeoutAfter(HEARD_TIMEOUT_MS)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()
        NotificationManagerCompat.from(context).notify(HEARD_ID, notification)
    }

    /** After a reboot, an app update or when Android stopped listening: tap opens the app,
     * which starts listening again (Android does not allow that from the background). */
    fun resume() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_tile_mic)
            .setContentTitle(context.getString(R.string.wakeword_resume))
            .setContentText(context.getString(R.string.wakeword_resume_text))
            .setContentIntent(openApp(REQUEST_RESUME, Intent(context, MainActivity::class.java)))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()
        NotificationManagerCompat.from(context).notify(RESUME_ID, notification)
    }

    fun cancelHeard() = NotificationManagerCompat.from(context).cancel(HEARD_ID)

    fun cancelResume() = NotificationManagerCompat.from(context).cancel(RESUME_ID)

    private fun openApp(request: Int, intent: Intent): PendingIntent =
        PendingIntent.getActivity(context, request, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    companion object {
        const val CHANNEL_LISTENING = "wakeword"
        const val CHANNEL_ALERTS = "wakeword_alerts"
        const val LISTENING_ID = 2
        const val HEARD_ID = 3
        const val RESUME_ID = 4
        private const val REQUEST_STOP = 20
        private const val REQUEST_OPEN = 21
        private const val REQUEST_VOICE = 22
        private const val REQUEST_RESUME = 23
        private const val HEARD_TIMEOUT_MS = 30_000L
    }
}
