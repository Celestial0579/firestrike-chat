// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.wakeword

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeWordMathTest {

    // Input and output quantization of the shipped v2 model (read from its .tflite file).
    private val input = QuantParams(scale = 0.10196078f, zeroPoint = -128)
    private val output = QuantParams(scale = 0.00390625f, zeroPoint = 0)

    @Test
    fun int8InputMatchesEsphomeIntegerFormula() {
        // ESPHome micro_wake_word converts the frontend output directly:
        // ((raw * 256) + 333) / 666 - 128, clamped to int8. Same scale within one step.
        for (raw in 0..1023) {
            val esphome = (((raw * 256) + 333) / 666 - 128).coerceIn(-128, 127)
            val ours = Quantization.quantizeInt8(Quantization.featureValue(raw), input).toInt()
            assertTrue("raw $raw: esphome $esphome, ours $ours", abs(esphome - ours) <= 1)
        }
    }

    @Test
    fun quantizeClampsInsteadOfWrapping() {
        assertEquals(Byte.MIN_VALUE, Quantization.quantizeInt8(-5f, input))
        assertEquals(Byte.MAX_VALUE, Quantization.quantizeInt8(100f, input))
        assertEquals(0.toByte(), Quantization.quantizeUint8(-5f, output))
        assertEquals(255, Quantization.quantizeUint8(5f, output).toInt() and 0xFF)
    }

    @Test
    fun quantizeRoundsToNearest() {
        assertEquals(-128, Quantization.quantizeInt8(0f, input).toInt())
        assertEquals(-127, Quantization.quantizeInt8(0.1f, input).toInt())
        assertEquals(-118, Quantization.quantizeInt8(1.0f, input).toInt())
    }

    @Test
    fun dequantizeUint8ReadsUnsignedBytes() {
        assertEquals(0f, Quantization.dequantizeUint8(0, output), 0f)
        assertEquals(0.5f, Quantization.dequantizeUint8(128.toByte(), output), 1e-6f)
        assertEquals(255f / 256f, Quantization.dequantizeUint8(255.toByte(), output), 1e-6f)
    }

    @Test
    fun dequantizeInt8UsesZeroPoint() {
        val q = QuantParams(scale = 1f / 256f, zeroPoint = -128)
        assertEquals(0f, Quantization.dequantizeInt8(Byte.MIN_VALUE, q), 0f)
        assertEquals(255f / 256f, Quantization.dequantizeInt8(Byte.MAX_VALUE, q), 1e-6f)
    }

    @Test
    fun roundTripStaysWithinHalfAStep() {
        for (i in 0..200) {
            val v = i * 0.13f
            val back = Quantization.dequantizeInt8(Quantization.quantizeInt8(v, input), input)
            if (v <= 25.9f) assertEquals("value $v", v, back, input.scale / 2 + 1e-5f)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun unquantizedTensorIsRefused() {
        Quantization.quantizeInt8(1f, QuantParams(0f, 0))
    }

    @Test
    fun detectsWhenWindowAverageIsAboveCutoff() {
        val d = SlidingWindowDetector(cutoff = 0.97f, windowSize = 5)
        repeat(4) { assertFalse(d.feed(1f)) }
        assertTrue(d.feed(1f))
    }

    @Test
    fun averageAtCutoffIsNotEnough() {
        val d = SlidingWindowDetector(cutoff = 0.5f, windowSize = 2)
        assertFalse(d.feed(0.5f))
        assertFalse(d.feed(0.5f))
        assertTrue(d.feed(0.51f))
    }

    @Test
    fun singleSpikeDoesNotTrigger() {
        val d = SlidingWindowDetector(cutoff = 0.97f, windowSize = 5)
        repeat(10) { assertFalse(d.feed(0.1f)) }
        assertFalse(d.feed(1f))
        repeat(4) { assertFalse(d.feed(0.1f)) }
    }

    @Test
    fun oldValuesLeaveTheWindow() {
        val d = SlidingWindowDetector(cutoff = 0.9f, windowSize = 3)
        assertFalse(d.feed(0f))
        assertFalse(d.feed(1f))
        assertFalse(d.feed(1f)) // (0 + 1 + 1) / 3
        assertTrue(d.feed(1f)) // the 0 is gone
    }

    @Test
    fun oneUtteranceTriggersOnce() {
        val d = SlidingWindowDetector(cutoff = 0.9f, windowSize = 3)
        val hits = (1..5).count { d.feed(1f) }
        assertEquals(1, hits) // after a hit the window is empty and must fill again
        assertTrue(d.feed(1f))
    }

    @Test
    fun warmupIgnoresFirstProbabilities() {
        val d = SlidingWindowDetector(cutoff = 0.9f, windowSize = 2, warmup = 3)
        repeat(3) { assertFalse(d.feed(1f)) }
        assertFalse(d.feed(1f))
        assertTrue(d.feed(1f))
    }

    @Test
    fun resetStartsOverIncludingWarmup() {
        val d = SlidingWindowDetector(cutoff = 0.9f, windowSize = 2, warmup = 1)
        assertFalse(d.feed(1f))
        assertFalse(d.feed(1f))
        d.reset()
        assertFalse(d.feed(1f)) // warm-up again
        assertFalse(d.feed(1f))
        assertTrue(d.feed(1f))
    }

    @Test(expected = IllegalArgumentException::class)
    fun windowMustNotBeEmpty() {
        SlidingWindowDetector(cutoff = 0.5f, windowSize = 0)
    }
}
