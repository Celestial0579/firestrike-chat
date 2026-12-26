// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.api

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** Proxy-login detection over real HTTP, with the same interceptor chain as the app. */
class ProxyDetectionHttpTest {
    private lateinit var server: MockWebServer
    private lateinit var client: OkHttpClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor(DefaultHeadersInterceptor("test"))
            .addInterceptor(ProxyDetectInterceptor())
            .addInterceptor(SameHostRedirectInterceptor())
            .build()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun get(path: String) = client.newCall(Request.Builder().url(server.url(path)).build()).execute()

    private fun expectProxy(path: String): ProxyLoginRequiredException {
        try {
            get(path).close()
        } catch (e: ProxyLoginRequiredException) {
            return e
        }
        fail("expected ProxyLoginRequiredException")
        throw AssertionError()
    }

    @Test
    fun redirectToOtherHost() {
        server.enqueue(
            MockResponse().setResponseCode(302)
                .setHeader("Location", "https://auth.example.com/application/o/authorize/?client_id=abc&state=s"),
        )
        val e = expectProxy("/api/models")
        assertTrue(e.definite)
        assertEquals("https://auth.example.com/application/o/authorize/?client_id=abc&state=s", e.loginUrl)
        val recorded = server.takeRequest()
        assertEquals("application/json", recorded.getHeader("Accept"))
        assertEquals("XMLHttpRequest", recorded.getHeader("X-Requested-With"))
        assertEquals(null, recorded.getHeader("Origin"))
    }

    @Test
    fun htmlLoginPageWith200() {
        server.enqueue(
            MockResponse().setResponseCode(200).setHeader("Content-Type", "text/html; charset=utf-8")
                .setBody("<html><form>Sign in</form></html>"),
        )
        val e = expectProxy("/api/models")
        assertFalse(e.definite)
    }

    @Test
    fun openWebUiJson401PassesThrough() {
        server.enqueue(
            MockResponse().setResponseCode(401).setHeader("Content-Type", "application/json")
                .setBody("{\"detail\":\"Not authenticated\"}"),
        )
        get("/api/v1/auths/").use { r ->
            assertEquals(401, r.code)
            assertEquals("Not authenticated", parseDetail(r.body!!.string()))
        }
    }

    @Test
    fun plainText401FromProxy() {
        server.enqueue(MockResponse().setResponseCode(401).setHeader("Content-Type", "text/plain").setBody("Unauthorized"))
        assertTrue(expectProxy("/api/models").definite)
    }

    @Test
    fun sameHostTrailingSlashRedirectIsFollowed() {
        server.enqueue(MockResponse().setResponseCode(307).setHeader("Location", "/api/v1/chats/?page=1"))
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json").setBody("[]"))
        get("/api/v1/chats?page=1").use { r ->
            assertEquals(200, r.code)
            assertEquals("[]", r.body!!.string())
        }
        assertEquals("/api/v1/chats?page=1", server.takeRequest().path)
        assertEquals("/api/v1/chats/?page=1", server.takeRequest().path)
    }

    @Test
    fun sameHostRedirectToProxyStartIsDetected() {
        server.enqueue(
            MockResponse().setResponseCode(302)
                .setHeader("Location", "/outpost.goauthentik.io/start?rd=https%3A%2F%2Fopenwebui.example%2F"),
        )
        assertTrue(expectProxy("/api/models").definite)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun sameHostRedirectToOtherPortIsNotFollowed() {
        // The followed request would carry the Bearer token to another service on that host.
        val otherPort = if (server.port == 65535) 65534 else server.port + 1
        server.enqueue(
            MockResponse().setResponseCode(302)
                .setHeader("Location", "http://${server.hostName}:$otherPort/api/models"),
        )
        get("/api/models").use { r -> assertEquals(302, r.code) }
        assertEquals(1, server.requestCount)
    }
}
