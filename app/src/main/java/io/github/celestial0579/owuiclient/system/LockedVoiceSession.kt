// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.system

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import io.github.celestial0579.owuiclient.AppContainer
import io.github.celestial0579.owuiclient.R
import io.github.celestial0579.owuiclient.data.voice.SearchCue
import io.github.celestial0579.owuiclient.data.voice.SentenceChunker
import io.github.celestial0579.owuiclient.data.voice.SilenceDetector
import io.github.celestial0579.owuiclient.data.voice.SpeechQueue
import io.github.celestial0579.owuiclient.data.voice.Speaker
import io.github.celestial0579.owuiclient.data.voice.SplitMode
import io.github.celestial0579.owuiclient.data.voice.SpeechText
import io.github.celestial0579.owuiclient.data.voice.ChatByName
import io.github.celestial0579.owuiclient.data.voice.TimerRequest
import io.github.celestial0579.owuiclient.data.voice.VoiceNote
import io.github.celestial0579.owuiclient.data.voice.VoiceCommand
import io.github.celestial0579.owuiclient.data.voice.VoiceCommands
import io.github.celestial0579.owuiclient.data.voice.VoiceSpeed
import io.github.celestial0579.owuiclient.ui.chat.SpokenErrors
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Voice mode on the locked phone, run by [WakeWordService] after the wake word (see
 * [LockedVoicePolicy]): listen, transcribe on the server, answer, speak; again until nothing is
 * said twice. Then the wake word listens again. No screen is opened and nothing is shown, so the
 * phone stays locked. A short tone marks "listening" and the end.
 */
class LockedVoiceSession(private val context: Context, private val c: AppContainer) {

