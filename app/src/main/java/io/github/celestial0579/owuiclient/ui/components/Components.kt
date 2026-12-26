// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.celestial0579.owuiclient.R
import io.github.celestial0579.owuiclient.ui.common.LocalAppContainer
import io.github.celestial0579.owuiclient.ui.common.UiError
import io.github.celestial0579.owuiclient.ui.common.text
import io.github.celestial0579.owuiclient.ui.theme.BrandShapes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Error banner with optional retry; texts are localized (English/German). */
@Composable
fun ErrorBanner(
    error: UiError,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 2.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(Icons.Filled.Warning, contentDescription = null, modifier = Modifier.padding(top = 2.dp))
                Spacer(Modifier.width(8.dp))
                Text(error.text(), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            }
            Row(Modifier.align(Alignment.End)) {
                if (error.signInWithoutApiKey) {
                    // Signing out clears the API key credential; the app then shows the login screen.
                    val container = LocalAppContainer.current
                    val scope = rememberCoroutineScope()
                    TextButton(onClick = { scope.launch { container.auth.logout() } }, shape = BrandShapes.square) {
                        Text(stringResource(R.string.action_sign_in_without_api_key))
                    }
                } else if (onRetry != null) {
                    TextButton(onClick = onRetry, shape = BrandShapes.square) { Text(stringResource(R.string.action_retry)) }
                }
                TextButton(onClick = onDismiss, shape = BrandShapes.square) { Text(stringResource(R.string.action_dismiss)) }
            }
        }
    }
}

/** Model avatar loaded from the server with the user's credential; falls back to the initial. */
@Composable
fun ModelAvatar(modelId: String, name: String, modifier: Modifier = Modifier, size: Dp = 32.dp) {
    // Previews and screenshot tests have no app container: they show the initial.
    val container = if (LocalInspectionMode.current) null else LocalAppContainer.current
    // Decode at most twice the displayed size, so a huge profile image cannot exhaust memory.
    val targetPx = with(LocalDensity.current) { (size * 2).roundToPx() }.coerceAtLeast(1)
    val bitmap by produceState<ImageBitmap?>(initialValue = null, modelId, targetPx) {
        if (container != null) {
            value = withContext(Dispatchers.IO) {
                container.chats.modelImage(modelId)?.let { bytes -> decodeSampled(bytes, targetPx)?.asImageBitmap() }
            }
        }
    }
    val image = bitmap
    if (image != null) {
        Image(
            bitmap = image,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.size(size).clip(MaterialTheme.shapes.small),
        )
    } else {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier.size(size).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.secondaryContainer),
        ) {
            Text(
                name.trim().firstOrNull()?.uppercase() ?: "?",
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

/** Decodes [bytes] with a power-of-two sample size so that the result is about [targetPx] wide. */
private fun decodeSampled(bytes: ByteArray, targetPx: Int): Bitmap? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val w = bounds.outWidth
    val h = bounds.outHeight
    if (w <= 0 || h <= 0 || w > MAX_IMAGE_SIDE || h > MAX_IMAGE_SIDE) {
        null
    } else {
        var sample = 1
        while (minOf(w, h) / (sample * 2) >= targetPx) sample *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }
} catch (e: IllegalArgumentException) {
    null
} catch (e: OutOfMemoryError) {
    null
}

/** Refuse images whose header claims absurd dimensions (decompression bombs). */
private const val MAX_IMAGE_SIDE = 8192
