package com.openminis.app.share

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/**
 * Single entry point for turning a file into a shareable content:// URI.
 *
 * The provider is intentionally scoped to the app's own directories plus the public
 * media/document collections. Anything else (for example a path the user browsed to
 * inside the sandbox, or a vendor folder on external storage) must not be exposed by
 * widening the provider to all of /storage — that would let one bad path hand any app
 * on the device read access to everything the user owns.
 *
 * Instead we copy the file into the app cache and share that copy, which keeps the
 * provider surface small without breaking "open/share" for arbitrary files.
 */
object FileSharing {
    private const val MAX_COPY_BYTES = 1L * 1024 * 1024 * 1024 // 1 GiB

    fun uriFor(context: Context, file: File): Uri {
        val authority = "${context.packageName}.fileprovider"
        return try {
            FileProvider.getUriForFile(context, authority, file)
        } catch (e: IllegalArgumentException) {
            val copy = copyIntoShareCache(context, file)
            FileProvider.getUriForFile(context, authority, copy)
        }
    }

    private fun copyIntoShareCache(context: Context, file: File): File {
        require(file.isFile) { "not a file: ${file.absolutePath}" }
        require(file.length() <= MAX_COPY_BYTES) { "file too large to share: ${file.length()} bytes" }
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val safeName = file.name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80)
        val out = File(dir, "${System.currentTimeMillis()}-$safeName")
        file.inputStream().use { input -> out.outputStream().use { input.copyTo(it) } }
        return out
    }
}