    suspend fun run() {
        val speechScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val speech = SpeechQueue(
            scope = speechScope,
            synthesizer = { text -> c.voice.synthesize(text, c.settings.current.ttsVoice) },
            speaker = object : Speaker {
                override suspend fun play(clip: File) = c.audioPlayer.play(clip)

                override suspend fun speakOnDevice(text: String) {
                    c.deviceTts.speak(text)
                }

                override fun onStart() = c.audioPlayer.acquireFocus()

                override fun onIdle() = c.audioPlayer.releaseFocus()
            },
        )
        val conversation = LockedConversation(
            ChatLockedBackend(c.chats),
            lastModelId = { c.settings.current.lastModelId },
            lockModelId = { c.settings.current.lockScreenModelId },
            level = { LockLevel.of(c.settings.current.lockScreenLevel) },
        )
        // The screen is off: keep the CPU awake while the answer is fetched and spoken.
        val wakeLock = (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FirestrikeChat:lockedVoice")
        wakeLock?.acquire(MAX_SESSION_MS)
        c.wakeWord.voiceSession(this, true)
        try {
            val split = try {
                c.voice.support().splitMode
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SplitMode.PUNCTUATION
            }
            var quietRounds = 0
            var lastAnswer = ""
            suspend fun say(text: String) {
                speech.enqueue(text)
                speech.awaitIdle()
            }
            while (currentCoroutineContext().isActive) {
                CueTone.play(CueTone.LISTEN)
                val heard = listen()
                if (heard.isNullOrBlank()) {
                    if (++quietRounds >= MAX_QUIET_ROUNDS) break
                    continue
                }
                quietRounds = 0
                // The app's own commands; on the locked phone only those that open nothing.
                when (val command = VoiceCommands.parse(heard)) {
                    null -> Unit
                    VoiceCommand.STOP, VoiceCommand.END -> break
                    VoiceCommand.HELP -> {
                        say(c.text(R.string.voice_cmd_help_locked))
                        continue
                    }
                    VoiceCommand.AGAIN -> {
                        if (lastAnswer.isBlank()) say(c.text(R.string.voice_cmd_nothing)) else say(lastAnswer)
                        continue
                    }
                    VoiceCommand.LOUDER, VoiceCommand.QUIETER -> {
                        c.adjustVolume(up = command == VoiceCommand.LOUDER)
                        say(c.text(if (command == VoiceCommand.LOUDER) R.string.voice_cmd_louder else R.string.voice_cmd_quieter))
                        continue
                    }
                    VoiceCommand.FASTER, VoiceCommand.SLOWER -> {
                        val speed = VoiceSpeed.step(c.settings.current.voiceSpeed, faster = command == VoiceCommand.FASTER)
                        c.settings.setVoiceSpeed(speed)
                        say(c.text(R.string.voice_cmd_speed, (speed * 100).toInt()))
                        continue
                    }
                    VoiceCommand.CONTINUE, VoiceCommand.NEW_CHAT, VoiceCommand.LAST_CHAT, VoiceCommand.STATUS -> {
                        say(c.text(R.string.voice_cmd_unlock))
                        continue
                    }
                }
                if (TimerRequest.parse(heard) != null || ChatByName.parse(heard) != null || VoiceNote.parse(heard) != null) {
                    // No clock app, no old chats and no saved notes from the locked phone.
                    say(c.text(R.string.voice_cmd_unlock))
                    continue
                }
                val chunker = SentenceChunker(split)
                val answerText = StringBuilder()
                // No server status here (plain completion): a tone after 3 s of silence.
                val cue = if (c.settings.current.voiceSearchCue) SearchCue(SystemClock.elapsedRealtime()) else null
                val waiting = cue?.let { speechScope.watchSilence(it) }
                val answered = try {
                    conversation.ask(heard) { delta ->
                        cue?.onContent(delta)
                        answerText.append(delta)
                        chunker.feed(delta).forEach(speech::enqueue)
                    }
                } finally {
                    waiting?.cancel()
                }
                chunker.finish().forEach(speech::enqueue)
                speech.awaitIdle()
                lastAnswer = SpeechText.clean(answerText.toString())
                if (!answered) {
                    conversation.lastError?.let { say(c.text(SpokenErrors.of(it))) }
                    break
                }
            }
        } finally {
            speech.stop()
            speechScope.cancel()
            c.recorder.cancel()
            CueTone.play(CueTone.END)
            c.wakeWord.voiceSession(this, false)
            wakeLock?.let { if (it.isHeld) it.release() }
        }
    }

    private fun CoroutineScope.watchSilence(cue: SearchCue): Job = launch {
        while (cue.pending) {
            delay(CUE_TICK_MS)
            if (cue.tick(SystemClock.elapsedRealtime()) != null) CueTone.play(CueTone.WAIT)
        }
    }

    /** One question as text; null or blank when nothing was said, nothing was understood or it failed. */
    private suspend fun listen(): String? {
        c.wakeWord.awaitMicFree()
        val file = c.voice.newRecordingFile()
        try {
            c.recorder.start(file)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return null
        }
        val detector = SilenceDetector()
        var result: SilenceDetector.State
        try {
            while (true) {
                delay(LEVEL_INTERVAL_MS)
                result = detector.feed(c.recorder.amplitude(), SystemClock.elapsedRealtime())
                if (result == SilenceDetector.State.DONE || result == SilenceDetector.State.NO_SPEECH || result == SilenceDetector.State.TOO_LONG) break
            }
        } catch (e: CancellationException) {
            c.recorder.cancel()
            throw e
        }
        if (result == SilenceDetector.State.NO_SPEECH) {
            c.recorder.cancel()
            return null
        }
        val recorded = c.recorder.stop() ?: return null
        return try {
            c.voice.transcribe(recorded)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } finally {
            recorded.delete()
        }
    }


    private companion object {
        const val LEVEL_INTERVAL_MS = 100L
        const val MAX_QUIET_ROUNDS = 2
        const val CUE_TICK_MS = 250L
        const val MAX_SESSION_MS = 15 * 60 * 1000L
    }
}
