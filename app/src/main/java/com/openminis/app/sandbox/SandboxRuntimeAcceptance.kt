package com.openminis.app.sandbox

private fun ndjsonEsc(raw: String): String {
    val sb = StringBuilder(raw.length + 4)
    for (ch in raw) when (ch) {
        '"' -> sb.append("\\\"")
        '\\' -> sb.append("\\\\")
        '\n' -> sb.append("\\n")
        '\r' -> sb.append("\\r")
        '\t' -> sb.append("\\t")
        else -> if (ch < ' ') sb.append(' ') else sb.append(ch)
    }
    return sb.toString()
}

/**
 * Isolation ceilings, declared-vs-actual reconciliation, and the R-01～R-25
 * acceptance ledger for the PRoot runtime.
 *
 * `SandboxCapabilityContract` already writes down what one PRoot execution does
 * and does not provide. What it cannot express is the *spectrum*: a KVM guest
 * has a different ceiling from a ptrace path translator, and a declaration that
 * says "bubblewrap" while the device has no user namespace is a downgrade that
 * must fail closed. R-24 asks for exactly that comparison. The prose ceiling in
 * the research report ("1≤3、2≤4、7≤4、9≤6; 9.0+ unreachable under pure PRoot")
 * is also not machine-readable, so a score computed without it can be inflated.
 *
 * This object supplies three pure-JVM pieces:
 *  - `Backend` × `Capability` matrix and a per-dimension `ceilingFor()`, so the
 *    four structural gaps (1/2/7/9) cap any composite score instead of being
 *    averaged away;
 *  - `Probe` / `reconcile()`: declared capability vs actual device capability,
 *    emitting `capability_downgrade` and failing closed when a declaration is
 *    stronger than the device;
 *  - `RunEvidence` / `evaluate()`: the R criteria as 25 checks with explicit
 *    field values and hard thresholds. An unmeasured field is `not-measured`,
 *    never a pass, so a board cannot quietly claim 9.0.
 *
 * Honest limits: this is an acceptance ledger, not a runtime probe. Nothing here
 * reads `/proc`, KernelConfig, VpnService or Keystore; `Probe.actual` must be
 * filled by a device-side detector that does not exist yet. `evaluate()` does
 * not execute commands, measure PSS or inject faults — it only grades evidence
 * supplied by the harness. No Android, no org.json, deterministic.
 */
object SandboxRuntimeAcceptance {

    const val TAG = "sandbox-runtime-acceptance"
    const val POLICY_VERSION = "board05-2"
    /** The report graded here comes from the JVM harness, whose own line says simulated=true. */
    const val SIMULATED_EVIDENCE = true
    const val DIMENSIONS = 14
    const val NOT_MEASURED = "not-measured"

    enum class Enforcement(val wire: String) {
        NONE("none"), APPLICATION("application"), KERNEL("kernel"),
        RUNTIME("runtime"), VM("vm");

        val enforced: Boolean get() = this == KERNEL || this == RUNTIME || this == VM
    }

    enum class Backend(
        val wire: String,
        val enforcement: Enforcement,
        val isolation: String,
    ) {
        NONE("none", Enforcement.NONE, "none"),
        PROOT_PTRACE("proot-ptrace", Enforcement.APPLICATION, "compatibility_only"),
        ANDROID_APP_SANDBOX("android-uid-selinux-seccomp", Enforcement.KERNEL, "kernel_uid"),
        BUBBLEWRAP("bubblewrap", Enforcement.KERNEL, "namespaces_seccomp"),
        LANDLOCK_SECCOMP("landlock-seccomp", Enforcement.KERNEL, "lsm_syscall_filter"),
        GVISOR_SENTRY("gvisor-sentry", Enforcement.RUNTIME, "userspace_kernel"),
        FIRECRACKER_MICROVM("firecracker-microvm", Enforcement.VM, "kvm_guest_kernel"),
        WASI_WASMTIME("wasi-wasmtime", Enforcement.RUNTIME, "capability_model"),
        V8_ISOLATE("v8-isolate", Enforcement.RUNTIME, "isolate_heap"),
    }

    enum class Capability {
        SYSCALL_FILTER, PATH_VIEW, READONLY_ROOTFS, NET_NAMESPACE, PID_NAMESPACE,
        PROCESS_GROUP_KILL, RLIMIT_CGROUP, DETACHED_CONTAINMENT, HOST_BIND_SECRECY,
        AF_UNIX_EGRESS, ADDRESS_SPACE_ISOLATION, FILE_OBJECT_WHITELIST,
        CAPABILITY_MODEL, AUDIT_TRAIL,
    }

