// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.system

import android.Manifest
import android.app.KeyguardManager
import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import io.github.celestial0579.owuiclient.AppContainer
import io.github.celestial0579.owuiclient.OwuiApp
import io.github.celestial0579.owuiclient.data.wakeword.MicroFrontend
import io.github.celestial0579.owuiclient.data.wakeword.WakeWordEngine
import io.github.celestial0579.owuiclient.data.wakeword.WakeWordModel
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Listens on the phone for the wake word (foreground service of type microphone, ongoing
 * notification, green microphone dot). Audio stays in memory on the phone: it goes only through
 * the feature frontend and the model, nothing is stored or sent. On detection the microphone is
 * released and voice mode starts; listening resumes after voice mode ends.
 *
 * Android only allows a microphone foreground service to start while the app is visible, so
 * this service is started from the app ([WakeWordController.ensureRunning]) and never from the
 * background or at boot (see [WakeWordBootReceiver]).
 */
class WakeWordService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var listenJob: Job? = null
    private var buttonJob: Job? = null

    /** Headset button pressed while listening: handled like the wake word. */
    private val buttonPressed = java.util.concurrent.atomic.AtomicBoolean(false)

    private val container: AppContainer get() = (application as OwuiApp).container

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        container.wakeWord.setRunning(true)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val c = container
        if (intent?.action == ACTION_STOP) {
            // "Stop" in the notification switches the wake word off; settings switch it on again.
            c.wakeWord.disable()
            stopSelf()
            return START_NOT_STICKY
        }
        val model = c.wakeWord.selectedModel()
        try {
            startInForeground(c.wakeWordNotifier.listening(model?.phrase))
        } catch (e: IllegalStateException) {
            // ForegroundServiceStartNotAllowedException: the app is not visible any more.
            c.wakeWordNotifier.resume()
            stopSelf()
            return START_NOT_STICKY
        } catch (e: SecurityException) {
            // No microphone permission, or Android refused the microphone from the background.
            c.wakeWordNotifier.resume()
            stopSelf()
            return START_NOT_STICKY
        }
        if (model == null || !c.wakeWord.available || !(c.settings.current.wakeWordEnabled || c.wakeWord.testing.value)) {
            stopSelf()
            return START_NOT_STICKY
        }
        c.wakeWordNotifier.cancelResume()
        if (listenJob?.isActive != true) {
            listenJob = scope.launch { listenLoop(c, model) }
        }
        if (buttonJob?.isActive != true) {
            buttonJob = scope.launch {
                combine(c.settings.state.map { it.headsetStart }, c.wakeWord.testing) { on, testing -> on && !testing }
                    .distinctUntilChanged()
                    .collect { on -> c.headset.setIdle(if (on) ({ buttonPressed.set(true) }) else null) }
            }
        }
        // Not sticky: Android must not restart a microphone service from the background.
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        container.headset.setIdle(null)
        container.wakeWord.setRunning(false)
        super.onDestroy()
    }

    private fun startInForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(WakeWordNotifier.LISTENING_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(WakeWordNotifier.LISTENING_ID, notification)
        }
    }

    private suspend fun listenLoop(c: AppContainer, model: WakeWordModel) {
        val controller = c.wakeWord
        while (currentCoroutineContext().isActive) {
            // Voice mode (call or dictation) has the microphone: wait until it is done.
            controller.voiceActive.first { !it }
            buttonPressed.set(false)
            when (withContext(Dispatchers.IO) { listen(c, model) }) {
                Heard.WAKE_WORD -> onWakeWord(c, model)
                Heard.VOICE_MODE -> Unit
                Heard.FAILED -> {
                    c.wakeWordNotifier.resume()
                    stopSelf()
                    return
                }
            }
        }
    }

    /** Microphone already released: start voice mode, then wait until it has taken over. */
    private suspend fun onWakeWord(c: AppContainer, model: WakeWordModel) {
        val controller = c.wakeWord
        if (controller.testing.value) {
            // On-device test: only counted, the loop listens again right away.
            controller.onTestDetection(SystemClock.elapsedRealtime())
            return
        }
        val start = LockedVoicePolicy.start(
            level = LockLevel.of(c.settings.current.lockScreenLevel),
            locked = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true,
            screenOn = getSystemService(PowerManager::class.java)?.isInteractive != false,
            foreground = c.appState.isForeground,
            canOpenFromBackground = controller.canOpenFromBackground(),
            signedIn = c.credentials.current != null,
        )
        if (start == WakeStart.LOCKED) {
            // Locked or screen off: answer by voice right here, without opening a screen.
            LockedVoiceSession(this, c).run()
            return
        }
        if (start == WakeStart.IN_APP) {
            c.launches.post(LaunchRequest.Voice)
            if (awaitVoiceMode(c, VOICE_START_VISIBLE_MS)) c.wakeWordNotifier.cancelHeard()
            return
        }
        // With "display over other apps" Android lets the app open its screen from the background.
        // Android may still block the start (no task of the app): then the notification follows.
        if (start == WakeStart.OPEN_SCREEN) {
            controller.openVoiceMode()
            if (awaitVoiceMode(c, VOICE_START_OVERLAY_MS)) return
        }
        // A background app may not open its screen (Android 10+): ask for a tap instead.
        c.wakeWordNotifier.heard(model.phrase)
        if (awaitVoiceMode(c, VOICE_START_BACKGROUND_MS)) c.wakeWordNotifier.cancelHeard()
        // Not started (not signed in, notification not tapped): the loop listens again.
    }

    private suspend fun awaitVoiceMode(c: AppContainer, timeoutMs: Long): Boolean =
        withTimeoutOrNull(timeoutMs) { c.wakeWord.voiceActive.first { it } } != null

    /** Captures audio until the wake word is heard, voice mode needs the microphone, or an error. */
    private suspend fun listen(c: AppContainer, model: WakeWordModel): Heard {
        val controller = c.wakeWord
        val engine = try {
            WakeWordEngine.open(assets, model)
        } catch (e: IOException) {
            return Heard.FAILED
        } catch (e: IllegalStateException) {
            return Heard.FAILED
        }
        val record = openRecord()
        if (record == null) {
            engine.close()
            return Heard.FAILED
        }
        val context = currentCoroutineContext()
        try {
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) return Heard.FAILED
            controller.setCapturing(true)
            val buffer = ShortArray(READ_SAMPLES)
            var reads = 0
            while (context.isActive && !controller.voiceActive.value) {
                val n = record.read(buffer, 0, buffer.size)
                if (n < 0) return Heard.FAILED
                // Android silences a microphone it does not allow (for example a start from the
                // quick settings tile without the app being visible): stop and ask for a tap.
                if (++reads == SILENCE_CHECK_READS && isSilenced(record)) return Heard.FAILED
                if (n > 0 && engine.process(buffer, n)) return Heard.WAKE_WORD
                if (buttonPressed.getAndSet(false)) return Heard.WAKE_WORD
            }
            return Heard.VOICE_MODE
        } catch (e: IllegalStateException) {
            return Heard.FAILED
        } catch (e: IllegalArgumentException) {
            return Heard.FAILED
        } finally {
            try {
                record.stop()
            } catch (e: IllegalStateException) {
                // never started
            }
            record.release()
            engine.close()
            controller.setCapturing(false)
        }
    }

    private fun isSilenced(record: AudioRecord): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && record.activeRecordingConfiguration?.isClientSilenced == true

    private fun openRecord(): AudioRecord? {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return null
        val min = AudioRecord.getMinBufferSize(MicroFrontend.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) return null
        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                MicroFrontend.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(min, READ_SAMPLES * BYTES_PER_SAMPLE * BUFFER_READS),
            )
        } catch (e: IllegalArgumentException) {
            return null
        } catch (e: SecurityException) {
            return null
        }
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            return null
        }
        return record
    }

    private enum class Heard { WAKE_WORD, VOICE_MODE, FAILED }

    companion object {
        const val ACTION_STOP = "io.github.celestial0579.owuiclient.action.WAKE_WORD_STOP"

        /** 80 ms of audio per read. */
        private const val READ_SAMPLES = 1_280
        private const val BYTES_PER_SAMPLE = 2
        private const val BUFFER_READS = 4
        private const val VOICE_START_VISIBLE_MS = 10_000L
        private const val VOICE_START_BACKGROUND_MS = 30_000L
        private const val VOICE_START_OVERLAY_MS = 5_000L

        /** About one second of audio after the start. */
        private const val SILENCE_CHECK_READS = 12

        /** Only call while the app is visible (see class comment). */
        fun start(context: Context) {
            try {
                context.startForegroundService(Intent(context, WakeWordService::class.java))
            } catch (e: IllegalStateException) {
                // not allowed right now (app not visible)
            } catch (e: SecurityException) {
                // same
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, WakeWordService::class.java))
        }
    }
}
