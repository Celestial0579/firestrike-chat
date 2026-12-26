// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.login

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Create an API key after SSO": off by default, and switching it on asks first (it replaces the account's key). */
class LoginApiKeyOptionTest {

    @Test
    fun offByDefault() {
        assertFalse(LoginState().createApiKeyAfterSso)
        assertFalse(LoginState().askCreateApiKey)
    }

    @Test
    fun tickingAsksBeforeSwitchingOn() {
        val asked = LoginState().requestCreateApiKey(true)
        assertTrue(asked.askCreateApiKey)
        assertFalse(asked.createApiKeyAfterSso)

        val confirmed = asked.createApiKeyConfirmed()
        assertTrue(confirmed.createApiKeyAfterSso)
        assertFalse(confirmed.askCreateApiKey)
    }

    @Test
    fun cancelKeepsItOff() {
        val cancelled = LoginState().requestCreateApiKey(true).createApiKeyCancelled()
        assertFalse(cancelled.createApiKeyAfterSso)
        assertFalse(cancelled.askCreateApiKey)
    }

    @Test
    fun untickingSwitchesOffAtOnce() {
        val on = LoginState().requestCreateApiKey(true).createApiKeyConfirmed()
        val off = on.requestCreateApiKey(false)
        assertFalse(off.createApiKeyAfterSso)
        assertFalse(off.askCreateApiKey)
    }
}
