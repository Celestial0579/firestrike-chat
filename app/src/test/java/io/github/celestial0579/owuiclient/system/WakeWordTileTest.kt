// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.system

import org.junit.Assert.assertEquals
import org.junit.Test

class WakeWordTileTest {

    @Test
    fun modeFollowsAvailabilitySwitchAndService() {
        assertEquals(WakeWordTileMode.UNAVAILABLE, WakeWordTile.mode(available = false, enabled = true, running = true))
        assertEquals(WakeWordTileMode.LISTENING, WakeWordTile.mode(available = true, enabled = true, running = true))
        assertEquals(WakeWordTileMode.PAUSED, WakeWordTile.mode(available = true, enabled = true, running = false))
        assertEquals(WakeWordTileMode.OFF, WakeWordTile.mode(available = true, enabled = false, running = false))
        // The on-device test runs the service with the switch off: the tile still says "off".
        assertEquals(WakeWordTileMode.OFF, WakeWordTile.mode(available = true, enabled = false, running = true))
    }

    @Test
    fun tapStopsWhileListening() {
        assertEquals(WakeWordTileAction.STOP, WakeWordTile.onClick(WakeWordTileMode.LISTENING, micPermission = true))
        assertEquals(WakeWordTileAction.STOP, WakeWordTile.onClick(WakeWordTileMode.LISTENING, micPermission = false))
    }

    @Test
    fun tapStartsWhenOffOrPausedWithThePermission() {
        assertEquals(WakeWordTileAction.START, WakeWordTile.onClick(WakeWordTileMode.OFF, micPermission = true))
        assertEquals(WakeWordTileAction.START, WakeWordTile.onClick(WakeWordTileMode.PAUSED, micPermission = true))
    }

    @Test
    fun withoutThePermissionTheAppOpensToAskForIt() {
        assertEquals(WakeWordTileAction.OPEN_APP, WakeWordTile.onClick(WakeWordTileMode.OFF, micPermission = false))
        assertEquals(WakeWordTileAction.OPEN_APP, WakeWordTile.onClick(WakeWordTileMode.PAUSED, micPermission = false))
    }

    @Test
    fun anUnavailableTileDoesNothing() {
        assertEquals(WakeWordTileAction.NONE, WakeWordTile.onClick(WakeWordTileMode.UNAVAILABLE, micPermission = true))
        assertEquals(WakeWordTileAction.NONE, WakeWordTile.onClick(WakeWordTileMode.UNAVAILABLE, micPermission = false))
    }
}
