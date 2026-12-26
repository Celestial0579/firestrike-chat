// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.system

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.celestial0579.owuiclient.AppContainer
import io.github.celestial0579.owuiclient.OwuiApp
import io.github.celestial0579.owuiclient.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Quick settings tile "Wake word": switches listening on and off. Listening starts only from
 * the tap on the tile (a user action), never by itself; if Android refuses the microphone
 * there, the usual "Resume listening" notification appears.
 */
class WakeWordTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watch: Job? = null

    private val container: AppContainer get() = (application as OwuiApp).container

    override fun onStartListening() {
        super.onStartListening()
        val c = container
        watch?.cancel()
        watch = scope.launch {
            // The process may just have been started for the tile: the settings are read first.
            c.init()
            combine(c.settings.state, c.wakeWord.running) { settings, running ->
                WakeWordTile.mode(c.wakeWord.available, settings.wakeWordEnabled, running)
            }.distinctUntilChanged().collect { render(it) }
        }
    }

    override fun onStopListening() {
        watch?.cancel()
        watch = null
        super.onStopListening()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        val c = container
        val mode = WakeWordTile.mode(c.wakeWord.available, c.settings.current.wakeWordEnabled, c.wakeWord.running.value)
        when (WakeWordTile.onClick(mode, c.wakeWord.hasMicPermission())) {
            WakeWordTileAction.NONE -> Unit
            WakeWordTileAction.STOP -> c.wakeWord.disable()
            WakeWordTileAction.START -> c.wakeWord.enableFromTap()
            WakeWordTileAction.OPEN_APP -> openSettings()
        }
    }

    private fun render(mode: WakeWordTileMode) {
        val tile = qsTile ?: return
        tile.state = when (mode) {
            WakeWordTileMode.UNAVAILABLE -> Tile.STATE_UNAVAILABLE
            WakeWordTileMode.LISTENING -> Tile.STATE_ACTIVE
            WakeWordTileMode.OFF, WakeWordTileMode.PAUSED -> Tile.STATE_INACTIVE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = getString(
                when (mode) {
                    WakeWordTileMode.UNAVAILABLE -> R.string.tile_wakeword_unavailable
                    WakeWordTileMode.LISTENING -> R.string.tile_wakeword_on
                    WakeWordTileMode.PAUSED -> R.string.tile_wakeword_paused
                    WakeWordTileMode.OFF -> R.string.tile_wakeword_off
                },
            )
        }
        tile.updateTile()
    }

    private fun openSettings() {
        val intent = LaunchRequest.intent(this, LaunchRequest.ACTION_SETTINGS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(this, REQUEST_SETTINGS, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            startActivityAndCollapse(pi)
        } else {
            startLegacy(intent)
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun startLegacy(intent: Intent) {
        startActivityAndCollapse(intent)
    }

    private companion object {
        const val REQUEST_SETTINGS = 30
    }
}
