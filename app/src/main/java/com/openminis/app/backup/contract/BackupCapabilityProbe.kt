package com.openminis.app.backup.contract

import com.openminis.app.sandbox.RuntimeEvidenceLedger

/**
 * Three-state probe and default-off evidence (board 18 full rewalk).
 *
 * Reuses the board-07..17 probe shape and board-05 enums. Platform facts are
 * the board-18 research conclusions, not measurements: no OEM benchmark, no
 * device fingerprint, no bmgr/D2D replay and no real-account restoration
 * enters any field.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object BackupCapabilityProbe {

    const val TAG = "backup-capability-probe"
    const val POLICY_VERSION = "board18-2"
    const val NO_DEVICE = RuntimeEvidenceLedger.NO_DEVICE
    const val DISABLED_TICKS = 10_000
    const val SEED = 18009L
    const val PLATFORM_FACTS_COUNT = 6
    const val DECISION_LAYERS_COUNT = 7
    const val NOT_SUITABLE_COUNT = 6
    const val NO_DEVICE_COUNT = 5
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

    val PLATFORM_FACTS: List<Pair<String, String>> = listOf(
        "allowbackup_false_decision" to "manifest-explicit-false-with-two-rule-files",
        "data_extraction_rules" to "cloud-backup-and-device-transfer-18-plus-3-excludes",
        "minisbak_format_tolerance" to "format-version-and-64mib-shard-cap-with-tolerant-parse",
        "aead_bound_shards" to "pbkdf2-600k-independent-salt-hkdf-four-keys-aad-bound-index",
        "verify_before_write" to "verifyIntegrity-manifest-mac-and-containment",
        "restore_rearm_wiring" to "rescheduleAll-on-successful-restore-path",
    )

    /** The decision layers shipped this round, all explicitly NOT installed. */
    val DECISION_LAYERS: List<Pair<String, String>> = listOf(
        "backup_producer_reopen_verifier" to "installed_in_exporter=false-reopen-verdict-and-injection-replay-only",
        "restore_atomicity_plan" to "installed_in_importer=false-commit-order-and-journal-plan-only",
        "backup_telemetry_schema" to "installed_in_sink=false-event-fields-and-window-aggregate-only",
        "backup_contract_calibration" to "shipped_contract_rewritten=false-four-drifts-recorded-side-by-side",
        "backup_content_policy" to "installed_in_exporter=false-four-level-content-truth-table-only",
        "import_replay_guard" to "installed_in_importer=false-replay-window-decision-only",
        "single_file_import_policy" to "installed_in_ui=false-saf-whitelist-decision-only",
    )

    val NOT_SUITABLE: List<Pair<String, String>> = listOf(
        "workmanager_backup_executor" to "explicitly-refused-board17-ownership-no-second-scheduler",
        "argon2id_enc_v2" to "explicitly-refused-needs-format-version-decision-tolerance-port-only",
        "notification_channel_rebuild" to "explicitly-refused-board17-channel-ownership",
        "user_configurable_allowbackup" to "explicitly-refused-default-must-stay-false",
        "second_import_entry_ui" to "explicitly-refused-needs-product-confirmation",
        "rclone_transport_encryption" to "explicitly-refused-board21-config-domain",
    )

    private val NO_DEVICE_KEYS = listOf(
        "bmgr_backupnow_no_trigger_confirmation",
        "d2d_64mib_x4_reopen_duration_and_peak_heap",
        "oem_saf_openable_behaviour",
        "weak_passphrase_kdf_duration_distribution",
        "real_account_cross_device_reauth_replay",
    )

    val facts: List<Fact> by lazy {
        val out = ArrayList<Fact>(FACTS_COUNT)
        for ((key, value) in PLATFORM_FACTS) out.add(Fact(key, State.AVAILABLE,
            RuntimeEvidenceLedger.EvidenceClass.DECLARED,
            RuntimeEvidenceLedger.RuntimeClass.JVM, value, null, true))
        for ((key, reason) in DECISION_LAYERS) out.add(Fact(key, State.DEGRADED,
            RuntimeEvidenceLedger.EvidenceClass.DECLARED, null, null, reason, false))
        for ((key, reason) in NOT_SUITABLE) out.add(Fact(key, State.ABSENT,
            RuntimeEvidenceLedger.EvidenceClass.DECLARED, null, null, reason, false))
        for (key in NO_DEVICE_KEYS) out.add(Fact(key, State.ABSENT,
            RuntimeEvidenceLedger.EvidenceClass.DECLARED, null, null, NO_DEVICE, false))
        out
    }

    fun invariants(facts: List<Fact> = BackupCapabilityProbe.facts): List<String> = buildList {
        val allowedReasons = (DECISION_LAYERS.map { it.second } +
            NOT_SUITABLE.map { it.second } + NO_DEVICE).toSet()
        for ((i, f) in facts.withIndex()) {
            if (f.state == State.ABSENT &&
                f.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED)
                add("ABSENT_MARKED_MEASURED:$i:${f.key}")
            if (f.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED &&
                f.runtimeClass != RuntimeEvidenceLedger.RuntimeClass.DEVICE)
                add("MEASURED_WITHOUT_DEVICE_CLASS:$i:${f.key}")
            if (f.runtimeClass == RuntimeEvidenceLedger.RuntimeClass.DEVICE &&
                f.value.isNullOrBlank()) add("DEVICE_WITHOUT_FINGERPRINT:$i:${f.key}")
            if (f.value == "-1") add("MINUS_ONE_SENTINEL:$i:${f.key}")
            if (f.value == null && (f.reason == null || f.reason !in allowedReasons))
                add("NULL_WITHOUT_REASON:$i:${f.key}")
            if (f.state == State.ABSENT && f.defaultEnabled)
                add("ABSENT_BUT_DEFAULT_ENABLED:$i:${f.key}")
        }
    }

    fun counts(facts: List<Fact> = BackupCapabilityProbe.facts): Triple<Int, Int, Int> = Triple(
        facts.count { it.state == State.AVAILABLE },
        facts.count { it.state == State.DEGRADED },
        facts.count { it.state == State.ABSENT },
    )

    data class DisabledReport(
        val ticks: Int,
        val netCount: Int,
        val procCount: Int,
        val tokenReadCount: Int,
        val exportCount: Int,
        val enabledControlNet: Int,
        val mutationExports: Int,
    ) {
        val zeroSideEffects: Boolean get() =
            netCount == 0 && procCount == 0 && tokenReadCount == 0 && exportCount == 0
        val clean: Boolean get() =
            zeroSideEffects && enabledControlNet > 0 && mutationExports > 0
    }

    fun gate(enabled: Boolean, intent: Boolean): Boolean = enabled && intent

    fun disabledState(ticks: Int = DISABLED_TICKS, seed: Long = SEED): DisabledReport {
        val rnd = java.util.Random(seed)
        var net = 0; var proc = 0; var token = 0; var export = 0
        var enabledNet = 0; var mutationExport = 0
        repeat(ticks) {
            val wantsNet = rnd.nextInt(3) == 0
            val wantsProc = rnd.nextInt(5) == 0
            val wantsToken = rnd.nextInt(7) == 0
            val wantsExport = rnd.nextInt(11) == 0
            if (gate(false, wantsNet)) net++
            if (gate(false, wantsProc)) proc++
            if (gate(false, wantsToken)) token++
            if (gate(false, wantsExport)) export++
            if (gate(true, wantsNet)) enabledNet++
            if (wantsExport) mutationExport++
        }
        return DisabledReport(ticks, net, proc, token, export, enabledNet, mutationExport)
    }

    fun line(): String {
        val f = facts
        val (available, degraded, absent) = counts(f)
        val v = invariants(f)
        val d = disabledState()
        val (provided, partial, absentGaps) = BackupSurfaceContract.counts()
        return buildString(800) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"facts\":").append(f.size)
            append(",\"available\":").append(available)
            append(",\"degraded\":").append(degraded)
            append(",\"absent\":").append(absent)
            append(",\"platform_facts\":").append(PLATFORM_FACTS_COUNT)
            append(",\"decision_layers\":").append(DECISION_LAYERS_COUNT)
            append(",\"not_suitable\":").append(NOT_SUITABLE_COUNT)
            append(",\"null_no_device\":").append(NO_DEVICE_COUNT)
            append(",\"surface_contract\":\"").append(provided).append('/')
                .append(partial).append('/').append(absentGaps).append('"')
            append(",\"board18_implemented\":true")
            append(",\"calibrations\":").append(BackupContractCalibration.ROWS.size)
            append(",\"measured\":").append(
                f.count { it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED })
            append(",\"invariant_violations\":").append(v.size)
            append(",\"disabled_ticks\":").append(d.ticks)
            append(",\"disabled_zero_side_effects\":").append(d.zeroSideEffects)
            append(",\"enabled_control_net\":").append(d.enabledControlNet)
            append(",\"mutation_exports\":").append(d.mutationExports)
            append(",\"simulated_evidence\":true")
            append(",\"security_boundary\":false")
            append(",\"evidence_note\":\"declared-static-matrix-jvm-gate-model-no-device-trace-no-production-install\"")
            append('}')
        }
    }
}
