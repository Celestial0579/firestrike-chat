// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.system

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.widget.RemoteViews
import io.github.celestial0579.owuiclient.R

/** Home screen widget with two buttons: talk (call mode) and new chat. No data, no updates. */
class VoiceWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        val views = RemoteViews(context.packageName, R.layout.widget_voice)
        views.setOnClickPendingIntent(R.id.widget_voice, pending(context, LaunchRequest.ACTION_VOICE, REQUEST_VOICE))
        views.setOnClickPendingIntent(R.id.widget_new_chat, pending(context, LaunchRequest.ACTION_NEW_CHAT, REQUEST_NEW_CHAT))
        manager.updateAppWidget(appWidgetIds, views)
    }

    private fun pending(context: Context, action: String, request: Int): PendingIntent =
        PendingIntent.getActivity(
            context,
            request,
            LaunchRequest.intent(context, action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private companion object {
        const val REQUEST_VOICE = 10
        const val REQUEST_NEW_CHAT = 11
    }
}
