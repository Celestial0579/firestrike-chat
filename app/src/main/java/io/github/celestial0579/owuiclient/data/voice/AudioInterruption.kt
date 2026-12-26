// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.voice

import android.media.AudioManager

/**
 * A phone call or another app takes the sound while voice mode speaks (0.6.0): the answer
 * pauses, and after the call the app asks "Weiter?". Short sounds that only lower the volume
 * (a notification, navigation) do not pause it.
 */
object AudioInterruption {
    /** True for a focus change that should pause voice mode. */
    fun pauses(focusChange: Int): Boolean =
        focusChange == AudioManager.AUDIOFOCUS_LOSS || focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT

    /** True while a call (phone or VoIP) or its ringing holds the audio. */
    fun inCall(mode: Int): Boolean =
        mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION || mode == AudioManager.MODE_RINGTONE
}
