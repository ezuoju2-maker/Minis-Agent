package com.openminis.app.sandbox

/**
 * Three-way evidence ledger for the sandbox runtime.
 *
 * Board 05 full rewalk found two related problems in the shipped scorecard:
 *
 *  1. `SandboxRuntimeAcceptance.RunEvidence` uses `-1` as the sentinel for
 *     "not measured". `m()` then decides `measured` by checking `< 0`. A real
 *     measurement that happens to be -1 is indistinguishable from "no device",
 *     and a JVM harness value is silently promoted to `measured` even though
 *     it is a SIMULATED result, not a DEVICE result.
 *  2. `SandboxRuntimeAcceptance.SIMULATED_EVIDENCE` and
 *     `SandboxRuntimeEvidence.SIMULATED` are single booleans that conflate two
 *     orthogonal axes: where the number came from (evidence class) and where
 *     it ran (runtime class). That is the root of the old
 *     `simulated:true` / `simulated_evidence:false` contradiction.
 *
 * This ledger makes both axes explicit and keeps them separate. Every `-1`
 * becomes `value = null` + `evidenceClass = DECLARED` + `reason = NO_DEVICE`;
 * every non-negative harness value becomes `SIMULATED` (pure JVM), never
 * `MEASURED`. `MEASURED` requires a real device fingerprint. Invariants are
 * returned as a list of violations so a test can fail on them.
 *
 * Pure JVM, deterministic, no Android and no org.json.
 */
object RuntimeEvidenceLedger {

    const val TAG = "runtime-evidence"
    const val POLICY_VERSION = "board05-5"
    const val NO_DEVICE = "NO_DEVICE"
    const val MINUS_ONE_SENTINEL_REMOVED = true

    enum class EvidenceClass { MEASURED, DECLARED, SIMULATED }
    enum class RuntimeClass { DEVICE, EMULATOR, JVM }

    data class Field(
        val name: String,
        /** null means "not measured"; the `-1` sentinel is gone. */
        val value: Long?,
        val evidenceClass: EvidenceClass,
        val runtimeClass: RuntimeClass,
        val unit: String = "",
        val deviceFingerprint: String? = null,
        val reason: String = "",
    ) {
        val measured: Boolean get() = evidenceClass == EvidenceClass.MEASURED
        val missing: Boolean get() = value == null
    }

    data class Report(
        val fields: List<Field>,
        val measured: Int,
        val declared: Int,
        val simulated: Int,
        val noDevice: Int,
        val runtimeClass: RuntimeClass,
        val fingerprintPresent: Boolean,
        val violations: List<String>,
    ) {
        val total: Int get() = fields.size
        val clean: Boolean get() = violations.isEmpty()
    }

    /**
     * Project one RunEvidence into explicit fields. `runtimeClass` describes
     * where the harness ran; this build is JVM-only, so every non-negative
     * value is SIMULATED and MEASURED stays at zero until a real device run is
     * supplied by the caller.
     */
    fun fromRunEvidence(
        e: SandboxRuntimeAcceptance.RunEvidence,
        runtimeClass: RuntimeClass = RuntimeClass.JVM,
        deviceFingerprint: String? = null,
    ): List<Field> {
        val raw: List<Pair<String, Number>> = listOf(
            "timeout_injections" to e.timeoutInjections,
            "residual_processes" to e.residualProcesses,
            "spawn_count" to e.spawnCount,
            "zombies" to e.zombies,
            "exit_classes_covered" to e.exitClassesCovered,
            "concurrent_duplicate_spawns" to e.concurrentDuplicateSpawns,
            "write_conflicts" to e.writeConflicts,
            "lease_expired_ms" to e.leaseExpiredMs,
            "linearizability_violations" to e.linearizabilityViolations,
            "stdout_bytes" to e.stdoutBytes,
            "total_bytes" to e.totalBytes,
            "spill_bytes" to e.spillBytes,
            "bytes_drained_to_devnull" to e.bytesDrainedToDevnull,
            "pss_delta_mib" to e.pssDeltaMib,
            "utf8_fuzz_total" to e.utf8FuzzTotal,
            "utf8_fuzz_pass" to e.utf8FuzzPass,
            "control_chars" to e.controlChars,
            "secret_occurrences" to e.secretOccurrences,
            "path_injections" to e.pathInjections,
            "path_outside_root" to e.pathOutsideRoot,
            "tar_malicious_total" to e.tarMaliciousTotal,
            "tar_write_outside_root" to e.tarWriteOutsideRoot,
            "dns_rebind_total" to e.dnsRebindTotal,
            "dns_rebind_blocked" to e.dnsRebindBlocked,
            "sha256_drift_total" to e.sha256DriftTotal,
            "sha256_drift_blocked" to e.sha256DriftBlocked,
            "unknown_execution_replays" to e.unknownExecutionReplays,
            "non_idempotent_replays" to e.nonIdempotentReplays,
            "start_p50_ms" to e.startP50Ms,
            "start_p99_ms" to e.startP99Ms,
            "output_p99_bytes" to e.outputP99Bytes,
            "pss_peak_mib" to e.pssPeakMib,
            "pss_resident_mib" to e.pssResidentMib,
            "recovery_p99_ms" to e.recoveryP99Ms,
            "read_only_false_rejects" to e.readOnlyFalseRejects,
            "dangerous_misses" to e.dangerousMisses,
            "audit_fields_missing" to e.auditFieldsMissing,
            "seq_duplicates" to e.seqDuplicates,
            "completion_missing" to e.completionMissing,
            "result_digest_recompute_rate" to e.resultDigestRecomputeRate,
            "connect_timeout_ms" to e.connectTimeoutMs,
            "timeout_ms" to e.timeoutMs,
            "bootstrap_p95_ms" to e.bootstrapP95Ms,
            "bootstrap_devices" to e.bootstrapDevices,
            "network_requests_during_bootstrap" to e.networkRequestsDuringBootstrap,
            "direct_egress_success" to e.directEgressSuccess,
            "budget_exhausted_rate" to e.budgetExhaustedRate,
        )
        return raw.map { (name, v) -> field(name, v.toLong(), runtimeClass, deviceFingerprint) }
    }

