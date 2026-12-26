// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.voice

import io.github.celestial0579.owuiclient.data.api.ApiException
import io.github.celestial0579.owuiclient.data.api.OwuiApi
import io.github.celestial0579.owuiclient.data.auth.ProxyHandler
import io.github.celestial0579.owuiclient.data.dto.AudioConfig
import io.github.celestial0579.owuiclient.data.dto.VoiceDto
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the server offers for voice, as far as the app can tell. */
data class AudioSupport(
    /** False when the server only offers browser speech recognition (engine "web"). */
    val serverStt: Boolean = true,
    /** False when the server has no TTS engine (engine "", browser voice). */
    val serverTts: Boolean = true,
    val defaultVoice: String? = null,
    val splitMode: SplitMode = SplitMode.PUNCTUATION,
) {
    companion object {
        fun from(config: AudioConfig?): AudioSupport {
            if (config == null) return AudioSupport() // API keys get no audio block: try the server
            val stt = config.stt?.engine
            val tts = config.tts?.engine
            return AudioSupport(
                serverStt = stt == null || stt.trim().lowercase() != "web",
                serverTts = tts == null || tts.isNotBlank(),
                defaultVoice = config.tts?.voice?.takeIf { it.isNotBlank() },
                splitMode = SplitMode.fromServer(config.tts?.splitOn),
            )
        }
    }
}

/**
 * Speech to text and text to speech through the Open WebUI server. Recordings and audio clips
 * live only in the app cache and are deleted after use.
 */
class VoiceRepository(
    private val api: OwuiApi,
    private val proxy: ProxyHandler,
    private val cacheDir: File,
) {
    @Volatile
    private var support: AudioSupport? = null

    /** Set after the server answered 404 for speech: use the device voice for this session. */
    @Volatile
    private var ttsMissing = false

    suspend fun support(): AudioSupport {
        support?.let { return it }
        val loaded = try {
            AudioSupport.from(proxy.run { api.getConfig(authenticated = true) }.audio)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AudioSupport()
        }
        support = loaded
        return loaded
    }

    fun reset() {
        support = null
        ttsMissing = false
    }

    /** Uploads a recording and returns the text (may be empty when nothing was understood). */
    suspend fun transcribe(file: File): String {
        val language = Locale.getDefault().language.takeIf { it.length == 2 }
        return proxy.run { api.transcribe(file, RECORDING_MIME, language) }
    }

    /**
     * Synthesizes [text] with the server voice. Returns the audio file, or null if the server
     * has no TTS (the caller then uses the device voice).
     */
    suspend fun synthesize(text: String, voice: String?): File? {
        if (ttsMissing || !support().serverTts) return null
        val (bytes, type) = try {
            proxy.run { api.speech(text, voice ?: support().defaultVoice) }
        } catch (e: ApiException.Http) {
            if (e.code == 404 || e.code == 503) {
                ttsMissing = true
                return null
            }
            throw e
        }
        return withContext(Dispatchers.IO) {
            val dir = File(cacheDir, "speech").apply { mkdirs() }
            File.createTempFile("tts", extensionFor(type), dir).apply { writeBytes(bytes) }
        }
    }

    suspend fun voices(): List<VoiceDto> = try {
        proxy.run { api.voices() }
    } catch (e: ApiException.Http) {
        emptyList()
    }

    /** New file for a recording in the cache (the server accepts the .m4a extension). */
    fun newRecordingFile(): File {
        val dir = File(cacheDir, "recordings").apply { mkdirs() }
        return File.createTempFile("rec", ".m4a", dir)
    }

    /** Removes left-over recordings and clips (for example after the app was killed). */
    fun clearCache() {
        File(cacheDir, "recordings").listFiles()?.forEach { it.delete() }
        File(cacheDir, "speech").listFiles()?.forEach { it.delete() }
    }

    private fun extensionFor(type: String): String = when (type.lowercase()) {
        "audio/wav", "audio/x-wav", "audio/wave" -> ".wav"
        "audio/ogg" -> ".ogg"
        "audio/aac" -> ".aac"
        "audio/mp4", "audio/m4a", "audio/x-m4a" -> ".m4a"
        else -> ".mp3"
    }

    companion object {
        /** MPEG-4 container with AAC, as written by [VoiceRecorder]. */
        const val RECORDING_MIME = "audio/mp4"
    }
}
