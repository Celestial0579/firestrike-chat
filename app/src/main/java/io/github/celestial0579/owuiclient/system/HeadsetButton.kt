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
 * notification); outside voice mode the app does not take the button.
 *
 * Android sends the button to the session of the app that played audio last, so this works
 * best once voice mode has spoken an answer. All calls on the main thread.
 */
class HeadsetButton(private val context: Context) {
    private var session: MediaSession? = null
    private var owner: Any? = null
    private var onPress: (() -> Unit)? = null

    /** [owner] wants the button; [press] runs on the main thread for every press. */
    fun attach(owner: Any, press: () -> Unit) {
        this.owner = owner
        onPress = press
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
        session?.let {
            it.isActive = false
            it.release()
        }
        session = null
    }

    private fun pressed() {
        onPress?.invoke()
    }

    private companion object {
        const val SESSION_TAG = "voice-button"
    }
}
