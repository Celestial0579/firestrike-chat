// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.system

/** What the wake word quick settings tile shows. */
enum class WakeWordTileMode {
    /** No native frontend or no model on this device. */
    UNAVAILABLE,
    OFF,
    LISTENING,

    /** Switched on, but not listening (after a restart, or Android stopped it). */
    PAUSED,
}

/** What a tap on the tile does. */
enum class WakeWordTileAction {
    NONE,

    /** Switch on and start listening (the tap is the user action Android requires). */
    START,

    /** Switch off and release the microphone. */
    STOP,

    /** The microphone permission is missing: open the app's settings, which ask for it. */
    OPEN_APP,
}

object WakeWordTile {
    fun mode(available: Boolean, enabled: Boolean, running: Boolean): WakeWordTileMode = when {
        !available -> WakeWordTileMode.UNAVAILABLE
        enabled && running -> WakeWordTileMode.LISTENING
        enabled -> WakeWordTileMode.PAUSED
        else -> WakeWordTileMode.OFF
    }

    fun onClick(mode: WakeWordTileMode, micPermission: Boolean): WakeWordTileAction = when (mode) {
        WakeWordTileMode.UNAVAILABLE -> WakeWordTileAction.NONE
        WakeWordTileMode.LISTENING -> WakeWordTileAction.STOP
        WakeWordTileMode.OFF, WakeWordTileMode.PAUSED ->
            if (micPermission) WakeWordTileAction.START else WakeWordTileAction.OPEN_APP
    }
}
