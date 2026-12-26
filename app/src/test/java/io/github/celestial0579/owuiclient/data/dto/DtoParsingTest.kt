// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.dto

import io.github.celestial0579.owuiclient.data.api.OwuiJson
import io.github.celestial0579.owuiclient.data.chat.ChatTree
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DtoParsingTest {

    @Test
    fun configAnonymous() {
        val json = """
            {"status":true,"name":"Open WebUI","version":"0.14.3","default_locale":"en-US","i18n":{},
             "oauth":{"providers":{"oidc":"Company SSO","github":"github","google":null},"auto_redirect":false},
             "features":{"slim":false,"auth_sessions":true,"browser_session_idle_timeout":-1,"tether":false,
               "auth":true,"auth_trusted_header":false,"enable_signup_password_confirmation":false,
               "enable_ldap":true,"enable_signup":false,"enable_login_form":true,"enable_websocket":true,
               "websocket_heartbeat_interval":30}}
        """.trimIndent()
        val c = OwuiJson.decodeFromString(ServerConfig.serializer(), json)
        assertEquals("Open WebUI", c.name)
        assertEquals("0.14.3", c.version)
        assertTrue(c.passwordLoginEnabled)
        assertTrue(c.ldapEnabled)
        assertEquals(true, c.features?.authSessions)
        assertEquals(
            listOf("oidc" to "Company SSO", "github" to "github", "google" to "google"),
            c.oauthProviders,
        )
    }

    @Test
    fun configDefaultsAndOAuthDisabled() {
        val c = OwuiJson.decodeFromString(
            ServerConfig.serializer(),
            """{"status":true,"name":"X","oauth":{"providers":{}},"features":{"enable_login_form":false},"default_models":"m1, m2"}""",
        )
        assertTrue(c.oauthProviders.isEmpty())
        assertFalse(c.passwordLoginEnabled)
        assertEquals(listOf("m1", "m2"), c.defaultModelIds)
        val minimal = OwuiJson.decodeFromString(ServerConfig.serializer(), "{}")
        assertTrue(minimal.passwordLoginEnabled)
        assertNull(minimal.name)
    }

    @Test
    fun models() {
        val json = """
            {"data":[
              {"id":"llama3:8b","name":"Llama 3","object":"model","created":1,"owned_by":"ollama",
               "ollama":{"name":"llama3:8b"},"tags":[],"actions":[],"filters":[]},
              {"id":"helper","name":"Helper","owned_by":"openai","preset":true,
               "info":{"id":"helper","base_model_id":"gpt","params":{},"meta":{"description":"Writes things",
                 "capabilities":{"vision":true},"hidden":false,"tags":[{"name":"x"}]}}},
              {"id":"secret","name":"Hidden","owned_by":"openai","info":{"meta":{"hidden":true}}},
              {"id":"router-1","owned_by":"router","info":null}
            ]}
        """.trimIndent()
        val models = OwuiJson.decodeFromString(ModelsResponse.serializer(), json).data
        assertEquals(4, models.size)
        assertEquals("Llama 3", models[0].displayName)
        assertEquals("Writes things", models[1].description)
        assertTrue(models[2].hidden)
        assertFalse(models[1].hidden)
        assertEquals("router-1", models[3].displayName)
    }

    @Test
    fun chatListAndChat() {
        val list = OwuiJson.decodeFromString(
            ListSerializer(ChatListItem.serializer()),
            """[{"id":"c1","title":"Hello","updated_at":1734520000,"created_at":1734510000.5,"last_read_at":null,
                "snippet":"hi","active":false,"pending_approval":false,"archived":false}]""",
        )
        assertEquals("c1", list[0].id)
        assertEquals(1734520000.0, list[0].updatedAt!!, 0.0)

        val chatJson = """
            {"id":"c1","user_id":"u1","title":"Hello","updated_at":1,"created_at":1,"share_id":null,"archived":false,
             "pinned":true,"meta":{},"folder_id":null,"run_ids":[],"write_access":true,
             "chat":{"title":"Hello","models":["m1"],"history":{"currentId":"a1","messages":{
               "u1":{"id":"u1","parentId":null,"childrenIds":["a1"],"role":"user","content":"Hi","timestamp":10,"models":["m1"]},
               "a1":{"id":"a1","parentId":"u1","childrenIds":[],"role":"assistant","content":"",
                     "output":[{"type":"message","content":[{"type":"output_text","text":"Hello there"}]}],
                     "model":"m1","modelName":"Model One","timestamp":11,"done":true,
                     "sources":[{"source":{"id":"s"}}]}}}}}
        """.trimIndent()
        val chat = OwuiJson.decodeFromString(ChatResponse.serializer(), chatJson)
        assertEquals(true, chat.pinned)
        val tree = ChatTree.fromHistory(chat.chat!!["history"] as JsonObject)
        assertEquals("a1", tree.currentId)
        val branch = tree.branch()
        assertEquals(listOf("u1", "a1"), branch.map { it.id })
        assertEquals("Hello there", branch[1].content)
        assertEquals("m1", branch[0].model)
        // Unknown fields are kept for saving.
        assertTrue(branch[1].raw.containsKey("sources"))
    }

    @Test
    fun signinResponses() {
        val session = OwuiJson.decodeFromString(
            AuthTokenResponse.serializer(),
            """{"token":"t","token_type":"Bearer","expires_at":1734520900,"id":"u","email":"a@example.com",
                "name":"A","role":"user","profile_image_url":"/x","permissions":{"chat":{}}}""",
        )
        assertEquals("t", session.token)
        assertEquals(1734520900L, session.expiresAt!!.toLong())
        val mfa = OwuiJson.decodeFromString(
            AuthTokenResponse.serializer(),
            """{"next_step":"verify","challenge_token":"c","expires_in":300}""",
        )
        assertEquals("verify", mfa.nextStep)
        assertNull(mfa.token)
        // toString never prints secrets.
        assertFalse(session.toString().contains("t\""))
    }

    @Test
    fun errorDetailWithObject() {
        val d = io.github.celestial0579.owuiclient.data.api.parseDetail("""{"detail":{"code":"confirm_device_login","name":"A"}}""")
        assertEquals("confirm_device_login", d)
        assertEquals("Not authenticated", io.github.celestial0579.owuiclient.data.api.parseDetail("""{"detail":"Not authenticated"}"""))
        assertNull(io.github.celestial0579.owuiclient.data.api.parseDetail("<html>"))
    }
}
