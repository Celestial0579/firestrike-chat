// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.chat

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Chats in a folder get the folder's system prompt and knowledge from the server. In the web app
 * the server finds the folder through the saved chat; the app's direct mode sends no chat id, so
 * the completion carries `folder_id` instead (the server's fallback for chats without a record).
 * The server then adds the folder knowledge the same way as for the web app: for retrieval in
 * prompt-based function calling, for its knowledge tools in native function calling.
 */
object FolderContext {
    fun withFolder(extras: JsonObject, folderId: String?): JsonObject {
        if (folderId.isNullOrBlank()) return extras
        val map = LinkedHashMap<String, JsonElement>(extras)
        map["folder_id"] = JsonPrimitive(folderId)
        return JsonObject(map)
    }
}
