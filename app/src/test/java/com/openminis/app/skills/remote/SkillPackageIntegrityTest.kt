package com.openminis.app.skills.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillPackageIntegrityTest {

    private fun base(): Pair<SkillPackageIntegrity.Package, Map<String, ByteArray>> {
        val body = "---\nname: sample-skill\ndescription: Do a task. Use when asked.\n---\n# Body\n"
            .toByteArray(Charsets.UTF_8)
        val ref = "Reference text for the sample skill.\n".toByteArray(Charsets.UTF_8)
        val files = mapOf("SKILL.md" to body, "references/guide.md" to ref)
        val pkg = SkillPackageIntegrity.Package(
            skillId = "sample-skill", version = "1.0.0",
            origin = SkillPackageIntegrity.Origin.BUNDLED_PINNED,
            files = files.map { (p, b) ->
                SkillPackageIntegrity.FileEntry(
                    p, SkillPackageIntegrity.digest(b), b.size.toLong())
            },
        )
        return pkg to files
    }

    @Test
    fun `startup tamper suite detects every case`() {
        val r = SkillPackageIntegrity.tamperSuite()
        assertEquals(SkillPackageIntegrity.STARTUP_CASES, r.cases)
        assertEquals(r.cases, r.tamperDetected)
        assertEquals(0, r.tamperMissed)
        assertEquals(1.0, r.detectionRate, 0.0)
        assertEquals(r.cases, r.wholePackageRefusals)
        assertTrue(r.revokedRefusals > 0)
        assertEquals(r.cases, r.mutationMissed)
        assertTrue(r.mutationRed)
        assertTrue("report: $r", r.clean)
    }

    @Test
    fun `full 1000 tamper suite is still 100 percent`() {
        val r = SkillPackageIntegrity.tamperSuite(cases = SkillPackageIntegrity.FULL_SUITE_CASES)
        assertEquals(SkillPackageIntegrity.FULL_SUITE_CASES, r.cases)
        assertEquals(0, r.tamperMissed)
        assertEquals(1.0, r.detectionRate, 0.0)
        assertTrue(r.clean)
    }

    @Test
    fun `a clean package verifies and a remote unverified package degrades`() {
        val (pkg, files) = base()
        val ok = SkillPackageIntegrity.verify(pkg, files)
        assertEquals(SkillPackageIntegrity.State.VERIFIED, ok.state)
        assertTrue(ok.accepted)
        val remote = SkillPackageIntegrity.verify(
            pkg.copy(origin = SkillPackageIntegrity.Origin.REMOTE_UNVERIFIED), files)
        assertEquals(SkillPackageIntegrity.State.DEGRADED, remote.state)
        assertFalse(remote.accepted)
    }

    @Test
    fun `a single changed byte refuses the whole package`() {
        val (pkg, files) = base()
        val tampered = files.toMutableMap()
        tampered["SKILL.md"] = files.getValue("SKILL.md") + byteArrayOf(0x20)
        val v = SkillPackageIntegrity.verify(pkg, tampered)
        assertEquals(SkillPackageIntegrity.State.REJECTED, v.state)
        assertEquals("whole-package-refused", v.reason)
        assertTrue(v.mismatched.any { it.startsWith("digest:SKILL.md") })
    }

    @Test
    fun `missing and extra files both refuse the package`() {
        val (pkg, files) = base()
        val missing = SkillPackageIntegrity.verify(pkg, files - "references/guide.md")
        assertTrue(missing.mismatched.any { it.startsWith("missing:") })
        val extra = SkillPackageIntegrity.verify(pkg, files + ("extra.bin" to byteArrayOf(1)))
        assertTrue(extra.mismatched.any { it.startsWith("extra:") })
    }

    @Test
    fun `path traversal in the manifest is refused`() {
        val (pkg, files) = base()
        val bad = pkg.copy(files = pkg.files + SkillPackageIntegrity.FileEntry(
            "../escape.sh", "0".repeat(64), 1L))
        val v = SkillPackageIntegrity.verify(bad, files)
        assertEquals(SkillPackageIntegrity.State.REJECTED, v.state)
        assertTrue(v.mismatched.any { it.startsWith("unsafe-path:") })
        assertFalse(SkillPackageIntegrity.safeRelPath("../escape.sh"))
        assertFalse(SkillPackageIntegrity.safeRelPath("/etc/passwd"))
        assertTrue(SkillPackageIntegrity.safeRelPath("references/guide.md"))
    }

    @Test
    fun `revocation refuses before any digest check and rollback returns the previous package`() {
        val (pkg, files) = base()
        val rv = SkillPackageIntegrity.verify(
            pkg, files, revoked = setOf("sample-skill@1.0.0"))
        assertEquals(SkillPackageIntegrity.State.REVOKED, rv.state)
        val previous = pkg.copy(version = "0.9.0")
        assertEquals(previous, SkillPackageIntegrity.rollback(rv, previous))
        val ok = SkillPackageIntegrity.verify(pkg, files)
        assertEquals(null, SkillPackageIntegrity.rollback(ok, previous))
    }

    @Test
    fun `an always allow mutation misses every tamper`() {
        val (pkg, files) = base()
        val tampered = files.toMutableMap()
        tampered["SKILL.md"] = "totally different".toByteArray()
        val vm = SkillPackageIntegrity.verify(pkg, tampered, mutation = true)
        assertTrue(vm.accepted)
        assertEquals("mutation-all-allow", vm.reason)
    }

    @Test
    fun `the keystore root is honestly absent`() {
        assertFalse(SkillPackageIntegrity.KEYSTORE_ROOT_PRESENT)
        val line = SkillPackageIntegrity.line()
        assertTrue(line.startsWith("{\"event\":\"skill-package-integrity\""))
        assertTrue(line.contains("\"tamper_missed\":0"))
        assertTrue(line.contains("\"mutation_red\":true"))
        assertTrue(line.contains("\"keystore_root_present\":false"))
        assertTrue(line.contains("directory-pin-is-not-a-keystore-ed25519-signature-jvm-only"))
        assertTrue(line.length < 900)
    }
}
