package com.openminis.app.skills.guard

import com.openminis.app.ProductionSources
import com.openminis.app.skills.manifest.SkillDisclosureLedger
import com.openminis.app.skills.radar.SkillRouter
import com.openminis.app.skills.remote.SkillPackageIntegrity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The full-rewalk components must be wired into the run, not just shipped. */
class Board09FullRewalkWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }

    @Test
    fun `the loop emits all seven new board09 evidence lines`() {
        for (fq in listOf(
            "com.openminis.app.skills.guard.SkillManifestGuard.line()",
            "com.openminis.app.skills.manifest.SkillDisclosureLedger.line()",
            "com.openminis.app.skills.radar.SkillRouter.line()",
            "com.openminis.app.skills.remote.SkillPackageIntegrity.line()",
            "com.openminis.app.skills.guard.SkillCapabilityProbe.line()",
            "com.openminis.app.skills.guard.SkillAuditBridge.line()",
            "com.openminis.app.skills.guard.SkillScorecard.line()",
        )) {
            assertTrue("$fq not wired into ChatViewModel", vm.contains(fq))
        }
        val after = vm.indexOf("com.openminis.app.mcp.McpScorecard.line()")
        assertTrue(vm.indexOf("SkillManifestGuard.line()") > after)
        assertTrue(vm.indexOf("SkillScorecard.line()") > after)
        // Boards 06 / 07 / 08 lines are untouched.
        assertTrue(vm.contains("com.openminis.app.web.BrowserScorecard.line()"))
        assertTrue(vm.contains("com.openminis.app.devicecontrol.DeviceScorecard.line()"))
        assertTrue(vm.contains("com.openminis.app.mcp.McpScorecard.line()"))
    }

    @Test
    fun `the seven new objects are pure JVM`() {
        for (rel in listOf(
            "skills/guard/SkillManifestGuard.kt",
            "skills/manifest/SkillDisclosureLedger.kt",
            "skills/radar/SkillRouter.kt",
            "skills/remote/SkillPackageIntegrity.kt",
            "skills/guard/SkillCapabilityProbe.kt",
            "skills/guard/SkillAuditBridge.kt",
            "skills/guard/SkillScorecard.kt",
        )) {
            val src = ProductionSources.read(rel)
            assertFalse("$rel has an Android import", src.contains("import android."))
            assertFalse("$rel has an org.json import", src.contains("import org.json"))
        }
    }

    @Test
    fun `the new objects reuse prior boards instead of building a sixth bridge`() {
        assertTrue(ProductionSources.read("skills/guard/SkillAuditBridge.kt")
            .contains("BrowserAuditBridge.buildChain"))
        assertTrue(ProductionSources.read("skills/guard/SkillAuditBridge.kt")
            .contains("McpAuditBridge.hasValue"))
        assertTrue(ProductionSources.read("skills/guard/SkillAuditBridge.kt")
            .contains("DeviceOutcomePolicy.SideEffect"))
        assertTrue(ProductionSources.read("skills/guard/SkillCapabilityProbe.kt")
            .contains("RuntimeEvidenceLedger"))
        assertTrue(ProductionSources.read("skills/guard/SkillScorecard.kt")
            .contains("RuntimeScorecard.CLAIM_THRESHOLD"))
        assertTrue(ProductionSources.read("skills/guard/SkillManifestGuard.kt")
            .contains("SkillDefinitionGuard.MAX_NAME_CHARS"))
        assertTrue(ProductionSources.read("skills/radar/SkillRouter.kt")
            .contains("untrusted"))
    }

    @Test
    fun `the shipped skills layers are preserved not rewritten`() {
        assertTrue(ProductionSources.read("skills/guard/SkillSurfaceContract.kt")
            .contains("object SkillSurfaceContract"))
        assertTrue(ProductionSources.read("skills/manifest/SkillManifest.kt")
            .contains("POLICY_VERSION = \"board09-2\""))
        assertTrue(ProductionSources.read("skills/radar/SkillScout.kt")
            .contains("object SkillScout"))
        assertTrue(ProductionSources.read("skills/radar/SkillDiscovery.kt")
            .contains("object SkillDiscovery"))
        assertTrue(ProductionSources.read("data/repository/SkillRepository.kt")
            .contains("class SkillRepository") ||
            ProductionSources.read("data/repository/SkillRepository.kt")
                .contains("object SkillRepository"))
    }

    @Test
    fun `quantified contracts are pinned in source`() {
        assertTrue(ProductionSources.read("skills/guard/SkillManifestGuard.kt")
            .contains("FULL_SUITE_SAMPLES = 10_000"))
        assertTrue(ProductionSources.read("skills/manifest/SkillDisclosureLedger.kt")
            .contains("FULL_SUITE_SKILLS = 200"))
        assertTrue(ProductionSources.read("skills/radar/SkillRouter.kt")
            .contains("FULL_SUITE_CASES = 1_000"))
        assertTrue(ProductionSources.read("skills/remote/SkillPackageIntegrity.kt")
            .contains("FULL_SUITE_CASES = 1_000"))
        assertTrue(ProductionSources.read("skills/guard/SkillAuditBridge.kt")
            .contains("FULL_SUITE_ROWS = 1_000"))
        assertTrue(ProductionSources.read("skills/guard/SkillAuditBridge.kt")
            .contains("SKILL_OVERLAP_BEFORE = 0"))
        assertTrue(ProductionSources.read("skills/guard/SkillCapabilityProbe.kt")
            .contains("DISABLED_TICKS = 10_000"))
        assertTrue(ProductionSources.read("skills/remote/SkillPackageIntegrity.kt")
            .contains("KEYSTORE_ROOT_PRESENT = false"))
    }

    @Test
    fun `end to end both scorecard views are reported honestly`() {
        val manifest = SkillManifestGuard.propertySuite(samples = 500)
        val disclosure = SkillDisclosureLedger.report(skills = 24)
        val route = SkillRouter.evaluate(cases = 200)
        val integrity = SkillPackageIntegrity.tamperSuite(cases = 200)
        val probe = SkillCapabilityProbe.line()
        val bridge = SkillAuditBridge.backref(rows = 200)
        val score = SkillScorecard.line()
        assertTrue(manifest.clean)
        assertTrue(disclosure.clean)
        assertTrue(route.clean)
        assertTrue(integrity.clean)
        assertTrue(bridge.clean)
        assertTrue(probe.contains("\"invariant_violations\":0"))
        assertTrue(probe.contains("\"disabled_zero_side_effects\":true"))
        assertTrue(score.contains("\"claim_9_pass\":true"))
        assertFalse(score.contains("\"strict_claim_9_pass\":true"))
        assertTrue(score.contains("\"platform_hard_ceiling\":false"))
    }

    @Test
    fun `the seven startup lines are bounded single line NDJSON`() {
        val lines = listOf(
            SkillManifestGuard.line(),
            SkillDisclosureLedger.line(),
            SkillRouter.line(),
            SkillPackageIntegrity.line(),
            SkillCapabilityProbe.line(),
            SkillAuditBridge.line(rows = 50),
            SkillScorecard.line(),
        )
        for (l in lines) {
            assertFalse(l.contains("\n"))
            assertTrue(l.startsWith("{") && l.endsWith("}"))
            assertTrue(l.length < 1300)
        }
        assertEquals(7, lines.size)
    }
}
