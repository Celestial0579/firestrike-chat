// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.socket

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReconnectBackoffTest {
    @Test
    fun withoutJitterDoublesUpToTheMaximum() {
        val backoff = ReconnectBackoff(minMs = 1000, maxMs = 5000, jitter = 0.0)
        assertEquals(listOf(1000L, 2000L, 4000L, 5000L, 5000L), List(5) { backoff.next() })
        assertEquals(5, backoff.attempts)
        backoff.reset()
        assertEquals(0, backoff.attempts)
        assertEquals(1000L, backoff.next())
    }

    @Test
    fun jitterFollowsSocketIoClient() {
        // floor(0.25 * 10) = 2 is even: minus floor(0.25 * 0.5 * 1000) = 125.
        assertEquals(875L, ReconnectBackoff(random = { 0.25 }).next())
        // floor(0.35 * 10) = 3 is odd: plus floor(0.35 * 0.5 * 1000) = 175.
        assertEquals(1175L, ReconnectBackoff(random = { 0.35 }).next())
    }

    @Test
    fun jitterNeverExceedsTheMaximum() {
        val backoff = ReconnectBackoff(random = { 0.99 })
        repeat(40) { assertTrue(backoff.next() <= 5000L) }
    }

    @Test
    fun manyAttemptsStayFinite() {
        val backoff = ReconnectBackoff(jitter = 0.0)
        repeat(100) { backoff.next() }
        assertEquals(5000L, backoff.next())
    }
}
