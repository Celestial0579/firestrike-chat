// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.core.graphics.scale
import io.github.celestial0579.owuiclient.data.api.ApiException
import io.github.celestial0579.owuiclient.data.api.OwuiApi
import io.github.celestial0579.owuiclient.data.auth.ProxyHandler
import io.github.celestial0579.owuiclient.data.chat.AttachmentPayload
import io.github.celestial0579.owuiclient.data.chat.MessageFile
import io.github.celestial0579.owuiclient.data.dto.ComposerConfig
import io.github.celestial0579.owuiclient.data.dto.FileProcessStatus
import io.github.celestial0579.owuiclient.data.dto.ToolDto
import io.github.celestial0579.owuiclient.data.voice.VoiceRepository
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

/** A file read from the device into the app cache, ready for upload. */
class LocalUpload(
    val file: File,
    val name: String,
    val mimeType: String,
    /** Bytes that will be uploaded. */
    val size: Long,
    val isImage: Boolean,
    /** Small JPEG preview for images, or null. */
    val thumbnail: ByteArray?,
)

/** Reasons a picked file cannot be attached (shown to the user). */
sealed class AttachmentException(message: String) : Exception(message) {
    class Unreadable : AttachmentException("unreadable")
    class Empty : AttachmentException("empty")
    class TooLarge(val maxMb: Int) : AttachmentException("too large")
}

/**
 * Attachments for the composer: reads picked files, prepares images, uploads them to the
 * server's files API and waits for processing; lists tools and knowledge bases. Copies live
 * only in the app cache and are deleted right after the upload.
 */
