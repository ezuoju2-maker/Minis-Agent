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
     * Resolves a link target to the file it designates inside [root], or null when it would
     * escape. An absolute target is not an attack by itself: inside a container image
     * `/usr/bin/mawk` means "this image's /usr/bin/mawk", and Ubuntu's alternatives tree is
     * built entirely out of such links. It is read relative to [root] instead of the host.
     */
    fun linkDestination(root: File, entryName: String, linkName: String): File? {
        val target = linkName.trim()
        if (target.isEmpty()) return null
        val canonicalRoot = runCatching { root.canonicalFile }.getOrNull() ?: return null
        val link = safeTarget(canonicalRoot, entryName) ?: return null
        val parent = link.parentFile ?: return null
        val absolute = target.startsWith("/") || target.startsWith("\\")
        val base = if (absolute) canonicalRoot else parent
        val relative = if (absolute) target.trimStart('/', '\\') else target
        if (relative.isEmpty()) return null
        // Lexical check first: a `..` chain that leaves the root is never acceptable, whether
        // or not the directory it points at happens to exist yet.
        val lexical = runCatching { File(base, relative).canonicalFile }.getOrNull() ?: return null
        val rootPath = canonicalRoot.path.trimEnd(File.separatorChar)
        val inside = lexical.path == rootPath || lexical.path.startsWith(rootPath + File.separator)
        if (!inside) return null
        // A link must not point at the directory it lives in; that is a symlink loop, and the
        // extractor would then create a link that resolves to its own parent.
        if (lexical == parent) return null
        return lexical
    }

    /**
     * The name to hand to the filesystem for an entry's symlink. Absolute targets are stored
     * as the equivalent relative path: identical inside the guest, but the host can no longer
     * follow it out of the rootfs while the app itself is reading the tree.
     */
    fun storedLinkName(root: File, entryName: String, linkName: String): String? {
        val destination = linkDestination(root, entryName, linkName) ?: return null
        val canonicalRoot = runCatching { root.canonicalFile }.getOrNull() ?: return null
        val link = safeTarget(canonicalRoot, entryName) ?: return null
        val parent = link.parentFile ?: return null
        val relative = runCatching { parent.toPath().relativize(destination.toPath()).toString() }
            .getOrNull() ?: return null
        return relative.replace(File.separatorChar, '/').ifEmpty { null }
    }

    fun safeLinkTarget(root: File, entryName: String, linkName: String): Boolean =
        linkDestination(root, entryName, linkName) != null
}
