package com.openminis.app.sandbox

import java.io.File

/**
 * Path and size guards for tar extraction.
 *
 * The rootfs tar currently ships inside the APK, but the same extractor is the landing
 * point for any future download pipeline. A malicious or replaced tar must never be able
 * to write outside the rootfs directory, follow a symlink out of it, or exhaust storage:
 * every entry is validated here and any violation aborts the whole extraction.
 */
internal object TarSafety {

    const val MAX_ENTRY_BYTES = 512L * 1024 * 1024
    const val MAX_TOTAL_BYTES = 8L * 1024 * 1024 * 1024
    const val MAX_ENTRIES = 200_000

    class Limits(
        private val maxEntryBytes: Long = MAX_ENTRY_BYTES,
        private val maxTotalBytes: Long = MAX_TOTAL_BYTES,
        private val maxEntries: Int = MAX_ENTRIES,
    ) {
        var totalBytes: Long = 0
            private set
        var entries: Int = 0
            private set

        fun record(bytes: Long) {
            require(bytes in 0..maxEntryBytes) {
                "tar entry is $bytes bytes, limit is $maxEntryBytes"
            }
            entries += 1
            require(entries <= maxEntries) { "tar has more than $maxEntries entries" }
            totalBytes += bytes
            require(totalBytes <= maxTotalBytes) { "tar expands beyond $maxTotalBytes bytes" }
        }
    }

    /**
     * Resolves [entryName] under [root], returning null when the canonical path is not a
     * strict descendant of the canonical root. Canonicalisation resolves symlinks in the
     * part of the path that already exists, so `a/link-to-etc/passwd` is caught as well.
     */
    fun safeTarget(root: File, entryName: String): File? {
        // tar names are relative to the extraction root; an absolute name is either an attack
        // or a malformed archive, and java.io.File would silently reinterpret it as a child.
        if (entryName.startsWith("/") || entryName.startsWith("\\")) return null
        val canonicalRoot = runCatching { root.canonicalFile }.getOrNull() ?: return null
        val candidate = runCatching { File(canonicalRoot, entryName).canonicalFile }.getOrNull() ?: return null
        val rootPath = canonicalRoot.path.trimEnd(File.separatorChar)
        return if (candidate.path.startsWith(rootPath + File.separator)) candidate else null
    }

    /**
     * Symlinks and hard links may point anywhere in the archive, but their resolved target
     * must stay inside [root]. Absolute link names and `..` chains are rejected outright.
     */
    fun safeLinkTarget(root: File, entryName: String, linkName: String): Boolean {
        if (linkName.isBlank()) return false
        if (linkName.startsWith("/") || linkName.startsWith("\\")) return false
        val canonicalRoot = runCatching { root.canonicalFile }.getOrNull() ?: return false
        val link = safeTarget(canonicalRoot, entryName) ?: return false
        val parent = link.parentFile ?: return false
        val resolved = runCatching { File(parent, linkName).canonicalFile }.getOrNull() ?: return false
        val rootPath = canonicalRoot.path.trimEnd(File.separatorChar)
        return resolved.path == rootPath || resolved.path.startsWith(rootPath + File.separator)
    }
}