class AttachmentRepository(
    private val api: OwuiApi,
    private val proxy: ProxyHandler,
    context: Context,
    /** [io.github.celestial0579.owuiclient.data.auth.accountKey] of the current sign-in. */
    private val account: () -> String? = { null },
) {
    private val appContext: Context = context.applicationContext
    private val uploadDir = File(appContext.cacheDir, "uploads")
    private val cameraDir = File(appContext.cacheDir, "camera")
    private val thumbnails = ByteLruCache(maxBytes = THUMB_CACHE_BYTES)
    private val thumbnailMisses = ConcurrentHashMap.newKeySet<String>()

    /** Config per server and account (an API key sees no feature switches, a session does). */
    private val config = AccountConfigCache<ComposerConfig>(CONFIG_TTL_MS)

    @Volatile
    private var cleaned = false

    // ------------------------------------------------------------------ server lists

    /**
     * Feature switches and file limits; an empty config when the server does not say. Cached
     * per server and account for a few minutes (the answer depends on the sign-in).
     */
    suspend fun config(): ComposerConfig = configOrNull() ?: ComposerConfig()

    /** Like [config], but null when the read failed (the caller may try again later); [fresh] skips the cache. */
    suspend fun configOrNull(fresh: Boolean = false): ComposerConfig? {
        val server = try {
            api.requireServer().toString()
        } catch (e: ApiException) {
            return null
        }
        return config.get(server, account(), fresh) {
            try {
                proxy.run { api.composerConfig() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }
    }

    /** Tools the signed-in user may select (not cached: the list depends on the account). */
    suspend fun tools(): List<ToolDto> = proxy.run { api.tools() }

    /** Knowledge bases matching [query] (first page, like the web UI's picker). */
    suspend fun knowledge(query: String?): List<JsonObject> =
        proxy.run { api.searchKnowledge(query, 1) }.items

    /** Forget cached server answers. */
    fun reset() {
        config.clear()
    }

    // ------------------------------------------------------------------ device files

    /** New cache file for a camera photo and its content URI for ACTION_IMAGE_CAPTURE. */
    fun newCameraTarget(): Pair<File, Uri> {
        cameraDir.mkdirs()
        val file = File.createTempFile("photo_", ".jpg", cameraDir)
        val uri = FileProvider.getUriForFile(appContext, appContext.packageName + FILE_PROVIDER_SUFFIX, file)
        return file to uri
    }

    /**
     * Copies [uri] into the cache. Images are rotated upright and scaled down to the server's
     * image limit (or [DEFAULT_MAX_IMAGE_SIDE]) and re-encoded only when needed.
     * @throws AttachmentException when the file cannot be used.
     */
    suspend fun read(uri: Uri, config: ComposerConfig): LocalUpload = withContext(Dispatchers.IO) {
        cleanOldFiles()
        val resolver = appContext.contentResolver
        var displayName: String? = null
        var declaredSize: Long? = null
        try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) displayName = cursor.getString(nameIdx)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) declaredSize = cursor.getLong(sizeIdx)
                }
            }
        } catch (e: SecurityException) {
            throw AttachmentException.Unreadable()
        } catch (e: IllegalArgumentException) {
            // Some providers reject the projection; the name then comes from the URI.
        }
        val name = sanitizeName(displayName ?: uri.lastPathSegment.orEmpty())
        val mimeType = resolver.getType(uri)?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
            ?: mimeFromName(name)
            ?: "application/octet-stream"
        val maxBytes = config.file?.maxSizeMb?.let { (it * 1024.0 * 1024.0).toLong() }
        val limitMb = config.file?.maxSizeMb?.toInt() ?: 0
        val known = declaredSize
        if (maxBytes != null && known != null && known > maxBytes) throw AttachmentException.TooLarge(limitMb)

        uploadDir.mkdirs()
        val copy = File.createTempFile("up_", ".bin", uploadDir)
        val copied: Long = try {
            val input: InputStream = resolver.openInputStream(uri) ?: throw AttachmentException.Unreadable()
            input.use { src -> FileOutputStream(copy).use { dst -> copyLimited(src, dst, maxBytes ?: HARD_MAX_BYTES) } }
        } catch (e: AttachmentException) {
            copy.delete()
            throw e
        } catch (e: SizeLimitReached) {
            copy.delete()
            throw AttachmentException.TooLarge(if (maxBytes != null) limitMb else (HARD_MAX_BYTES / MB).toInt())
        } catch (e: IOException) {
            copy.delete()
            throw AttachmentException.Unreadable()
        } catch (e: SecurityException) {
            copy.delete()
            throw AttachmentException.Unreadable()
        }
        if (copied <= 0L) {
            copy.delete()
            throw AttachmentException.Empty()
        }

        if (!AttachmentPayload.isRasterImage(mimeType)) {
            return@withContext LocalUpload(copy, name, mimeType, copied, isImage = false, thumbnail = null)
        }
        val compression = config.file?.imageCompression
        val maxW = minOf(compression?.maxWidth ?: DEFAULT_MAX_IMAGE_SIDE, DEFAULT_MAX_IMAGE_SIDE)
        val maxH = minOf(compression?.maxHeight ?: DEFAULT_MAX_IMAGE_SIDE, DEFAULT_MAX_IMAGE_SIDE)
        val prepared = ImageTools.prepare(copy, mimeType, maxW, maxH)
        if (prepared == null) {
            // Not decodable on this device (for example an unusual format): send it as it is.
            return@withContext LocalUpload(copy, name, mimeType, copied, isImage = true, thumbnail = null)
        }
        val newBytes: ByteArray = prepared.bytes
            ?: return@withContext LocalUpload(copy, name, mimeType, copied, isImage = true, thumbnail = prepared.thumbnail)
        copy.writeBytes(newBytes)
        val newName = replaceExtension(name, prepared.extension)
        LocalUpload(copy, newName, prepared.mimeType, newBytes.size.toLong(), isImage = true, thumbnail = prepared.thumbnail)
    }

    /** Deletes the cache copy of an upload and, for camera photos, the photo itself. */
    fun discard(local: LocalUpload?) {
        local?.file?.delete()
    }

    fun discardCameraFile(file: File?) {
        file?.delete()
    }

    // ------------------------------------------------------------------ upload

    /**
     * Uploads [local]. Audio and video carry the device language as `metadata.language` (the
     * web UI sends its speech-to-text language), like dictation does.
     */
    suspend fun upload(local: LocalUpload, process: Boolean): JsonObject {
        val metadata = AttachmentPayload.uploadMetadata(local.mimeType, Locale.getDefault().language.takeIf { it.length == 2 })
        return proxy.run { api.uploadFile(local.file, local.name, local.mimeType, process, metadata) }
    }

    /**
     * A finished microphone recording ([VoiceRepository.RECORDING_MIME], `.m4a`) as an upload.
     * @throws AttachmentException when it is empty or larger than the server allows.
     */
    fun recording(file: File, name: String, config: ComposerConfig): LocalUpload {
        val size = file.length()
        if (size <= 0L) throw AttachmentException.Empty()
        val maxMb = config.file?.maxSizeMb
        if (maxMb != null && size > (maxMb * MB).toLong()) throw AttachmentException.TooLarge(maxMb.toInt())
        return LocalUpload(file, name, VoiceRepository.RECORDING_MIME, size, isImage = false, thumbnail = null)
    }

    /**
     * Waits until background processing of [fileId] has finished, by polling the status
     * endpoint (the web UI waits for a socket event; this app has no socket connection).
     * Temporary failures (5xx, network) are retried like the web UI does.
     */
    suspend fun awaitProcessing(fileId: String): FileProcessStatus {
        var waited = 0L
        var interval = FIRST_POLL_MS
        while (true) {
            delay(interval)
            waited += interval
            val status: FileProcessStatus? = try {
                proxy.run { api.fileProcessStatus(fileId) }
            } catch (e: ApiException.Http) {
                if (e.code >= 500) null else throw e
            } catch (e: ApiException.Network) {
                null
            }
            if (status != null && status.isFinished) return status
            if (waited >= MAX_PROCESSING_WAIT_MS) {
                return FileProcessStatus(FileProcessStatus.STATUS_FAILED, "Timeout")
            }
            interval = if (status == null) RETRY_POLL_MS else NEXT_POLL_MS
        }
    }

    // ------------------------------------------------------------------ thumbnails

    fun rememberThumbnail(fileId: String, bytes: ByteArray) {
        thumbnails.put(fileId, bytes)
    }

    /** Small JPEG preview of an image in a sent message, or null (not an image, not loadable). */
    suspend fun thumbnail(file: MessageFile): ByteArray? = withContext(Dispatchers.IO) {
        val url = file.url.orEmpty()
        val key = file.imageFileId
            ?: ("data:" + url.length + ":" + url.hashCode()).takeIf { url.startsWith("data:image/") }
            ?: return@withContext null
        thumbnails[key]?.let { return@withContext it }
        if (key in thumbnailMisses) return@withContext null
        val raw: ByteArray? = if (url.startsWith("data:image/")) {
            try {
                Base64.decode(url.substringAfter(','), Base64.DEFAULT)
            } catch (e: IllegalArgumentException) {
                null
            }
        } else {
            try {
                proxy.run { api.fileImage(key, MAX_REMOTE_IMAGE_BYTES) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@withContext null // temporary: try again next time
            }
        }
        val thumb = raw?.let { ImageTools.thumbnailFromBytes(it) }
        if (thumb == null) thumbnailMisses.add(key) else thumbnails.put(key, thumb)
        thumb
    }

    // ------------------------------------------------------------------ helpers

    private fun cleanOldFiles() {
        if (cleaned) return
        cleaned = true
        val cutoff = System.currentTimeMillis() - STALE_FILE_MS
        listOf(uploadDir, cameraDir).forEach { dir ->
            dir.listFiles()?.forEach { if (it.lastModified() < cutoff) it.delete() }
        }
    }

    private class SizeLimitReached : IOException("size limit")

    private fun copyLimited(input: InputStream, output: FileOutputStream, limit: Long): Long {
        val buffer = ByteArray(BUFFER_BYTES)
        var total = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            if (total > limit) throw SizeLimitReached()
            output.write(buffer, 0, n)
        }
        return total
    }

    private fun sanitizeName(raw: String): String {
        val base = raw.substringAfterLast('/').replace(Regex("[\\u0000-\\u001f\"\\\\]"), "_").trim()
        return base.ifBlank { "file" }.take(MAX_NAME_CHARS)
    }

    private fun mimeFromName(name: String): String? {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext.isEmpty()) return null
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
    }

    private fun replaceExtension(name: String, extension: String): String {
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        return "$stem.$extension"
    }

    companion object {
        /** Authority suffix of the FileProvider declared in the manifest. */
        const val FILE_PROVIDER_SUFFIX = ".attachments"

        /** Longest image side sent to the server (phone photos are scaled down, like "compress images" in the web UI). */
        const val DEFAULT_MAX_IMAGE_SIDE = 2048

        private const val MB = 1024L * 1024L
        private const val HARD_MAX_BYTES = 512L * MB
        private const val MAX_REMOTE_IMAGE_BYTES = 25L * MB
        private const val THUMB_CACHE_BYTES = 6L * MB
        private const val BUFFER_BYTES = 64 * 1024
        private const val MAX_NAME_CHARS = 200
        private const val STALE_FILE_MS = 60L * 60L * 1000L
        private const val FIRST_POLL_MS = 700L
        private const val NEXT_POLL_MS = 1500L
        private const val RETRY_POLL_MS = 5000L
        private const val MAX_PROCESSING_WAIT_MS = 30L * 60L * 1000L
        private const val CONFIG_TTL_MS = 10L * 60L * 1000L
    }
}