    private fun field(
        name: String,
        raw: Long,
        runtimeClass: RuntimeClass,
        fingerprint: String?,
    ): Field = if (raw < 0L) {
        Field(
            name = name,
            value = null,
            evidenceClass = EvidenceClass.DECLARED,
            runtimeClass = runtimeClass,
            deviceFingerprint = fingerprint,
            reason = NO_DEVICE,
        )
    } else {
        Field(
            name = name,
            value = raw,
            // A pure-JVM harness number is SIMULATED, not MEASURED. Only a real
            // device run may produce MEASURED, and that requires a fingerprint.
            evidenceClass = if (runtimeClass == RuntimeClass.DEVICE && fingerprint != null) {
                EvidenceClass.MEASURED
            } else {
                EvidenceClass.SIMULATED
            },
            runtimeClass = runtimeClass,
            deviceFingerprint = fingerprint,
        )
    }

    /** Make one explicit MEASURED field; used by real-device callers and tests. */
    fun measured(
        name: String,
        value: Long,
        deviceFingerprint: String,
        unit: String = "",
    ): Field = Field(
        name = name,
        value = value,
        evidenceClass = EvidenceClass.MEASURED,
        runtimeClass = RuntimeClass.DEVICE,
        unit = unit,
        deviceFingerprint = deviceFingerprint,
    )

    /**
     * Five invariants. Each one is a real defect if violated; returning a list
     * (instead of throwing) lets a mutation test assert that a broken field is
     * actually detected rather than silently accepted.
     */
    fun invariants(fields: List<Field>): List<String> = buildList {
        for (f in fields) {
            if (f.measured && f.deviceFingerprint.isNullOrBlank()) {
                add("MEASURED_WITHOUT_FINGERPRINT:${f.name}")
            }
            if (f.runtimeClass == RuntimeClass.DEVICE && f.deviceFingerprint.isNullOrBlank()) {
                add("DEVICE_WITHOUT_FINGERPRINT:${f.name}")
            }
            if (f.evidenceClass == EvidenceClass.SIMULATED &&
                f.runtimeClass == RuntimeClass.DEVICE
            ) {
                add("SIMULATED_ON_DEVICE:${f.name}")
            }
            if (f.value == null && f.evidenceClass == EvidenceClass.MEASURED) {
                add("NULL_MEASURED:${f.name}")
            }
            if (f.reason == NO_DEVICE && (f.value != null || f.runtimeClass == RuntimeClass.DEVICE)) {
                add("NO_DEVICE_INCONSISTENT:${f.name}")
            }
        }
    }

    fun report(fields: List<Field>, runtimeClass: RuntimeClass = RuntimeClass.JVM): Report = Report(
        fields = fields,
        measured = fields.count { it.evidenceClass == EvidenceClass.MEASURED },
        declared = fields.count { it.evidenceClass == EvidenceClass.DECLARED },
        simulated = fields.count { it.evidenceClass == EvidenceClass.SIMULATED },
        noDevice = fields.count { it.reason == NO_DEVICE },
        runtimeClass = runtimeClass,
        fingerprintPresent = fields.any { !it.deviceFingerprint.isNullOrBlank() },
        violations = invariants(fields),
    )

    /** Startup line: three-way counts, no field values, no device identifiers. */
    fun line(runtimeClass: RuntimeClass = RuntimeClass.JVM): String {
        val r = report(fromRunEvidence(SandboxRuntimeAcceptance.RunEvidence(), runtimeClass))
        return buildString(320) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"runtime_class\":\"").append(r.runtimeClass.name.lowercase()).append('"')
            append(",\"fields\":").append(r.total)
            append(",\"measured\":").append(r.measured)
            append(",\"declared\":").append(r.declared)
            append(",\"simulated\":").append(r.simulated)
            append(",\"no_device\":").append(r.noDevice)
            append(",\"fingerprint_present\":").append(r.fingerprintPresent)
            append(",\"invariant_violations\":").append(r.violations.size)
            append(",\"minus_one_sentinel_removed\":").append(MINUS_ONE_SENTINEL_REMOVED)
            append(",\"evidence_and_runtime_class_separated\":true")
            append('}')
        }
    }
}
