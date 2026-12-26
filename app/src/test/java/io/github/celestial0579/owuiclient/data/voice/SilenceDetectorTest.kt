// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class SilenceDetectorTest {

    @Test
    fun endsAfterTwoSecondsOfSilenceFollowingSpeech() {
        val d = SilenceDetector()
        var t = 0L
        while (t <= 300) {
            d.feed(200, t)
            t += 50
        }
        assertEquals(SilenceDetector.State.WAITING, d.state)
        while (t <= 1350) {
            d.feed(5_000, t)
            t += 50
        }
        assertEquals(SilenceDetector.State.SPEAKING, d.state)
        while (t <= 3300) {
            assertEquals("at $t", SilenceDetector.State.SPEAKING, d.feed(100, t))
            t += 50
        }
        assertEquals(SilenceDetector.State.DONE, d.feed(100, 3350))
    }

    @Test
    fun givesUpWithoutSpeech() {
        val d = SilenceDetector()
        var t = 0L
        while (t < 15_000) {
            d.feed(200, t)
            t += 100
        }
        assertEquals(SilenceDetector.State.WAITING, d.state)
        assertEquals(SilenceDetector.State.NO_SPEECH, d.feed(200, 15_000))
    }

    @Test
    fun aShortClickIsNotSpeech() {
        val d = SilenceDetector()
        var t = 0L
        while (t <= 300) {
            d.feed(100, t)
            t += 100
        }
        d.feed(9_000, 1_000)
        t = 1_100
        while (t <= 1_900) {
            assertEquals(SilenceDetector.State.WAITING, d.feed(100, t))
            t += 100
        }
        d.feed(9_000, 2_000)
        d.feed(9_000, 2_100)
        d.feed(9_000, 2_200)
        assertEquals(SilenceDetector.State.SPEAKING, d.feed(9_000, 2_300))
    }

    @Test
    fun loudRoomRaisesTheThreshold() {
        val d = SilenceDetector()
        var t = 0L
        while (t <= 300) {
            d.feed(2_000, t) // background noise above the minimum threshold
            t += 50
        }
        // 3x noise = 6000: talking at 4000 is not enough to count as speech
        while (t <= 1_500) {
            assertEquals(SilenceDetector.State.WAITING, d.feed(4_000, t))
            t += 50
        }
    }
}