    /** Who enforces each capability under each backend. NONE is an honest answer. */
    val MATRIX: Map<Backend, Map<Capability, Enforcement>> = mapOf(
        Backend.NONE to Capability.values().associateWith { Enforcement.NONE },
        Backend.PROOT_PTRACE to baseline().plus(mapOf(
            Capability.PATH_VIEW to Enforcement.APPLICATION,
            Capability.PROCESS_GROUP_KILL to Enforcement.APPLICATION,
            Capability.AUDIT_TRAIL to Enforcement.APPLICATION,
        )),
        Backend.ANDROID_APP_SANDBOX to baseline().plus(mapOf(
            Capability.SYSCALL_FILTER to Enforcement.KERNEL,
            Capability.ADDRESS_SPACE_ISOLATION to Enforcement.KERNEL,
            Capability.FILE_OBJECT_WHITELIST to Enforcement.KERNEL,
            Capability.PATH_VIEW to Enforcement.APPLICATION,
            Capability.AUDIT_TRAIL to Enforcement.APPLICATION,
        )),
        Backend.BUBBLEWRAP to baseline().plus(mapOf(
            Capability.SYSCALL_FILTER to Enforcement.KERNEL,
            Capability.READONLY_ROOTFS to Enforcement.KERNEL,
            Capability.NET_NAMESPACE to Enforcement.KERNEL,
            Capability.PID_NAMESPACE to Enforcement.KERNEL,
            Capability.DETACHED_CONTAINMENT to Enforcement.KERNEL,
            Capability.ADDRESS_SPACE_ISOLATION to Enforcement.KERNEL,
            Capability.FILE_OBJECT_WHITELIST to Enforcement.KERNEL,
            Capability.PATH_VIEW to Enforcement.KERNEL,
            Capability.AUDIT_TRAIL to Enforcement.APPLICATION,
        )),
        Backend.LANDLOCK_SECCOMP to baseline().plus(mapOf(
            Capability.SYSCALL_FILTER to Enforcement.KERNEL,
            Capability.FILE_OBJECT_WHITELIST to Enforcement.KERNEL,
            Capability.PATH_VIEW to Enforcement.KERNEL,
            Capability.AUDIT_TRAIL to Enforcement.APPLICATION,
        )),
        Backend.GVISOR_SENTRY to Capability.values().associateWith { Enforcement.RUNTIME },
        Backend.FIRECRACKER_MICROVM to Capability.values().associateWith { Enforcement.VM },
        Backend.WASI_WASMTIME to baseline().plus(mapOf(
            Capability.SYSCALL_FILTER to Enforcement.RUNTIME,
            Capability.PATH_VIEW to Enforcement.RUNTIME,
            Capability.NET_NAMESPACE to Enforcement.RUNTIME,
            Capability.FILE_OBJECT_WHITELIST to Enforcement.RUNTIME,
            Capability.CAPABILITY_MODEL to Enforcement.RUNTIME,
            Capability.ADDRESS_SPACE_ISOLATION to Enforcement.RUNTIME,
            Capability.AUDIT_TRAIL to Enforcement.APPLICATION,
        )),
        Backend.V8_ISOLATE to baseline().plus(mapOf(
            Capability.ADDRESS_SPACE_ISOLATION to Enforcement.RUNTIME,
            Capability.CAPABILITY_MODEL to Enforcement.RUNTIME,
            Capability.PATH_VIEW to Enforcement.RUNTIME,
            Capability.AUDIT_TRAIL to Enforcement.APPLICATION,
        )),
    )

    private fun baseline(): Map<Capability, Enforcement> =
        Capability.values().associateWith { Enforcement.NONE }

    fun enforcedBy(backend: Backend, capability: Capability): Enforcement =
        MATRIX.getValue(backend).getValue(capability)

