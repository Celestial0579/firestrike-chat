// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.system

import android.content.Context
import android.os.BatteryManager

/**
 * Counters of the on-device wake word test (memory only, no audio is kept). The user taps
 * "Say it now" before saying the phrase: a detection within [windowMs] after that tap is a hit,
 * every other detection is a false accept. A tap whose window ended without a detection is a
 * miss. Rates per hour and the battery drop are given once [minRateMs] have passed.
 */
class WakeWordTestStats(
    private val startMs: Long,
    private val startBattery: Int?,
    private val windowMs: Long = WINDOW_MS,
    private val minRateMs: Long = MIN_RATE_MS,
) {
    private val attempts = ArrayList<Long>()
    private val hitAttempts = HashSet<Int>()
    private var detections = 0
    private var falseAccepts = 0
    private var chargedDuringTest = false

    data class Snapshot(
        val elapsedMs: Long,
        val detections: Int,
        val attempts: Int,
        val hits: Int,
        val misses: Int,
        val falseAccepts: Int,
        /** null until [MIN_RATE_MS] have passed. */
        val falseAcceptsPerHour: Double?,
        /** Battery percent points per hour; null before [MIN_RATE_MS], without a reading or after charging. */
        val batteryPerHour: Double?,
        /** The phone was charging during the test: no battery value. */
        val charging: Boolean,
        /** A "Say it now" window is open. */
        val waiting: Boolean,
    )

    /** "Say it now" at [nowMs]. */
    fun said(nowMs: Long) {
        attempts.add(nowMs)
    }

    /** The service heard the phrase at [nowMs]. */
    fun detected(nowMs: Long) {
        detections++
        // The oldest open window without a hit takes the detection.
        val index = attempts.indices.firstOrNull { i ->
            i !in hitAttempts && nowMs >= attempts[i] && nowMs - attempts[i] <= windowMs
        }
        if (index != null) hitAttempts.add(index) else falseAccepts++
    }

    fun snapshot(nowMs: Long, battery: Int?, charging: Boolean): Snapshot {
        if (charging) chargedDuringTest = true
        val elapsed = (nowMs - startMs).coerceAtLeast(0L)
        val hours = elapsed / HOUR_MS.toDouble()
        val rated = elapsed >= minRateMs
        val misses = attempts.indices.count { i -> i !in hitAttempts && nowMs - attempts[i] > windowMs }
        val waiting = attempts.indices.any { i -> i !in hitAttempts && nowMs - attempts[i] <= windowMs }
        val batteryRate = if (rated && !chargedDuringTest && startBattery != null && battery != null) {
            (startBattery - battery).coerceAtLeast(0) / hours
        } else {
            null
        }
        return Snapshot(
            elapsedMs = elapsed,
            detections = detections,
            attempts = attempts.size,
            hits = hitAttempts.size,
            misses = misses,
            falseAccepts = falseAccepts,
            falseAcceptsPerHour = if (rated) falseAccepts / hours else null,
            batteryPerHour = batteryRate,
            charging = chargedDuringTest,
            waiting = waiting,
        )
    }

    companion object {
        const val WINDOW_MS = 6_000L
        const val MIN_RATE_MS = 60_000L
        private const val HOUR_MS = 3_600_000L
    }
}

/** Battery level of the phone for the wake word test (no permission needed). */
class BatteryMeter(context: Context) {
    private val manager = context.getSystemService(BatteryManager::class.java)

    /** 0..100, or null when the phone does not report it. */
    fun percent(): Int? = manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }

    fun charging(): Boolean = manager?.isCharging == true
}
