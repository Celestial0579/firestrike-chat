// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.system

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import io.github.celestial0579.owuiclient.data.repository.AttachmentRepository
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Chat exports without any storage permission: written to a document the user picked
 * (Storage Access Framework), or put into a private cache folder that only the app the user
 * picks in the share sheet may read (file provider, read grant for that one share).
 */
class ExportFiles(context: Context) {
    private val appContext = context.applicationContext
    private val dir = File(appContext.cacheDir, DIR)

    /** Writes [text] as UTF-8 into the new (empty) document at [uri]. */
    suspend fun write(uri: Uri, text: String) = withContext(Dispatchers.IO) {
        val stream = appContext.contentResolver.openOutputStream(uri) ?: throw IOException("No output stream")
        stream.use { it.write(text.toByteArray(Charsets.UTF_8)) }
    }

    /** Puts [text] into a cache file named [fileName] and returns its content URI for the share sheet. */
    suspend fun shareable(fileName: String, text: String): Uri = withContext(Dispatchers.IO) {
        dir.mkdirs()
        cleanOld()
        val folder = File(dir, System.currentTimeMillis().toString())
        folder.mkdirs()
        val file = File(folder, fileName)
        file.writeText(text, Charsets.UTF_8)
        FileProvider.getUriForFile(appContext, appContext.packageName + AttachmentRepository.FILE_PROVIDER_SUFFIX, file)
    }

    /** Earlier exports: the receiving app had its chance to read them. */
    private fun cleanOld() {
        val cutoff = System.currentTimeMillis() - MAX_AGE_MS
        dir.listFiles()?.forEach { if (it.lastModified() < cutoff) it.deleteRecursively() }
    }

    private companion object {
        /** Must match the cache-path of res/xml/attachment_paths.xml. */
        const val DIR = "exports"
        const val MAX_AGE_MS = 60L * 60L * 1000L
    }
}
