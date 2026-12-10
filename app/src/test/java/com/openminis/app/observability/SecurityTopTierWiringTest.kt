package com.openminis.app.observability

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The board-04 primitives must be enforced by the runtime, not only by tests. */
class SecurityTopTierWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }
    private val gate: String by lazy { ProductionSources.read("agent/guard/ExecutionGate.kt") }
    private val scorecard: String by lazy { ProductionSources.read("observability/SecurityAcceptance.kt") }
    private val injection: String by lazy { ProductionSources.read("observability/InjectionDefenseSuite.kt") }
    private val replay: String by lazy { ProductionSources.read("observability/SecurityReplayLedger.kt") }

    @Test
    fun `the scorecard is emitted once per run`() {
        assertTrue("SecurityAcceptance.line() must be called by the loop",
            vm.contains("com.openminis.app.observability.SecurityAcceptance.line()"))
        assertTrue("cached evidence pack", scorecard.contains("cachedReport"))
    }

    @Test
    fun `the gate verdict is a hard brake before any side effect`() {
        assertTrue(vm.contains(
            "gate.verdict == com.openminis.app.agent.guard.ExecutionGate.Verdict.DENY",
        ))
        assertTrue(vm.contains("Nothing was executed"))
        val denyAt = vm.indexOf("ExecutionGate.Verdict.DENY")
        val cacheAt = vm.indexOf("val cacheKey = ToolResultCache.keyFor(name, argsJson)")
        assertTrue("DENY must be checked before the cache / execution path",
            denyAt >= 0 && cacheAt > denyAt)
        assertTrue("the existing data-flow refusal must stay ahead of the gate brake",
            vm.indexOf("permission denied by the data-flow boundary") < denyAt)
        assertTrue("the gate doc must say the verdict is enforced",
            gate.contains("hard runtime brake"))
        assertFalse(gate.contains("separate, CI-gated step"))
    }

    @Test
    fun `the external head anchor is written and verified on cold start`() {
        assertTrue(vm.contains("\"audit-head.json\""))
        assertTrue(vm.contains("AuditChain.headAnchor(chainLines)"))
        assertTrue(vm.contains(".verifyAnchored(persisted.take(anchor.eventCount), anchor)"))
        assertTrue(vm.contains(".HeadAnchor.from(org.json.JSONObject(rawAnchor))"))
        assertTrue(vm.contains("chained.seq % 100L == 0L"))
        assertTrue(vm.contains("audit-anchor verdict="))
    }

    @Test
    fun `the evidence objects expose their whole contract`() {
        for (marker in listOf(
            "fun fieldCoverage(", "fun faultMatrix(", "fun raceInjection(",
            "fun cancelInjection(", "fun refusalLedger(", "fun line(",
            "POLICY_VERSION = \"board04-3\"",
        )) assertTrue("SecurityAcceptance missing $marker", scorecard.contains(marker))
        for (marker in listOf(
            "fun normalise(", "fun detects(", "fun cases(", "fun unicodeFixtures(",
            "CASE_COUNT = TEMPLATES * CHANNELS * VARIANTS", "synthetic = true",
        )) assertTrue("InjectionDefenseSuite missing $marker", injection.contains(marker))
        for (marker in listOf(
            "fun replay(", "fun varianceDetection(", "fun tokenReconciliation(",
            "fun redactionCheck(", "fun pathTraversalCheck(", "fun archiveFixtureCheck(",
            "fun assetDriftCheck(",
        )) assertTrue("SecurityReplayLedger missing $marker", replay.contains(marker))
    }

    @Test
    fun `the replay ledger calls the two real production policies`() {
        assertTrue(replay.contains("PathAccessPolicy.evaluate(raw, mode = SandboxMode.FULL)"))
        assertTrue(replay.contains("TraceRedaction.attributes("))
        assertTrue(replay.contains("TraceRedaction.redact("))
    }

    @Test
    fun `the three new objects stay pure JVM`() {
        for (src in listOf(scorecard, injection, replay)) {
            assertFalse("no Android import", src.contains("import android."))
            assertFalse("no org.json import", src.contains("import org.json"))
        }
    }
}
