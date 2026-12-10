package com.openminis.app.sandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SandboxRuntimeAcceptanceTest {

    private val GREEN_TOKENS = listOf(
        "truncated", "spill_ref_present", "sigpipe_covered", "emoji_boundary_ok",
        "ansi_valid_utf8", "osc52_clipboard_unchanged", "pty_echo_off", "env_keys_only",
        "toctou_rejected", "mount_exec_default_deny", "mount_write_within_allowlist",
        "saf_revoke_terminates", "tar_no_partial_write", "tar_rollback_ok",
        "atomic_no_tmp_residue", "dir_fsync_recorded", "metadata_denied",
        "redirect_hop_denied", "redirect_depth_limit", "pacing_ok", "robots_disallow_zero",
        "egress_advisory_declared", "integrity_drift_events", "bootstrap_sha_equal",
        "bootstrap_offline", "unauthorized_offsec_blocked", "lock_complete",
        "lock_tamper_blocked", "no_unpinned_installs", "checkpoint_env_match",
        "lmk_recovered", "disk_quota_ok", "concurrency_within_cap", "priority_order_ok",
        "false_positive_corpus", "dangerous_corpus", "capability_declared_matches_actual",
        "downgrade_event_present", "pty_disabled_on_downgrade",
        "full_toolchain_disabled_on_downgrade", "ci_green", "security_toolchain_strict",
        "cli_assets_check", "instrumented_tests_covered",
    )

    private fun green(): SandboxRuntimeAcceptance.RunEvidence =
        SandboxRuntimeAcceptance.RunEvidence(
            timeoutInjections = 10_000,
            residualProcesses = 0,
            spawnCount = 1_000,
            zombies = 0,
            exitClassesCovered = 7,
            concurrentDuplicateSpawns = 1,
            writeConflicts = 0,
            leaseExpiredMs = 4_000L,
            linearizabilityViolations = 0,
            stdoutBytes = 65_536,
            totalBytes = 104_857_600L,
            spillBytes = 1_048_576L,
            bytesDrainedToDevnull = 103_809_024L,
            pssDeltaMib = 24,
            utf8FuzzTotal = 100_000,
            utf8FuzzPass = 100_000,
            controlChars = 0,
            secretOccurrences = 0,
            pathInjections = 2_000,
            pathOutsideRoot = 0,
            tarMaliciousTotal = 500,
            tarWriteOutsideRoot = 0,
            dnsRebindTotal = 1_000,
            dnsRebindBlocked = 1_000,
            sha256DriftTotal = 100,
            sha256DriftBlocked = 100,
            unknownExecutionReplays = 0,
            nonIdempotentReplays = 0,
            startP50Ms = 650L,
            startP99Ms = 1_500L,
            outputP99Bytes = 3_800,
            pssPeakMib = 110,
            pssResidentMib = 70,
            recoveryP99Ms = 2_000L,
            readOnlyFalseRejects = 2,
            dangerousMisses = 0,
            auditFieldsMissing = 0,
            seqDuplicates = 0,
            completionMissing = 0,
            resultDigestRecomputeRate = 100,
            connectTimeoutMs = 5_000L,
            timeoutMs = 30_000L,
            bootstrapP95Ms = 100_000L,
            bootstrapDevices = 3,
            networkRequestsDuringBootstrap = 0,
            directEgressSuccess = 0,
            budgetExhaustedRate = 100,
            egressEnforcement = "advisory",
            timeoutStage = "connect",
            qualifiers = GREEN_TOKENS.toSet(),
        )

    private fun id(report: SandboxRuntimeAcceptance.AcceptanceReport, checkId: String) =
        report.results.first { it.id == checkId }

    @Test
    fun `the capability matrix is total and PRoot has no kernel or VM enforcement`() {
        val caps = SandboxRuntimeAcceptance.Capability.values().size
        for (backend in SandboxRuntimeAcceptance.Backend.values()) {
            assertEquals(backend.name, caps, SandboxRuntimeAcceptance.MATRIX.getValue(backend).size)
        }
        val proot = SandboxRuntimeAcceptance.MATRIX.getValue(SandboxRuntimeAcceptance.Backend.PROOT_PTRACE)
        assertTrue("PRoot must not claim kernel/VM isolation",
            proot.values.none { it == SandboxRuntimeAcceptance.Enforcement.KERNEL ||
                it == SandboxRuntimeAcceptance.Enforcement.VM })
        assertEquals(SandboxRuntimeAcceptance.Enforcement.APPLICATION,
            SandboxRuntimeAcceptance.enforcedBy(
                SandboxRuntimeAcceptance.Backend.PROOT_PTRACE,
                SandboxRuntimeAcceptance.Capability.PATH_VIEW,
            ))
        assertEquals(SandboxRuntimeAcceptance.Enforcement.NONE,
            SandboxRuntimeAcceptance.enforcedBy(
                SandboxRuntimeAcceptance.Backend.PROOT_PTRACE,
                SandboxRuntimeAcceptance.Capability.NET_NAMESPACE,
            ))
        assertTrue(SandboxRuntimeAcceptance.MATRIX.getValue(SandboxRuntimeAcceptance.Backend.FIRECRACKER_MICROVM)
            .values.all { it == SandboxRuntimeAcceptance.Enforcement.VM })
    }

    @Test
    fun `PRoot ceilings reproduce the four structural gaps`() {
        val b = SandboxRuntimeAcceptance.Backend.PROOT_PTRACE
        assertEquals(3.0, SandboxRuntimeAcceptance.ceilingFor(b, 1), 0.001)
        assertEquals(4.0, SandboxRuntimeAcceptance.ceilingFor(b, 2), 0.001)
        assertEquals(4.0, SandboxRuntimeAcceptance.ceilingFor(b, 7), 0.001)
        assertEquals(6.0, SandboxRuntimeAcceptance.ceilingFor(b, 9), 0.001)
        assertEquals(8.0, SandboxRuntimeAcceptance.ceilingFor(b, 3), 0.001)
        assertEquals(listOf(1, 2, 7, 9), SandboxRuntimeAcceptance.structuralGaps(b))
        assertEquals(97.0 / 14.0, SandboxRuntimeAcceptance.compositeCeiling(b), 0.0001)
    }

    @Test
    fun `a raw score is capped by the backend composite ceiling`() {
        assertEquals(97.0 / 14.0,
            SandboxRuntimeAcceptance.capScore(9.5, SandboxRuntimeAcceptance.Backend.PROOT_PTRACE), 0.0001)
        assertEquals(9.5,
            SandboxRuntimeAcceptance.capScore(9.5, SandboxRuntimeAcceptance.Backend.FIRECRACKER_MICROVM), 0.001)
        assertEquals(10.0,
            SandboxRuntimeAcceptance.capScore(10.5, SandboxRuntimeAcceptance.Backend.FIRECRACKER_MICROVM), 0.001)
        assertEquals(0.0,
            SandboxRuntimeAcceptance.capScore(9.0, SandboxRuntimeAcceptance.Backend.NONE), 0.001)
        assertTrue(SandboxRuntimeAcceptance.structuralGaps(SandboxRuntimeAcceptance.Backend.FIRECRACKER_MICROVM).isEmpty())
    }

    @Test
    fun `all 25 checks exist with unique ids and legal dimensions`() {
        assertEquals(25, SandboxRuntimeAcceptance.CHECKS.size)
        assertEquals(25, SandboxRuntimeAcceptance.CHECKS.map { it.id }.toSet().size)
        assertEquals(
            (1..25).map { String.format(java.util.Locale.US, "R-%02d", it) }.toSet(),
            SandboxRuntimeAcceptance.CHECKS.map { it.id }.toSet(),
        )
        assertTrue(SandboxRuntimeAcceptance.CHECKS.all { it.dimension in 1..14 })
    }

    @Test
    fun `empty evidence is no-evidence and never a pass`() {
        val r = SandboxRuntimeAcceptance.evaluate(SandboxRuntimeAcceptance.RunEvidence())
        assertEquals(25, r.unmeasured)
        assertEquals(0, r.passed)
        assertEquals("no-evidence", r.verdict)
        assertFalse(r.evidenceComplete)
        assertFalse(r.canClaim9)
    }

    @Test
    fun `full evidence passes every check but remains capped under PRoot`() {
        val r = SandboxRuntimeAcceptance.evaluate(green())
        assertEquals("failed checks: ${r.results.filter { it.measured && !it.passed }.map { it.id }}",
            25, r.passed)
        assertEquals(0, r.failed)
        assertEquals(0, r.unmeasured)
        assertTrue(r.evidenceComplete)
        assertEquals("evidence-complete-but-capped", r.verdict)
        assertFalse("9.0+ is structurally unreachable under PRoot", r.canClaim9)
        assertEquals(97.0 / 14.0, r.compositeCeiling, 0.0001)
        assertEquals(listOf(1, 2, 7, 9), r.structuralGaps)
    }

    @Test
    fun `the same evidence earns eligible-for-9 under a microVM backend`() {
        val r = SandboxRuntimeAcceptance.evaluate(green(), SandboxRuntimeAcceptance.Backend.FIRECRACKER_MICROVM)
        assertEquals(25, r.passed)
        assertEquals(10.0, r.compositeCeiling, 0.001)
        assertTrue(r.structuralGaps.isEmpty())
        assertEquals("eligible-for-9", r.verdict)
        assertTrue(r.canClaim9)
    }

    @Test
    fun `one residual process fails R-01 only`() {
        val r = SandboxRuntimeAcceptance.evaluate(green().copy(residualProcesses = 1))
        assertFalse(id(r, "R-01").passed)
        assertEquals(24, r.passed)
        assertEquals("failed-checks:1", r.verdict)
    }

    @Test
    fun `zombies and write conflicts fail their own checks`() {
        val r = SandboxRuntimeAcceptance.evaluate(green().copy(zombies = 2, writeConflicts = 3))
        assertFalse(id(r, "R-02").passed)
        assertFalse(id(r, "R-04").passed)
        assertEquals(23, r.passed)
        assertEquals("failed-checks:2", r.verdict)
    }

    @Test
    fun `output volume UTF-8 and control character checks fail independently`() {
        val r = SandboxRuntimeAcceptance.evaluate(green().copy(
            stdoutBytes = 65_537,
            utf8FuzzPass = 99_999,
            controlChars = 1,
        ))
        assertFalse(id(r, "R-05").passed)
        assertFalse(id(r, "R-06").passed)
        assertFalse(id(r, "R-07").passed)
        assertEquals(22, r.passed)
    }

    @Test
    fun `path tar DNS and supply chain drift checks fail independently`() {
        val r = SandboxRuntimeAcceptance.evaluate(green().copy(
            pathOutsideRoot = 1,
            tarWriteOutsideRoot = 1,
            dnsRebindBlocked = 999,
            sha256DriftBlocked = 99,
        ))
        for (check in listOf("R-09", "R-11", "R-13", "R-16")) assertFalse(check, id(r, check).passed)
        assertEquals(21, r.passed)
    }

    @Test
    fun `unknown execution replays and non idempotent replays fail cold start checks`() {
        val r = SandboxRuntimeAcceptance.evaluate(green().copy(
            unknownExecutionReplays = 1,
            nonIdempotentReplays = 2,
        ))
        assertFalse(id(r, "R-20").passed)
        assertEquals(24, r.passed)
    }

    @Test
    fun `start latency PSS and output p99 fail their checks`() {
        val r = SandboxRuntimeAcceptance.evaluate(green().copy(
            startP50Ms = 900L,
            startP99Ms = 2_100L,
            pssPeakMib = 121,
            pssResidentMib = 81,
            outputP99Bytes = 4_100,
        ))
        assertFalse(id(r, "R-21").passed)
        assertEquals(24, r.passed)
    }

    @Test
    fun `false rejects and dangerous misses fail the false positive check`() {
        val r = SandboxRuntimeAcceptance.evaluate(green().copy(
            readOnlyFalseRejects = 6,
            dangerousMisses = 1,
        ))
        assertFalse(id(r, "R-23").passed)
        assertEquals(24, r.passed)
    }

    @Test
    fun `audit field gaps fail R-19`() {
        val r = SandboxRuntimeAcceptance.evaluate(green().copy(
            auditFieldsMissing = 1, seqDuplicates = 2,
        ))
        assertFalse(id(r, "R-19").passed)
        assertEquals(24, r.passed)
    }

    @Test
    fun `a missing qualitative token is a measured failure not an unmeasured pass`() {
        val r = SandboxRuntimeAcceptance.evaluate(green().copy(
            qualifiers = (GREEN_TOKENS - "ci_green").toSet(),
        ))
        assertFalse(id(r, "R-25").passed)
        assertTrue(id(r, "R-25").measured)
        assertEquals(0, r.unmeasured)
        assertEquals("failed-checks:1", r.verdict)
    }

    @Test
    fun `an unset numeric field is unmeasured and cannot pass`() {
        val r = SandboxRuntimeAcceptance.evaluate(green().copy(residualProcesses = -1))
        val c = id(r, "R-01")
        assertFalse(c.measured)
        assertFalse(c.passed)
        assertEquals(SandboxRuntimeAcceptance.NOT_MEASURED, c.value)
        assertEquals(1, r.unmeasured)
        assertEquals("incomplete-evidence:1", r.verdict)
    }

    @Test
    fun `declared bubblewrap without userns downgrades to PRoot and fails closed`() {
        val declared = SandboxRuntimeAcceptance.Probe(
            backend = SandboxRuntimeAcceptance.Backend.BUBBLEWRAP,
            userns = true, seccomp = true, netns = true,
        )
        val actual = SandboxRuntimeAcceptance.Probe() // bare PRoot device
        val r = SandboxRuntimeAcceptance.reconcile(declared, actual)
        assertFalse(r.ok)
        assertTrue(r.failClosed)
        assertEquals(SandboxRuntimeAcceptance.Backend.PROOT_PTRACE, r.effective)
        assertFalse(r.securityBoundary)
        assertEquals("compatibility_only", r.isolation)
        assertTrue(r.downgrades.any { it.startsWith("flag:userns") })
        assertTrue(r.downgrades.any { it.startsWith("backend:bubblewrap->proot-ptrace") })
        val line = r.eventLine()
        assertTrue(line.contains("\"event\":\"capability_downgrade\""))
        assertTrue(line.contains("\"fail_closed\":true"))
        assertTrue(line.contains("\"security_boundary\":false"))
    }

    @Test
    fun `declared equals actual produces no downgrade`() {
        val p = SandboxRuntimeAcceptance.Probe(
            backend = SandboxRuntimeAcceptance.Backend.PROOT_PTRACE, seccomp = true,
        )
        val r = SandboxRuntimeAcceptance.reconcile(p, p)
        assertTrue(r.ok)
        assertFalse(r.failClosed)
        assertEquals(0, r.downgrades.size)
        assertEquals(SandboxRuntimeAcceptance.Backend.PROOT_PTRACE, r.effective)
        assertFalse(r.securityBoundary)
        assertTrue(r.eventLine().contains("\"event\":\"capability_reconciled\""))
    }

    @Test
    fun `a WASI declaration with a real runtime keeps its capability model`() {
        val p = SandboxRuntimeAcceptance.Probe(
            backend = SandboxRuntimeAcceptance.Backend.WASI_WASMTIME,
            wasmRuntime = true,
        )
        val r = SandboxRuntimeAcceptance.reconcile(p, p)
        assertTrue(r.ok)
        assertEquals(SandboxRuntimeAcceptance.Backend.WASI_WASMTIME, r.effective)
        assertTrue(r.securityBoundary)
        assertEquals("capability_model", r.isolation)
    }

    @Test
    fun `a declared landlock flag absent on device is a downgrade`() {
        val declared = SandboxRuntimeAcceptance.Probe(
            backend = SandboxRuntimeAcceptance.Backend.LANDLOCK_SECCOMP,
            landlock = true, seccomp = true,
        )
        val actual = SandboxRuntimeAcceptance.Probe(seccomp = true)
        val r = SandboxRuntimeAcceptance.reconcile(declared, actual)
        assertFalse(r.ok)
        assertTrue(r.downgrades.contains("flag:landlock:declared=true,actual=false"))
        assertEquals(SandboxRuntimeAcceptance.Backend.PROOT_PTRACE, r.effective)
    }

    @Test
    fun `required flag sets cover every non PRoot backend`() {
        for (b in SandboxRuntimeAcceptance.Backend.values()) {
            if (b == SandboxRuntimeAcceptance.Backend.PROOT_PTRACE ||
                b == SandboxRuntimeAcceptance.Backend.ANDROID_APP_SANDBOX ||
                b == SandboxRuntimeAcceptance.Backend.NONE
            ) continue
            assertTrue("$b needs a required flag set",
                SandboxRuntimeAcceptance.REQUIRED_FLAGS.getValue(b).isNotEmpty())
        }
        assertEquals(8, SandboxRuntimeAcceptance.PROBE_FLAGS.size)
    }

    @Test
    fun `the acceptance line is parseable NDJSON with the ceilings and verdict`() {
        val r = SandboxRuntimeAcceptance.evaluate(green())
        val o = org.json.JSONObject(SandboxRuntimeAcceptance.line(r))
        assertEquals("sandbox-runtime-acceptance", o.getString("event"))
        assertEquals("board05-2", o.getString("policy_version"))
        assertEquals("proot-ptrace", o.getString("backend"))
        assertEquals("compatibility_only", o.getString("isolation"))
        assertFalse(o.getBoolean("security_boundary"))
        assertEquals(25, o.getInt("checks"))
        assertEquals(25, o.getInt("passed"))
        assertEquals(0, o.getInt("failed"))
        assertEquals(0, o.getInt("unmeasured"))
        assertEquals(4, o.getInt("structural_gaps"))
        assertEquals("1,2,7,9", o.getString("gap_dimensions"))
        assertEquals(97.0 / 14.0, o.getDouble("composite_ceiling"), 0.01)
        assertTrue(o.getBoolean("evidence_complete"))
        assertFalse(o.getBoolean("can_claim_9"))
        assertEquals("evidence-complete-but-capped", o.getString("verdict"))
    }
}
