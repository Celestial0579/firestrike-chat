// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.system

import android.content.Context
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper

/**
 * Play/pause button of a Bluetooth or wired headset while voice mode or dictation is on. A
 * platform [MediaSession] exists only during that time (no media library, no metadata, no
 * notification); outside voice mode the app takes the button only with the setting "Headset
 * button starts voice mode" while the wake word listens ([setIdle]).
 *
 * Android sends the button to the session of the app that played audio last, so this works
 * best once voice mode has spoken an answer. All calls on the main thread.
 */
class HeadsetButton(private val context: Context) {
    private var session: MediaSession? = null
    private var owner: Any? = null
    private var onPress: (() -> Unit)? = null

    /** Handler while no screen holds the button: the wake word service (setting, default off). */
    private var idlePress: (() -> Unit)? = null

    /** [owner] wants the button; [press] runs on the main thread for every press. */
    fun attach(owner: Any, press: () -> Unit) {
        this.owner = owner
        onPress = press
        open()
    }

    /**
     * [press] handles the button while no [attach] owner holds it (null: give it back). Used by
     * the wake word service so a press starts voice mode.
     */
    fun setIdle(press: (() -> Unit)?) {
        idlePress = press
        if (press != null) open() else if (owner == null) close()
    }

    private fun open() {
        if (session != null) return
        val s = MediaSession(context, SESSION_TAG)
        s.setCallback(
            object : MediaSession.Callback() {
                // The platform turns play/pause and headset hook keys into these calls
                // (single press, after the double-tap timeout); both mean "the button".
                override fun onPlay() = pressed()

                override fun onPause() = pressed()
            },
            Handler(Looper.getMainLooper()),
        )
        s.setPlaybackState(
            PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE)
                .setState(PlaybackState.STATE_PLAYING, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                .build(),
        )
        s.isActive = true
        session = s
    }

    /** [owner] no longer needs the button (voice mode ended, screen closed). */
    fun detach(owner: Any) {
        if (this.owner !== owner) return
        this.owner = null
        onPress = null
        if (idlePress == null) close()
    }

    private fun close() {
        session?.let {
            it.isActive = false
            it.release()
        }
        session = null
    }

    private fun pressed() {
        (onPress ?: idlePress)?.invoke()
    }

    private companion object {
        const val SESSION_TAG = "voice-button"
    }
}
