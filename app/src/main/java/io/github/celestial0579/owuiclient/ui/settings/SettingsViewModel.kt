// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.celestial0579.owuiclient.AppContainer
import io.github.celestial0579.owuiclient.R
import io.github.celestial0579.owuiclient.data.auth.AuthKind
import io.github.celestial0579.owuiclient.data.dto.VoiceDto
import io.github.celestial0579.owuiclient.ui.common.UiError
import io.github.celestial0579.owuiclient.ui.common.toUiError
import io.github.celestial0579.owuiclient.data.dto.ModelDto
import io.github.celestial0579.owuiclient.system.LockLevel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class SettingsState(
    val userName: String? = null,
    val userEmail: String? = null,
    val userRole: String? = null,
    val authKind: AuthKind? = null,
    val serverUrl: String = "",
    val serverName: String? = null,
    val serverVersion: String? = null,
    val insecureHttp: Boolean = false,
    val confirmLogout: Boolean = false,
    val showLicenses: Boolean = false,
    val busy: Boolean = false,
    val error: UiError? = null,
    val changedServer: Boolean = false,
    // ---- voice and notifications (stage 2)
    val voiceAutoSend: Boolean = false,
    val readAloud: Boolean = false,
    val voiceSearchCue: Boolean = true,
    val headsetStart: Boolean = false,
    val notifyReplies: Boolean = true,
    val ttsVoice: String? = null,
    val voices: List<VoiceDto> = emptyList(),
    val showVoicePicker: Boolean = false,
    // ---- on-device wake word
    /** Phrases that can be chosen (model id to phrase); empty = section hidden. */
    val wakeWords: List<WakeWordChoice> = emptyList(),
    /** The native part runs on this device. */
    val wakeWordAvailable: Boolean = false,
    val wakeWordEnabled: Boolean = false,
    val wakeWordId: String? = null,
    val showWakeWordPicker: Boolean = false,
    /** The UI must ask for the microphone (and notification) permission, then call onWakeWordPermission. */
    val wakeWordPermissionNeeded: Boolean = false,
    /** Detection in the background opens voice mode (switch on and "display over other apps" allowed). */
    val wakeWordOpenFromBackground: Boolean = false,
    /** Explains the "display over other apps" permission before Android's settings open. */
    val showOverlayExplain: Boolean = false,
    /** What voice mode may do on the locked phone ([LockLevel]). */
    val lockScreenLevel: LockLevel = LockLevel.DEFAULT,
    val showLockLevelPicker: Boolean = false,
    /** Model on the locked phone; null = the last used one. */
    val lockScreenModelId: String? = null,
    /** Models to choose from (loaded with the screen; empty when the server is not reachable). */
    val lockModels: List<ModelDto> = emptyList(),
    val showLockModelPicker: Boolean = false,
    // ---- server-managed chats
    val serverManaged: Boolean = true,
    /** The server offers server-managed chats; null while unknown. */
    val serverManagedSupported: Boolean? = null,
)

data class WakeWordChoice(val id: String, val phrase: String)

class SettingsViewModel(private val c: AppContainer) : ViewModel(), SettingsActions {
    private val _state = MutableStateFlow(SettingsState())
    val state: StateFlow<SettingsState> = _state.asStateFlow()

