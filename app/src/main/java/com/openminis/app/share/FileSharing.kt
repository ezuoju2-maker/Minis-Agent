package com.openminis.app.share

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.openminis.app.logging.AppLogger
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
 *
 * Note: the paragraph above used to describe a defence that the config did
 * NOT implement. `res/xml/file_provider_paths.xml` still declares a `<root-path>`
 * and six sensitive `<files-path>` entries (`logs/`, `minis-sessions/`,
 * `minis-global/`, `Backups/`, `updates/`, `ubuntu-rootfs/`). Deleting them would
 * break mounted-folder / SD-card sharing (`MountedFileProviderRootTest`), so the
 * XML stays byte-for-byte unchanged and `uriFor()` now consults SharePathPolicy:
 * any file under a sensitive internal directory is copied into `cacheDir/share`
 * BEFORE a URI is granted. The promised behaviour is now real. [citation:2][citation:12]
 */
object FileSharing {
    private const val TAG = "FileSharing"
    private const val MAX_COPY_BYTES = 1L * 1024 * 1024 * 1024 // 1 GiB
    /** Matches the `<root-path name="device-storage" path="storage/">` mapping. */
    private const val MOUNTED_ROOT = "/storage"

    fun uriFor(context: Context, file: File): Uri {
        val authority = "${context.packageName}.fileprovider"
        val policy = com.openminis.app.share.contract.SharePathPolicy
        val decision = policy.decide(
            path = file.canonicalPath,
            filesDir = context.filesDir.canonicalPath,
            cacheDir = context.cacheDir.canonicalPath,
            mountedRoot = MOUNTED_ROOT,
        )
        AppLogger.info(TAG, policy.line(decision))
        if (decision.verdict ==
            com.openminis.app.share.contract.SharePathPolicy.Verdict.DENY) {
            throw IllegalArgumentException("share path rejected: ${decision.reason}")
        }
        val target = if (decision.copyToShareCache) copyIntoShareCache(context, file) else file
        return try {
            FileProvider.getUriForFile(context, authority, target)
        } catch (e: IllegalArgumentException) {
            // Any path the provider will not map is still shareable via a copy.
            FileProvider.getUriForFile(context, authority, copyIntoShareCache(context, target))
        }
    }

    /**
     * Board 23: attach an EXTRA_STREAM together with a ClipData URI grant.
     * On Android 12+ the system share sheet needs the ClipData grant to render
     * a preview; without it the chooser can fail with
     * `SecurityException: requires the provider be exported, or
     * grantUriPermission()`. Only READ is granted, never write. [citation:11]
     */
    fun attachStream(intent: Intent, uri: Uri, label: String = "shared") {
        intent.clipData = ClipData.newRawUri(label, uri)
        intent.putExtra(Intent.EXTRA_STREAM, uri)
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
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
