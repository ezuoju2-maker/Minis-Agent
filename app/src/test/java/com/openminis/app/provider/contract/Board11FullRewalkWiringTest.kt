package com.openminis.app.provider.contract

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The full-rewalk components must be wired into the run, not just shipped. */
class Board11FullRewalkWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }

    @Test
    fun `the loop emits all six new board11 evidence lines`() {
        for (fq in listOf(
            "com.openminis.app.provider.contract.ProviderWireCorpus.line()",
            "com.openminis.app.provider.contract.ProviderStreamParity.line()",
            "com.openminis.app.provider.contract.ProviderKeyPoolEvidence.line()",
            "com.openminis.app.provider.contract.ProviderCapabilityProbe.line()",
            "com.openminis.app.provider.contract.ProviderAuditBridge.line()",
            "com.openminis.app.provider.contract.ModelAccessScorecard.line()",
        )) {
            assertTrue("$fq not wired into ChatViewModel", vm.contains(fq))
        }
        val after = vm.indexOf("com.openminis.app.memory.guard.MemoryScorecard.line()")
        assertTrue(vm.indexOf("ProviderWireCorpus.line()") > after)
        assertTrue(vm.indexOf("ModelAccessScorecard.line()") > after)
        // Boards 06 / 07 / 08 / 09 / 10 lines are untouched.
        assertTrue(vm.contains("com.openminis.app.web.BrowserScorecard.line()"))
        assertTrue(vm.contains("com.openminis.app.devicecontrol.DeviceScorecard.line()"))
        assertTrue(vm.contains("com.openminis.app.mcp.McpScorecard.line()"))
        assertTrue(vm.contains("com.openminis.app.skills.guard.SkillScorecard.line()"))
        assertTrue(vm.contains("com.openminis.app.memory.guard.MemoryScorecard.line()"))
    }

    @Test
    fun `the six new objects are pure JVM`() {
        for (rel in listOf(
            "provider/contract/ProviderWireCorpus.kt",
            "provider/contract/ProviderStreamParity.kt",
            "provider/contract/ProviderKeyPoolEvidence.kt",
            "provider/contract/ProviderCapabilityProbe.kt",
            "provider/contract/ProviderAuditBridge.kt",
            "provider/contract/ModelAccessScorecard.kt",
        )) {
            val src = ProductionSources.read(rel)
            assertFalse("$rel has an Android import", src.contains("import android."))
            assertFalse("$rel has an org.json import", src.contains("import org.json"))
        }
    }

    @Test
    fun `prior boards are reused instead of building a seventh bridge`() {
        assertTrue(ProductionSources.read("provider/contract/ProviderWireCorpus.kt")
            .contains("ProviderWireContract.classifyStreamError"))
        assertTrue(ProductionSources.read("provider/contract/ProviderWireCorpus.kt")
            .contains("UsageDialect"))
        assertTrue(ProductionSources.read("provider/contract/ProviderStreamParity.kt")
            .contains("ProviderWireContract.classifyStreamError"))
        assertTrue(ProductionSources.read("provider/contract/ProviderKeyPoolEvidence.kt")
            .contains("ApiKeyPool.select"))
        assertTrue(ProductionSources.read("provider/contract/ProviderCapabilityProbe.kt")
            .contains("RuntimeEvidenceLedger"))
        assertTrue(ProductionSources.read("provider/contract/ProviderAuditBridge.kt")
            .contains("MemoryAuditBridge.attach"))
        assertTrue(ProductionSources.read("provider/contract/ProviderAuditBridge.kt")
            .contains("BrowserAuditBridge"))
        assertTrue(ProductionSources.read("provider/contract/ModelAccessScorecard.kt")
            .contains("RuntimeScorecard.CLAIM_THRESHOLD"))
    }

    @Test
    fun `the shipped model access layers are preserved not rewritten`() {
        assertTrue(ProductionSources.read("provider/contract/ModelAccessSurfaceContract.kt")
            .contains("POLICY_VERSION = \"board11-1\""))
        assertTrue(ProductionSources.read("provider/contract/ApiKeyPool.kt")
            .contains("POLICY_VERSION = \"board11-2\""))
        for (rel in listOf(
            "provider/contract/ProviderSloMonitor.kt",
            "provider/contract/ProviderDegradationPlan.kt",
            "provider/contract/ProviderWireContract.kt",
            "provider/contract/ProviderResilience.kt",
            "provider/StreamErrorMapper.kt",
            "provider/openai/OpenAIProvider.kt",
            "provider/anthropic/AnthropicProvider.kt",
            "provider/gemini/GeminiProvider.kt",
            "data/repository/ProviderRepository.kt",
            "provider/thinking/ThinkingRuleResolver.kt",
        )) {
            assertTrue("$rel must still exist", ProductionSources.read(rel).isNotBlank())
        }
    }

    @Test
    fun `board12 work is explicitly out of scope here`() {
        assertTrue(ProductionSources.read("provider/contract/ProviderCapabilityProbe.kt")
            .contains("board12_implemented"))
        assertTrue(ProductionSources.read("provider/contract/ProviderCapabilityProbe.kt")
            .contains("BOARD12_CONTRACT"))
        assertTrue(ProductionSources.read("provider/contract/ModelAccessScorecard.kt")
            .contains("board12-oauth-quota-and-connector-work-not-implemented-here"))
        assertTrue(ProductionSources.read("provider/contract/ProviderCapabilityProbe.kt")
            .contains("oauth_token_pool"))
    }

    @Test
    fun `quantified contracts are pinned in source`() {
        assertTrue(ProductionSources.read("provider/contract/ProviderWireCorpus.kt")
            .contains("FULL_SUITE_CASES = 1_000"))
        assertTrue(ProductionSources.read("provider/contract/ProviderStreamParity.kt")
            .contains("FULL_SUITE_CASES = 1_000"))
        assertTrue(ProductionSources.read("provider/contract/ProviderKeyPoolEvidence.kt")
            .contains("TOTAL_PICKS = THREADS * PICKS_PER_THREAD"))
        assertTrue(ProductionSources.read("provider/contract/ProviderCapabilityProbe.kt")
            .contains("DISABLED_TICKS = 10_000"))
        assertTrue(ProductionSources.read("provider/contract/ProviderAuditBridge.kt")
            .contains("FULL_SUITE_ROWS = 1_000"))
        assertTrue(ProductionSources.read("provider/contract/ModelAccessScorecard.kt")
            .contains("WEIGHT_SUM"))
    }

    @Test
    fun `end to end both scorecard views are reported honestly`() {
        val wire = ProviderWireCorpus.evaluate(cases = 200)
        val stream = ProviderStreamParity.evaluate(cases = 200)
        val keys = ProviderKeyPoolEvidence.concurrent()
        val probe = ProviderCapabilityProbe.line()
        val bridge = ProviderAuditBridge.backref(rows = 200)
        val score = ModelAccessScorecard.line()
        assertTrue(wire.clean)
        assertTrue(stream.clean)
        assertTrue(keys.clean)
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
            ProviderWireCorpus.line(),
            ProviderStreamParity.line(),
            ProviderKeyPoolEvidence.line(),
            ProviderCapabilityProbe.line(),
            ProviderAuditBridge.line(rows = 50),
            ModelAccessScorecard.line(),
        )
        for (l in lines) {
            assertFalse(l.contains("\n"))
            assertTrue(l.startsWith("{") && l.endsWith("}"))
            assertTrue("line too long: ${l.length}", l.length < 1400)
        }
        assertEquals(6, lines.size)
    }
}
