// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.chat

import io.github.celestial0579.owuiclient.R
import org.junit.Assert.assertEquals
import org.junit.Test

/** Voice mode says what failed (0.6.0), in a fixed sentence without details. */
class SpokenErrorsTest {
    @Test
    fun eachKindHasItsSentence() {
        assertEquals(R.string.voice_err_network, SpokenErrors.of(R.string.error_network))
        assertEquals(R.string.voice_err_network, SpokenErrors.of(R.string.error_no_server))
        assertEquals(R.string.voice_err_network, SpokenErrors.of(R.string.error_tls))
        assertEquals(R.string.voice_err_server, SpokenErrors.of(R.string.error_server))
        assertEquals(R.string.voice_err_server, SpokenErrors.of(R.string.error_rate_limited))
        assertEquals(R.string.voice_err_sign_in, SpokenErrors.of(R.string.error_unauthorized))
        assertEquals(R.string.voice_err_sign_in, SpokenErrors.of(R.string.error_session_expired))
        assertEquals(R.string.voice_err_mic, SpokenErrors.of(R.string.voice_mic_failed))
        assertEquals(R.string.voice_err_stt, SpokenErrors.of(R.string.voice_stt_failed))
        assertEquals(R.string.voice_err_answer, SpokenErrors.of(R.string.error_stream))
        assertEquals(R.string.voice_err_answer, SpokenErrors.of(R.string.error_unknown))
    }
}
