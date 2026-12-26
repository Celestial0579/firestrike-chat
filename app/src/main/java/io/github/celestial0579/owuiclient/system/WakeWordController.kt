// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.system

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import io.github.celestial0579.owuiclient.data.settings.SettingsStore
import io.github.celestial0579.owuiclient.data.wakeword.MicroFrontend
import io.github.celestial0579.owuiclient.data.wakeword.WakeWordModel
import io.github.celestial0579.owuiclient.data.wakeword.WakeWordRegistry
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Shared state of the on-device wake word: which models exist, whether [WakeWordService] runs
 * and holds the microphone, and whether voice mode (call or dictation) needs the microphone
 * right now. The service pauses listening while [voiceActive] is true and resumes afterwards.
 */
class WakeWordController(
    private val context: Context,
    private val settings: SettingsStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val owners = mutableSetOf<Any>()
    private val _voiceActive = MutableStateFlow(false)
    private val _capturing = MutableStateFlow(false)
    private val _running = MutableStateFlow(false)
    private val _testing = MutableStateFlow(false)
    private val _testDetections = MutableSharedFlow<Long>(extraBufferCapacity = 16)

    /** Voice mode (call or dictation) uses the microphone: the wake word must not listen. */
    val voiceActive: StateFlow<Boolean> = _voiceActive.asStateFlow()

    /** The service has the microphone open right now. */
    val capturing: StateFlow<Boolean> = _capturing.asStateFlow()

    /** The foreground service is running (listening or paused for voice mode). */
    val running: StateFlow<Boolean> = _running.asStateFlow()

    /** The on-device test runs: detections are only counted, voice mode does not start. */
    val testing: StateFlow<Boolean> = _testing.asStateFlow()

    /** Detection times (elapsed realtime in ms) during the test. */
    val testDetections: SharedFlow<Long> = _testDetections.asSharedFlow()

    val models: List<WakeWordModel> by lazy { loadModels() }

    /** False when this device has no native frontend (ABI not built) or no model is shipped. */
    val available: Boolean by lazy { models.isNotEmpty() && MicroFrontend.load() }

    fun selectedModel(): WakeWordModel? = WakeWordRegistry.select(models, settings.current.wakeWordId)

    fun hasMicPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /**
     * Starts listening if the switch is on. Android allows a microphone foreground service only
     * while the app is visible, so this is called from the visible app (settings switch,
     * activity resumed after an app start or a tap on the "resume listening" notification).
     */
    fun ensureRunning() {
        if (!settings.current.wakeWordEnabled || _running.value) return
        if (!available || !hasMicPermission()) return
        WakeWordService.start(context)
    }

    /**
     * Tap on the quick settings tile: switches the wake word on and starts listening. The tap
     * is the user action Android requires; if it still refuses the microphone, the service
     * posts the "resume listening" notification.
     */
    fun enableFromTap() {
        if (!available || !hasMicPermission()) return
        scope.launch {
            settings.setWakeWordEnabled(true)
            WakeWordService.start(context)
        }
    }

    /** "Display over other apps" is allowed: Android then lets the app open itself from the background. */
    fun canDrawOverlays(): Boolean = Settings.canDrawOverlays(context)

    /** Detection in the background may open voice mode directly (setting on and permission given). */
    fun canOpenFromBackground(): Boolean = settings.current.wakeWordOpenFromBackground && canDrawOverlays()

    /** Opens voice mode from the background; only with [canOpenFromBackground]. */
    fun openVoiceMode() {
        context.startActivity(LaunchRequest.intent(context, LaunchRequest.ACTION_VOICE))
    }

    /**
     * Starts the on-device test from the visible test screen: listens (also with the switch
     * off) and only counts detections. Returns false without the model or the permission.
     */
    fun startTest(): Boolean {
        if (!available || !hasMicPermission()) return false
        _testing.value = true
        WakeWordService.start(context)
        return true
    }

    /** Ends the test; listening goes on only when the wake word is switched on. */
    fun stopTest() {
        if (!_testing.value) return
        _testing.value = false
        if (!settings.current.wakeWordEnabled) stop()
    }

    internal fun onTestDetection(atMs: Long) {
        _testDetections.tryEmit(atMs)
    }

    /** Stops listening and releases the microphone. */
    fun stop() {
        WakeWordService.stop(context)
    }

    /** "Stop" in the listening notification: switches the wake word off and stops listening. */
    fun disable() {
        stop()
        scope.launch { settings.setWakeWordEnabled(false) }
    }

    /**
     * Voice mode of [owner] starts ([active] = true) or ends. Several owners may overlap
     * (for example two chat screens); the wake word listens again when none is left.
     */
    fun voiceSession(owner: Any, active: Boolean) {
        synchronized(owners) {
            if (active) owners.add(owner) else owners.remove(owner)
            _voiceActive.value = owners.isNotEmpty()
        }
    }

    /** Waits (briefly) until the service has released the microphone for voice mode. */
    suspend fun awaitMicFree() {
        if (!_capturing.value) return
        withTimeoutOrNull(MIC_FREE_TIMEOUT_MS) { capturing.first { !it } }
    }

    internal fun setRunning(value: Boolean) {
        _running.value = value
    }

    internal fun setCapturing(value: Boolean) {
        _capturing.value = value
    }

    private fun loadModels(): List<WakeWordModel> {
        val assets = context.assets
        val files = try {
            assets.list(WakeWordRegistry.ASSET_DIR)?.toList().orEmpty()
        } catch (e: IOException) {
            emptyList()
        }
        return WakeWordRegistry.fromFiles(files) { name ->
            try {
                assets.open(WakeWordRegistry.ASSET_DIR + "/" + name).use { it.readBytes().toString(Charsets.UTF_8) }
            } catch (e: IOException) {
                null
            }
        }
    }

    private companion object {
        const val MIC_FREE_TIMEOUT_MS = 1_000L
    }
}
