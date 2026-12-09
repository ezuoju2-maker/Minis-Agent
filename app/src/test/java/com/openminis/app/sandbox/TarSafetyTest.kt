package com.openminis.app.sandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/**
 * A tar entry may not leave the rootfs, and symlink/hardlink entries may not point out of it.
 * These are the traversal cases the extractor used to accept (audit P0-2).
 */
class TarSafetyTest {

    private fun tempRoot() = Files.createTempDirectory("tar-safety").toFile().apply { deleteOnExit() }

    @Test
    fun plainEntryStaysInside() {
        val root = tempRoot()
        val target = TarSafety.safeTarget(root, "usr/bin/python3")
        assertNotNull(target)
        assertTrue(target!!.path.startsWith(root.canonicalPath))
    }

    @Test
    fun parentTraversalIsRejected() {
        val root = tempRoot()
        assertNull(TarSafety.safeTarget(root, "../outside.txt"))
        assertNull(TarSafety.safeTarget(root, "usr/../../outside.txt"))
    }

    @Test
    fun absoluteEntryIsRejected() {
        val root = tempRoot()
        assertNull(TarSafety.safeTarget(root, "/data/data/com.openminis.app/files/x"))
    }

    @Test
    fun siblingPrefixIsNotInside() {
        val root = tempRoot()
        val sibling = root.path + "-evil"
        assertNull(TarSafety.safeTarget(root, "../${root.name}-evil/payload"))
        assertFalse(sibling == root.path)
    }

    @Test
    fun escapingSymlinkIsRejected() {
        val root = tempRoot()
        assertFalse(TarSafety.safeLinkTarget(root, "link", "../../etc/passwd"))
        // An absolute target is read relative to the rootfs, so it has to climb back out
        // before it counts as an escape; a plain `/etc/passwd` is this image's passwd.
        assertFalse(TarSafety.safeLinkTarget(root, "link", "/../etc/passwd"))
        assertFalse(TarSafety.safeLinkTarget(root, "usr/bin/x", "/../../etc/shadow"))
    }

    /**
     * Ubuntu's alternatives tree is built from absolute links; rejecting them made every
     * rootfs extraction abort at `etc/alternatives/awk -> /usr/bin/mawk`.
     */
    @Test
    fun absoluteLinkIntoTheImageIsAccepted() {
        val root = tempRoot()
        assertTrue(TarSafety.safeLinkTarget(root, "etc/alternatives/awk", "/usr/bin/mawk"))
        assertEquals(
            java.io.File(root, "usr/bin/mawk").canonicalPath,
            TarSafety.linkDestination(root, "etc/alternatives/awk", "/usr/bin/mawk")?.canonicalPath,
        )
    }

    @Test
    fun absoluteLinkIsStoredRelativeSoTheHostCannotFollowItOut() {
        val root = tempRoot()
        val stored = TarSafety.storedLinkName(root, "etc/alternatives/awk", "/usr/bin/mawk")
        assertEquals("../../usr/bin/mawk", stored)
        val link = java.io.File(root, "etc/alternatives/awk")
        link.parentFile.mkdirs()
        // A dangling symlink's canonicalPath stays at the link itself, so
        // materialise the guest target before resolving it.
        val target = java.io.File(root, "usr/bin/mawk")
        target.parentFile.mkdirs()
        target.createNewFile()
        Files.createSymbolicLink(link.toPath(), java.nio.file.Paths.get(stored!!))
        assertFalse(stored.startsWith("/"))
        // Resolving it from the host stays inside the rootfs.
        assertEquals(
            java.io.File(root, "usr/bin/mawk").canonicalPath,
            link.canonicalPath,
        )
    }

    @Test
    fun selfReferentialLinkIsRejected() {
        val root = tempRoot()
        assertNull(TarSafety.linkDestination(root, "etc/alternatives/awk", "/etc/alternatives"))
    }

    @Test
    fun insideSymlinkIsAccepted() {
        val root = tempRoot()
        assertTrue(TarSafety.safeLinkTarget(root, "usr/bin/python3", "python3.12"))
        assertTrue(TarSafety.safeLinkTarget(root, "lib/x.so", "../usr/lib/x.so"))
    }

    @Test
    fun chainThroughExistingSymlinkIsRejected() {
        val root = tempRoot()
        val outside = Files.createTempDirectory("tar-outside").toFile().apply { deleteOnExit() }
        val link = java.io.File(root, "escape")
        Files.createSymbolicLink(link.toPath(), outside.toPath())
        // Writing through the symlink lands outside the root; canonical resolution must catch it.
        assertNull(TarSafety.safeTarget(root, "escape/passwd"))
    }

    @Test
    fun sizeAndCountLimitsTrip() {
        val limits = TarSafety.Limits(maxEntryBytes = 10, maxTotalBytes = 15, maxEntries = 3)
        limits.record(5)
        limits.record(5)
        assertTrue(runCatching { limits.record(6) }.isFailure) // total exceeded
        assertTrue(runCatching { TarSafety.Limits(maxEntryBytes = 4).record(5) }.isFailure)
    }

    @Test
    fun defaultsAreSane() {
        assertEquals(512L * 1024 * 1024, TarSafety.MAX_ENTRY_BYTES)
        assertEquals(200_000, TarSafety.MAX_ENTRIES)
    }
}
