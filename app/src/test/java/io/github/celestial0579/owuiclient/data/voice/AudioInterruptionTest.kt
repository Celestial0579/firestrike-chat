// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.voice

import android.media.AudioManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A call pauses voice mode, a short sound that only lowers the volume does not (0.6.0). */
class AudioInterruptionTest {
    @Test
    fun callsAndOtherPlayersPause() {
        assertTrue(AudioInterruption.pauses(AudioManager.AUDIOFOCUS_LOSS))
        assertTrue(AudioInterruption.pauses(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT))
        assertFalse(AudioInterruption.pauses(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK))
        assertFalse(AudioInterruption.pauses(AudioManager.AUDIOFOCUS_GAIN))
    }

    @Test
    fun callModes() {
        assertTrue(AudioInterruption.inCall(AudioManager.MODE_IN_CALL))
        assertTrue(AudioInterruption.inCall(AudioManager.MODE_IN_COMMUNICATION))
        assertTrue(AudioInterruption.inCall(AudioManager.MODE_RINGTONE))
        assertFalse(AudioInterruption.inCall(AudioManager.MODE_NORMAL))
    }
}
