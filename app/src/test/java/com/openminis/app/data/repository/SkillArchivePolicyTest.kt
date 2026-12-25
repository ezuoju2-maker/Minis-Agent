package com.openminis.app.data.repository

import java.io.File
import java.util.zip.ZipException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * A skill archive is untrusted input. These cases are the ones that used to reach
 * `File(skillDir, relativePath)` unchanged: an absolute path wrote outside the app, and a
 * `..` segment climbed out of the skill directory.
 */
class SkillArchivePolicyTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun absoluteAndEscapingEntriesAreRejected() {
        for (raw in listOf(
            "/etc/passwd",
            "/data/local/tmp/payload",
            "../escape.txt",
            "a/../../b.txt",
            "..",
            "\\windows\\system32\\x",
            "C:\\windows\\x",
            "scripts/\u0000evil.sh",
            ".bashrc",
            "",
        )) {
            assertNull("must reject: $raw", SkillArchivePolicy.relativePath(raw, ""))
        }
    }

    @Test
    fun ordinaryEntriesSurvive() {
        assertEquals("SKILL.md", SkillArchivePolicy.relativePath("SKILL.md", ""))
        assertEquals("scripts/run.sh", SkillArchivePolicy.relativePath("my-skill/scripts/run.sh", "my-skill/"))
        assertEquals("notes..md", SkillArchivePolicy.relativePath("notes..md", ""))
        assertEquals("a/b/c.txt", SkillArchivePolicy.relativePath("a\\b\\c.txt", ""))
    }

    @Test
    fun resolvedPathStaysInsideTheSkillDirectory() {
        val root = temp.newFolder("skill")
        val inside = SkillArchivePolicy.resolveUnder(root, "scripts/run.sh")
        assertNotNull(inside)
        assertTrue(inside!!.path.startsWith(root.canonicalPath))

        val outside = File(temp.root, "outside.txt").apply { writeText("x") }
        val link = File(root, "link.txt")
        // Symlinks are not available on every CI filesystem; only assert when creation worked.
        if (runCatching { java.nio.file.Files.createSymbolicLink(link.toPath(), outside.toPath()) }.isSuccess) {
            assertNull("a symlink planted in the archive must not escape", SkillArchivePolicy.resolveUnder(root, "link.txt"))
        }
    }

    @Test
    fun zipBombLimitsAreEnforced() {
        SkillArchivePolicy.checkEntrySize("ok.txt", 1024)
        SkillArchivePolicy.checkTotals(10, 1024)
        var threw = false
        try {
            SkillArchivePolicy.checkEntrySize("big.bin", SkillArchivePolicy.MAX_ENTRY_BYTES + 1)
        } catch (_: ZipException) {
            threw = true
        }
        assertTrue("an oversized entry must fail", threw)
        threw = false
        try {
            SkillArchivePolicy.checkTotals(SkillArchivePolicy.MAX_ENTRIES + 1, 0)
        } catch (_: ZipException) {
            threw = true
        }
        assertTrue("too many entries must fail", threw)
    }
}
