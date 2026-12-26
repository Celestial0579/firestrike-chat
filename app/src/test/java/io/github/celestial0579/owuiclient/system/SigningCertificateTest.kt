// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SigningCertificateTest {

    @Test
    fun formatsSha256AsUpperCaseColonPairs() {
        // SHA-256("abc"), FIPS 180-2 test vector.
        assertEquals(
            "BA:78:16:BF:8F:01:CF:EA:41:41:40:DE:5D:AE:22:23:B0:03:61:A3:96:17:7A:9C:B4:10:FF:61:F2:00:15:AD",
            SigningCertificate.format(listOf("abc".toByteArray())),
        )
    }

    @Test
    fun oneLinePerSigner() {
        val two = SigningCertificate.format(listOf("abc".toByteArray(), ByteArray(0)))!!.lines()
        assertEquals(2, two.size)
        // SHA-256 of the empty input.
        assertEquals("E3:B0:C4:42:98:FC:1C:14:9A:FB:F4:C8:99:6F:B9:24:27:AE:41:E4:64:9B:93:4C:A4:95:99:1B:78:52:B8:55", two[1])
    }

    @Test
    fun noCertificateNoFingerprint() {
        assertNull(SigningCertificate.format(emptyList()))
    }
}
