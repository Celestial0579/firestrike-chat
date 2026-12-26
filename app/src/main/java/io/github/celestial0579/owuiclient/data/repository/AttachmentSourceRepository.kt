// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.repository

import io.github.celestial0579.owuiclient.data.api.OwuiApi
import io.github.celestial0579.owuiclient.data.api.str
import io.github.celestial0579.owuiclient.data.auth.ProxyHandler
import io.github.celestial0579.owuiclient.data.chat.AttachmentPayload
import io.github.celestial0579.owuiclient.data.voice.VoiceNote
import kotlinx.serialization.json.JsonObject

/**
 * Server content that can be attached besides files: notes, earlier chats and web pages. Every
 * call goes through the forward-auth proxy handler; nothing is cached (the lists depend on the
 * account and change often).
 */
class AttachmentSourceRepository(
    private val api: OwuiApi,
    private val proxy: ProxyHandler,
) {
    /** Notes matching [query] (first page of 60, newest first like the web UI's library picker). */
    suspend fun notes(query: String): List<JsonObject> =
        proxy.run { api.searchNotes(query, 1) }.items
            .filter { !it.str("id").isNullOrBlank() }
            .sortedByDescending { it.updatedAt() }

    /** Saves [text] as a new private note (voice mode); returns its id. */
    suspend fun createNote(text: String): String? =
        proxy.run { api.createNote(VoiceNote.body(text)) }.str("id")

    /** Chats matching [query] (first page), without the chat that is open ([excludeId]). */
    suspend fun chats(query: String, excludeId: String?): List<JsonObject> =
        proxy.run { api.attachableChats(query, 1) }
            .filter { item -> val id = item.str("id"); !id.isNullOrBlank() && id != excludeId }

    /**
     * Lets the server fetch [url] and returns the `files` entry for it.
     * @throws io.github.celestial0579.owuiclient.data.api.ApiException when the server cannot read it.
     */
    suspend fun webPage(url: String): JsonObject =
        AttachmentPayload.webEntry(url, proxy.run { api.processUrl(url) })

    private fun JsonObject.updatedAt(): Double = str("updated_at")?.toDoubleOrNull() ?: 0.0
}