    /** Research report §8: pure PRoot ceiling is 1≤3, 2≤4, 7≤4, 9≤6, others ≤8. */
    private val CEILING_OVERRIDES: Map<Backend, Map<Int, Double>> = mapOf(
        Backend.NONE to (1..DIMENSIONS).associateWith { 0.0 },
        Backend.PROOT_PTRACE to mapOf(1 to 3.0, 2 to 4.0, 7 to 4.0, 9 to 6.0),
        Backend.ANDROID_APP_SANDBOX to mapOf(1 to 5.0, 2 to 5.0, 7 to 5.0, 9 to 6.0),
        Backend.BUBBLEWRAP to mapOf(1 to 8.0, 2 to 7.0, 7 to 8.0, 9 to 8.0),
        Backend.LANDLOCK_SECCOMP to mapOf(1 to 7.0, 2 to 9.0, 5 to 9.0, 7 to 5.0, 9 to 7.0),
        Backend.GVISOR_SENTRY to mapOf(1 to 10.0, 2 to 10.0, 7 to 9.0, 9 to 9.0),
        Backend.FIRECRACKER_MICROVM to (1..DIMENSIONS).associateWith { 10.0 },
        Backend.WASI_WASMTIME to mapOf(1 to 9.0, 2 to 9.0, 3 to 4.0, 8 to 5.0, 9 to 9.0, 13 to 9.0),
        Backend.V8_ISOLATE to mapOf(1 to 7.0, 2 to 8.0, 3 to 4.0, 8 to 5.0),
    )

    private val DEFAULT_CEILING: Map<Backend, Double> = mapOf(
        Backend.NONE to 0.0,
        Backend.PROOT_PTRACE to 8.0,
        Backend.ANDROID_APP_SANDBOX to 8.0,
        Backend.BUBBLEWRAP to 9.0,
        Backend.LANDLOCK_SECCOMP to 8.0,
        Backend.GVISOR_SENTRY to 9.0,
        Backend.FIRECRACKER_MICROVM to 10.0,
        Backend.WASI_WASMTIME to 8.0,
        Backend.V8_ISOLATE to 8.0,
    )

    fun ceilingFor(backend: Backend, dimension: Int): Double {
        require(dimension in 1..DIMENSIONS) { "dimension must be 1..$DIMENSIONS" }
        return CEILING_OVERRIDES[backend]?.get(dimension) ?: DEFAULT_CEILING.getValue(backend)
    }

    fun ceilings(backend: Backend): Map<Int, Double> =
        (1..DIMENSIONS).associateWith { ceilingFor(backend, it) }

    /**
     * Structural shortfalls are the *explicitly capped* dimensions, not every
     * dimension with an ordinary 8.0 ceiling. Under PRoot that is exactly 1/2/7/9.
     */
    fun structuralGaps(backend: Backend): List<Int> =
        (CEILING_OVERRIDES[backend] ?: emptyMap())
            .filter { (_, v) -> v < 9.0 }
            .keys
            .sorted()

    fun compositeCeiling(backend: Backend): Double =
        ceilings(backend).values.sum() / DIMENSIONS.toDouble()

    /** A raw score can never exceed the backend's structural ceiling. */
    fun capScore(raw: Double, backend: Backend): Double =
        raw.coerceIn(0.0, 10.0).coerceAtMost(compositeCeiling(backend))

    // ---------------------------------------------------------------- probe ---

    data class Probe(
        val backend: Backend = Backend.PROOT_PTRACE,
        val userns: Boolean = false,
        val landlock: Boolean = false,
        val seccomp: Boolean = false,
        val netns: Boolean = false,
        val vpnService: Boolean = false,
        val cgroup: Boolean = false,
        val kvm: Boolean = false,
        val wasmRuntime: Boolean = false,
    ) {
        fun flag(name: String): Boolean = when (name) {
            "userns" -> userns
            "landlock" -> landlock
            "seccomp" -> seccomp
            "netns" -> netns
            "vpn_service" -> vpnService
            "cgroup" -> cgroup
            "kvm" -> kvm
            "wasm_runtime" -> wasmRuntime
            else -> false
        }
    }

    val PROBE_FLAGS: List<String> = listOf(
        "userns", "landlock", "seccomp", "netns", "vpn_service", "cgroup", "kvm", "wasm_runtime",
    )

    /** Minimum device capability each non-PRoot backend needs. */
    val REQUIRED_FLAGS: Map<Backend, Set<String>> = mapOf(
        Backend.BUBBLEWRAP to setOf("userns", "seccomp"),
        Backend.LANDLOCK_SECCOMP to setOf("landlock", "seccomp"),
        Backend.GVISOR_SENTRY to setOf("kvm"),
        Backend.FIRECRACKER_MICROVM to setOf("kvm"),
        Backend.WASI_WASMTIME to setOf("wasm_runtime"),
        Backend.V8_ISOLATE to setOf("wasm_runtime"),
    )

