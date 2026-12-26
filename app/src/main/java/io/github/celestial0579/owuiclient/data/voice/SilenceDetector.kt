// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.voice

/**
 * Decides from microphone levels when the user has finished speaking (hands-free call mode).
 * Same idea as the Open WebUI web app: recording counts as speech once the level rises above
 * the background noise, and ends after [silenceMs] of quiet. Pure logic, fed with
 * MediaRecorder.getMaxAmplitude() values (0..32767) and a clock in milliseconds.
 */
class SilenceDetector(
    private val silenceMs: Long = 2_000,
    private val minSpeechMs: Long = 300,
    private val noSpeechTimeoutMs: Long = 15_000,
    private val maxDurationMs: Long = 120_000,
    private val calibrationMs: Long = 300,
    private val minThreshold: Int = 1_200,
) {
    enum class State { CALIBRATING, WAITING, SPEAKING, DONE, NO_SPEECH, TOO_LONG }

    var state: State = State.CALIBRATING
        private set

    private var startMs = -1L
    private var speechStartMs = -1L
    private var lastLoudMs = -1L
    private var noiseSum = 0L
    private var noiseCount = 0
    private var threshold = minThreshold

    /** Level 0..1 for a simple meter in the UI. */
    var level: Float = 0f
        private set

    fun feed(amplitude: Int, nowMs: Long): State {
        if (state == State.DONE || state == State.NO_SPEECH || state == State.TOO_LONG) return state
        if (startMs < 0) startMs = nowMs
        val a = amplitude.coerceIn(0, 32_767)
        level = (a / 12_000f).coerceIn(0f, 1f)
        val elapsed = nowMs - startMs
        if (elapsed >= maxDurationMs) {
            state = if (speechStartMs >= 0) State.TOO_LONG else State.NO_SPEECH
            return state
        }
        when (state) {
            State.CALIBRATING -> {
                noiseSum += a
                noiseCount++
                if (elapsed >= calibrationMs) {
                    val noise = (noiseSum / noiseCount.coerceAtLeast(1)).toInt()
                    threshold = maxOf(minThreshold, noise * 3)
                    state = State.WAITING
                }
            }
            State.WAITING -> {
                if (a >= threshold) {
                    if (speechStartMs < 0) speechStartMs = nowMs
                    lastLoudMs = nowMs
                    if (nowMs - speechStartMs >= minSpeechMs) state = State.SPEAKING
                } else {
                    // A short click is not speech.
                    if (speechStartMs >= 0 && nowMs - lastLoudMs > minSpeechMs) speechStartMs = -1
                    if (elapsed >= noSpeechTimeoutMs) state = State.NO_SPEECH
                }
            }
            State.SPEAKING -> {
                if (a >= threshold) {
                    lastLoudMs = nowMs
                } else if (nowMs - lastLoudMs >= silenceMs) {
                    state = State.DONE
                }
            }
            else -> Unit
        }
        return state
    }
}
