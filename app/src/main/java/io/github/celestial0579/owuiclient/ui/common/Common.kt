// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.common

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.celestial0579.owuiclient.AppContainer
import io.github.celestial0579.owuiclient.R
import io.github.celestial0579.owuiclient.data.api.ApiException
import io.github.celestial0579.owuiclient.data.api.ProxyLoginRequiredException
import io.github.celestial0579.owuiclient.data.api.isTokenRejection

val LocalAppContainer = staticCompositionLocalOf<AppContainer> { error("AppContainer not provided") }

/** One ViewModel per screen, created with the app container (manual DI). */
@Composable
inline fun <reified VM : ViewModel> appViewModel(
    key: String? = null,
    crossinline create: (AppContainer) -> VM,
): VM {
    val container = LocalAppContainer.current
    return viewModel(key = key, factory = viewModelFactory { initializer { create(container) } })
}

/**
 * User-facing error: a localized message, optionally with an HTTP code and server detail.
 * [signInWithoutApiKey]: the server refused this function for the API key the app signs in with;
 * the error banner then offers to sign in again instead of retrying.
 */
data class UiError(
    @param:StringRes val messageRes: Int,
    val code: Int? = null,
    val detail: String? = null,
    val signInWithoutApiKey: Boolean = false,
)

@Composable
fun UiError.text(): String {
    val base = if (code != null) stringResource(messageRes, code) else stringResource(messageRes)
    return if (detail.isNullOrBlank()) base else base + "\n" + detail
}

fun Throwable.toUiError(): UiError = when (this) {
    is ApiException.NoServer -> UiError(R.string.error_no_server)
    is ApiException.InsecureHttpNotAccepted -> UiError(R.string.error_http_not_accepted)
    // Open WebUI also answers 401 when a signed-in user may not do something (ACCESS_PROHIBITED,
    // a missing chat); only a rejected credential means "sign in again".
    is ApiException.Unauthorized -> if (detail.isNullOrBlank() || isTokenRejection(detail)) {
        UiError(R.string.error_unauthorized, detail = detail)
    } else {
        UiError(R.string.error_not_allowed, detail = detail)
    }
    is ApiException.Http -> when (code) {
        // Open WebUI can limit API keys to a few endpoints (API key endpoint restrictions):
        // speech, tools, titles ... then answer 403 while chats still work. Retrying cannot help.
        403 -> if (apiKey) {
            UiError(R.string.error_api_key_restricted, signInWithoutApiKey = true)
        } else {
            UiError(R.string.error_forbidden, detail = detail)
        }
        404 -> UiError(R.string.error_not_found, detail = detail)
        429 -> UiError(R.string.error_rate_limited, detail = detail)
        in 500..599 -> UiError(R.string.error_server, code = code, detail = detail)
        else -> UiError(R.string.error_http, code = code, detail = detail)
    }
    is ApiException.Network -> UiError(R.string.error_network)
    is ApiException.Tls -> UiError(R.string.error_tls)
    is ApiException.NotOpenWebUi -> UiError(R.string.error_not_openwebui)
    is ApiException.UnexpectedHtml -> UiError(R.string.error_unexpected_html)
    is ApiException.ProxyLoginCancelled -> UiError(R.string.error_proxy_cancelled)
    is ApiException.ProxyLoop -> UiError(R.string.error_proxy_loop)
    is ApiException.MfaEnrollRequired -> UiError(R.string.error_mfa_enroll)
    is ApiException.SessionExpired -> UiError(R.string.error_session_expired)
    is ApiException.Stream -> UiError(R.string.error_stream, detail = detail)
    is ProxyLoginRequiredException -> UiError(R.string.error_proxy_required)
    else -> UiError(R.string.error_unknown)
}
