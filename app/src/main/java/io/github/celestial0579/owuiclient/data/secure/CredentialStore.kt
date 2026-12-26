// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.secure

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.celestial0579.owuiclient.data.api.OwuiJson
import io.github.celestial0579.owuiclient.data.auth.Credentials
import java.io.IOException
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/**
 * Encrypted credential storage: the serialized [Credentials] are encrypted with
 * [CredentialCipher] (AndroidKeyStore AES-GCM) and kept as one Base64 value in a dedicated
 * DataStore file that is excluded from backups. Undecryptable data (e.g. restored on another
 * device) is discarded.
 */
class CredentialStore(
    private val dataStore: DataStore<Preferences>,
    private val cipher: CredentialCipher,
) {
    private val _state = MutableStateFlow<Credentials?>(null)
    val state: StateFlow<Credentials?> = _state.asStateFlow()
    val current: Credentials? get() = _state.value

    suspend fun load(): Credentials? = withContext(Dispatchers.IO) {
        val blob = try {
            dataStore.data.first()[BLOB]
        } catch (e: IOException) {
            null
        }
        val creds = blob?.let { decode(it) }
        if (blob != null && creds == null) dataStore.edit { it.remove(BLOB) }
        _state.value = creds
        creds
    }

    suspend fun save(credentials: Credentials?) = withContext(Dispatchers.IO) {
        if (credentials == null) {
            dataStore.edit { it.remove(BLOB) }
        } else {
            val plain = OwuiJson.encodeToString(Credentials.serializer(), credentials).toByteArray(Charsets.UTF_8)
            val encoded = Base64.getEncoder().encodeToString(cipher.encrypt(plain))
            dataStore.edit { it[BLOB] = encoded }
        }
        _state.value = credentials
    }

    /** For OkHttp threads only (never the main thread). */
    fun saveBlocking(credentials: Credentials?) = runBlocking { save(credentials) }

    private fun decode(blob: String): Credentials? = try {
        val plain = cipher.decrypt(Base64.getDecoder().decode(blob))
        OwuiJson.decodeFromString(Credentials.serializer(), String(plain, Charsets.UTF_8))
    } catch (e: Exception) {
        null
    }

    private companion object {
        val BLOB = stringPreferencesKey("credentials_v1")
    }
}
