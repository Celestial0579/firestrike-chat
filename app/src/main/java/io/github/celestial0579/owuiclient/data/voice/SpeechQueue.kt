// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.voice

import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Turns text into a playable clip: a server audio file, or null for "use the device voice". */
fun interface Synthesizer {
    suspend fun synthesize(text: String): File?
}

/** Plays a clip, or speaks the text with the device voice when [clip] is null. */
interface Speaker {
    suspend fun play(clip: File)

    suspend fun speakOnDevice(text: String)

    fun onStart() {}

    fun onIdle() {}
}

/**
 * Speaks pieces of text in order. The next piece is synthesized while the current one plays,
 * so long answers flow without gaps. [stop] drops everything queued and stops at once.
 */
class SpeechQueue(
    private val scope: CoroutineScope,
    private val synthesizer: Synthesizer,
    private val speaker: Speaker,
) {
    private val _speaking = MutableStateFlow(false)

    /** True from the first queued piece until the last one has been spoken. */
    val speaking: StateFlow<Boolean> = _speaking.asStateFlow()

    private var channel = Channel<Deferred<File?>>(Channel.UNLIMITED)
    private var player: Job? = null
    private var pendingTexts = 0
    private val texts = ArrayDeque<String>()

    @Synchronized
    fun enqueue(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        if (player?.isActive != true) startPlayer()
        if (!_speaking.value) {
            _speaking.value = true
            speaker.onStart()
        }
        pendingTexts++
        texts.addLast(clean)
        // Synthesis starts right away; playback keeps the order of the queue.
        val clip = scope.async {
            try {
                synthesizer.synthesize(clean)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }
        channel.trySend(clip)
    }

    @Synchronized
    fun stop() {
        player?.cancel()
        player = null
        channel.close()
        while (true) {
            val d = channel.tryReceive().getOrNull() ?: break
            d.cancel()
        }
        channel = Channel(Channel.UNLIMITED)
        texts.clear()
        pendingTexts = 0
        if (_speaking.value) {
            _speaking.value = false
            speaker.onIdle()
        }
    }

    suspend fun awaitIdle() {
        speaking.first { !it }
    }

    private fun startPlayer() {
        val ch = channel
        player = scope.launch {
            for (clip in ch) {
                val text = synchronized(this@SpeechQueue) { texts.removeFirstOrNull() } ?: ""
                val file = try {
                    clip.await()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                try {
                    if (file != null) speaker.play(file) else if (text.isNotEmpty()) speaker.speakOnDevice(text)
                } finally {
                    file?.delete()
                }
                synchronized(this@SpeechQueue) {
                    pendingTexts--
                    if (pendingTexts <= 0) {
                        pendingTexts = 0
                        _speaking.value = false
                        speaker.onIdle()
                    }
                }
            }
        }
    }
}
