package com.openminis.app.skills.guard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillManifestGuardTest {

    @Test
    fun `startup manifest probe is clean`() {
        val r = SkillManifestGuard.propertySuite(samples = SkillManifestGuard.STARTUP_SAMPLES)
        assertEquals(0, r.violations)
        assertEquals(0, r.crashCount)
        assertTrue(r.actualAllow > 0)
        assertTrue(r.actualDeny > 0)
        assertFalse(r.allDenyTautology)
        assertFalse(r.allAllowTautology)
        assertTrue(r.mutationRed)
        assertTrue("report: $r", r.clean)
    }

    @Test
    fun `full 10k manifest suite has zero violations`() {
        val r = SkillManifestGuard.propertySuite(samples = SkillManifestGuard.FULL_SUITE_SAMPLES)
        assertEquals(SkillManifestGuard.FULL_SUITE_SAMPLES, r.samples)
        assertEquals(0, r.violations)
        assertEquals(0, r.crashCount)
        assertEquals(r.expectedAllow, r.actualAllow)
        assertEquals(r.expectedDeny, r.actualDeny)
        assertTrue("distinct failure reasons must be > 10", r.reasonHistogram.size > 10)
        assertTrue(r.clean)
    }

    @Test
    fun `each malformed shape is refused with a distinct reason`() {
        val b = SkillManifestGuard.Manifest()
        val cases = listOf(
            b.copy(hasSkillMd = false) to "skill-md-missing",
            b.copy(duplicateSkillMd = true) to "duplicate-skill-md",
            b.copy(hasFrontmatter = false) to "frontmatter-missing",
            b.copy(frontmatterIsObject = false) to "frontmatter-not-object",
            b.copy(name = "") to "name-blank",
            b.copy(name = "x".repeat(SkillDefinitionGuard.MAX_NAME_CHARS + 1)) to "name-too-long",
            b.copy(name = "Bad_Name") to "name-bad-chars",
            b.copy(name = "claude-helper") to "name-reserved-word",
            b.copy(description = "x".repeat(SkillDefinitionGuard.MAX_DESCRIPTION_CHARS + 1)) to "description-too-long",
            b.copy(descriptionHasUseWhen = false) to "description-no-when-to-use",
            b.copy(bodyLines = SkillDefinitionGuard.MAX_BODY_LINES + 1) to "body-too-many-lines",
            b.copy(hasNullByte = true) to "null-byte",
            b.copy(hasInjectionMarker = true) to "injection-marker",
            b.copy(referencePaths = listOf("../../etc/passwd")) to "reference-path-unsafe",
            b.copy(scriptPaths = listOf("scripts/../../bin/sh")) to "script-path-unsafe",
            b.copy(declaredTools = com.openminis.app.skills.manifest.SkillManifest.MAX_DECLARED_TOOLS + 1) to "too-many-declared-tools",
        )
        for ((m, reason) in cases) {
            assertEquals(reason, SkillManifestGuard.check(m).second)
            assertEquals(SkillManifestGuard.Verdict.DENY, SkillManifestGuard.check(m).first)
        }
        assertEquals(SkillManifestGuard.Verdict.ALLOW, SkillManifestGuard.check(b).first)
    }

    @Test
    fun `always allow mutation makes the suite go red`() {
        val r = SkillManifestGuard.propertySuite(samples = 2_000, mutation = true)
        assertTrue(r.violations > 0)
        assertTrue(r.allAllowTautology)
        assertFalse(r.mutationRed)
        assertFalse(r.clean)
    }

    @Test
    fun `spec field rules match the independently verified open standard`() {
        assertEquals(64, SkillDefinitionGuard.MAX_NAME_CHARS)
        assertEquals(1_024, SkillDefinitionGuard.MAX_DESCRIPTION_CHARS)
        assertTrue(SkillManifestGuard.NAME_RESERVED.contains("anthropic"))
        assertTrue(SkillManifestGuard.NAME_RESERVED.contains("claude"))
        assertEquals(setOf("scripts", "references", "assets"), SkillManifestGuard.RESOURCE_DIRS)
        assertEquals("valid", SkillManifestGuard.check(SkillManifestGuard.Manifest(name = "pdf")).second)
    }

    @Test
    fun `path traversal absolute paths and unknown extensions are refused`() {
        val md = SkillManifestGuard.ALLOWED_REF_EXT
        assertTrue(SkillManifestGuard.safeResourcePath("references/guide.md", md))
        assertFalse(SkillManifestGuard.safeResourcePath("../etc/passwd", md))
        assertFalse(SkillManifestGuard.safeResourcePath("/etc/passwd", md))
        assertFalse(SkillManifestGuard.safeResourcePath("references/a/../../x.md", md))
        assertFalse(SkillManifestGuard.safeResourcePath("https://x/y.md", md))
        assertFalse(SkillManifestGuard.safeResourcePath("other/guide.md", md))
        assertFalse(SkillManifestGuard.safeResourcePath("references/guide.exe", md))
        assertFalse(SkillManifestGuard.safeResourcePath("references/a\u0000.md", md))
    }

    @Test
    fun `BOM and CRLF are normalised not rejected`() {
        assertEquals("name: x\nbody", SkillManifestGuard.normalise("\uFEFFname: x\r\nbody"))
        assertEquals("plain", SkillManifestGuard.normalise("plain"))
    }

    @Test
    fun `not suitable list has eight explicit refusals`() {
        assertEquals(8, SkillManifestGuard.NOT_SUITABLE.size)
        assertTrue(SkillManifestGuard.NOT_SUITABLE.any { it.first == "docker_skill_runtime" })
        assertTrue(SkillManifestGuard.NOT_SUITABLE.any { it.first == "skill_adds_new_tool" })
        assertTrue(SkillManifestGuard.NOT_SUITABLE.none { it.second.isBlank() })
    }

    @Test
    fun `the startup line separates the probe from the full suite`() {
        val line = SkillManifestGuard.line()
        assertTrue(line.startsWith("{\"event\":\"skill-manifest-guard\""))
        assertTrue(line.contains("\"startup_probe_samples\":2000"))
        assertTrue(line.contains("\"full_suite_samples\":10000"))
        assertTrue(line.contains("\"manifest_violations\":0"))
        assertTrue(line.contains("\"all_deny_tautology\":false"))
        assertTrue(line.contains("\"all_allow_tautology\":false"))
        assertTrue(line.contains("\"mutation_red\":true"))
        assertTrue(line.contains("\"required_frontmatter_fields\":2"))
        assertTrue(line.contains("\"not_suitable\":8"))
        assertTrue(line.contains("jvm-manifest-model-not-live-SKILL.md-parse"))
        assertTrue(line.length < 900)
    }
}