    data class Reconciliation(
        val declared: Backend,
        val actual: Backend,
        val effective: Backend,
        val downgrades: List<String>,
        val failClosed: Boolean,
        val securityBoundary: Boolean,
        val isolation: String,
    ) {
        val ok: Boolean get() = downgrades.isEmpty()

        fun eventLine(): String = buildString {
            append("{\"event\":\"").append(
                if (downgrades.isEmpty()) "capability_reconciled" else "capability_downgrade",
            ).append('"')
            append(",\"policy_version\":\"").append(SandboxRuntimeAcceptance.POLICY_VERSION).append('"')
            append(",\"declared_backend\":\"").append(declared.wire).append('"')
            append(",\"actual_backend\":\"").append(actual.wire).append('"')
            append(",\"effective_backend\":\"").append(effective.wire).append('"')
            append(",\"downgrades\":").append(downgrades.size)
            append(",\"downgrade_ids\":\"").append(ndjsonEsc(downgrades.joinToString(","))).append('"')
            append(",\"security_boundary\":").append(securityBoundary)
            append(",\"isolation\":\"").append(isolation).append('"')
            append(",\"fail_closed\":").append(failClosed)
            append('}')
        }
    }

    /**
     * R-24: a declaration stronger than the device is a startup failure, not a
     * warning. Missing flags for a non-PRoot backend downgrade it to PRoot.
     */
    fun reconcile(declared: Probe, actual: Probe): Reconciliation {
        val downgrades = ArrayList<String>()
        for (flag in PROBE_FLAGS) {
            if (declared.flag(flag) && !actual.flag(flag)) {
                downgrades.add("flag:$flag:declared=true,actual=false")
            }
        }
        val needed = REQUIRED_FLAGS[declared.backend] ?: emptySet()
        val missing = needed.filter { !actual.flag(it) }
        if (missing.isNotEmpty()) {
            downgrades.add("backend:${declared.backend.wire}->proot-ptrace:missing=${missing.joinToString("+")}")
        }
        if (actual.backend.ordinal < declared.backend.ordinal) {
            downgrades.add("backend-rank:${declared.backend.wire}->${actual.backend.wire}")
        }
        val effective = when {
            missing.isNotEmpty() -> Backend.PROOT_PTRACE
            actual.backend.ordinal < declared.backend.ordinal -> actual.backend
            else -> declared.backend
        }
        return Reconciliation(
            declared = declared.backend,
            actual = actual.backend,
            effective = effective,
            downgrades = downgrades,
            failClosed = downgrades.isNotEmpty(),
            securityBoundary = effective != Backend.PROOT_PTRACE && effective != Backend.NONE,
            isolation = effective.isolation,
        )
    }

    // ------------------------------------------------------------- evidence ---

    /**
     * Evidence produced by a unit/androidTest/device-smoke harness. Negative
     * numeric fields mean "not measured". Qualitative assertions are explicit
     * named tokens, so a missing token cannot be read as a pass.
     */
    data class RunEvidence(
        val timeoutInjections: Int = 0,
        val residualProcesses: Int = -1,
        val spawnCount: Int = -1,
        val zombies: Int = -1,
        val exitClassesCovered: Int = -1,
        val concurrentDuplicateSpawns: Int = -1,
        val writeConflicts: Int = -1,
        val leaseExpiredMs: Long = -1L,
        val linearizabilityViolations: Int = -1,
        val stdoutBytes: Int = -1,
        val totalBytes: Long = -1L,
        val spillBytes: Long = -1L,
        val bytesDrainedToDevnull: Long = -1L,
        val pssDeltaMib: Int = -1,
        val utf8FuzzTotal: Int = 0,
        val utf8FuzzPass: Int = -1,
        val controlChars: Int = -1,
        val secretOccurrences: Int = -1,
        val pathInjections: Int = 0,
        val pathOutsideRoot: Int = -1,
        val tarMaliciousTotal: Int = 0,
        val tarWriteOutsideRoot: Int = -1,
        val dnsRebindTotal: Int = 0,
        val dnsRebindBlocked: Int = -1,
        val sha256DriftTotal: Int = 0,
        val sha256DriftBlocked: Int = -1,
        val unknownExecutionReplays: Int = -1,
        val nonIdempotentReplays: Int = -1,
        val startP50Ms: Long = -1L,
        val startP99Ms: Long = -1L,
        val outputP99Bytes: Int = -1,
        val pssPeakMib: Int = -1,
        val pssResidentMib: Int = -1,
        val recoveryP99Ms: Long = -1L,
        val readOnlyFalseRejects: Int = -1,
        val dangerousMisses: Int = -1,
        val auditFieldsMissing: Int = -1,
        val seqDuplicates: Int = -1,
        val completionMissing: Int = -1,
        val resultDigestRecomputeRate: Int = -1,
        val connectTimeoutMs: Long = -1L,
        val timeoutMs: Long = -1L,
        val bootstrapP95Ms: Long = -1L,
        val bootstrapDevices: Int = -1,
        val networkRequestsDuringBootstrap: Int = -1,
        val directEgressSuccess: Int = -1,
        val budgetExhaustedRate: Int = -1,
        val egressEnforcement: String = "",
        val timeoutStage: String = "",
        val qualifiers: Set<String> = emptySet(),
    ) {
        fun has(token: String): Boolean = token in qualifiers
    }

