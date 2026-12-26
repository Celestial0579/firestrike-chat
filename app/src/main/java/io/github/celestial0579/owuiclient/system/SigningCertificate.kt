// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.system

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.RequiresApi
import java.security.MessageDigest

/**
 * SHA-256 fingerprint of the certificate this installed copy is signed with, shown under
 * Settings > About so that users can compare it with the fingerprints listed at the genuine
 * sources (Google Play and the GitHub releases sign with different keys).
 */
object SigningCertificate {

    /** Fingerprint of the installed app, or null before Android 9 or when Android does not say. */
    fun sha256(context: Context): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        return runCatching {
            val info = packageInfo(context.packageManager, context.packageName)
            val signers = info.signingInfo?.apkContentsSigners.orEmpty()
            format(signers.map { it.toByteArray() })
        }.getOrNull()
    }

    /** "AB:CD:..." per certificate (upper case, as apksigner and Play Console show it), one per line. */
    fun format(certificates: List<ByteArray>): String? {
        if (certificates.isEmpty()) return null
        return certificates.joinToString("\n") { cert ->
            MessageDigest.getInstance("SHA-256").digest(cert).joinToString(":") { b ->
                val v = b.toInt() and 0xFF
                "${HEX[v shr 4]}${HEX[v and 0x0F]}"
            }
        }
    }

    private const val HEX = "0123456789ABCDEF"

    // GET_SIGNING_CERTIFICATES and signingInfo exist from Android 9; sha256() checks that first.
    @RequiresApi(Build.VERSION_CODES.P)
    private fun packageInfo(pm: PackageManager, name: String): PackageInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(name, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(name, PackageManager.GET_SIGNING_CERTIFICATES)
        }
}
