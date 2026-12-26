// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.common

import io.github.celestial0579.owuiclient.R
import io.github.celestial0579.owuiclient.data.api.ApiException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 401 and 403 from Open WebUI: "sign in again" only when the credential itself was refused. */
class ErrorMappingTest {
    @Test
    fun refusedTokenMeansSignInAgain() {
        assertEquals(R.string.error_unauthorized, ApiException.Unauthorized("Invalid token").toUiError().messageRes)
        assertEquals(R.string.error_unauthorized, ApiException.Unauthorized(null).toUiError().messageRes)
    }

    @Test
    fun refusedActionIsNotASignInProblem() {
        val e = ApiException.Unauthorized("You do not have permission to access this resource. Please contact your administrator for assistance.")
        val ui = e.toUiError()
        assertEquals(R.string.error_not_allowed, ui.messageRes)
        assertEquals(e.detail, ui.detail)
        assertEquals(R.string.error_forbidden, ApiException.Http(403, "Forbidden").toUiError().messageRes)
    }

    @Test
    fun forbiddenForApiKeyOffersSignInInsteadOfRetry() {
        val ui = ApiException.Http(403, "API key not allowed", apiKey = true).toUiError()
        assertEquals(R.string.error_api_key_restricted, ui.messageRes)
        assertTrue(ui.signInWithoutApiKey)

        val plain = ApiException.Http(403, "Forbidden").toUiError()
        assertFalse(plain.signInWithoutApiKey)
        // Other codes with an API key keep their usual messages.
        assertEquals(R.string.error_not_found, ApiException.Http(404, null, apiKey = true).toUiError().messageRes)
        assertFalse(ApiException.Http(500, null, apiKey = true).toUiError().signInWithoutApiKey)
    }
}
