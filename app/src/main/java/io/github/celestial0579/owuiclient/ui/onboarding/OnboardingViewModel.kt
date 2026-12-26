// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.onboarding

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.celestial0579.owuiclient.AppContainer
import io.github.celestial0579.owuiclient.R
import io.github.celestial0579.owuiclient.data.api.ApiException
import io.github.celestial0579.owuiclient.data.api.ServerUrl
import io.github.celestial0579.owuiclient.data.api.ServerUrlResult
import io.github.celestial0579.owuiclient.data.dto.ServerConfig
import io.github.celestial0579.owuiclient.ui.common.UiError
import io.github.celestial0579.owuiclient.ui.common.toUiError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class OnboardingState(
    val url: String = "",
    @param:StringRes val urlError: Int? = null,
    val checking: Boolean = false,
    val confirmHttpFor: String? = null,
    val error: UiError? = null,
    val config: ServerConfig? = null,
    val serverLabel: String = "",
)

class OnboardingViewModel(private val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(OnboardingState(url = c.settings.current.server?.toString().orEmpty()))
    val state: StateFlow<OnboardingState> = _state.asStateFlow()
    private var pendingHttp: ServerUrl? = null

    fun onUrlChange(value: String) = _state.update { it.copy(url = value, urlError = null, error = null, config = null) }

    fun submit() {
        when (val r = ServerUrl.parse(_state.value.url)) {
            ServerUrlResult.Empty -> _state.update { it.copy(urlError = R.string.onboarding_url_empty) }
            ServerUrlResult.Invalid -> _state.update { it.copy(urlError = R.string.onboarding_url_invalid) }
            ServerUrlResult.UnsupportedScheme -> _state.update { it.copy(urlError = R.string.onboarding_url_scheme) }
            is ServerUrlResult.Ok -> if (r.url.isHttps) {
                check(r.url, httpAccepted = false)
            } else {
                pendingHttp = r.url
                _state.update { it.copy(confirmHttpFor = r.url.toString()) }
            }
        }
    }

    fun acceptHttp() {
        val server = pendingHttp ?: return
        _state.update { it.copy(confirmHttpFor = null) }
        check(server, httpAccepted = true)
    }

    fun declineHttp() {
        pendingHttp = null
        _state.update { it.copy(confirmHttpFor = null) }
    }

    fun dismissError() = _state.update { it.copy(error = null) }

    private fun check(server: ServerUrl, httpAccepted: Boolean) {
        _state.update { it.copy(checking = true, error = null, config = null, url = server.toString()) }
        viewModelScope.launch {
            try {
                if (c.settings.current.server != server && c.credentials.current != null) {
                    // Switching servers: end the old session first (best effort).
                    c.auth.logout()
                }
                c.settings.setServer(server, httpAccepted)
                val config = c.chats.config(authenticated = false)
                if (config.name == null && config.version == null && config.status == null) throw ApiException.NotOpenWebUi()
                _state.update {
                    it.copy(
                        checking = false,
                        config = config,
                        serverLabel = listOfNotNull(config.name, config.version?.let { v -> "v$v" }).joinToString(" "),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(checking = false, error = e.toUiError()) }
            }
        }
    }
}
