// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.settings

import io.github.celestial0579.owuiclient.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Test

class PrivacyLinkTest {

    /** Google Play requires the privacy policy to be linked in the app (Settings > About). */
    @Test
    fun aboutLinksThePublicPrivacyPolicy() {
        assertEquals("https://firestrike.de/datenschutz/#firestrike-chat", BuildConfig.PRIVACY_URL)
    }
}
