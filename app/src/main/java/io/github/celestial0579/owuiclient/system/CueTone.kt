// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.system

import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper

/** Short tones of voice mode ("listening", "still searching", "ended"). */
object CueTone {
    const val LISTEN = ToneGenerator.TONE_PROP_BEEP
    const val WAIT = ToneGenerator.TONE_PROP_PROMPT
    const val END = ToneGenerator.TONE_PROP_ACK

    fun play(type: Int) {
        try {
            val generator = ToneGenerator(AudioManager.STREAM_MUSIC, VOLUME)
            generator.startTone(type, DURATION_MS)
            // ToneGenerator plays asynchronously: released after the tone.
            Handler(Looper.getMainLooper()).postDelayed({ generator.release() }, DURATION_MS + 100L)
        } catch (e: RuntimeException) {
            // No tone on this device: voice mode works without it.
        }
    }

    private const val VOLUME = 60
    private const val DURATION_MS = 150
}
