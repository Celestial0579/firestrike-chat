// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.celestial0579.owuiclient.AppContainer
import io.github.celestial0579.owuiclient.data.dto.ServerConfig
import io.github.celestial0579.owuiclient.data.repository.LoginOutcome
import io.github.celestial0579.owuiclient.ui.common.UiError
import io.github.celestial0579.owuiclient.ui.common.toUiError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LoginState(
    val serverLabel: String = "",
    val config: ServerConfig? = null,
    val loadingConfig: Boolean = true,
    val apiKey: String = "",
    val login: String = "",
    val password: String = "",
    val useLdap: Boolean = false,
    /** Off by default: servers may restrict API keys (speech, tools, titles then fail). */
    val createApiKeyAfterSso: Boolean = false,
    /** Asks before switching [createApiKeyAfterSso] on: a new key replaces the account's existing one. */
    val askCreateApiKey: Boolean = false,
    val busy: Boolean = false,
    val error: UiError? = null,
    val mfaChallenge: String? = null,
    val mfaCode: String = "",
    val mfaRecovery: Boolean = false,
    val pendingApproval: Boolean = false,
    val loggedIn: Boolean = false,
) {
    override fun toString(): String = "LoginState(busy=$busy, loggedIn=$loggedIn)"
}

/** Ticking "create an API key" first asks; unticking takes effect at once. */
internal fun LoginState.requestCreateApiKey(on: Boolean): LoginState =
    if (on) copy(askCreateApiKey = true) else copy(createApiKeyAfterSso = false, askCreateApiKey = false)

internal fun LoginState.createApiKeyConfirmed(): LoginState = copy(createApiKeyAfterSso = true, askCreateApiKey = false)

internal fun LoginState.createApiKeyCancelled(): LoginState = copy(askCreateApiKey = false)

class LoginViewModel(private val c: AppContainer) : ViewModel(), LoginActions {
    private val _state = MutableStateFlow(LoginState(serverLabel = c.settings.current.server?.toString().orEmpty()))
    val state: StateFlow<LoginState> = _state.asStateFlow()

    init {
        loadConfig()
    }

    override fun loadConfig() {
        _state.update { it.copy(loadingConfig = true, error = null) }
        viewModelScope.launch {
            try {
                val config = c.chats.config(authenticated = false)
                _state.update { it.copy(config = config, loadingConfig = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loadingConfig = false, error = e.toUiError()) }
            }
        }
    }

    override fun onApiKey(v: String) = _state.update { it.copy(apiKey = v) }
    override fun onLogin(v: String) = _state.update { it.copy(login = v) }
    override fun onPassword(v: String) = _state.update { it.copy(password = v) }
    override fun onLdap(v: Boolean) = _state.update { it.copy(useLdap = v) }
    override fun onCreateApiKey(v: Boolean) = _state.update { it.requestCreateApiKey(v) }
    fun confirmCreateApiKey() = _state.update { it.createApiKeyConfirmed() }
    fun cancelCreateApiKey() = _state.update { it.createApiKeyCancelled() }
    fun onMfaCode(v: String) = _state.update { it.copy(mfaCode = v) }
    fun onMfaRecovery(v: Boolean) = _state.update { it.copy(mfaRecovery = v) }
    override fun dismissError() = _state.update { it.copy(error = null) }
    fun dismissPending() = _state.update { it.copy(pendingApproval = false) }
    fun cancelMfa() = _state.update { it.copy(mfaChallenge = null, mfaCode = "") }

    override fun loginWithApiKey() {
        val key = _state.value.apiKey.trim()
        if (key.isEmpty()) return
        perform { c.proxy.run { c.auth.loginWithApiKey(key) } }
    }

    override fun loginWithPassword() {
        val s = _state.value
        if (s.login.isBlank() || s.password.isEmpty()) return
        perform { c.proxy.run { c.auth.loginWithPassword(s.login, s.password, s.useLdap) } }
    }

    fun verifyMfa() {
        val s = _state.value
        val challenge = s.mfaChallenge ?: return
        if (s.mfaCode.isBlank()) return
        perform { c.proxy.run { c.auth.verifyMfa(challenge, s.mfaCode, s.mfaRecovery) } }
    }

    private fun perform(block: suspend () -> LoginOutcome) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                when (val outcome = block()) {
                    LoginOutcome.Success -> _state.update {
                        it.copy(busy = false, loggedIn = true, password = "", apiKey = "", mfaChallenge = null, mfaCode = "")
                    }
                    is LoginOutcome.MfaRequired -> _state.update {
                        it.copy(busy = false, mfaChallenge = outcome.challengeToken, mfaCode = "", password = "")
                    }
                    LoginOutcome.PendingApproval -> _state.update { it.copy(busy = false, pendingApproval = true, password = "") }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, error = e.toUiError()) }
            }
        }
    }
}
