package com.openminis.app.data.repository

import java.io.File
import java.util.zip.ZipException

/**
 * Path and size policy for skill archives.
 *
 * A `.zip` handed to the app is untrusted input: an entry named `/data/local/tmp/x`, `../../x`
 * or `C:x` used to be joined straight onto the destination directory, and a few-hundred-KB
 * archive could decompress into gigabytes held in memory. Both are decided here, in one place,
 * so the repository stays a reader/writer and the rules stay testable without Android.
 */
object SkillArchivePolicy {

    const val MAX_ENTRIES = 4_000
    const val MAX_ENTRY_BYTES = 8L * 1024 * 1024
    const val MAX_ARCHIVE_BYTES = 64L * 1024 * 1024

    /**
     * Turns a raw zip entry name into a path relative to the skill directory.
     *
     * @return the relative path, or `null` when the entry must be skipped.
     */
    fun relativePath(rawName: String, prefix: String): String? {
        var name = rawName.replace('\\', '/')
        if (prefix.isNotEmpty() && name.startsWith(prefix)) name = name.drop(prefix.length)
        if (name.isEmpty() || name.startsWith(".")) return null
        if (name.startsWith("/")) return null
        if (name.split('/').any { it == ".." }) return null
        if (name.contains(':')) return null
        if (name.contains('\u0000')) return null
        return name
    }

    /**
     * Resolves [relative] under [root], returning `null` when the result escapes it.
     * The canonical check also defeats symlinks planted by an earlier entry.
     */
    fun resolveUnder(root: File, relative: String): File? {
        val canonicalRoot = runCatching { root.canonicalFile }.getOrNull() ?: return null
        val target = runCatching { File(canonicalRoot, relative).canonicalFile }.getOrNull() ?: return null
        val rootPath = canonicalRoot.path
        val targetPath = target.path
        val inside = targetPath == rootPath || targetPath.startsWith(rootPath + File.separator)
        return if (inside) target else null
    }

    fun checkEntrySize(entryName: String, entryBytes: Long): Long {
        if (entryBytes > MAX_ENTRY_BYTES) {
            throw ZipException("Entry '$entryName' exceeds ${MAX_ENTRY_BYTES / 1024 / 1024} MB")
        }
        return entryBytes
    }

    fun checkTotals(entryCount: Int, totalBytes: Long) {
        if (entryCount > MAX_ENTRIES) {
            throw ZipException("Archive has more than $MAX_ENTRIES entries")
        }
        if (totalBytes > MAX_ARCHIVE_BYTES) {
            throw ZipException("Archive exceeds ${MAX_ARCHIVE_BYTES / 1024 / 1024} MB uncompressed")
        }
    }
}
