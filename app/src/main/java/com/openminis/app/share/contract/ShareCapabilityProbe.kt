package com.openminis.app.share.contract

import com.openminis.app.sandbox.RuntimeEvidenceLedger

/**
 * Three-state probe and default-off evidence (board 23 full rewalk).
 *
 * Reuses the board-07..22 probe shape and board-05 enums. Platform facts
 * are the board-23 research conclusions, not measurements: no real device
 * Sharesheet preview, no clipboard-masking UI trace, no cross-process URI
 * grant replay and no Binder-size failure recording enters any field.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object ShareCapabilityProbe {

    const val TAG = "share-capability-probe"
    const val POLICY_VERSION = "board23-2"
    const val NO_DEVICE = RuntimeEvidenceLedger.NO_DEVICE
    const val DISABLED_TICKS = 10_000
    const val SEED = 23019L
    const val PLATFORM_FACTS_COUNT = 6
    const val DECISION_LAYERS_COUNT = 10
    const val NOT_SUITABLE_COUNT = 5
    const val NO_DEVICE_COUNT = 4
    const val FACTS_COUNT = 25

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
        "surface_contract_32_gaps" to "25-provided-1-partial-6-absent-54-gates",
        "inbound_only_gate" to "ShareReceiverActivity-exported-SEND-SEND_MULTIPLE-VIEW",
        "outbound_only_gate" to "FileSharing.uriFor-and-attachStream",
        "clipboard_only_gate" to "MarkdownClipboard.setClip",
        "chooser_grant_coverage" to "13-stream-chooser-sites-13-covered-READ-only",
        "file_level_clipdata_gate" to "verify_share_clipdata.py-strict-plus-mutation-selftest",
    )

    val DECISION_LAYERS: List<Pair<String, String>> = listOf(
        "share_scorecard" to "pure-jvm-eleven-dimension-calibrated-view",
        "share_truth_snapshot" to "shipped-and-calibrated-constants-with-scope",
        "share_ingress_bridge" to "stateless-verdict-facade-hot-path-not-installed",
        "share_clipboard_guard" to "model-only-shipped-policy-modified-false",
        "share_clipdata_gate" to "ci-script-modified-true-jvm-reads-sources-false",
        "share_path_guard" to "canonical-corpus-inode-level-check-false",
        "share_export_guard" to "model-only-ndjson-format-installed-false",
        "share_contract_calibrated" to "shipped-contract-rewritten-false",
        "share_docs_truth" to "shipped-contract-rewritten-false",
        "share_audit_bridge" to "delegates-board22-no-parallel-bridge",
    )

    val NOT_SUITABLE: List<Pair<String, String>> = listOf(
        "cloud_share_sdk" to "explicitly-refused-no-receiver-or-uploader",
        "direct_share_shortcuts" to "explicitly-refused-expands-target-surface",
        "android_instrumented_suite" to "explicitly-refused-device-runner-not-jvm",
        "compose_copy_rewrite" to "explicitly-refused-render-belongs-to-board14",
        "online_upload_service" to "explicitly-refused-no-network",
    )

    private val NO_DEVICE_KEYS = listOf(
        "sharesheet_preview_baseline",
        "clipboard_masking_ui_trace",
        "cross_process_uri_grant_replay",
        "binder_size_failure_replay",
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

    fun invariants(f: List<Fact> = facts): List<String> = buildList {
        val allowed = (DECISION_LAYERS.map { it.second } +
            NOT_SUITABLE.map { it.second } + NO_DEVICE).toSet()
        for ((i, x) in f.withIndex()) {
            if (x.state == State.ABSENT &&
                x.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED)
                add("ABSENT_MARKED_MEASURED:" + i + ":" + x.key)
            if (x.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED &&
                x.runtimeClass != RuntimeEvidenceLedger.RuntimeClass.DEVICE)
                add("MEASURED_WITHOUT_DEVICE_CLASS:" + i + ":" + x.key)
            if (x.runtimeClass == RuntimeEvidenceLedger.RuntimeClass.DEVICE &&
                x.value.isNullOrBlank())
                add("DEVICE_WITHOUT_FINGERPRINT:" + i + ":" + x.key)
            if (x.value == "-1") add("MINUS_ONE_SENTINEL:" + i + ":" + x.key)
            if (x.value == null && (x.reason == null || x.reason !in allowed))
                add("NULL_WITHOUT_REASON:" + i + ":" + x.key)
            if (x.state == State.ABSENT && x.defaultEnabled)
                add("ABSENT_BUT_DEFAULT_ENABLED:" + i + ":" + x.key)
        }
    }

    fun counts(f: List<Fact> = facts): Triple<Int, Int, Int> = Triple(
        f.count { it.state == State.AVAILABLE },
        f.count { it.state == State.DEGRADED },
        f.count { it.state == State.ABSENT },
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
            netCount == 0 && procCount == 0 && tokenReadCount == 0 &&
                exportCount == 0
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
        return DisabledReport(ticks, net, proc, token, export,
            enabledNet, mutationExport)
    }

    fun line(): String {
        val f = facts
        val (available, degraded, absent) = counts(f)
        val v = invariants(f)
        val d = disabledState()
        val (provided, partial, absentGaps) = ShareSurfaceContract.counts()
        return buildString(900) {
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
            append(",\"board23_implemented\":true")
            append(",\"drift_groups\":").append(
                ShareContractCalibrated.DRIFT_GROUPS)
            append(",\"measured\":").append(
                f.count { it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED })
            append(",\"invariant_violations\":").append(v.size)
            append(",\"disabled_ticks\":").append(d.ticks)
            append(",\"disabled_zero_side_effects\":").append(d.zeroSideEffects)
            append(",\"enabled_control_net\":").append(d.enabledControlNet)
            append(",\"mutation_exports\":").append(d.mutationExports)
            append(",\"simulated_evidence\":true")
            append(",\"security_boundary\":false")
            append(",\"evidence_note\":\"declared-static-matrix-jvm-gate-model-no-device-trace-no-uploader-implemented\"")
            append('}')
        }
    }
}
