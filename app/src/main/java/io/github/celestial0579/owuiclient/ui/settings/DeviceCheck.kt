// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.settings

import android.app.Activity
import android.app.KeyguardManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext

/**
 * The phone's own unlock check (PIN, pattern, password or fingerprint) before a setting may
 * allow more on the locked phone. Android's platform dialogs only: BiometricPrompt from
 * Android 11, the device credential screen before. Without a screen lock there is nothing to
 * check (anyone can unlock the phone anyway): passes.
 */
@Composable
fun rememberDeviceCheck(title: String, onResult: (Boolean) -> Unit): () -> Unit {
    val context = LocalContext.current
    val result by rememberUpdatedState(onResult)
    val credential = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        result(it.resultCode == Activity.RESULT_OK)
    }
    return remember(context, title, credential) {
        {
            val keyguard = context.getSystemService(KeyguardManager::class.java)
            when {
                keyguard == null || !keyguard.isDeviceSecure -> result(true)
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> {
                    val prompt = BiometricPrompt.Builder(context)
                        .setTitle(title)
                        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                        .build()
                    prompt.authenticate(
                        CancellationSignal(),
                        context.mainExecutor,
                        object : BiometricPrompt.AuthenticationCallback() {
                            override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) = result(true)

                            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = result(false)
                        },
                    )
                }
                else -> {
                    @Suppress("DEPRECATION")
                    val intent = keyguard.createConfirmDeviceCredentialIntent(title, null)
                    if (intent == null) result(true) else credential.launch(intent)
                }
            }
        }
    }
}
