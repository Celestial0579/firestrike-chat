// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.api

import okhttp3.Headers.Companion.headersOf
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure classification rules (see ProxyDetectionHttpTest for the same rules over real HTTP). */
class ProxyLoginDetectorTest {
    private val api = "https://openwebui.example/api/v1/chats/".toHttpUrl()

    private fun classify(code: Int, ct: String?, body: String = "", vararg headers: String) =
        ProxyLoginDetector.classify(api, code, headersOf(*headers), ct, body)

    @Test
    fun redirectToOtherHostIsProxyLogin() {
        val v = classify(302, null, "", "Location", "https://auth.example.com/application/o/authorize/?client_id=x")
        assertEquals(ProxyVerdict.ProxyLogin("https://auth.example.com/application/o/authorize/?client_id=x", true), v)
    }

    @Test
    fun sameHostRedirectOnlyWithProxyMarker() {
        assertEquals(ProxyVerdict.NotProxy, classify(307, null, "", "Location", "/api/v1/chats"))
        assertTrue(classify(302, null, "", "Location", "/outpost.goauthentik.io/start?rd=https://openwebui.example/") is ProxyVerdict.ProxyLogin)
        assertTrue(classify(302, null, "", "Location", "/oauth2/start?x=1") is ProxyVerdict.ProxyLogin)
        assertTrue(classify(302, null, "", "Location", "/?rd=https%3A%2F%2Fopenwebui.example") is ProxyVerdict.ProxyLogin)
    }

    @Test
    fun html200WhereJsonExpectedIsHeuristic() {
        assertEquals(ProxyVerdict.ProxyLogin(null, false), classify(200, "text/html; charset=utf-8", "<html>login</html>"))
        assertEquals(ProxyVerdict.NotProxy, classify(200, "application/json", "[]"))
    }

    @Test
    fun openWebUiJson401IsNotProxy() {
        assertEquals(ProxyVerdict.NotProxy, classify(401, "application/json", "{\"detail\":\"Not authenticated\"}"))
        assertEquals(ProxyVerdict.NotProxy, classify(403, "application/json", "{\"detail\":\"Invalid request origin.\"}"))
    }

    @Test
    fun proxyStyle401Variants() {
        assertEquals(ProxyVerdict.ProxyLogin(null, true), classify(401, "application/json", "{}"))
        assertEquals(ProxyVerdict.ProxyLogin(null, true), classify(401, "application/json", "{\"error\":\"Unauthenticated\",\"request_id\":\"r\"}"))
        assertEquals(ProxyVerdict.ProxyLogin(null, true), classify(401, "text/plain", "Unauthorized"))
        assertEquals(ProxyVerdict.ProxyLogin(null, true), classify(401, "text/html", "<a href=\"x\">401</a>"))
        assertEquals(
            ProxyVerdict.ProxyLogin("https://auth.example.com/?rd=x", true),
            classify(401, "text/html", "", "Location", "https://auth.example.com/?rd=x"),
        )
        assertEquals(ProxyVerdict.ProxyLogin(null, true), classify(401, null, "", "WWW-Authenticate", "Basic realm=\"x\""))
        assertEquals(ProxyVerdict.ProxyLogin(null, true), classify(407, null, "", "Proxy-Authenticate", "Basic"))
    }

    @Test
    fun html403IsHeuristic() {
        assertEquals(ProxyVerdict.ProxyLogin(null, false), classify(403, "text/html", "<form>Sign in</form>"))
    }
}
