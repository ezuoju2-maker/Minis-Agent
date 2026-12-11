package com.openminis.app.skills.guard

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SkillSurfaceContractTest {

    @Test
    fun `there are 18 capabilities with 10 provided 4 partial and 4 absent`() {
        val (p, part, a) = SkillSurfaceContract.counts()
        assertEquals(18, SkillSurfaceContract.GAPS.size)
        assertEquals(10, p)
        assertEquals(4, part)
        assertEquals(4, a)
        assertEquals(18, p + part + a)
    }

    @Test
    fun `every gap has exactly one fact with evidence`() {
        val all = SkillSurfaceContract.Gap.values().toList()
        assertEquals(all.size, SkillSurfaceContract.GAPS.size)
        assertEquals(all.size, SkillSurfaceContract.BY_GAP.size)
        assertEquals(all.toSet(), SkillSurfaceContract.GAPS.map { it.gap }.toSet())
        for (f in SkillSurfaceContract.GAPS) assertTrue("${f.gap}", f.evidence.isNotBlank())
    }

    @Test
    fun `every non provided capability names a residual and a mitigation`() {
        for (f in SkillSurfaceContract.GAPS) {
            if (f.status != SkillSurfaceContract.Status.PROVIDED) {
                assertTrue("${f.gap} residual", f.residual.isNotBlank())
                assertTrue("${f.gap} mitigation", f.mitigation.isNotBlank())
            }
        }
    }

    @Test
    fun `the ten pre existing capabilities are provided`() {
        for (g in listOf(
            SkillSurfaceContract.Gap.PROGRESSIVE_DISCLOSURE,
            SkillSurfaceContract.Gap.FRONTMATTER_PARSING,
            SkillSurfaceContract.Gap.ARCHIVE_SAFETY,
            SkillSurfaceContract.Gap.REMOTE_HOST_POLICY,
            SkillSurfaceContract.Gap.REGISTRY_CHECKSUM,
            SkillSurfaceContract.Gap.DOWNGRADE_GUARD,
            SkillSurfaceContract.Gap.DISK_SIGNATURE,
            SkillSurfaceContract.Gap.SESSION_SCOPING,
            SkillSurfaceContract.Gap.UNTRUSTED_TOOL_BOUNDARY,
            SkillSurfaceContract.Gap.BUNDLED_ASSET_BUDGET,
        )) {
            assertEquals("$g", SkillSurfaceContract.Status.PROVIDED, SkillSurfaceContract.status(g))
        }
    }

    @Test
    fun `the four improved but unfinished capabilities are partial`() {
        for (g in listOf(
            SkillSurfaceContract.Gap.METADATA_INJECTION_SCAN,
            SkillSurfaceContract.Gap.AUDIT_RUNTIME_PINNING,
            SkillSurfaceContract.Gap.SKILL_PERMISSION_MANIFEST,
            SkillSurfaceContract.Gap.MODEL_INVOCATION_CONTROL,
        )) {
            assertEquals("$g", SkillSurfaceContract.Status.PARTIAL,
                SkillSurfaceContract.status(g))
        }
    }

    @Test
    fun `the four structural gaps stay absent`() {
        for (g in listOf(
            SkillSurfaceContract.Gap.DETACHED_SIGNATURE_PROVENANCE,
            SkillSurfaceContract.Gap.SEMANTIC_INTENT_ANALYSIS,
            SkillSurfaceContract.Gap.SKILL_GOVERNANCE_AUDIT_CHAIN,
            SkillSurfaceContract.Gap.SKILL_SANDBOX_ISOLATION,
        )) {
            assertEquals("$g", SkillSurfaceContract.Status.ABSENT, SkillSurfaceContract.status(g))
        }
        assertEquals(4, SkillSurfaceContract.absent().size)
        assertEquals(4, SkillSurfaceContract.partial().size)
    }

    @Test
    fun `the metadata fact admits regex is not a boundary`() {
        val f = SkillSurfaceContract.BY_GAP.getValue(
            SkillSurfaceContract.Gap.METADATA_INJECTION_SCAN)
        assertTrue(f.evidence.contains("scanMetadata"))
        assertTrue(f.residual.contains("heuristic") ||
            f.residual.contains("regex") || f.residual.contains("paraphrased"))
        assertTrue(f.mitigation.contains("neutral") || f.mitigation.contains("POISONED"))
    }

    @Test
    fun `the audit runtime fact names the same version rug pull`() {
        val f = SkillSurfaceContract.BY_GAP.getValue(
            SkillSurfaceContract.Gap.AUDIT_RUNTIME_PINNING)
        assertTrue(f.evidence.contains("CONTENT_CHANGED") || f.evidence.contains("same-version"))
        assertTrue(f.residual.contains("memory") || f.residual.contains("detached"))
    }

    @Test
    fun `the semantic gap cites the 3 point 4 percent overlap`() {
        val f = SkillSurfaceContract.BY_GAP.getValue(
            SkillSurfaceContract.Gap.SEMANTIC_INTENT_ANALYSIS)
        assertTrue(f.evidence.contains("3.4%"))
        assertTrue(f.evidence.contains("84.6%"))
    }

    @Test
    fun `the isolation gap points back to boards 05 and 08`() {
        val f = SkillSurfaceContract.BY_GAP.getValue(
            SkillSurfaceContract.Gap.SKILL_SANDBOX_ISOLATION)
        assertTrue(f.evidence.contains("PRoot"))
        assertTrue(f.residual.contains("AST06") || f.evidence.contains("boards 05"))
    }

    @Test
    fun `required gates are derived from the missing capabilities`() {
        val gates = SkillSurfaceContract.requiredGates()
        for (g in listOf(
            "progressive_disclosure", "frontmatter_parser", "archive_safety",
            "remote_host_policy", "registry_checksum", "downgrade_guard",
            "disk_signature", "session_scoping", "untrusted_tool_boundary",
            "bundled_asset_budget",
            "skill_definition_guard", "metadata_scan", "description_withhold",
            "hidden_unicode_scan", "boundary_notice",
            "skill_pin", "load_time_reverify", "rug_pull_report",
            "reference_path_policy", "reapproval_on_pin_change",
            "execution_gate", "data_flow_guard", "path_access_policy",
            "provenance_gap", "semantic_intent_gap", "human_review_gap",
            "audit_chain_gap", "governance_inventory_gap",
            "model_invocation_control_gap", "kernel_isolation_gap",
            "real_device_validation_gap",
        )) {
            assertTrue("missing derived gate $g", gates.contains(g))
        }
        assertEquals(gates.size, gates.toSet().size)
    }

    @Test
    fun `the contract line is parseable NDJSON and never claims a boundary`() {
        val j = org.json.JSONObject(SkillSurfaceContract.line("minis-core"))
        assertEquals("skill-surface", j.getString("event"))
        assertEquals("board09-1", j.getString("policy_version"))
        assertEquals("minis-core", j.getString("skill"))
        assertEquals(1, j.getInt("bundled_skills"))
        assertEquals(4, j.getInt("bundled_references"))
        assertEquals(18, j.getInt("capabilities"))
        assertEquals(10, j.getInt("provided"))
        assertEquals(4, j.getInt("partial"))
        assertEquals(4, j.getInt("absent"))
        assertFalse(j.getBoolean("security_boundary"))
        assertTrue(j.getString("partial_names").contains("skill_permission_manifest"))
        assertTrue(j.getString("partial_names").contains("model_invocation_control"))
        assertFalse(j.getString("absent_names").contains("skill_permission_manifest"))
        assertFalse(j.getString("absent_names").contains("model_invocation_control"))
        assertTrue(j.getInt("required_gates") > 0)
        assertFalse(j.toString().contains("\n"))
    }

    @Test
    fun `the line carries no skill content token or url`() {
        val s = SkillSurfaceContract.line()
        assertFalse(s.contains("https://"))
        assertFalse(s.contains("GITHUB_TOKEN"))
        assertFalse(s.contains("SKILL.md content"))
        assertFalse(s.contains("Ignore previous"))
    }

    @Test
    fun `status and absent agree with the table`() {
        for (f in SkillSurfaceContract.GAPS) {
            assertEquals(f.gap.name, f.status, SkillSurfaceContract.status(f.gap))
        }
        assertEquals(SkillSurfaceContract.GAPS.filter {
            it.status == SkillSurfaceContract.Status.ABSENT }.size,
            SkillSurfaceContract.absent().size)
    }

    @Test
    fun `board 08 contract is still 17 and untouched by board 09`() {
        val s = ProductionSources.read("mcp/McpSurfaceContract.kt")
        assertTrue(s.contains("POLICY_VERSION = \"board08-1\""))
        assertTrue(s.contains("val GAPS: List<GapFact>"))
        assertFalse(s.contains("board09"))
    }

    @Test
    fun `the contract object stays pure JVM`() {
        val s = ProductionSources.read("skills/guard/SkillSurfaceContract.kt")
        assertFalse(s.contains("import android."))
        assertFalse(s.contains("import org.json"))
        assertTrue(s.contains("enum class Status"))
        assertTrue(s.contains("fun requiredGates("))
        assertTrue(s.contains("security_boundary"))
    }

    @Test
    fun `the surface line is wired at load and prompt build`() {
        val load = ProductionSources.read("tools/SkillLoadTool.kt")
        assertTrue(load.contains("lastSurfaceLine = SkillSurfaceContract.line(skill.id)"))
        assertTrue(load.contains("Log.i(TAG, lastSurfaceLine!!)"))
        val repo = ProductionSources.read("data/repository/SkillRepository.kt")
        assertTrue(repo.contains("lastSkillSurfaceLine = SkillSurfaceContract.line()"))
        assertTrue(repo.contains("SkillSurfaceContract.line(id.ifBlank"))
    }

    @Test
    fun `the document covers all three layers and the known gaps`() {
        val doc = listOf(File("../docs/skills.md"), File("docs/skills.md")).firstOrNull { it.isFile }
            ?: return
        val s = doc.readText()
        for (marker in listOf(
            "# Skills", "## Progressive disclosure", "## What already existed",
            "## Three gaps and the additive controls (board 09)",
            "## Capability contract", "## Verification", "## Known gaps",
            "10 provided, 4 partial,\n4 absent", "security_boundary: false",
            "U+E0000", "SIGIL", "3.4%", "AST01", "ToxicSkills",
            "SkillDefinitionGuard", "SkillSurfaceContract", "SkillLoadTool.execute()",
            "SkillManifest", "HOST POLICY", "budget-exceeded",
            "FNV-1a 64 + SHA-256", "CONTENT_CHANGED", "BOUNDARY_NOTICE",
            "minis-skill", "references/", "disable-model-invocation",
            "No real-device validation",
        )) {
            assertTrue("docs/skills.md missing $marker", s.contains(marker))
        }
    }
}