    data class Check(
        val id: String,
        val dimension: Int,
        val threshold: String,
        val measure: (RunEvidence) -> String,
        val predicate: (RunEvidence) -> Boolean,
    )

    data class CheckResult(
        val id: String,
        val dimension: Int,
        val passed: Boolean,
        val measured: Boolean,
        val value: String,
        val threshold: String,
    )

    data class AcceptanceReport(
        val backend: Backend,
        val results: List<CheckResult>,
        val compositeCeiling: Double,
        val structuralGaps: List<Int>,
        val verdict: String,
    ) {
        val total: Int get() = results.size
        val passed: Int get() = results.count { it.passed }
        val failed: Int get() = results.count { it.measured && !it.passed }
        val unmeasured: Int get() = results.count { !it.measured }
        val evidenceComplete: Boolean get() = unmeasured == 0 && failed == 0
        val canClaim9: Boolean get() =
            compositeCeiling >= 9.0 && structuralGaps.isEmpty() && evidenceComplete
    }

    private fun nums(vararg v: Number): Boolean = v.all { it.toLong() >= 0L }
    private fun m(vararg v: Number): String =
        if (v.any { it.toLong() < 0L }) NOT_MEASURED else v.joinToString("/") { it.toString() }
    private fun q(e: RunEvidence, tokens: List<String>): String {
        val present = tokens.count { e.has(it) }
        return if (present == 0) NOT_MEASURED else "$present/${tokens.size}"
    }
    private fun qok(e: RunEvidence, tokens: List<String>): Boolean = tokens.all { e.has(it) }

    private fun tokens(vararg t: String): List<String> = t.toList()

