// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.celestial0579.owuiclient.data.api.ServerUrl
import io.github.celestial0579.owuiclient.data.voice.VoiceSpeed
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

/** Non-secret app settings. */
data class AppSettings(
    val server: ServerUrl? = null,
    /** The user accepted the plain-http warning for [server]. */
    val httpAccepted: Boolean = false,
    val lastModelId: String? = null,
    /** Send the message right after dictation (otherwise the text lands in the input field). */
    val voiceAutoSend: Boolean = false,
    /** Read every answer aloud, also outside call mode. */
    val readAloud: Boolean = false,
    /** In voice mode: "Ich suche kurz" or a tone while the answer is still silent. */
    val voiceSearchCue: Boolean = true,
    /** Headset button starts voice mode while the wake word listens (takes the button from music apps). */
    val headsetStart: Boolean = false,
    /** Speaking speed of answers, 0.75-1.5 ("schneller" / "langsamer" in voice mode). */
    val voiceSpeed: Float = 1f,
    /** Server voice id for read-aloud; null = server default. */
    val ttsVoice: String? = null,
    /** Notify when an answer finishes while the app is in the background. */
    val notifyReplies: Boolean = true,
    /** The notification permission was asked for once (Android 13+). */
    val notificationAsked: Boolean = false,
    /** On-device wake word: listen for [wakeWordId] and then start voice mode (default off). */
    val wakeWordEnabled: Boolean = false,
    /** Model id from assets/wakeword (file name without .json); null = default model. */
    val wakeWordId: String? = null,
    /**
     * Wake word heard while the app is in the background: open voice mode directly (needs the
     * "display over other apps" permission) instead of the "tap to talk" notification.
     */
    val wakeWordOpenFromBackground: Boolean = false,
    /** What voice mode may do on the locked phone: 0 off, 1 answers + web search, 2 + model tools. */
    val lockScreenLevel: Int = 1,
    /** Model that answers on the locked phone; null = the last used one. Cleared with the server. */
    val lockScreenModelId: String? = null,
    /**
     * Server-managed chats over the server's live connection (socket.io) when the server offers
     * it; direct mode otherwise and whenever the connection cannot be made. Default on.
     */
    val serverManaged: Boolean = true,
)

class SettingsStore(private val dataStore: DataStore<Preferences>) {
    private val _state = MutableStateFlow(AppSettings())
    val state: StateFlow<AppSettings> = _state.asStateFlow()
    val current: AppSettings get() = _state.value

    suspend fun load(): AppSettings {
        val prefs = try {
            dataStore.data.first()
        } catch (e: IOException) {
            null
        }
        val settings = AppSettings(
            server = ServerUrl.fromStored(prefs?.get(SERVER)),
            httpAccepted = prefs?.get(HTTP_ACCEPTED) ?: false,
            lastModelId = prefs?.get(LAST_MODEL),
            voiceAutoSend = prefs?.get(VOICE_AUTO_SEND) ?: false,
            readAloud = prefs?.get(READ_ALOUD) ?: false,
            voiceSearchCue = prefs?.get(VOICE_SEARCH_CUE) ?: true,
            headsetStart = prefs?.get(HEADSET_START) ?: false,
            voiceSpeed = VoiceSpeed.valid(prefs?.get(VOICE_SPEED)),
            ttsVoice = prefs?.get(TTS_VOICE),
            notifyReplies = prefs?.get(NOTIFY_REPLIES) ?: true,
            notificationAsked = prefs?.get(NOTIFICATION_ASKED) ?: false,
            wakeWordEnabled = prefs?.get(WAKE_WORD_ENABLED) ?: false,
            wakeWordId = prefs?.get(WAKE_WORD_ID),
            wakeWordOpenFromBackground = prefs?.get(WAKE_WORD_OPEN_FROM_BACKGROUND) ?: false,
            lockScreenLevel = prefs?.get(LOCK_SCREEN_LEVEL) ?: 1,
            lockScreenModelId = prefs?.get(LOCK_SCREEN_MODEL),
            serverManaged = prefs?.get(SERVER_MANAGED) ?: true,
        )
        _state.value = settings
        return settings
    }

    /** New server: server-specific values (model, voice) are reset, app preferences stay. */
    suspend fun setServer(server: ServerUrl, httpAccepted: Boolean) {
        val accepted = httpAccepted && !server.isHttps
        dataStore.edit {
            it[SERVER] = server.toString()
            it[HTTP_ACCEPTED] = accepted
            it.remove(LAST_MODEL)
            it.remove(LOCK_SCREEN_MODEL)
            it.remove(TTS_VOICE)
        }
        _state.update { it.copy(server = server, httpAccepted = accepted, lastModelId = null, lockScreenModelId = null, ttsVoice = null) }
    }

