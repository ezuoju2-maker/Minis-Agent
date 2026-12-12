package com.openminis.app.memory.guard

import com.openminis.app.ProductionSources
import com.openminis.app.memory.governor.MemoryLifecycle
import com.openminis.app.memory.retrieval.MemoryRetrievalEvidence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The full-rewalk components must be wired into the run, not just shipped. */
class Board10FullRewalkWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }

    @Test
    fun `the loop emits all six new board10 evidence lines`() {
        for (fq in listOf(
            "com.openminis.app.memory.guard.MemoryWriteGuard.line()",
            "com.openminis.app.memory.retrieval.MemoryRetrievalEvidence.line()",
            "com.openminis.app.memory.governor.MemoryLifecycle.line()",
            "com.openminis.app.memory.guard.MemoryCapabilityProbe.line()",
            "com.openminis.app.memory.guard.MemoryAuditBridge.line()",
            "com.openminis.app.memory.guard.MemoryScorecard.line()",
        )) {
            assertTrue("$fq not wired into ChatViewModel", vm.contains(fq))
        }
        val after = vm.indexOf("com.openminis.app.skills.guard.SkillScorecard.line()")
        assertTrue(vm.indexOf("MemoryWriteGuard.line()") > after)
        assertTrue(vm.indexOf("MemoryScorecard.line()") > after)
        // Boards 06 / 07 / 08 / 09 lines are untouched.
        assertTrue(vm.contains("com.openminis.app.web.BrowserScorecard.line()"))
        assertTrue(vm.contains("com.openminis.app.devicecontrol.DeviceScorecard.line()"))
        assertTrue(vm.contains("com.openminis.app.mcp.McpScorecard.line()"))
        assertTrue(vm.contains("com.openminis.app.skills.guard.SkillScorecard.line()"))
    }

    @Test
    fun `the six new objects are pure JVM`() {
        for (rel in listOf(
            "memory/guard/MemoryWriteGuard.kt",
            "memory/retrieval/MemoryRetrievalEvidence.kt",
            "memory/governor/MemoryLifecycle.kt",
            "memory/guard/MemoryCapabilityProbe.kt",
            "memory/guard/MemoryAuditBridge.kt",
            "memory/guard/MemoryScorecard.kt",
        )) {
            val src = ProductionSources.read(rel)
            assertFalse("$rel has an Android import", src.contains("import android."))
            assertFalse("$rel has an org.json import", src.contains("import org.json"))
        }
    }

    @Test
    fun `the new objects reuse prior boards instead of building a seventh bridge`() {
        assertTrue(ProductionSources.read("memory/guard/MemoryAuditBridge.kt")
            .contains("BrowserAuditBridge.buildChain"))
        assertTrue(ProductionSources.read("memory/guard/MemoryAuditBridge.kt")
            .contains("McpAuditBridge.hasValue"))
        assertTrue(ProductionSources.read("memory/guard/MemoryAuditBridge.kt")
            .contains("DeviceOutcomePolicy.SideEffect"))
        assertTrue(ProductionSources.read("memory/guard/MemoryCapabilityProbe.kt")
            .contains("RuntimeEvidenceLedger"))
        assertTrue(ProductionSources.read("memory/guard/MemoryScorecard.kt")
            .contains("RuntimeScorecard.CLAIM_THRESHOLD"))
        assertTrue(ProductionSources.read("memory/governor/MemoryLifecycle.kt")
            .contains("KEYSTORE_ROOT_PRESENT = false"))
        assertTrue(ProductionSources.read("memory/retrieval/MemoryRetrievalEvidence.kt")
            .contains("MemoryWriteGuard.sanitize"))
    }

    @Test
    fun `the shipped memory layers are preserved not rewritten`() {
        assertTrue(ProductionSources.read("memory/governor/MemoryWritePolicy.kt")
            .contains("POLICY_VERSION = \"board10-2\""))
        assertTrue(ProductionSources.read("memory/guard/MemoryIngressGuard.kt")
            .contains("POLICY_VERSION = \"board10-1\""))
        assertTrue(ProductionSources.read("memory/guard/MemorySurfaceContract.kt")
            .contains("object MemorySurfaceContract"))
        assertTrue(ProductionSources.read("memory/retrieval/MemoryRetrieval.kt")
            .contains("object MemoryRetrieval"))
        assertTrue(ProductionSources.read("memory/retrieval/HybridMemoryIndex.kt")
            .contains("class HybridMemoryIndex"))
        assertTrue(ProductionSources.read("data/repository/MemoryFactRepository.kt")
            .contains("class MemoryFactRepository"))
        assertTrue(ProductionSources.read("tools/MemoryTools.kt")
            .contains("object MemoryTools"))
    }

    @Test
    fun `quantified contracts are pinned in source`() {
        assertTrue(ProductionSources.read("memory/guard/MemoryWriteGuard.kt")
            .contains("FULL_SUITE_SAMPLES = 10_000"))
        assertTrue(ProductionSources.read("memory/retrieval/MemoryRetrievalEvidence.kt")
            .contains("FULL_SUITE_CASES = 1_000"))
        assertTrue(ProductionSources.read("memory/governor/MemoryLifecycle.kt")
            .contains("FULL_SUITE_CASES = 1_000"))
        assertTrue(ProductionSources.read("memory/guard/MemoryAuditBridge.kt")
            .contains("FULL_SUITE_ROWS = 1_000"))
        assertTrue(ProductionSources.read("memory/guard/MemoryAuditBridge.kt")
            .contains("MEMORY_OVERLAP_BEFORE = 0"))
        assertTrue(ProductionSources.read("memory/guard/MemoryCapabilityProbe.kt")
            .contains("DISABLED_TICKS = 10_000"))
        assertTrue(ProductionSources.read("memory/guard/MemoryScorecard.kt")
            .contains("WEIGHT_SUM"))
    }

    @Test
    fun `end to end both scorecard views are reported honestly`() {
        val write = MemoryWriteGuard.propertySuite(samples = 500)
        val retrieval = MemoryRetrievalEvidence.evaluate(cases = 200)
        val lifecycle = MemoryLifecycle.tamperSuite(cases = 200)
        val probe = MemoryCapabilityProbe.line()
        val bridge = MemoryAuditBridge.backref(rows = 200)
        val score = MemoryScorecard.line()
        assertTrue(write.clean)
        assertTrue(retrieval.clean)
        assertTrue(lifecycle.clean)
        assertTrue(bridge.clean)
        assertTrue(probe.contains("\"invariant_violations\":0"))
        assertTrue(probe.contains("\"disabled_zero_side_effects\":true"))
        assertTrue(score.contains("\"claim_9_pass\":true"))
        assertFalse(score.contains("\"strict_claim_9_pass\":true"))
        assertTrue(score.contains("\"platform_hard_ceiling\":false"))
        assertTrue(score.contains("\"no_device_ceiling\":true"))
    }

    @Test
    fun `the six startup lines are bounded single line NDJSON`() {
        val lines = listOf(
            MemoryWriteGuard.line(),
            MemoryRetrievalEvidence.line(),
            MemoryLifecycle.line(),
            MemoryCapabilityProbe.line(),
            MemoryAuditBridge.line(rows = 50),
            MemoryScorecard.line(),
        )
        for (l in lines) {
            assertFalse(l.contains("\n"))
            assertTrue(l.startsWith("{") && l.endsWith("}"))
            assertTrue("line too long: ${l.length}", l.length < 1300)
        }
        assertEquals(6, lines.size)
    }
}
