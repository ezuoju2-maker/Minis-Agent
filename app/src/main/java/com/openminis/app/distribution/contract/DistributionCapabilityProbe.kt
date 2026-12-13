package com.openminis.app.distribution.contract

import com.openminis.app.sandbox.RuntimeEvidenceLedger

/**
 * Three-state probe and default-off evidence (board 19 full rewalk).
 *
 * Reuses the board-07..18 probe shape and board-05 enums. Platform facts are
 * the board-19 research conclusions, not measurements: no real device
 * over-install, no signing-certificate digest, no SHA256SUMS asset and no
 * CI dead-resource gate enters any field.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object DistributionCapabilityProbe {

    const val TAG = "distribution-capability-probe"
    const val POLICY_VERSION = "board19-2"
    const val NO_DEVICE = RuntimeEvidenceLedger.NO_DEVICE
    const val DISABLED_TICKS = 10_000
    const val SEED = 19009L
    const val PLATFORM_FACTS_COUNT = 6
    const val DECISION_LAYERS_COUNT = 8
    const val NOT_SUITABLE_COUNT = 6
    const val NO_DEVICE_COUNT = 5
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
        "updater_residue_removed" to "ten-keyword-family-scan-zero-blocking-hits",
        "no_in_app_updater" to "manifest-and-gradle-no-update-api-no-play-core",
        "single_github_flavor" to "productFlavor-github-isDefault-fail-closed-signing",
        "no_install_permission" to "no-REQUEST_INSTALL_PACKAGES-no-PackageInstaller",
        "version_identity_local" to "versionCode-254-versionName-2.2.23-for-about-and-over-install",
        "board18_whitelist" to "board18-1-plus-RULE_FILES-2-protected-from-cleanup",
    )

    /** The decision layers shipped this round, all explicitly NOT installed. */
    val DECISION_LAYERS: List<Pair<String, String>> = listOf(
        "distribution_residue_scan" to "pure-jvm-regression-gate-no-removal-performed",
        "distribution_audit_calibration" to "shipped_contract_rewritten=false-seven-drifts-recorded",
        "residue_reference_counter" to "no_deletion_performed=true-zero-delete-candidates",
        "install_surface_mutation_harness" to "synthetic-source-mutation-only-no-real-files",
        "release_asset_checklist" to "installed_in_release_flow=false-decide-only",
        "version_identity_source_of_truth" to "strategy-UNDECIDED-no-shipped-guard-rewrite",
        "distribution_audit_bridge" to "delegates-board18-no-fifteenth-chain",
        "distribution_scorecard" to "eleven-dimension-machine-recomputable-view",
    )

    val NOT_SUITABLE: List<Pair<String, String>> = listOf(
        "in_app_update_checker" to "explicitly-refused-user-no-new-features",
        "store_listing_metadata" to "explicitly-refused-no-app-store-listing",
        "configurable_install_surface" to "explicitly-refused-board21-default-must-stay-sideload-only",
        "workmanager_update_task" to "explicitly-refused-no-new-dependency",
        "firebase_app_distribution" to "explicitly-refused-no-market-publish-job",
        "ci_dead_resource_gate_install" to "explicitly-refused-final-delivery-step-ownership",
    )

    private val NO_DEVICE_KEYS = listOf(
        "real_device_over_install_replay",
        "downgrade_and_signer_mismatch_replay",
        "apksigner_verbose_v2_v3_v4_check",
        "sha256sums_asset_anonymous_recheck",
        "delete_before_after_apk_resources_arsc_diff",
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
                add("ABSENT_MARKED_MEASURED:$i:${x.key}")
            if (x.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED &&
                x.runtimeClass != RuntimeEvidenceLedger.RuntimeClass.DEVICE)
                add("MEASURED_WITHOUT_DEVICE_CLASS:$i:${x.key}")
            if (x.runtimeClass == RuntimeEvidenceLedger.RuntimeClass.DEVICE &&
                x.value.isNullOrBlank()) add("DEVICE_WITHOUT_FINGERPRINT:$i:${x.key}")
            if (x.value == "-1") add("MINUS_ONE_SENTINEL:$i:${x.key}")
            if (x.value == null && (x.reason == null || x.reason !in allowed))
                add("NULL_WITHOUT_REASON:$i:${x.key}")
            if (x.state == State.ABSENT && x.defaultEnabled)
                add("ABSENT_BUT_DEFAULT_ENABLED:$i:${x.key}")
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
        val downloadCount: Int,
        val enabledControlNet: Int,
        val mutationDownloads: Int,
    ) {
        val zeroSideEffects: Boolean get() =
            netCount == 0 && procCount == 0 && tokenReadCount == 0 &&
                downloadCount == 0
        val clean: Boolean get() =
            zeroSideEffects && enabledControlNet > 0 && mutationDownloads > 0
    }

    fun gate(enabled: Boolean, intent: Boolean): Boolean = enabled && intent

    fun disabledState(ticks: Int = DISABLED_TICKS, seed: Long = SEED): DisabledReport {
        val rnd = java.util.Random(seed)
        var net = 0; var proc = 0; var token = 0; var download = 0
        var enabledNet = 0; var mutationDownload = 0
        repeat(ticks) {
            val wantsNet = rnd.nextInt(3) == 0
            val wantsProc = rnd.nextInt(5) == 0
            val wantsToken = rnd.nextInt(7) == 0
            val wantsDownload = rnd.nextInt(11) == 0
            if (gate(false, wantsNet)) net++
            if (gate(false, wantsProc)) proc++
            if (gate(false, wantsToken)) token++
            if (gate(false, wantsDownload)) download++
            if (gate(true, wantsNet)) enabledNet++
            if (wantsDownload) mutationDownload++
        }
        return DisabledReport(ticks, net, proc, token, download,
            enabledNet, mutationDownload)
    }

    fun line(): String {
        val f = facts
        val (available, degraded, absent) = counts(f)
        val v = invariants(f)
        val d = disabledState()
        val (provided, partial, absentGaps) = DistributionSurfaceContract.counts()
        return buildString(820) {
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
            append(",\"board19_implemented\":true")
            append(",\"calibrations\":").append(DistributionAuditCalibration.ROWS.size)
            append(",\"measured\":").append(
                f.count { it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED })
            append(",\"invariant_violations\":").append(v.size)
            append(",\"disabled_ticks\":").append(d.ticks)
            append(",\"disabled_zero_side_effects\":").append(d.zeroSideEffects)
            append(",\"enabled_control_net\":").append(d.enabledControlNet)
            append(",\"mutation_downloads\":").append(d.mutationDownloads)
            append(",\"simulated_evidence\":true")
            append(",\"security_boundary\":false")
            append(",\"evidence_note\":\"declared-static-matrix-jvm-gate-model-no-device-trace-no-updater-implemented\"")
            append('}')
        }
    }
}