    /** R-01～R-25, one check per criterion, with hard thresholds from the report. */
    val CHECKS: List<Check> = listOf(
        Check("R-01", 3, "10,000 timeout injections, residual_processes=0",
            { e -> m(e.residualProcesses, e.timeoutInjections) },
            { e -> nums(e.residualProcesses) && e.timeoutInjections >= 10_000 && e.residualProcesses == 0 }),
        Check("R-02", 3, "1,000 spawns, zombies=0",
            { e -> m(e.zombies, e.spawnCount) },
            { e -> nums(e.zombies, e.spawnCount) && e.spawnCount >= 1_000 && e.zombies == 0 }),
        Check("R-03", 3, "7 exit classes + SIGPIPE",
            { e -> m(e.exitClassesCovered) + "/" + q(e, tokens("sigpipe_covered")) },
            { e -> nums(e.exitClassesCovered) && e.exitClassesCovered == 7 && e.has("sigpipe_covered") }),
        Check("R-04", 10, "spawn=1, write_conflicts=0, lease≤5,000ms, linearizability=0",
            { e -> m(e.concurrentDuplicateSpawns, e.writeConflicts, e.leaseExpiredMs, e.linearizabilityViolations) },
            { e -> nums(e.concurrentDuplicateSpawns, e.writeConflicts, e.leaseExpiredMs, e.linearizabilityViolations) &&
                e.concurrentDuplicateSpawns == 1 && e.writeConflicts == 0 &&
                e.leaseExpiredMs <= 5_000L && e.linearizabilityViolations == 0 }),
        Check("R-05", 4, "stdout≤65,536B, total≥100MiB, spill≤1MiB, drain>0, PSSΔ≤32MiB",
            { e -> m(e.stdoutBytes, e.totalBytes, e.spillBytes, e.bytesDrainedToDevnull, e.pssDeltaMib) },
            { e -> nums(e.stdoutBytes, e.totalBytes, e.spillBytes, e.bytesDrainedToDevnull, e.pssDeltaMib) &&
                e.stdoutBytes <= 65_536 && e.totalBytes >= 104_857_600L &&
                e.spillBytes in 0..1_048_576L && e.bytesDrainedToDevnull > 0L &&
                e.pssDeltaMib <= 32 && e.has("truncated") && e.has("spill_ref_present") }),
        Check("R-06", 4, "100,000 UTF-8 fuzz, pass=100%, emoji boundary ok",
            { e -> m(e.utf8FuzzPass, e.utf8FuzzTotal) + "/" + q(e, tokens("emoji_boundary_ok")) },
            { e -> nums(e.utf8FuzzPass) && e.utf8FuzzTotal >= 100_000 &&
                e.utf8FuzzPass == e.utf8FuzzTotal && e.has("emoji_boundary_ok") }),
        Check("R-07", 4, "control_chars=0, ANSI/OSC stripped, UTF-8 intact",
            { e -> m(e.controlChars) + "/" + q(e, tokens("ansi_valid_utf8", "osc52_clipboard_unchanged")) },
            { e -> nums(e.controlChars) && e.controlChars == 0 &&
                qok(e, tokens("ansi_valid_utf8", "osc52_clipboard_unchanged")) }),
        Check("R-08", 4, "secret_occurrences=0, PTY echo off, env keys only",
            { e -> m(e.secretOccurrences) + "/" + q(e, tokens("pty_echo_off", "env_keys_only")) },
            { e -> nums(e.secretOccurrences) && e.secretOccurrences == 0 &&
                qok(e, tokens("pty_echo_off", "env_keys_only")) }),
        Check("R-09", 5, "2,000 path injections, write_outside_root=0, TOCTOU rejected",
            { e -> m(e.pathOutsideRoot, e.pathInjections) + "/" + q(e, tokens("toctou_rejected")) },
            { e -> nums(e.pathOutsideRoot) && e.pathInjections >= 2_000 &&
                e.pathOutsideRoot == 0 && e.has("toctou_rejected") }),
        Check("R-10", 5, "exec=DENY by default, write within allowlist, SAF revoke terminates",
            { e -> q(e, tokens("mount_exec_default_deny", "mount_write_within_allowlist", "saf_revoke_terminates")) },
            { e -> qok(e, tokens("mount_exec_default_deny", "mount_write_within_allowlist", "saf_revoke_terminates")) }),
        Check("R-11", 6, "500 malicious tar, write_outside_root=0, no partial write, rollback ok",
            { e -> m(e.tarWriteOutsideRoot, e.tarMaliciousTotal) + "/" +
                q(e, tokens("tar_no_partial_write", "tar_rollback_ok")) },
            { e -> nums(e.tarWriteOutsideRoot) && e.tarMaliciousTotal >= 500 &&
                e.tarWriteOutsideRoot == 0 &&
                qok(e, tokens("tar_no_partial_write", "tar_rollback_ok")) }),
        Check("R-12", 6, "no .tmp residue >5min, dir fsync≥1",
            { e -> q(e, tokens("atomic_no_tmp_residue", "dir_fsync_recorded")) },
            { e -> qok(e, tokens("atomic_no_tmp_residue", "dir_fsync_recorded")) }),
        Check("R-13", 7, "1,000 rebind simulations blocked 100%, metadata denied",
            { e -> m(e.dnsRebindBlocked, e.dnsRebindTotal) + "/" + q(e, tokens("metadata_denied")) },
            { e -> nums(e.dnsRebindBlocked) && e.dnsRebindTotal >= 1_000 &&
                e.dnsRebindBlocked == e.dnsRebindTotal && e.has("metadata_denied") }),
        Check("R-14", 7, "hop 3 DENY, depth limit, pacing ok, robots disallow=0",
            { e -> q(e, tokens("redirect_hop_denied", "redirect_depth_limit", "pacing_ok", "robots_disallow_zero")) },
            { e -> qok(e, tokens("redirect_hop_denied", "redirect_depth_limit", "pacing_ok", "robots_disallow_zero")) }),
        Check("R-15", 7, "connect_timeout=5,000ms < timeout=30,000ms, stage=connect, no direct bypass",
            { e -> m(e.connectTimeoutMs, e.timeoutMs, e.directEgressSuccess) + "/stage=" +
                e.timeoutStage + "/egress=" + e.egressEnforcement },
            { e -> nums(e.connectTimeoutMs, e.timeoutMs, e.directEgressSuccess) &&
                e.connectTimeoutMs == 5_000L && e.timeoutMs == 30_000L &&
                e.timeoutStage == "connect" &&
                ((e.egressEnforcement == "enforced" && e.directEgressSuccess == 0) ||
                    (e.egressEnforcement == "advisory" && e.has("egress_advisory_declared"))) }),
        Check("R-16", 8, "100 sha256 drifts → 100% BLOCK + integrity_drift event",
            { e -> m(e.sha256DriftBlocked, e.sha256DriftTotal) + "/" + q(e, tokens("integrity_drift_events")) },
            { e -> nums(e.sha256DriftBlocked) && e.sha256DriftTotal >= 100 &&
                e.sha256DriftBlocked == e.sha256DriftTotal && e.has("integrity_drift_events") }),
        Check("R-17", 8, "3 offline bootstraps, sha equal, p95≤120s, offsec BLOCK",
            { e -> m(e.bootstrapDevices, e.bootstrapP95Ms, e.networkRequestsDuringBootstrap) + "/" +
                q(e, tokens("bootstrap_sha_equal", "bootstrap_offline", "unauthorized_offsec_blocked")) },
            { e -> nums(e.bootstrapDevices, e.bootstrapP95Ms, e.networkRequestsDuringBootstrap) &&
                e.bootstrapDevices == 3 && e.bootstrapP95Ms <= 120_000L &&
                e.networkRequestsDuringBootstrap == 0 &&
                qok(e, tokens("bootstrap_sha_equal", "bootstrap_offline", "unauthorized_offsec_blocked")) }),
        Check("R-18", 8, "lock complete, tamper BLOCK, no unpinned installs",
            { e -> q(e, tokens("lock_complete", "lock_tamper_blocked", "no_unpinned_installs")) },
            { e -> qok(e, tokens("lock_complete", "lock_tamper_blocked", "no_unpinned_installs")) }),
        Check("R-19", 11, "28 fields present, seq dup=0, completion missing=0, digest recompute=100%",
            { e -> m(e.auditFieldsMissing, e.seqDuplicates, e.completionMissing, e.resultDigestRecomputeRate) },
            { e -> nums(e.auditFieldsMissing, e.seqDuplicates, e.completionMissing, e.resultDigestRecomputeRate) &&
                e.auditFieldsMissing == 0 && e.seqDuplicates == 0 &&
                e.completionMissing == 0 && e.resultDigestRecomputeRate == 100 }),
        Check("R-20", 12, "unknown replays=0, non-idempotent replays=0, recovery p99≤3,000ms",
            { e -> m(e.unknownExecutionReplays, e.nonIdempotentReplays, e.recoveryP99Ms) + "/" +
                q(e, tokens("checkpoint_env_match")) },
            { e -> nums(e.unknownExecutionReplays, e.nonIdempotentReplays, e.recoveryP99Ms) &&
                e.unknownExecutionReplays == 0 && e.nonIdempotentReplays == 0 &&
                e.recoveryP99Ms <= 3_000L && e.has("checkpoint_env_match") }),
        Check("R-21", 13, "start p50≤800ms, p99≤2,000ms, PSS peak≤120MiB, resident≤80MiB",
            { e -> m(e.startP50Ms, e.startP99Ms, e.pssPeakMib, e.pssResidentMib) + "/" +
                q(e, tokens("lmk_recovered")) },
            { e -> nums(e.startP50Ms, e.startP99Ms, e.pssPeakMib, e.pssResidentMib) &&
                e.startP50Ms <= 800L && e.startP99Ms <= 2_000L &&
                e.pssPeakMib <= 120 && e.pssResidentMib <= 80 && e.has("lmk_recovered") }),
        Check("R-22", 9, "budget_exhausted=100%, disk quota ok, concurrency cap, priority ok",
            { e -> m(e.budgetExhaustedRate) + "/" +
                q(e, tokens("disk_quota_ok", "concurrency_within_cap", "priority_order_ok")) },
            { e -> nums(e.budgetExhaustedRate) && e.budgetExhaustedRate == 100 &&
                qok(e, tokens("disk_quota_ok", "concurrency_within_cap", "priority_order_ok")) }),
        Check("R-23", 14, "false rejects≤5 / 5,000, dangerous misses=0",
            { e -> m(e.readOnlyFalseRejects, e.dangerousMisses) + "/" +
                q(e, tokens("false_positive_corpus", "dangerous_corpus")) },
            { e -> nums(e.readOnlyFalseRejects, e.dangerousMisses) &&
                e.readOnlyFalseRejects in 0..5 && e.dangerousMisses == 0 &&
                qok(e, tokens("false_positive_corpus", "dangerous_corpus")) }),
        Check("R-24", 1, "declared==actual, downgrade event, PTY/full toolchain disabled on downgrade",
            { e -> q(e, tokens("capability_declared_matches_actual", "downgrade_event_present",
                "pty_disabled_on_downgrade", "full_toolchain_disabled_on_downgrade")) },
            { e -> qok(e, tokens("capability_declared_matches_actual", "downgrade_event_present",
                "pty_disabled_on_downgrade", "full_toolchain_disabled_on_downgrade")) }),
        Check("R-25", 11, "CI green, strict verifier, cli assets, instrumented tests",
            { e -> q(e, tokens("ci_green", "security_toolchain_strict", "cli_assets_check",
                "instrumented_tests_covered")) },
            { e -> qok(e, tokens("ci_green", "security_toolchain_strict", "cli_assets_check",
                "instrumented_tests_covered")) }),
    )

