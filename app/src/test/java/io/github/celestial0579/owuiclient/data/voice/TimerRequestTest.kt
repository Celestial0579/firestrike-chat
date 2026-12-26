// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** "Timer 10 Minuten" in voice mode (0.6.0): only whole timer sentences. */
class TimerRequestTest {
    @Test
    fun germanAndEnglishSentences() {
        assertEquals(600, TimerRequest.parse("Timer 10 Minuten"))
        assertEquals(300, TimerRequest.parse("Stell einen Timer auf fünf Minuten."))
        assertEquals(90, TimerRequest.parse("Timer für 90 Sekunden, bitte"))
        assertEquals(600, TimerRequest.parse("10-Minuten-Timer"))
        assertEquals(3600, TimerRequest.parse("eine Stunde Timer"))
        assertEquals(300, TimerRequest.parse("Set a timer for 5 minutes"))
        assertEquals(7200, TimerRequest.parse("timer two hours"))
        assertEquals(1200, TimerRequest.parse("20 Minuten Timer starten"))
    }

    @Test
    fun otherSentencesGoToTheModel() {
        assertNull(TimerRequest.parse("Wie funktioniert ein Timer für 5 Minuten in Kotlin?"))
        assertNull(TimerRequest.parse("Timer"))
        assertNull(TimerRequest.parse("10 Minuten"))
        assertNull(TimerRequest.parse("Timer 10 Äpfel"))
        assertNull(TimerRequest.parse("Timer viele Minuten"))
        assertNull(TimerRequest.parse("Wecker 7 Uhr"))
    }

    @Test
    fun lengthMustFitTheClockApp() {
        assertNull(TimerRequest.parse("Timer 0 Minuten"))
        assertEquals(TimerRequest.MAX_SECONDS, TimerRequest.parse("Timer 24 Stunden"))
        assertNull(TimerRequest.parse("Timer 25 Stunden"))
        assertNull(TimerRequest.parse("Timer 99999 Minuten"))
    }
}
