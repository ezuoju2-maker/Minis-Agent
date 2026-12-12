package com.openminis.app.data.session.contract

import com.openminis.app.sandbox.RuntimeEvidenceLedger

/**
 * Three-state probe and default-off evidence (board 13 full rewalk).
 *
 * Reuses the board-07/08/09/10/11/12 probe shape and board-05 enums. The
 * facts below are the board-13 research conclusions, not measurements: no
 * vendor benchmark and no device trace enters any field.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object SessionCapabilityProbe {

    const val TAG = "session-capability-probe"
    const val POLICY_VERSION = "board13-2"
    const val NO_DEVICE = RuntimeEvidenceLedger.NO_DEVICE
    const val DISABLED_TICKS = 10_000
    const val SEED = 13009L
    const val PLATFORM_FACTS_COUNT = 6
    const val ABSENT_CAPABILITIES_COUNT = 6
    const val NOT_SUITABLE_COUNT = 8
    const val NO_DEVICE_COUNT = 4
    const val FACTS_COUNT = 24

    enum class State { AVAILABLE, DEGRADED, ABSENT }

    data class Fact(
        val key: String,
        val state: State,
        val evidenceClass: RuntimeEvidenceLedger.EvidenceClass,
        val runtimeClass: RuntimeEvidenceLedger.RuntimeClass?,
        val value: String?,
        val reason: String?,
        val defaultEnabled: Boolean,
    )

    val PLATFORM_FACTS = listOf(
        "room_v14_16_migrations_3_downgrades" to "version-14-exportSchema-true-singleton",
        "framework_owned_wal" to "setJournalMode-through-Room-builder-not-raw-PRAGMA",
        "wal_fewer_fsync" to "readers-do-not-block-writers-no-network-filesystem",
        "canonical_total_order" to "sortOrder-createdAt-id-tie-break",
        "append_only_event_log" to "monotonic-seq-replay-projection-snapshot-only-cache",
        "crdt_optimistic_replication" to "offline-edits-converge-without-central-arbitration",
    )

    /** Six gaps the shipped SessionSurfaceContract still marks ABSENT. */
    val ABSENT_CAPABILITIES = listOf(
        "explicit_wal_fsync" to "needs-framework-journal-mode-and-force-before-rename",
        "cursor_pagination" to "needs-db-generated-sequence-id-and-shared-order-by",
        "log_reconstruction_runtime_invariant" to "needs-buildRequest-exit-assertion",
        "prefix_fork_lineage_metadata" to "needs-parent-session-id-and-seed-length-columns",
        "multi_device_crdt_sync" to "needs-sync-plane-replica-identity-and-delivery-path",
        "session_retention_archive" to "needs-bounded-KEEP-TRIM-and-periodic-compaction",
    )

    val NOT_SUITABLE: List<Pair<String, String>> = listOf(
        "log_as_only_source_of_truth" to "conflicts-with-lossy-compaction-markers",
        "network_filesystem_wal" to "WAL-requires-shared-memory-on-one-host",
        "raw_pragma_journal_mode" to "framework-still-treats-DB-as-rollback-journal",
        "offset_paging_as_primary_contract" to "shifts-when-a-row-is-inserted-mid-read",
        "full_row_copy_as_fork" to "loses-ancestry-and-remaps-ids-only",
        "in_memory_ledger_as_durable_store" to "cleared-on-process-death",
        "silent_size_gate_as_invariant" to "unchecked-state-looks-like-a-checked-one",
        "on_device_crdt_convergence_claim" to "no-sync-plane-no-convergence",
    ).map { it.first to "explicitly-refused-no-stub-interface" }

    private val NO_DEVICE_KEYS = listOf(
        "android13_doze_and_process_death_replay",
        "fsync_gain_on_emmc_ufs_power_cut",
        "wal_checkpoint_truncate_reclaim_curve",
        "room_v15_migration_instrumented_test",
    )

    val facts: List<Fact> by lazy {
        val out = ArrayList<Fact>(FACTS_COUNT)
        for ((key, value) in PLATFORM_FACTS) {
            out.add(Fact(key, State.AVAILABLE,
                RuntimeEvidenceLedger.EvidenceClass.DECLARED,
                RuntimeEvidenceLedger.RuntimeClass.JVM, value, null, true))
        }
        for ((key, reason) in ABSENT_CAPABILITIES) {
            out.add(Fact(key, State.DEGRADED,
                RuntimeEvidenceLedger.EvidenceClass.DECLARED, null, null, reason, false))
        }
        for ((key, reason) in NOT_SUITABLE) {
            out.add(Fact(key, State.ABSENT,
                RuntimeEvidenceLedger.EvidenceClass.DECLARED, null, null, reason, false))
        }
        for (key in NO_DEVICE_KEYS) {
            out.add(Fact(key, State.ABSENT,
                RuntimeEvidenceLedger.EvidenceClass.DECLARED, null, null, NO_DEVICE, false))
        }
        out
    }

    fun invariants(facts: List<Fact> = SessionCapabilityProbe.facts): List<String> = buildList {
        val allowedReasons: Set<String> =
            (ABSENT_CAPABILITIES.map { it.second } + NOT_SUITABLE.map { it.second } + NO_DEVICE).toSet()
        for ((i, f) in facts.withIndex()) {
            if (f.state == State.ABSENT &&
                f.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED
            ) add("ABSENT_MARKED_MEASURED:$i:${f.key}")
            if (f.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED &&
                f.runtimeClass != RuntimeEvidenceLedger.RuntimeClass.DEVICE
            ) add("MEASURED_WITHOUT_DEVICE_CLASS:$i:${f.key}")
            if (f.runtimeClass == RuntimeEvidenceLedger.RuntimeClass.DEVICE &&
                f.value.isNullOrBlank()
            ) add("DEVICE_WITHOUT_FINGERPRINT:$i:${f.key}")
            if (f.value == "-1") add("MINUS_ONE_SENTINEL:$i:${f.key}")
            if (f.value == null && (f.reason == null || f.reason !in allowedReasons)) {
                add("NULL_WITHOUT_REASON:$i:${f.key}")
            }
            if (f.state == State.ABSENT && f.defaultEnabled) {
                add("ABSENT_BUT_DEFAULT_ENABLED:$i:${f.key}")
            }
        }
    }

    fun counts(facts: List<Fact> = SessionCapabilityProbe.facts): Triple<Int, Int, Int> = Triple(
        facts.count { it.state == State.AVAILABLE },
        facts.count { it.state == State.DEGRADED },
        facts.count { it.state == State.ABSENT },
    )

    data class DisabledReport(
        val ticks: Int,
        val netCount: Int,
        val procCount: Int,
        val tokenReadCount: Int,
        val sqlWriteCount: Int,
        val enabledControlNet: Int,
        val mutationTokenReads: Int,
    ) {
        val zeroSideEffects: Boolean get() =
            netCount == 0 && procCount == 0 && tokenReadCount == 0 && sqlWriteCount == 0
        val clean: Boolean get() =
            zeroSideEffects && enabledControlNet > 0 && mutationTokenReads > 0
    }

    fun gate(enabled: Boolean, intent: Boolean): Boolean = enabled && intent

    fun disabledState(ticks: Int = DISABLED_TICKS, seed: Long = SEED): DisabledReport {
        val rnd = java.util.Random(seed)
        var net = 0; var proc = 0; var token = 0; var sql = 0
        var enabledNet = 0; var mutationToken = 0
        repeat(ticks) {
            val wantsNet = rnd.nextInt(3) == 0
            val wantsProc = rnd.nextInt(5) == 0
            val wantsToken = rnd.nextInt(7) == 0
            val wantsSql = rnd.nextInt(11) == 0
            if (gate(false, wantsNet)) net++
            if (gate(false, wantsProc)) proc++
            if (gate(false, wantsToken)) token++
            if (gate(false, wantsSql)) sql++
            if (gate(true, wantsNet)) enabledNet++
            if (wantsToken) mutationToken++
        }
        return DisabledReport(ticks, net, proc, token, sql, enabledNet, mutationToken)
    }

    fun line(): String {
        val f = facts
        val (available, degraded, absent) = counts(f)
        val v = invariants(f)
        val d = disabledState()
        val (provided, partial, absentGaps) = SessionSurfaceContract.counts()
        return buildString(780) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"facts\":").append(f.size)
            append(",\"available\":").append(available)
            append(",\"degraded\":").append(degraded)
            append(",\"absent\":").append(absent)
            append(",\"platform_facts\":").append(PLATFORM_FACTS_COUNT)
            append(",\"absent_capabilities\":").append(ABSENT_CAPABILITIES_COUNT)
            append(",\"not_suitable\":").append(NOT_SUITABLE_COUNT)
            append(",\"null_no_device\":").append(NO_DEVICE_COUNT)
            append(",\"surface_contract\":\"").append(provided).append('/')
                .append(partial).append('/').append(absentGaps).append('"')
            append(",\"board13_implemented\":true")
            append(",\"calibrations\":").append(SessionContractCalibration.ROWS.size)
            append(",\"measured\":").append(
                f.count { it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED })
            append(",\"invariant_violations\":").append(v.size)
            append(",\"disabled_ticks\":").append(d.ticks)
            append(",\"disabled_zero_side_effects\":").append(d.zeroSideEffects)
            append(",\"enabled_control_net\":").append(d.enabledControlNet)
            append(",\"mutation_token_reads\":").append(d.mutationTokenReads)
            append(",\"simulated_evidence\":true")
            append(",\"security_boundary\":false")
            append(",\"evidence_note\":\"declared-static-matrix-jvm-gate-model-no-device-trace-no-v15-migration\"")
            append('}')
        }
    }
}
