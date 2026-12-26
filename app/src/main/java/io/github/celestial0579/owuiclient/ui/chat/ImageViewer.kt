// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.chat

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.celestial0579.owuiclient.R
import io.github.celestial0579.owuiclient.ui.common.LocalAppContainer
import io.github.celestial0579.owuiclient.ui.theme.BrandShapes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Full-screen viewer for an image of an answer: pinch to zoom, drag to pan, double tap to zoom
 * in or back out, close button or Back to leave. The bytes come from the message image cache.
 */
@Composable
fun ImageViewer(url: String, description: String, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(color = Color.Black, contentColor = Color.White, shape = BrandShapes.square, modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                ZoomableImage(url = url, description = description)
                FilledIconButton(
                    onClick = onDismiss,
                    shape = BrandShapes.square,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .safeDrawingPadding()
                        .padding(12.dp),
                ) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.msg_image_close))
                }
            }
        }
    }
}

private sealed interface ViewerLoad {
    data object Loading : ViewerLoad
    data object Failed : ViewerLoad
    class Loaded(val bitmap: ImageBitmap) : ViewerLoad
}

@Composable
private fun ZoomableImage(url: String, description: String) {
    val container = LocalAppContainer.current
    val load by produceState<ViewerLoad>(initialValue = ViewerLoad.Loading, url) {
        val bytes = container.messages.image(url)
        val bitmap = if (bytes == null) null else withContext(Dispatchers.Default) { decodeViewerImage(bytes, VIEWER_TARGET_SIDE) }
        value = if (bitmap != null) ViewerLoad.Loaded(bitmap.asImageBitmap()) else ViewerLoad.Failed
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var area by remember { mutableStateOf(IntSize.Zero) }

    fun clamp(value: Offset, zoom: Float): Offset {
        val maxX = area.width * (zoom - 1f) / 2f
        val maxY = area.height * (zoom - 1f) / 2f
        return Offset(value.x.coerceIn(-maxX, maxX), value.y.coerceIn(-maxY, maxY))
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { area = it },
    ) {
        when (val state = load) {
            ViewerLoad.Loading -> CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
            ViewerLoad.Failed -> Text(
                stringResource(R.string.msg_image_failed, description),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(24.dp),
            )
            is ViewerLoad.Loaded -> Image(
                bitmap = state.bitmap,
                contentDescription = description,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = DOUBLE_TAP_ZOOM
                                }
                            },
                        )
                    }
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val newScale = (scale * zoom).coerceIn(1f, MAX_ZOOM)
                            scale = newScale
                            offset = if (newScale <= 1f) Offset.Zero else clamp(offset + pan, newScale)
                        }
                    }
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    },
            )
        }
    }
}

/** Decodes with a power-of-two sample size so that the longer side is about [targetPx]. */
private fun decodeViewerImage(bytes: ByteArray, targetPx: Int): Bitmap? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val longest = maxOf(bounds.outWidth, bounds.outHeight)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || longest > MAX_SOURCE_SIDE) {
        null
    } else {
        var sample = 1
        while (longest / (sample * 2) >= targetPx) sample *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }
} catch (e: IllegalArgumentException) {
    null
} catch (e: OutOfMemoryError) {
    null
}

private const val MAX_ZOOM = 6f
private const val DOUBLE_TAP_ZOOM = 2.5f
/** Longer side the image is decoded to: sharp when zoomed in, without huge bitmaps. */
private const val VIEWER_TARGET_SIDE = 2048
private const val MAX_SOURCE_SIDE = 8192
