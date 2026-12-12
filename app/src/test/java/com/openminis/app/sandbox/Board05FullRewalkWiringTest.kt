package com.openminis.app.sandbox

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The full-rewalk components must be wired into the run, not just shipped. */
class Board05FullRewalkWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }
    private val acc: String by lazy { ProductionSources.read("sandbox/BoundedOutputAccumulator.kt") }
    private val audit: String by lazy { ProductionSources.read("sandbox/SandboxAuditLine.kt") }
    private val ledger: String by lazy { ProductionSources.read("sandbox/RuntimeEvidenceLedger.kt") }
    private val output: String by lazy { ProductionSources.read("sandbox/OutputTruncationEvidence.kt") }
    private val score: String by lazy { ProductionSources.read("sandbox/RuntimeScorecard.kt") }

    @Test
    fun `the loop emits all three new evidence lines`() {
        assertTrue(vm.contains("com.openminis.app.sandbox.RuntimeEvidenceLedger.line()"))
        assertTrue(vm.contains("com.openminis.app.sandbox.OutputTruncationEvidence.line()"))
        assertTrue(vm.contains("com.openminis.app.sandbox.RuntimeScorecard.line()"))
        assertTrue(vm.contains("com.openminis.app.sandbox.SandboxRuntimeEvidence.line()"))
        val evidence = vm.indexOf("com.openminis.app.sandbox.SandboxRuntimeEvidence.line()")
        assertTrue(vm.indexOf("RuntimeEvidenceLedger.line()") > evidence)
        assertTrue(vm.indexOf("OutputTruncationEvidence.line()") > evidence)
        assertTrue(vm.indexOf("RuntimeScorecard.line()") > evidence)
    }

    @Test
    fun `StreamStats carries utf8 valid and stats computes it`() {
        assertTrue(acc.contains("val utf8Valid: Boolean = true"))
        assertTrue(acc.contains("val clean = !text().contains('\\uFFFD')"))
        assertTrue(acc.contains("utf8Valid = clean"))
    }

    @Test
    fun `the audit line emits utf8 valid for each stream`() {
        assertTrue(audit.contains("\"utf8_valid\":"))
        assertTrue(audit.contains("s.utf8Valid"))
    }

    @Test
    fun `the evidence ledger removes the minus one sentinel`() {
        assertTrue(ledger.contains("MINUS_ONE_SENTINEL_REMOVED"))
        assertTrue(ledger.contains("enum class EvidenceClass"))
        assertTrue(ledger.contains("enum class RuntimeClass"))
        assertTrue(ledger.contains("reason = NO_DEVICE"))
        assertTrue(ledger.contains("EvidenceClass.SIMULATED"))
        assertFalse("no Android import", ledger.contains("import android."))
        assertFalse("no org.json import", ledger.contains("import org.json"))
    }

    @Test
    fun `the output evidence has a full suite and a defective control`() {
        assertTrue(output.contains("FULL_SUITE_SAMPLES = 100_000"))
        assertTrue(output.contains("CAP_BYTES = 65_536"))
        assertTrue(output.contains("naiveText("))
        assertTrue(output.contains("mutationRed"))
        assertTrue(output.contains("startup-probe-only-full-suite-in-CI"))
        assertFalse("no Android import", output.contains("import android."))
        assertFalse("no org.json import", output.contains("import org.json"))
    }

    @Test
    fun `the scorecard encodes the short board rule and the isolation ceiling`() {
        assertTrue(score.contains("D2_CEILING = 8.5"))
        assertTrue(score.contains("CAP_NO_EVIDENCE = 8.9"))
        assertTrue(score.contains("SHORTBOARD_MIN = 8.5"))
        assertTrue(score.contains("WEIGHT_SUM"))
        assertTrue(score.contains("PRoot-is-compatibility-layer-android-sandbox-is-boundary"))
        assertTrue(score.contains("engineering-ceiling-not-measured"))
        assertFalse("no Android import", score.contains("import android."))
        assertFalse("no org.json import", score.contains("import org.json"))
    }

    @Test
    fun `no device means measured stays zero and nine is not claimed`() {
        val ledgerLine = RuntimeEvidenceLedger.line()
        val scoreLine = RuntimeScorecard.line()
        assertTrue(ledgerLine.contains("\"measured\":0"))
        assertTrue(ledgerLine.contains("\"runtime_class\":\"jvm\""))
        assertTrue(scoreLine.contains("\"claim_9_pass\":false"))
        assertTrue(scoreLine.contains("\"device_fingerprint_present\":false"))
        assertFalse(scoreLine.contains("\"claim_9_pass\":true"))
    }

    @Test
    fun `the startup output probe is clean and smaller than the full suite`() {
        val r = OutputTruncationEvidence.run(samples = OutputTruncationEvidence.STARTUP_SAMPLES)
        assertEquals(OutputTruncationEvidence.STARTUP_SAMPLES, r.samples)
        assertTrue(r.samples < OutputTruncationEvidence.FULL_SUITE_SAMPLES)
        assertTrue(r.clean)
        assertTrue(r.mutationRed)
    }

    @Test
    fun `an incomplete four byte tail is dropped by the shipped accumulator`() {
        val emoji = "\uD83D\uDE00".toByteArray(Charsets.UTF_8)
        val a = BoundedOutputAccumulator(capBytes = 16)
        a.append("x".toByteArray(Charsets.UTF_8))
        a.append(emoji, 0, 3)
        assertFalse(a.text().contains('\uFFFD'))
        assertTrue(a.stats().utf8Valid)
        val line = SandboxAuditLine.build(
            executable = "echo",
            strategy = "fresh_process",
            termination = ShellTermination.classify(0),
            durationMs = 1L,
            stdout = a.stats(),
        )
        assertTrue(line.contains("\"utf8_valid\":true"))
    }
}