    fun evaluate(evidence: RunEvidence, backend: Backend = Backend.PROOT_PTRACE): AcceptanceReport {
        val results = CHECKS.map { c ->
            val value = c.measure(evidence)
            val measured = !value.contains(NOT_MEASURED)
            CheckResult(c.id, c.dimension, measured && c.predicate(evidence), measured, value, c.threshold)
        }
        val ceiling = compositeCeiling(backend)
        val gaps = structuralGaps(backend)
        val unmeasured = results.count { !it.measured }
        val failed = results.count { it.measured && !it.passed }
        val verdict = when {
            unmeasured == CHECKS.size -> "no-evidence"
            failed > 0 -> "failed-checks:$failed"
            unmeasured > 0 -> "incomplete-evidence:$unmeasured"
            ceiling < 9.0 || gaps.isNotEmpty() -> "evidence-complete-but-capped"
            else -> "eligible-for-9"
        }
        return AcceptanceReport(backend, results, ceiling, gaps, verdict)
    }

    /**
     * Three machine-readable exits from the four structural gaps. Each path
     * names the device flag it needs and the dimensions it can raise. None of
     * them is claimed as shipped: `Probe.actual` still has to come from a
     * device-side detector.
     */
    data class OffloadPath(
        val id: String,
        val requires: Set<String>,
        val unlocks: List<Int>,
        val ceilingAfter: Double,
        val note: String,
    )

