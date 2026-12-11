package com.openminis.app.skills.manifest

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The board 9 recheck fixes must sit on the shipped paths, not only in tests. */
class SkillManifestWiringTest {

    @Test
    fun `the prompt builder registers publishes and filters by the catalog`() {
        val s = ProductionSources.read("data/repository/SkillRepository.kt")
        for (marker in listOf(
            "import com.openminis.app.skills.manifest.SkillManifest",
            "SkillManifest.parseDeclaration(raw)",
            "SkillManifest.register(manifestEntries, manifestGeneration)",
            "SkillManifest.publish(registration.accepted, manifestGeneration)",
            "val visible = selected.filter { it.id in publishedIds }",
            "for (skill in visible)",
            "lastSkillManifestLine = SkillManifest.line(registration)",
        )) assertTrue("SkillRepository missing $marker", s.contains(marker))
    }

    @Test
    fun `the load tool refuses an out of policy declaration before the body`() {
        val s = ProductionSources.read("tools/SkillLoadTool.kt")
        for (marker in listOf(
            "import com.openminis.app.skills.manifest.SkillManifest",
            "SkillManifest.parseDeclaration(content)",
            "SkillManifest.decideDeclaration(declaration)",
            "lastSkillManifestLine = SkillManifest.line(loadDecision, skill.id)",
            "if (!loadDecision.allowed)",
            "[Skill content withheld]",
        )) assertTrue("SkillLoadTool missing $marker", s.contains(marker))
        assertTrue("the existing integrity gate must survive",
            s.contains("verdict.requiresReapproval"))
        assertTrue("the existing body path must survive",
            s.contains("verdict.boundaryNotice.orEmpty()"))
    }

    @Test
    fun `the capability contract reports the two upgraded rows truthfully`() {
        val s = ProductionSources.read("skills/guard/SkillSurfaceContract.kt")
        assertTrue("the cross-board contract anchor must not move",
            s.contains("POLICY_VERSION = \"board09-1\""))
        assertTrue("the new layer carries its own policy version",
            ProductionSources.read("skills/manifest/SkillManifest.kt")
                .contains("POLICY_VERSION = \"board09-2\""))
        assertTrue(s.contains("fun partial(): List<Gap>"))
        assertTrue(s.contains("partial_names"))
        assertTrue(s.contains("Gap.SKILL_PERMISSION_MANIFEST, Status.PARTIAL"))
        assertTrue(s.contains("Gap.MODEL_INVOCATION_CONTROL, Status.PARTIAL"))
        assertTrue(s.contains("host_policy_intersection"))
        assertTrue(s.contains("catalog_manual_filter"))
        assertFalse("board 08 must stay untouched", s.contains("board08-2"))
    }

    @Test
    fun `the existing parser and guard wiring are not rewritten`() {
        val repo = ProductionSources.read("data/repository/SkillRepository.kt")
        assertTrue(repo.contains("internal fun parseSkillMd(content: String)"))
        assertTrue(repo.contains("SkillDefinitionGuard.scanMetadata("))
        assertTrue(repo.contains("SkillSurfaceContract.line()"))
        val guard = ProductionSources.read("skills/guard/SkillDefinitionGuard.kt")
        assertTrue(guard.contains("POLICY_VERSION = \"board09-1\""))
    }

    @Test
    fun `the manifest is pure JVM and never pre approves a bare shell`() {
        val s = ProductionSources.read("skills/manifest/SkillManifest.kt")
        assertFalse(s.contains("import android."))
        assertFalse(s.contains("import org.json"))
        assertTrue(s.contains("HOST_DENIED_TOOLS"))
        assertTrue(s.contains("security_boundary"))
        assertTrue(SkillManifest.HOST_DENIED_TOOLS.contains("shell_execute"))
        assertFalse(SkillManifest.HOST_ALLOWED_TOOLS.contains("shell_execute"))
        assertTrue(SkillManifest.escalations(setOf("shell_execute")).isNotEmpty())
    }

    @Test
    fun `the document describes the new layer without erasing the old markers`() {
        val doc = listOf(java.io.File("../docs/skills.md"), java.io.File("docs/skills.md"))
            .firstOrNull { it.isFile } ?: return
        val s = doc.readText()
        for (marker in listOf(
            "## Board 9 recheck: a host-side catalog, not a bigger prompt",
            "HOST POLICY ∩ DECLARATION", "budget-exceeded",
            "disable-model-invocation", "SkillManifestTest",
            "## Progressive disclosure", "## Known gaps",
        )) assertTrue("docs/skills.md missing $marker", s.contains(marker))
    }
}
