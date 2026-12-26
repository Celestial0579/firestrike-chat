// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine

private val SPEECH_ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_ASSISTANT)
    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
    .build()

/** Plays audio files one after the other and holds transient audio focus while speaking. */
class AudioPlayer(context: Context, private val speed: () -> Float = { 1f }) {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val _interrupted = MutableStateFlow(false)

    /** Set when a call or another app took the sound while the app was speaking. */
    val interrupted: StateFlow<Boolean> = _interrupted.asStateFlow()

    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(SPEECH_ATTRIBUTES)
        .setOnAudioFocusChangeListener { change -> if (AudioInterruption.pauses(change)) _interrupted.value = true }
        .build()

    fun clearInterrupted() {
        _interrupted.value = false
    }

    /** True while a phone or VoIP call (or its ringing) holds the audio. */
    fun inCall(): Boolean = audioManager?.mode?.let { AudioInterruption.inCall(it) } == true

    fun acquireFocus() {
        audioManager?.requestAudioFocus(focusRequest)
    }

    fun releaseFocus() {
        audioManager?.abandonAudioFocusRequest(focusRequest)
    }

    /** Plays [file] to the end. Cancelling the coroutine stops playback at once. */
    suspend fun play(file: File): Unit = suspendCancellableCoroutine { cont ->
        val player = MediaPlayer()
        fun finish() {
            try {
                player.release()
            } catch (e: IllegalStateException) {
                // already released
            }
            if (cont.isActive) cont.resume(Unit)
        }
        try {
            player.setAudioAttributes(SPEECH_ATTRIBUTES)
            player.setDataSource(file.absolutePath)
            player.setOnCompletionListener { finish() }
            player.setOnErrorListener { _, _, _ ->
                finish()
                true
            }
            player.prepare()
            val rate = speed()
            if (rate != 1f) player.playbackParams = player.playbackParams.setSpeed(rate)
            player.start()
        } catch (e: Exception) {
            finish()
        }
        cont.invokeOnCancellation {
            try {
                player.stop()
            } catch (e: IllegalStateException) {
                // not started
            }
            try {
                player.release()
            } catch (e: IllegalStateException) {
                // already released
            }
        }
    }
}

/** Android's own text-to-speech, used when the server has no voice. Works offline if the
 * device has a voice for the language installed. */
class DeviceTts(private val context: Context, private val speed: () -> Float = { 1f }) {
    private var tts: TextToSpeech? = null
    private var ready: CompletableDeferred<Boolean>? = null
    private val pending = HashMap<String, CompletableDeferred<Unit>>()

    private suspend fun engine(): TextToSpeech? {
        val existing = ready
        if (existing != null) return if (existing.await()) tts else null
        val deferred = CompletableDeferred<Boolean>()
        ready = deferred
        val engine = TextToSpeech(context.applicationContext) { status -> deferred.complete(status == TextToSpeech.SUCCESS) }
        tts = engine
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit

            override fun onDone(utteranceId: String?) {
                synchronized(pending) { pending.remove(utteranceId) }?.complete(Unit)
            }

            // Still abstract in UtteranceProgressListener, so it must be implemented.
            @Suppress("OVERRIDE_DEPRECATION")
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                synchronized(pending) { pending.remove(utteranceId) }?.complete(Unit)
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                synchronized(pending) { pending.remove(utteranceId) }?.complete(Unit)
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                synchronized(pending) { pending.remove(utteranceId) }?.complete(Unit)
            }
        })
        if (!deferred.await()) return null
        engine.setAudioAttributes(SPEECH_ATTRIBUTES)
        engine.setLanguage(Locale.getDefault())
        return engine
    }

    /** Speaks [text] and returns when it has been spoken (or failed). */
    suspend fun speak(text: String): Boolean {
        val engine = engine() ?: return false
        engine.setSpeechRate(speed())
        val id = UUID.randomUUID().toString()
        val done = CompletableDeferred<Unit>()
        synchronized(pending) { pending[id] = done }
        val result = engine.speak(text, TextToSpeech.QUEUE_ADD, Bundle(), id)
        if (result != TextToSpeech.SUCCESS) {
            synchronized(pending) { pending.remove(id) }
            return false
        }
        try {
            done.await()
        } finally {
            if (synchronized(pending) { pending.remove(id) } != null) engine.stop()
        }
        return true
    }

    fun stop() {
        tts?.stop()
    }

    fun shutdown() {
        tts?.shutdown()
        tts = null
        ready = null
    }
}
