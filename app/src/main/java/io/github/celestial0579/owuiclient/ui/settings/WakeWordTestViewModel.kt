// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.settings

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.celestial0579.owuiclient.AppContainer
import io.github.celestial0579.owuiclient.R
import io.github.celestial0579.owuiclient.system.WakeWordTestStats
import io.github.celestial0579.owuiclient.ui.common.UiError
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class WakeWordTestState(
    val phrase: String? = null,
    val available: Boolean = false,
    val running: Boolean = false,
    val snapshot: WakeWordTestStats.Snapshot? = null,
    /** The UI must ask for the microphone permission, then call [WakeWordTestViewModel.onMicPermission]. */
    val micPermissionNeeded: Boolean = false,
    val error: UiError? = null,
)

/**
 * On-device wake word test: the service listens as usual, but detections are only counted
 * (no voice mode). The test ends when the screen is left.
 */
class WakeWordTestViewModel(private val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(
        WakeWordTestState(phrase = c.wakeWord.selectedModel()?.phrase, available = c.wakeWord.available),
    )
    val state: StateFlow<WakeWordTestState> = _state.asStateFlow()

    private var stats: WakeWordTestStats? = null
    private var job: Job? = null

    fun start() {
        if (_state.value.running || !c.wakeWord.available) return
        if (!c.wakeWord.hasMicPermission()) {
            _state.update { it.copy(micPermissionNeeded = true) }
            return
        }
        if (!c.wakeWord.startTest()) {
            _state.update { it.copy(error = UiError(R.string.voice_mic_failed)) }
            return
        }
        val now = SystemClock.elapsedRealtime()
        val current = WakeWordTestStats(now, c.battery.percent())
        stats = current
        _state.update { it.copy(running = true, error = null, snapshot = snapshot(current)) }
        job = viewModelScope.launch {
            launch {
                c.wakeWord.testDetections.collect { at ->
                    current.detected(at)
                    publish()
                }
            }
            // The service may still be starting; once it ran and stopped ("Stop" in its
            // notification, microphone refused) the test ends.
            var seenRunning = false
            var ticks = 0
            while (isActive) {
                delay(TICK_MS)
                val running = c.wakeWord.running.value
                if (running) seenRunning = true
                if ((seenRunning && !running) || (!seenRunning && ++ticks >= START_TICKS)) {
                    if (!seenRunning) _state.update { it.copy(error = UiError(R.string.voice_mic_failed)) }
                    stop()
                    break
                }
                publish()
            }
        }
    }

    fun said() {
        val current = stats ?: return
        if (!_state.value.running) return
        current.said(SystemClock.elapsedRealtime())
        publish()
    }

    fun stop() {
        if (!_state.value.running) return
        job?.cancel()
        job = null
        c.wakeWord.stopTest()
        val last = stats?.let { snapshot(it) }
        _state.update { it.copy(running = false, snapshot = last ?: it.snapshot) }
    }

    fun onMicPermission(granted: Boolean) {
        _state.update { it.copy(micPermissionNeeded = false) }
        if (granted) start() else _state.update { it.copy(error = UiError(R.string.voice_permission_denied)) }
    }

    fun dismissError() = _state.update { it.copy(error = null) }

    private fun publish() {
        val current = stats ?: return
        _state.update { it.copy(snapshot = snapshot(current)) }
    }

    private fun snapshot(current: WakeWordTestStats): WakeWordTestStats.Snapshot =
        current.snapshot(SystemClock.elapsedRealtime(), c.battery.percent(), c.battery.charging())

    override fun onCleared() {
        stop()
        super.onCleared()
    }

    private companion object {
        const val TICK_MS = 1_000L

        /** The service must be running within this many ticks. */
        const val START_TICKS = 5
    }
}
