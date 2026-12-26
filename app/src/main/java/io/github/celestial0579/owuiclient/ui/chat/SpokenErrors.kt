// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.chat

import io.github.celestial0579.owuiclient.R

/**
 * Errors in voice mode are also spoken (0.6.0): without a look at the screen there is otherwise
 * only silence. A short fixed sentence per kind, never details (server address, message text).
 */
object SpokenErrors {
    /** The spoken sentence for a shown error text (its string resource). */
    fun of(messageRes: Int): Int = when (messageRes) {
        R.string.error_network, R.string.error_no_server, R.string.error_tls -> R.string.voice_err_network
        R.string.error_server, R.string.error_rate_limited, R.string.error_http, R.string.error_not_found,
        R.string.error_not_openwebui, R.string.error_unexpected_html,
        -> R.string.voice_err_server
        R.string.error_unauthorized, R.string.error_session_expired, R.string.error_forbidden, R.string.error_not_allowed,
        R.string.error_api_key_restricted, R.string.error_proxy_cancelled, R.string.error_proxy_loop, R.string.error_proxy_required,
        R.string.error_mfa_enroll, R.string.error_http_not_accepted,
        -> R.string.voice_err_sign_in
        R.string.voice_mic_failed -> R.string.voice_err_mic
        R.string.voice_stt_failed -> R.string.voice_err_stt
        else -> R.string.voice_err_answer
    }
}
