// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.core.content.pm.ShortcutManagerCompat
import io.github.celestial0579.owuiclient.system.LaunchRequest
import io.github.celestial0579.owuiclient.ui.AppRoot
import io.github.celestial0579.owuiclient.ui.common.LocalAppContainer
import io.github.celestial0579.owuiclient.ui.theme.OwuiTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = (application as OwuiApp).container
        // Assistant gesture, quick settings tile, widget, shortcut or notification.
        if (savedInstanceState == null) handleLaunch(intent)
        setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                OwuiTheme {
                    AppRoot()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLaunch(intent)
    }

    private fun handleLaunch(intent: Intent?) {
        LaunchRequest.from(intent)?.let((application as OwuiApp).container.launches::post)
        // Lets the launcher rank the app shortcuts by use.
        LaunchRequest.shortcutId(intent)?.let { ShortcutManagerCompat.reportShortcutUsed(this, it) }
    }
}