/** Image decoding, orientation and scaling with the platform's BitmapFactory. */
internal object ImageTools {
    class Prepared(
        /** New image bytes, or null when the original can be sent unchanged. */
        val bytes: ByteArray?,
        val mimeType: String,
        val extension: String,
        val thumbnail: ByteArray?,
    )

    private const val THUMB_SIDE = 320
    private const val MAX_PIXELS = 100_000_000L
    private val KEEP_AS_IS = setOf("image/jpeg", "image/png", "image/webp", "image/gif")

    /** Returns null when the image cannot be decoded here. */
    fun prepare(file: File, mimeType: String, maxW: Int, maxH: Int): Prepared? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0 || w.toLong() * h.toLong() > MAX_PIXELS) return null
        val type = mimeType.substringBefore(';').trim().lowercase(Locale.ROOT)
        val orientation = orientationOf(file)
        val swaps = swapsSides(orientation)
        val shownW = if (swaps) h else w
        val shownH = if (swaps) w else h
        val scale = minOf(1.0, maxW.toDouble() / shownW, maxH.toDouble() / shownH)
        val rotated = orientation != ExifInterface.ORIENTATION_NORMAL && orientation != ExifInterface.ORIENTATION_UNDEFINED
        val needsWork = scale < 1.0 || rotated || !KEEP_AS_IS.contains(type)
        if (!needsWork || type == "image/gif") {
            val thumb = decodeScaled(file, w, h, THUMB_SIDE, orientation)?.let { compressThumb(it) }
            return Prepared(null, type, "", thumb)
        }
        val targetW = maxOf(1, (w * scale).toInt())
        val targetH = maxOf(1, (h * scale).toInt())
        val bitmap = try {
            decodeExact(file, w, h, targetW, targetH, orientation)
        } catch (e: OutOfMemoryError) {
            null
        } ?: return null
        val keepPng = type == "image/png"
        val out = ByteArrayOutputStream()
        val ok = bitmap.compress(if (keepPng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        val thumb = compressThumb(scaleToSide(bitmap, THUMB_SIDE))
        bitmap.recycle()
        if (!ok) return null
        return Prepared(
            bytes = out.toByteArray(),
            mimeType = if (keepPng) "image/png" else "image/jpeg",
            extension = if (keepPng) "png" else "jpg",
            thumbnail = thumb,
        )
    }

    /** Thumbnail from image bytes (server download or data URL), upright. */
    fun thumbnailFromBytes(bytes: ByteArray): ByteArray? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0 || w.toLong() * h.toLong() > MAX_PIXELS) {
            null
        } else {
            val orientation = try {
                ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } catch (e: IOException) {
                ExifInterface.ORIENTATION_NORMAL
            } catch (e: RuntimeException) {
                ExifInterface.ORIENTATION_NORMAL
            }
            val sample = sampleFor(w, h, THUMB_SIDE, THUMB_SIDE)
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            decoded?.let { compressThumb(scaleToSide(orient(it, orientation), THUMB_SIDE)) }
        }
    } catch (e: OutOfMemoryError) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }

    private fun orientationOf(file: File): Int = try {
        ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    } catch (e: IOException) {
        ExifInterface.ORIENTATION_NORMAL
    } catch (e: RuntimeException) {
        ExifInterface.ORIENTATION_NORMAL
    }

    private fun swapsSides(orientation: Int): Boolean =
        orientation == ExifInterface.ORIENTATION_ROTATE_90 || orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
            orientation == ExifInterface.ORIENTATION_TRANSPOSE || orientation == ExifInterface.ORIENTATION_TRANSVERSE

    private fun sampleFor(w: Int, h: Int, targetW: Int, targetH: Int): Int {
        var sample = 1
        while (w / (sample * 2) >= targetW && h / (sample * 2) >= targetH) sample *= 2
        return sample
    }

    private fun decodeScaled(file: File, w: Int, h: Int, side: Int, orientation: Int): Bitmap? = try {
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleFor(w, h, side, side) }
        BitmapFactory.decodeFile(file.path, opts)?.let { scaleToSide(orient(it, orientation), side) }
    } catch (e: OutOfMemoryError) {
        null
    }

    private fun decodeExact(file: File, w: Int, h: Int, targetW: Int, targetH: Int, orientation: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleFor(w, h, targetW, targetH) }
        val decoded = BitmapFactory.decodeFile(file.path, opts) ?: return null
        val scaled = if (decoded.width != targetW || decoded.height != targetH) {
            decoded.scale(targetW, targetH).also { if (it !== decoded) decoded.recycle() }
        } else {
            decoded
        }
        return orient(scaled, orientation)
    }

    /** Applies the EXIF orientation; returns the same bitmap when nothing has to change. */
    private fun orient(bitmap: Bitmap, orientation: Int): Bitmap {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                m.postRotate(90f)
                m.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                m.postRotate(270f)
                m.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }

    private fun scaleToSide(bitmap: Bitmap, side: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= side) return bitmap
        val f = side.toFloat() / longest
        val w = maxOf(1, (bitmap.width * f).toInt())
        val h = maxOf(1, (bitmap.height * f).toInt())
        return bitmap.scale(w, h)
    }

    private fun compressThumb(bitmap: Bitmap): ByteArray? {
        val out = ByteArrayOutputStream()
        return if (bitmap.compress(Bitmap.CompressFormat.JPEG, THUMB_QUALITY, out)) out.toByteArray() else null
    }

    private const val JPEG_QUALITY = 85
    private const val THUMB_QUALITY = 80
}
