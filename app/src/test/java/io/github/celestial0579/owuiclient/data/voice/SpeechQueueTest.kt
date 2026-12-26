// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.voice

import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SpeechQueueTest {

    private fun clip(text: String): File = File.createTempFile("tts", ".mp3").apply { writeText(text) }

    @Test
    fun playsInOrderAndUsesTheDeviceVoiceWithoutServerAudio() = runTest {
        val played = mutableListOf<String>()
        val files = mutableListOf<File>()
        val queue = SpeechQueue(
            backgroundScope,
            synthesizer = { text -> if (text == "zwei") null else clip(text).also { files += it } },
            speaker = object : Speaker {
                override suspend fun play(clip: File) {
                    played += "file:" + clip.readText()
                }

                override suspend fun speakOnDevice(text: String) {
                    played += "device:$text"
                }
            },
        )
        queue.enqueue("eins")
        queue.enqueue("  ")
        queue.enqueue("zwei")
        queue.enqueue("drei")
        assertTrue(queue.speaking.value)
        runCurrent()
        assertEquals(listOf("file:eins", "device:zwei", "file:drei"), played)
        assertFalse(queue.speaking.value)
        assertTrue("clips are deleted after playing", files.none { it.exists() })
    }

    @Test
    fun stopDropsTheQueueAndANewPieceStillPlays() = runTest {
        val played = mutableListOf<String>()
        var idleCalls = 0
        val queue = SpeechQueue(
            backgroundScope,
            synthesizer = { text -> clip(text) },
            speaker = object : Speaker {
                override suspend fun play(clip: File) {
                    val text = clip.readText()
                    played += text
                    if (text == "lang") awaitCancellation()
                }

                override suspend fun speakOnDevice(text: String) = Unit

                override fun onIdle() {
                    idleCalls++
                }
            },
        )
        queue.enqueue("lang")
        queue.enqueue("weg")
        runCurrent()
        assertEquals(listOf("lang"), played)
        assertTrue(queue.speaking.value)

        queue.stop()
        runCurrent()
        assertFalse(queue.speaking.value)
        assertEquals(1, idleCalls)

        queue.enqueue("neu")
        runCurrent()
        assertEquals(listOf("lang", "neu"), played)
        assertFalse(queue.speaking.value)
        assertEquals(2, idleCalls)
    }
}