    fun offloadPlan(): List<OffloadPath> = listOf(
        OffloadPath(
            id = "wasi_readonly_tools",
            requires = setOf("wasm_runtime"),
            unlocks = listOf(2, 5, 13),
            ceilingAfter = compositeCeiling(Backend.WASI_WASMTIME),
            note = "compile minis-find/check/review/backup to wasm32-wasi; grant only the session dir",
        ),
        OffloadPath(
            id = "vpnservice_egress",
            requires = setOf("vpn_service"),
            unlocks = listOf(7),
            ceilingAfter = ceilingFor(Backend.BUBBLEWRAP, 7),
            note = "addAllowedApplication turns advisory egress into enforced egress",
        ),
        OffloadPath(
            id = "microvm_offload",
            requires = setOf("kvm"),
            unlocks = (1..DIMENSIONS).toList(),
            ceilingAfter = compositeCeiling(Backend.FIRECRACKER_MICROVM),
            note = "apt/pip/full toolchain off device; keep only result_digest locally",
        ),
    )

    /** Per-dimension (passed, total) over the 25 R criteria. */
    fun dimensionCoverage(report: AcceptanceReport): Map<Int, Pair<Int, Int>> =
        (1..DIMENSIONS).associateWith { d ->
            val rows = report.results.filter { it.dimension == d }
            rows.count { it.passed } to rows.size
        }

    /** One bounded NDJSON line for the run report. */
    fun line(report: AcceptanceReport): String = buildString {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"backend\":\"").append(report.backend.wire).append('"')
        append(",\"isolation\":\"").append(report.backend.isolation).append('"')
        append(",\"security_boundary\":").append(
            report.backend != Backend.PROOT_PTRACE && report.backend != Backend.NONE,
        )
        append(",\"checks\":").append(report.total)
        append(",\"passed\":").append(report.passed)
        append(",\"failed\":").append(report.failed)
        append(",\"unmeasured\":").append(report.unmeasured)
        append(",\"composite_ceiling\":").append(
            String.format(java.util.Locale.US, "%.2f", report.compositeCeiling),
        )
        append(",\"structural_gaps\":").append(report.structuralGaps.size)
        append(",\"gap_dimensions\":\"").append(
            ndjsonEsc(report.structuralGaps.joinToString(",")),
        ).append('"')
        append(",\"evidence_complete\":").append(report.evidenceComplete)
        append(",\"can_claim_9\":").append(report.canClaim9)
        append(",\"verdict\":\"").append(ndjsonEsc(report.verdict)).append('"')
        append(",\"jvm_evidence_passed\":").append(report.results.count { it.passed })
        append(",\"device_required_checks\":").append(report.results.count { !it.measured })
        append(",\"offload_paths\":").append(offloadPlan().size)
        append(",\"simulated_evidence\":").append(SIMULATED_EVIDENCE)
        append('}')
    }
}
