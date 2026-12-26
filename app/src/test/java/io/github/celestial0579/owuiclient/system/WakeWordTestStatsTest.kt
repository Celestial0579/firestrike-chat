// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeWordTestStatsTest {
    private val minute = 60_000L
    private val hour = 60 * minute

    @Test
    fun detectionInsideTheWindowIsAHitOutsideAFalseAccept() {
        val stats = WakeWordTestStats(startMs = 0, startBattery = 80)
        stats.said(10_000)
        stats.detected(12_000) // hit
        stats.detected(13_000) // second detection of the same attempt: false accept
        stats.detected(40_000) // nothing said: false accept
        val s = stats.snapshot(50_000, battery = 80, charging = false)
        assertEquals(3, s.detections)
        assertEquals(1, s.attempts)
        assertEquals(1, s.hits)
        assertEquals(0, s.misses)
        assertEquals(2, s.falseAccepts)
    }

    @Test
    fun anAttemptWithoutDetectionIsAMissOnlyAfterItsWindow() {
        val stats = WakeWordTestStats(startMs = 0, startBattery = null)
        stats.said(1_000)
        val open = stats.snapshot(1_000 + WakeWordTestStats.WINDOW_MS, battery = null, charging = false)
        assertEquals(0, open.misses)
        assertTrue(open.waiting)
        val closed = stats.snapshot(1_001 + WakeWordTestStats.WINDOW_MS, battery = null, charging = false)
        assertEquals(1, closed.misses)
        assertFalse(closed.waiting)
        // A late detection does not turn the miss into a hit.
        stats.detected(2_000 + WakeWordTestStats.WINDOW_MS)
        val late = stats.snapshot(3_000 + WakeWordTestStats.WINDOW_MS, battery = null, charging = false)
        assertEquals(0, late.hits)
        assertEquals(1, late.falseAccepts)
    }

    @Test
    fun overlappingAttemptsEachTakeOneDetection() {
        val stats = WakeWordTestStats(startMs = 0, startBattery = null)
        stats.said(1_000)
        stats.said(2_000)
        stats.detected(3_000)
        stats.detected(4_000)
        val s = stats.snapshot(20_000, battery = null, charging = false)
        assertEquals(2, s.hits)
        assertEquals(0, s.falseAccepts)
        assertEquals(0, s.misses)
    }

    @Test
    fun ratesAppearAfterOneMinuteAndArePerHour() {
        val stats = WakeWordTestStats(startMs = 1_000, startBattery = 90)
        stats.detected(5_000)
        stats.detected(6_000)
        val early = stats.snapshot(1_000 + minute - 1, battery = 90, charging = false)
        assertNull(early.falseAcceptsPerHour)
        assertNull(early.batteryPerHour)
        val half = stats.snapshot(1_000 + hour / 2, battery = 87, charging = false)
        assertEquals(hour / 2, half.elapsedMs)
        assertEquals(4.0, half.falseAcceptsPerHour!!, 1e-9)
        assertEquals(6.0, half.batteryPerHour!!, 1e-9)
    }

    @Test
    fun chargingOnceMakesTheBatteryValueUnusable() {
        val stats = WakeWordTestStats(startMs = 0, startBattery = 50)
        assertEquals(2.0, stats.snapshot(hour, battery = 48, charging = false).batteryPerHour!!, 1e-9)
        val charging = stats.snapshot(hour + minute, battery = 49, charging = true)
        assertTrue(charging.charging)
        assertNull(charging.batteryPerHour)
        val after = stats.snapshot(2 * hour, battery = 47, charging = false)
        assertTrue(after.charging)
        assertNull(after.batteryPerHour)
    }

    @Test
    fun missingBatteryReadingsGiveNoValueAndARiseCountsAsZero() {
        assertNull(WakeWordTestStats(0, startBattery = null).snapshot(hour, battery = 40, charging = false).batteryPerHour)
        assertNull(WakeWordTestStats(0, startBattery = 40).snapshot(hour, battery = null, charging = false).batteryPerHour)
        assertEquals(0.0, WakeWordTestStats(0, startBattery = 40).snapshot(hour, battery = 41, charging = false).batteryPerHour!!, 1e-9)
    }
}