    init {
        publishLocal()
        _state.update {
            it.copy(
                wakeWords = c.wakeWord.models.map { m -> WakeWordChoice(m.id, m.phrase) },
                wakeWordAvailable = c.wakeWord.available,
            )
        }
        viewModelScope.launch {
            c.settings.state.collect { st ->
                _state.update {
                    it.copy(
                        voiceAutoSend = st.voiceAutoSend,
                        readAloud = st.readAloud,
                        voiceSearchCue = st.voiceSearchCue,
                        headsetStart = st.headsetStart,
                        notifyReplies = st.notifyReplies,
                        ttsVoice = st.ttsVoice,
                        wakeWordEnabled = st.wakeWordEnabled,
                        wakeWordId = c.wakeWord.selectedModel()?.id,
                        wakeWordOpenFromBackground = st.wakeWordOpenFromBackground && c.wakeWord.canDrawOverlays(),
                        lockScreenLevel = LockLevel.of(st.lockScreenLevel),
                        lockScreenModelId = st.lockScreenModelId,
                        serverManaged = st.serverManaged,
                    )
                }
            }
        }
        viewModelScope.launch {
            val supported = c.live.supported()
            _state.update { it.copy(serverManagedSupported = supported) }
        }
        viewModelScope.launch {
            try {
                val models = c.chats.models()
                _state.update { it.copy(lockModels = models) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // without the list only "last used model" can be chosen
            }
        }
        viewModelScope.launch {
            try {
                val voices = c.voice.voices()
                _state.update { it.copy(voices = voices) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // the voice list is optional (server without TTS, older server)
            }
        }
        viewModelScope.launch {
            try {
                c.auth.refreshUserInfo()
                publishLocal()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // account details are optional
            }
            try {
                val config = c.chats.config(authenticated = false)
                _state.update { it.copy(serverName = config.name, serverVersion = config.version) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.toUiError()) }
            }
        }
    }

    private fun publishLocal() {
        val creds = c.credentials.current
        val server = c.settings.current.server
        _state.update {
            it.copy(
                userName = creds?.userName,
                userEmail = creds?.userEmail,
                userRole = creds?.userRole,
                authKind = creds?.kind,
                serverUrl = server?.toString().orEmpty(),
                insecureHttp = server?.isHttps == false,
            )
        }
    }

    override fun askLogout(show: Boolean) = _state.update { it.copy(confirmLogout = show) }

    override fun setVoiceAutoSend(value: Boolean) {
        viewModelScope.launch { c.settings.setVoiceAutoSend(value) }
    }

    override fun setHeadsetStart(value: Boolean) {
        viewModelScope.launch { c.settings.setHeadsetStart(value) }
    }

    override fun setVoiceSearchCue(value: Boolean) {
        viewModelScope.launch { c.settings.setVoiceSearchCue(value) }
    }

    override fun setReadAloud(value: Boolean) {
        viewModelScope.launch { c.settings.setReadAloud(value) }
    }

    override fun setNotifyReplies(value: Boolean) {
        viewModelScope.launch { c.settings.setNotifyReplies(value) }
    }

    override fun showVoicePicker(show: Boolean) = _state.update { it.copy(showVoicePicker = show) }

    override fun setServerManaged(value: Boolean) {
        viewModelScope.launch { c.settings.setServerManaged(value) }
    }

    /** Wake word switch. Switching on needs the microphone permission first. */
    override fun setWakeWord(enabled: Boolean) {
        if (!enabled) {
            c.wakeWord.stop()
            viewModelScope.launch { c.settings.setWakeWordEnabled(false) }
            return
        }
        if (!c.wakeWord.available) return
        if (!c.wakeWord.hasMicPermission()) {
            _state.update { it.copy(wakeWordPermissionNeeded = true) }
            return
        }
        enableWakeWord()
    }

    /** Result of the permission request started by [SettingsState.wakeWordPermissionNeeded]. */
    fun onWakeWordPermission(micGranted: Boolean) {
        _state.update { it.copy(wakeWordPermissionNeeded = false) }
        if (micGranted) {
            enableWakeWord()
        } else {
            _state.update { it.copy(error = UiError(R.string.voice_permission_denied)) }
        }
    }

    private fun enableWakeWord() {
        viewModelScope.launch {
            c.settings.setWakeWordEnabled(true)
            // The settings screen is visible: Android allows the microphone service now.
            c.wakeWord.ensureRunning()
        }
    }

    override fun showWakeWordPicker(show: Boolean) = _state.update { it.copy(showWakeWordPicker = show) }

    /**
     * "Open voice mode from the background". Switching on needs Android's "display over other
     * apps" permission: it is explained first and then given in Android's settings.
     */
    override fun setWakeWordOpenFromBackground(enabled: Boolean) {
        if (enabled && !c.wakeWord.canDrawOverlays()) {
            _state.update { it.copy(showOverlayExplain = true) }
            return
        }
        viewModelScope.launch { c.settings.setWakeWordOpenFromBackground(enabled) }
    }

    fun showOverlayExplain(show: Boolean) = _state.update { it.copy(showOverlayExplain = show) }

    override fun showLockLevelPicker(show: Boolean) = _state.update { it.copy(showLockLevelPicker = show) }

    override fun showLockModelPicker(show: Boolean) = _state.update { it.copy(showLockModelPicker = show) }

    /** Sets the model on the locked phone; only after the device check passed (see SettingsScreen). */
    fun setLockScreenModel(id: String?) {
        _state.update { it.copy(showLockModelPicker = false) }
        viewModelScope.launch { c.settings.setLockScreenModel(id) }
    }

    /** Sets the level; a higher one only after the device check passed (see SettingsScreen). */
    fun setLockScreenLevel(level: LockLevel) {
        _state.update { it.copy(showLockLevelPicker = false) }
        viewModelScope.launch { c.settings.setLockScreenLevel(level.value) }
    }

    /** Back from Android's "display over other apps" screen (or it could not be opened). */
    fun onOverlaySettingsClosed() {
        _state.update { it.copy(showOverlayExplain = false) }
        if (c.wakeWord.canDrawOverlays()) {
            viewModelScope.launch { c.settings.setWakeWordOpenFromBackground(true) }
        } else {
            _state.update { it.copy(error = UiError(R.string.settings_wakeword_overlay_denied)) }
        }
    }

    /** The permission can be taken back in Android's settings at any time: checked on every resume. */
    fun refreshOverlay() = _state.update {
        it.copy(wakeWordOpenFromBackground = c.settings.current.wakeWordOpenFromBackground && c.wakeWord.canDrawOverlays())
    }

    /** Another phrase: saved, and a running service restarts with the new model. */
    fun selectWakeWord(id: String) {
        _state.update { it.copy(showWakeWordPicker = false) }
        viewModelScope.launch {
            c.settings.setWakeWordId(id)
            if (c.settings.current.wakeWordEnabled) {
                c.wakeWord.stop()
                withTimeoutOrNull(RESTART_TIMEOUT_MS) { c.wakeWord.running.first { !it } }
                c.wakeWord.ensureRunning()
            }
        }
    }

    fun selectVoice(id: String?) {
        _state.update { it.copy(showVoicePicker = false) }
        viewModelScope.launch { c.settings.setTtsVoice(id) }
    }

    override fun showLicenses(show: Boolean) = _state.update { it.copy(showLicenses = show) }

    override fun dismissError() = _state.update { it.copy(error = null) }

    /** Wipes credentials, cookies and WebView storage; navigation reacts to the missing credentials. */
    fun logout() {
        _state.update { it.copy(confirmLogout = false, busy = true) }
        viewModelScope.launch {
            try {
                c.auth.logout()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.toUiError()) }
            } finally {
                withContext(NonCancellable) { c.webSession.wipeAll() }
                _state.update { it.copy(busy = false) }
            }
        }
    }

    override fun changeServer() {
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                c.auth.logout()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.toUiError()) }
            } finally {
                withContext(NonCancellable) {
                    c.webSession.wipeAll()
                    c.settings.clearServer()
                    c.voice.reset()
                    c.attachments.reset()
                    c.sharing.reset()
                }
                _state.update { it.copy(busy = false, changedServer = true) }
            }
        }
    }

    private companion object {
        const val RESTART_TIMEOUT_MS = 2_000L
    }
}
