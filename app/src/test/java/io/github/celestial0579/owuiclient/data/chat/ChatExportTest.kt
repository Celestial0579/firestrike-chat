// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.chat

import io.github.celestial0579.owuiclient.data.api.OwuiJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatExportTest {
    /** Two answers to one question; the second branch is the current one. */
    private val chat: JsonObject = OwuiJson.parseToJsonElement(
        """
        {"id":"c1","title":"Trip plan","chat":{"title":"Trip plan","history":{"currentId":"a2","messages":{
          "u1":{"id":"u1","parentId":null,"childrenIds":["a1","a2"],"role":"user","content":"Where to go?","timestamp":1},
          "a1":{"id":"a1","parentId":"u1","childrenIds":[],"role":"assistant","content":"Old answer","timestamp":2,"done":true},
          "a2":{"id":"a2","parentId":"u1","childrenIds":[],"role":"assistant",
                "content":"<details type=\"reasoning\" done=\"true\" duration=\"2\">\n<summary>Thought</summary>\n> thinking\n</details>\nLisbon.","timestamp":3,"done":true}
        }}}}
        """.trimIndent(),
    ).jsonObject

    @Test
    fun jsonIsTheStoredChatInAnArray() {
        val text = ChatExport.render(chat, ExportFormat.JSON)
        val parsed = OwuiJson.parseToJsonElement(text)
        assertEquals(JsonArray(listOf(chat)), parsed)
    }

    @Test
    fun markdownFollowsTheCurrentBranchWithoutReasoning() {
        val text = ChatExport.render(chat, ExportFormat.MARKDOWN)
        assertEquals("# Trip plan\n\n### USER\nWhere to go?\n\n### ASSISTANT\nLisbon.\n", text)
    }

    @Test
    fun markdownOfAnEmptyChat() {
        val empty = JsonObject(mapOf("id" to JsonPrimitive("c2"), "title" to JsonPrimitive("Empty")))
        assertEquals("# Empty\n", ChatExport.markdown(empty))
    }

    @Test
    fun fileNamesAreSafe() {
        assertEquals("chat-Trip plan.md", ChatExport.fileName("Trip plan", ExportFormat.MARKDOWN, "export"))
        assertEquals("chat-a b c.json", ChatExport.fileName("a/b:c", ExportFormat.JSON, "export"))
        assertEquals("chat-export.json", ChatExport.fileName("  ..  ", ExportFormat.JSON, "export"))
        assertEquals("chat-export.md", ChatExport.fileName(null, ExportFormat.MARKDOWN, "export"))
        val long = ChatExport.fileName("x".repeat(200), ExportFormat.MARKDOWN, "export")
        assertTrue(long.length <= "chat-".length + 80 + ".md".length)
    }

    @Test
    fun folderGoesWithTheCompletion() {
        val extras = JsonObject(mapOf("files" to JsonArray(emptyList()), "params" to JsonObject(mapOf("function_calling" to JsonPrimitive("legacy")))))
        val withFolder = FolderContext.withFolder(extras, "f1")
        assertEquals(JsonPrimitive("f1"), withFolder["folder_id"])
        assertEquals(extras["params"], withFolder["params"])
        assertEquals(extras["files"], withFolder["files"])
        assertSame(extras, FolderContext.withFolder(extras, null))
        assertSame(extras, FolderContext.withFolder(extras, " "))
    }
}