    suspend fun clearServer() {
        dataStore.edit {
            it.remove(SERVER)
            it.remove(HTTP_ACCEPTED)
            it.remove(LAST_MODEL)
            it.remove(LOCK_SCREEN_MODEL)
            it.remove(TTS_VOICE)
        }
        _state.update { it.copy(server = null, httpAccepted = false, lastModelId = null, lockScreenModelId = null, ttsVoice = null) }
    }

    suspend fun setLastModel(id: String) {
        dataStore.edit { it[LAST_MODEL] = id }
        _state.update { it.copy(lastModelId = id) }
    }

    suspend fun setVoiceAutoSend(value: Boolean) {
        dataStore.edit { it[VOICE_AUTO_SEND] = value }
        _state.update { it.copy(voiceAutoSend = value) }
    }

    suspend fun setVoiceSpeed(value: Float) {
        val v = VoiceSpeed.valid(value)
        dataStore.edit { it[VOICE_SPEED] = v }
        _state.update { it.copy(voiceSpeed = v) }
    }

    suspend fun setVoiceSearchCue(value: Boolean) {
        dataStore.edit { it[VOICE_SEARCH_CUE] = value }
        _state.update { it.copy(voiceSearchCue = value) }
    }

    suspend fun setHeadsetStart(value: Boolean) {
        dataStore.edit { it[HEADSET_START] = value }
        _state.update { it.copy(headsetStart = value) }
    }

    suspend fun setReadAloud(value: Boolean) {
        dataStore.edit { it[READ_ALOUD] = value }
        _state.update { it.copy(readAloud = value) }
    }

    suspend fun setTtsVoice(id: String?) {
        dataStore.edit { if (id == null) it.remove(TTS_VOICE) else it[TTS_VOICE] = id }
        _state.update { it.copy(ttsVoice = id) }
    }

    suspend fun setNotifyReplies(value: Boolean) {
        dataStore.edit { it[NOTIFY_REPLIES] = value }
        _state.update { it.copy(notifyReplies = value) }
    }

    suspend fun setNotificationAsked() {
        dataStore.edit { it[NOTIFICATION_ASKED] = true }
        _state.update { it.copy(notificationAsked = true) }
    }

    suspend fun setWakeWordEnabled(value: Boolean) {
        dataStore.edit { it[WAKE_WORD_ENABLED] = value }
        _state.update { it.copy(wakeWordEnabled = value) }
    }

    suspend fun setWakeWordId(id: String) {
        dataStore.edit { it[WAKE_WORD_ID] = id }
        _state.update { it.copy(wakeWordId = id) }
    }

    suspend fun setWakeWordOpenFromBackground(value: Boolean) {
        dataStore.edit { it[WAKE_WORD_OPEN_FROM_BACKGROUND] = value }
        _state.update { it.copy(wakeWordOpenFromBackground = value) }
    }

    suspend fun setLockScreenModel(id: String?) {
        dataStore.edit { if (id == null) it.remove(LOCK_SCREEN_MODEL) else it[LOCK_SCREEN_MODEL] = id }
        _state.update { it.copy(lockScreenModelId = id) }
    }

    suspend fun setLockScreenLevel(value: Int) {
        dataStore.edit { it[LOCK_SCREEN_LEVEL] = value }
        _state.update { it.copy(lockScreenLevel = value) }
    }

    suspend fun setServerManaged(value: Boolean) {
        dataStore.edit { it[SERVER_MANAGED] = value }
        _state.update { it.copy(serverManaged = value) }
    }

    private companion object {
        val SERVER = stringPreferencesKey("server_url")
        val HTTP_ACCEPTED = booleanPreferencesKey("http_accepted")
        val LAST_MODEL = stringPreferencesKey("last_model_id")
        val VOICE_AUTO_SEND = booleanPreferencesKey("voice_auto_send")
        val READ_ALOUD = booleanPreferencesKey("read_aloud")
        val VOICE_SEARCH_CUE = booleanPreferencesKey("voice_search_cue")
        val HEADSET_START = booleanPreferencesKey("headset_start")
        val VOICE_SPEED = floatPreferencesKey("voice_speed")
        val TTS_VOICE = stringPreferencesKey("tts_voice")
        val NOTIFY_REPLIES = booleanPreferencesKey("notify_replies")
        val NOTIFICATION_ASKED = booleanPreferencesKey("notification_asked")
        val WAKE_WORD_ENABLED = booleanPreferencesKey("wake_word_enabled")
        val WAKE_WORD_ID = stringPreferencesKey("wake_word_id")
        val WAKE_WORD_OPEN_FROM_BACKGROUND = booleanPreferencesKey("wake_word_open_from_background")
        val LOCK_SCREEN_LEVEL = intPreferencesKey("lock_screen_level")
        val LOCK_SCREEN_MODEL = stringPreferencesKey("lock_screen_model")
        val SERVER_MANAGED = booleanPreferencesKey("server_managed")
    }
}
