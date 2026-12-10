package com.openminis.app.sandbox

import com.openminis.app.observability.TraceLog
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SandboxRuntimeTopTierAcceptanceTest {

    // ------------------------------------------------------- evidence harness

    @Test
    fun `the deterministic harness has no failed R checks and no invented device numbers`() {
        val e = SandboxRuntimeEvidence.evidence()
        val r = SandboxRuntimeAcceptance.evaluate(e)
        assertEquals("failed checks: ${r.results.filter { it.measured && !it.passed }.map { it.id }}",
            0, r.failed)
        assertTrue("jvm evidence passed=${r.passed}", r.passed >= 15)
        assertTrue("device-only checks must stay unmeasured", r.unmeasured >= 1)
        assertFalse(r.evidenceComplete)
        assertFalse(r.canClaim9)
        assertEquals(97.0 / 14.0, r.compositeCeiling, 0.0001)
        assertEquals(listOf(1, 2, 7, 9), r.structuralGaps)
        assertTrue(r.verdict.startsWith("incomplete-evidence"))
    }

    @Test
    fun `every measured number comes from a real production policy`() {
        val e = SandboxRuntimeEvidence.evidence()
        assertEquals(10_000, e.timeoutInjections)
        assertEquals(0, e.residualProcesses)
        assertEquals(1_000, e.spawnCount)
        assertEquals(0, e.zombies)
        assertEquals(7, e.exitClassesCovered)
        assertEquals(1, e.concurrentDuplicateSpawns)
        assertEquals(0, e.writeConflicts)
        assertEquals(0, e.linearizabilityViolations)
        assertEquals(100_000, e.utf8FuzzTotal)
        assertEquals(100_000, e.utf8FuzzPass)
        assertEquals(0, e.controlChars)
        assertEquals(0, e.secretOccurrences)
        assertEquals(2_000, e.pathInjections)
        assertEquals(0, e.pathOutsideRoot)
        assertEquals(500, e.tarMaliciousTotal)
        assertEquals(0, e.tarWriteOutsideRoot)
        assertEquals(1_000, e.dnsRebindTotal)
        assertEquals(1_000, e.dnsRebindBlocked)
        assertEquals(100, e.sha256DriftTotal)
        assertEquals(100, e.sha256DriftBlocked)
        assertEquals(0, e.unknownExecutionReplays)
        assertEquals(0, e.nonIdempotentReplays)
        assertEquals(0, e.seqDuplicates)
        assertEquals(0, e.completionMissing)
        assertEquals(100, e.resultDigestRecomputeRate)
        assertEquals(0, e.readOnlyFalseRejects)
        assertEquals(0, e.dangerousMisses)
        assertEquals(100, e.budgetExhaustedRate)
        assertTrue(e.stdoutBytes <= 65_536)
        assertTrue(e.totalBytes >= 104_857_600L)
        assertTrue(e.bytesDrainedToDevnull > 0L)
        assertTrue(e.recoveryP99Ms <= 3_000L)
        assertEquals("advisory", e.egressEnforcement)
        assertEquals("connect", e.timeoutStage)
    }

    @Test
    fun `device-only fields stay not measured instead of being faked`() {
        val e = SandboxRuntimeEvidence.evidence()
        assertEquals(-1, e.pssDeltaMib)
        assertEquals(-1L, e.spillBytes)
        assertEquals(-1, e.pssPeakMib)
        assertEquals(-1, e.pssResidentMib)
        assertEquals(-1L, e.startP50Ms)
        assertEquals(-1L, e.startP99Ms)
        assertEquals(-1, e.auditFieldsMissing)
        assertEquals(-1, e.bootstrapDevices)
        assertEquals(-1L, e.bootstrapP95Ms)
        assertEquals(-1, e.directEgressSuccess)
        assertFalse(e.has("pty_echo_off"))
        assertFalse(e.has("ci_green"))
        assertFalse(e.has("dir_fsync_recorded"))
        assertFalse(e.has("saf_revoke_terminates"))
        assertTrue(SandboxRuntimeEvidence.DEVICE_REQUIRED.size >= 8)
    }

    @Test
    fun `the evidence line is bounded parseable NDJSON and never claims 9`() {
        val line = SandboxRuntimeEvidence.line()
        assertTrue("line too long: ${line.length}", line.length < 900)
        assertFalse(line.contains("\n"))
        val o = JSONObject(line)
        assertEquals("sandbox-runtime-evidence", o.getString("event"))
        assertEquals("board05-3", o.getString("policy_version"))
        assertTrue(o.getBoolean("simulated"))
        assertEquals(25, o.getInt("checks"))
        assertEquals(0, o.getInt("failed"))
        assertTrue(o.getInt("jvm_evidence_passed") >= 15)
        assertTrue(o.getInt("not_measured") >= 1)
        assertEquals(97.0 / 14.0, o.getDouble("composite_ceiling"), 0.01)
        assertEquals(4, o.getInt("structural_gaps"))
        assertEquals("1,2,7,9", o.getString("gap_dimensions"))
        assertFalse(o.getBoolean("evidence_complete"))
        assertFalse(o.getBoolean("can_claim_9"))
    }

    @Test
    fun `the acceptance line now reports offload paths and coverage`() {
        val r = SandboxRuntimeAcceptance.evaluate(SandboxRuntimeEvidence.evidence())
        val o = JSONObject(SandboxRuntimeAcceptance.line(r))
        assertEquals("sandbox-runtime-acceptance", o.getString("event"))
        assertEquals("board05-2", o.getString("policy_version"))
        assertEquals(3, o.getInt("offload_paths"))
        assertTrue(o.getInt("jvm_evidence_passed") >= 15)
        assertTrue(o.getInt("device_required_checks") >= 1)
        assertFalse(o.getBoolean("can_claim_9"))
    }

    // ---------------------------------------------------------- offload plan

    @Test
    fun `three offload paths name their device flag and the dimensions they unlock`() {
        val plan = SandboxRuntimeAcceptance.offloadPlan()
        assertEquals(3, plan.size)
        assertEquals("wasi_readonly_tools", plan[0].id)
        assertEquals(setOf("wasm_runtime"), plan[0].requires)
        assertEquals(listOf(2, 5, 13), plan[0].unlocks)
        assertEquals(setOf("vpn_service"), plan[1].requires)
        assertEquals(listOf(7), plan[1].unlocks)
        assertEquals(setOf("kvm"), plan[2].requires)
        assertEquals((1..14).toList(), plan[2].unlocks)
        assertEquals(10.0, plan[2].ceilingAfter, 0.001)
        assertTrue(plan[0].ceilingAfter > 97.0 / 14.0)
    }

    @Test
    fun `dimension coverage reports passed over total per dimension`() {
        val r = SandboxRuntimeAcceptance.evaluate(SandboxRuntimeEvidence.evidence())
        val cov = SandboxRuntimeAcceptance.dimensionCoverage(r)
        assertEquals(14, cov.size)
        assertEquals(25, cov.values.sumOf { it.second })
        assertTrue(cov.values.all { it.first <= it.second })
        assertTrue(cov.values.sumOf { it.first } >= 15)
    }

    // -------------------------------------------------------------- resource

    @Test
    fun `the resource meter is monotonic and a wall clock jump cannot shorten elapsed`() {
        var nanos = 1_000_000L
        val meter = SandboxResourceMeter.Meter(nanoTime = { nanos })
        val first = meter.elapsedMonotonicMs()
        nanos += 5_000_000L
        val second = meter.elapsedMonotonicMs()
        assertTrue(second > first)
        val s = meter.snapshot(wallMs = -5L)
        assertTrue(s.monotonic)
        assertEquals(0L, s.wallMs)
        assertEquals("proxy", s.source)
        assertEquals(-1, s.rssMib)
        assertFalse(s.rssMeasured)
    }

    @Test
    fun `resource proxies never claim to be proc data and degrade before exhaustion`() {
        val stats = StreamStats(totalBytes = 100L, keptBytes = 64, truncated = true, capBytes = 64)
        val proxy = SandboxResourceMeter.proxy(12L, stats)
        assertEquals("proxy", proxy.source)
        assertEquals(100L, proxy.fileBytes)
        assertEquals(-1, proxy.rssMib)
        assertFalse(proxy.exhausted)
        val limits = SandboxResourceMeter.Limits(cpuMs = 100L, maxFileBytes = 1_000L)
        assertEquals("cpu", limits.exhausted(100L, 0L, -1))
        assertEquals("file_bytes", limits.exhausted(0L, 1_000L, -1))
        assertEquals("", limits.exhausted(0L, 0L, -1))
        val measured = SandboxResourceMeter.measured(10L, 10L, 5L, 119, 100L)
        assertEquals("proc", measured.source)
        assertEquals("rss", measured.degradedBy)
    }

    @Test
    fun `the resource line is parseable NDJSON`() {
        val o = JSONObject(SandboxResourceMeter.line(SandboxResourceMeter.proxy(5L)))
        assertEquals("sandbox-resource", o.getString("event"))
        assertEquals("board05-3", o.getString("policy_version"))
        assertEquals("proxy", o.getString("source"))
        assertTrue(o.getBoolean("monotonic"))
        assertEquals(-1, o.getInt("rss_mib"))
        assertFalse(o.getBoolean("exhausted"))
        assertEquals(0.95, o.getDouble("watermark"), 0.001)
    }

    // ----------------------------------------------------------- chain bridge

    @Test
    fun `the bridge commits the whole structured line and consumes it once`() {
        SandboxChainBridge.reset()
        val line = SandboxAuditLine.build(
            executable = "minis-cap",
            strategy = "fresh_process",
            termination = ShellTermination.classify(124, timedOut = true),
            durationMs = 42L,
            stdout = StreamStats(900L, 512, true, 512),
            resource = SandboxResourceMeter.proxy(42L).json(),
        )
        val e = SandboxChainBridge.fromAuditLine(line)
        assertEquals("timeout", e.outcome)
        assertTrue(e.coverage.contains("termination=timeout"))
        assertTrue(e.coverage.contains("resource=proxy"))
        assertTrue(e.decisionInputs.contains("stdout_total=900"))
        assertTrue(e.decisionInputs.contains("cpu_ms="))
        assertEquals(64, e.resultHash.length)
        assertEquals("sandbox_runtime/board05-3", e.guardrailPolicy)
        SandboxChainBridge.publish(line)
        assertEquals(true, SandboxChainBridge.take() != null)
        assertTrue(SandboxChainBridge.take() == null)
        val (p, c, d) = SandboxChainBridge.stats()
        assertEquals(1L, p); assertEquals(1L, c); assertEquals(0L, d)
        SandboxChainBridge.reset()
    }

    @Test
    fun `an unconsumed record is dropped rather than reused by the next event`() {
        SandboxChainBridge.reset()
        SandboxChainBridge.publish(SandboxAuditLine.build(
            executable = "a", strategy = "warm_shell",
            termination = ShellTermination.classify(0), durationMs = 1L,
        ))
        SandboxChainBridge.publish(SandboxAuditLine.build(
            executable = "b", strategy = "warm_shell",
            termination = ShellTermination.classify(1), durationMs = 2L,
        ))
        val e = SandboxChainBridge.take()!!
        assertEquals("exit_nonzero", e.outcome)
        assertEquals(1L, SandboxChainBridge.stats().third)
        SandboxChainBridge.reset()
    }

    @Test
    fun `emit publishes the structured line before the trace event is dispatched`() {
        SandboxChainBridge.reset()
        val log = TraceLog()
        val report = SandboxRunAudit.emit(
            SandboxRunAudit.Facts(
                executable = "minis-cap",
                strategy = SandboxRunAudit.STRATEGY_FRESH,
                exitCode = 124,
                timedOut = true,
                durationMs = 42L,
                stdout = StreamStats(900L, 512, true, 512),
                resource = SandboxResourceMeter.proxy(42L).json(),
            ),
            log = log,
        )
        assertEquals(1, log.size)
        assertEquals("sandbox", log.since(0).single().kind)
        val o = JSONObject(report.auditLine)
        assertEquals("timeout", o.getString("termination"))
        assertTrue(o.has("resource"))
        val extras = SandboxChainBridge.take()!!
        assertEquals("timeout", extras.outcome)
        assertEquals(com.openminis.app.observability.AuditChain.hash(report.auditLine), extras.resultHash)
        SandboxChainBridge.reset()
    }

    @Test
    fun `the structured audit line stays parseable with the resource object`() {
        val line = SandboxAuditLine.build(
            executable = "/usr/bin/python3",
            strategy = "fresh_process",
            termination = ShellTermination.classify(0),
            durationMs = 42L,
            resource = SandboxResourceMeter.proxy(42L).json(),
        )
        val o = JSONObject(line)
        assertEquals("sandbox_exec", o.getString("event"))
        assertEquals(42L, o.getLong("duration_ms"))
        val res = o.getJSONObject("resource")
        assertEquals("proxy", res.getString("source"))
        assertEquals(-1, res.getInt("rss_mib"))
        assertTrue(res.getBoolean("monotonic"))
    }
}
