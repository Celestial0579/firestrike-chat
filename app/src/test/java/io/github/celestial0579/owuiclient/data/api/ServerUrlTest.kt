// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerUrlTest {

    private fun ok(input: String): ServerUrl = (ServerUrl.parse(input) as ServerUrlResult.Ok).url

    @Test
    fun addsHttpsWhenSchemeMissing() {
        val u = ok("openwebui.example")
        assertEquals("https://openwebui.example", u.toString())
        assertTrue(u.isHttps)
    }

    @Test
    fun trimsLowercasesAndDropsTrailingSlashQueryFragmentUserInfo() {
        assertEquals("https://openwebui.example", ok("  HTTPS://OpenWebUI.Example/  ").toString())
        assertEquals("https://example.com", ok("https://user:pw@example.com/?x=1#frag").toString())
        assertEquals("https://example.com", ok("https://example.com:443").toString())
    }

    @Test
    fun keepsPortAndPathPrefix() {
        val u = ok("http://openwebui.example:8080/owui/")
        assertEquals("http://openwebui.example:8080/owui", u.toString())
        assertFalse(u.isHttps)
        assertEquals("http://openwebui.example:8080/owui/api/config", u.resolve("/api/config").toString())
        assertEquals("http://openwebui.example:8080/", u.origin)
        assertEquals("http://openwebui.example:8080/owui/", u.webRoot)
    }

    @Test
    fun stripsPastedAppPaths() {
        assertEquals("https://example.com", ok("https://example.com/auth").toString())
        assertEquals("https://example.com", ok("https://example.com/api/v1/").toString())
        assertEquals("https://example.com/sub", ok("https://example.com/sub/api").toString())
    }

    @Test
    fun rejectsBadInput() {
        assertEquals(ServerUrlResult.Empty, ServerUrl.parse("   "))
        assertEquals(ServerUrlResult.UnsupportedScheme, ServerUrl.parse("ftp://example.com"))
        assertEquals(ServerUrlResult.Invalid, ServerUrl.parse("https://"))
        assertEquals(ServerUrlResult.Invalid, ServerUrl.parse("https://exa mple.com"))
    }

    @Test
    fun sameOriginAndStoredRoundTrip() {
        val u = ok("https://openwebui.example/owui")
        assertTrue(u.isSameOrigin("https://openwebui.example/api/models"))
        assertFalse(u.isSameOrigin("https://auth.example.com/"))
        assertFalse(u.isSameOrigin("http://openwebui.example/"))
        assertEquals(u, ServerUrl.fromStored(u.toString()))
    }
}
