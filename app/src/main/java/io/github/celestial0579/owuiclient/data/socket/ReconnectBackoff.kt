// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.socket

import kotlin.math.floor
import kotlin.math.min
import kotlin.math.pow

/**
 * Reconnect delays like socket.io-client's backoff, with the web app's options
 * (`reconnectionDelay: 1000`, `reconnectionDelayMax: 5000`, `randomizationFactor: 0.5`):
 * the delay doubles per attempt, varies by up to [jitter] and never exceeds [maxMs].
 *
 * @param random source of numbers in [0, 1) (injectable for tests).
 */
class ReconnectBackoff(
    private val minMs: Long = 1_000L,
    private val maxMs: Long = 5_000L,
    private val factor: Double = 2.0,
    private val jitter: Double = 0.5,
    private val random: () -> Double = { Math.random() },
) {
    /** Attempts since the last [reset]. */
    var attempts: Int = 0
        private set

    /** Delay before the next attempt; counts the attempt. */
    fun next(): Long {
        val exponent = min(attempts, MAX_EXPONENT)
        attempts++
        var ms = minMs * factor.pow(exponent)
        if (jitter > 0.0) {
            val rand = random()
            val deviation = floor(rand * jitter * ms)
            ms = if ((floor(rand * 10).toInt() and 1) == 0) ms - deviation else ms + deviation
        }
        return min(ms, maxMs.toDouble()).toLong().coerceAtLeast(0L)
    }

    fun reset() {
        attempts = 0
    }

    private companion object {
        /** Keeps the power finite; the delay is capped at [maxMs] long before. */
        const val MAX_EXPONENT = 30
    }
}
