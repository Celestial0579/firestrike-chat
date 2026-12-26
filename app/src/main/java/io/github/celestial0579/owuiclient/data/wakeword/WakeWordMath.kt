// SPDX-License-Identifier: Apache-2.0
// Feature scaling, quantization and the sliding-window decision follow Ava
// (github.com/brownard/Ava: MicroWakeWordModel.kt, TensorBuffer.kt, MicroFrontend.cpp),
// Copyright brownard, Apache License 2.0, and ESPHome's micro_wake_word component.
// Changes: values are clamped to the int8/uint8 range, int8 and uint8 outputs are both
// supported, and the first inferences after a start are ignored (model state warm-up).
package io.github.celestial0579.owuiclient.data.wakeword

import kotlin.math.roundToInt

/** Scale and zero point of a quantized tensor (real = (q - zeroPoint) * scale). */
data class QuantParams(val scale: Float, val zeroPoint: Int)

object Quantization {
    /** Microfrontend output (uint16 per channel) to the float features the models were trained on. */
    const val FEATURE_SCALE = 0.0390625f

    fun featureValue(raw: Int): Float = raw * FEATURE_SCALE

    fun quantizeInt8(value: Float, q: QuantParams): Byte =
        quantize(value, q).coerceIn(Byte.MIN_VALUE.toInt(), Byte.MAX_VALUE.toInt()).toByte()

    fun quantizeUint8(value: Float, q: QuantParams): Byte =
        quantize(value, q).coerceIn(0, UINT8_MAX).toByte()

    fun dequantizeInt8(raw: Byte, q: QuantParams): Float = (raw.toInt() - q.zeroPoint) * q.scale

    fun dequantizeUint8(raw: Byte, q: QuantParams): Float = ((raw.toInt() and UINT8_MAX) - q.zeroPoint) * q.scale

    private fun quantize(value: Float, q: QuantParams): Int {
        require(q.scale > 0f) { "tensor is not quantized" }
        return (value / q.scale).roundToInt() + q.zeroPoint
    }

    private const val UINT8_MAX = 255
}

/**
 * Decides on detection from the model's per-inference probabilities: the average of the last
 * [windowSize] values must be above [cutoff] (as in ESPHome and Ava). The first [warmup]
 * probabilities after a start or [reset] are ignored, the model's streaming state is not
 * settled yet. After a detection the window starts empty again, so one utterance triggers once.
 */
class SlidingWindowDetector(private val cutoff: Float, private val windowSize: Int, private val warmup: Int = 0) {
    private val window = FloatArray(windowSize)
    private var filled = 0
    private var next = 0
    private var ignored = 0

    init {
        require(windowSize >= 1) { "window size must be at least 1" }
        require(cutoff > 0f && cutoff < 1f) { "cutoff must be between 0 and 1" }
        require(warmup >= 0) { "warm-up must not be negative" }
    }

    /** Adds one probability; true when the wake word was detected. */
    fun feed(probability: Float): Boolean {
        if (ignored < warmup) {
            ignored++
            return false
        }
        window[next] = probability
        next = (next + 1) % windowSize
        if (filled < windowSize) filled++
        if (filled < windowSize) return false
        if (window.average() <= cutoff) return false
        clearWindow()
        return true
    }

    /** Back to the state right after construction, including the warm-up. */
    fun reset() {
        clearWindow()
        ignored = 0
    }

    private fun clearWindow() {
        window.fill(0f)
        filled = 0
        next = 0
    }
}
