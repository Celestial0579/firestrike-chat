// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.api

import io.github.celestial0579.owuiclient.data.dto.ServerConfig
import io.github.celestial0579.owuiclient.data.settings.AppSettings
import java.io.File
import kotlinx.coroutines.test.runTest
import okhttp3.CookieJar
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class AudioApiTest {
    private lateinit var server: MockWebServer
    private lateinit var api: OwuiApi

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val base = (ServerUrl.parse(server.url("/").toString()) as ServerUrlResult.Ok).url
        api = OwuiApi({ AppSettings(server = base, httpAccepted = true) }, CookieJar.NO_COOKIES, OwuiApiTest.FakeTokens(), "test")
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun transcribeSendsAnM4aFilePartWithAudioTypeAndLanguage() = runTest {
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody("{\"text\":\" Hallo Welt \",\"filename\":\"x.m4a\"}"))
        val file = File.createTempFile("rec", ".m4a").apply { writeBytes(ByteArray(2048) { 1 }) }
        try {
            assertEquals("Hallo Welt", api.transcribe(file, "audio/mp4", "de"))
        } finally {
            file.delete()
        }
        val req = server.takeRequest()
        assertEquals("/api/v1/audio/transcriptions", req.path)
        assertEquals("Bearer tkn", req.getHeader("Authorization"))
        assertTrue(req.getHeader("Content-Type").orEmpty().startsWith("multipart/form-data"))
        val body = req.body.readUtf8()
        assertTrue(body, Regex("name=\"file\"; filename=\"rec[^\"]*\\.m4a\"").containsMatchIn(body))
        assertTrue(body, body.contains("Content-Type: audio/mp4"))
        assertTrue(body, body.contains("name=\"language\""))
    }

    @Test
    fun speechSendsStableJsonAndReturnsAudio() = runTest {
        val audio = byteArrayOf(0x49, 0x44, 0x33, 1, 2, 3)
        server.enqueue(MockResponse().setHeader("Content-Type", "audio/mpeg").setBody(Buffer().write(audio)))
        val (bytes, type) = api.speech("Hallo \"Welt\"", "nova")
        assertArrayEquals(audio, bytes)
        assertEquals("audio/mpeg", type)
        val req = server.takeRequest()
        assertEquals("/api/v1/audio/speech", req.path)
        assertEquals("{\"input\":\"Hallo \\\"Welt\\\"\",\"voice\":\"nova\"}", req.body.readUtf8())
    }

    @Test
    fun speechWithoutServerVoiceIs404() = runTest {
        server.enqueue(MockResponse().setResponseCode(404).setHeader("Content-Type", "application/json").setBody("{\"detail\":\"Not found\"}"))
        try {
            api.speech("Hallo", null)
            fail("expected 404")
        } catch (e: ApiException.Http) {
            assertEquals(404, e.code)
        }
        assertEquals("{\"input\":\"Hallo\"}", server.takeRequest().body.readUtf8())
    }

    @Test
    fun speechRejectsNonAudioAnswers() = runTest {
        server.enqueue(MockResponse().setHeader("Content-Type", "text/html").setBody("<html>login</html>"))
        try {
            api.speech("Hallo", null)
            fail("expected an error")
        } catch (e: ApiException.NotOpenWebUi) {
            // ok
        } catch (e: ProxyLoginRequiredException) {
            // also acceptable: an HTML page may be a proxy login
        }
    }

    @Test
    fun voicesAndAudioConfigParse() = runTest {
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody("{\"voices\":[{\"id\":\"alloy\",\"name\":\"Alloy\"},{\"id\":\"x\"}]}"))
        val voices = api.voices()
        assertEquals(listOf("Alloy", "x"), voices.map { it.displayName })

        val cfg = OwuiJson.decodeFromString(
            ServerConfig.serializer(),
            "{\"name\":\"S\",\"audio\":{\"tts\":{\"engine\":\"openai\",\"voice\":\"nova\",\"split_on\":\"punctuation\"},\"stt\":{\"engine\":\"\"}}}",
        )
        assertEquals("openai", cfg.audio?.tts?.engine)
        assertEquals("", cfg.audio?.stt?.engine)
    }
}
