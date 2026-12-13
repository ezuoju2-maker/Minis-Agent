package com.openminis.app.i18n.contract

import com.openminis.app.sandbox.RuntimeEvidenceLedger

/**
 * Three-state probe and default-off evidence (board 22 full rewalk).
 *
 * Reuses the board-07..21 probe shape and board-05 enums. Platform facts
 * are the board-22 research conclusions, not measurements: no real device
 * RTL screenshot, no pseudolocale build variant, no AAPT2 best-match trace
 * and no locale-switch Activity-recreate replay enters any field.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object I18nCapabilityProbe {

    const val TAG = "i18n-capability-probe"
    const val POLICY_VERSION = "board22-2"
    const val NO_DEVICE = RuntimeEvidenceLedger.NO_DEVICE
    const val DISABLED_TICKS = 10_000
    const val SEED = 22019L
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
        "surface_contract_31_gaps" to "23-provided-2-partial-6-absent-53-gates",
        "real_xml_parser_gate" to "verify_i18n_coverage.py-ET.parse-dual-scope",
        "dual_baseline" to "2499-2979-string-only-2512-2994-all-tags",
        "localeconfig_23_tags" to "22-language-dirs-3-special-mappings",
        "api33_localemanager" to "system-is-truth-source-configchanges-does-not-swallow-locale",
        "shared_resource_tree" to "compose-stringResource-and-context-getString-one-source",
    )

    /** The decision layers shipped this round, all explicitly NOT installed. */
    val DECISION_LAYERS: List<Pair<String, String>> = listOf(
        "i18n_contract_scorecard" to "pure-jvm-eleven-dimension-recomputable-view",
        "i18n_truth_snapshot" to "shipped-and-calibrated-constants-with-scope",
        "i18n_resource_truth" to "jvm-consumes-parsed-snapshot-never-parses-android-xml",
        "format_string_guard" to "model-only-resource-tree-scanned-false",
        "bidi_text_policy" to "model-only-layout-direction-changed-false",
        "locale_switch_consistency_model" to "applocale-or-localewrap-modified-false",
        "pseudolocale_expander" to "model-only-device-baseline-false",
        "i18n_docs_truth" to "shipped-contract-rewritten-false",
        "i18n_coverage_gate" to "ci-script-modified-true-jvm-reads-resources-false",
        "i18n_audit_bridge" to "delegates-board21-no-parallel-bridge",
    )

    val NOT_SUITABLE: List<Pair<String, String>> = listOf(
        "cloud_translation_sdk" to "explicitly-refused-no-receiver-or-uploader",
        "androidx_app_locales_backport" to "explicitly-refused-new-dependency-belongs-to-board24",
        "aapt2_best_match_emulator" to "explicitly-refused-build-toolchain-not-jvm-model",
        "compose_text_rewrite" to "explicitly-refused-render-belongs-to-board14",
        "online_translation_service" to "explicitly-refused-no-network",
    )

    private val NO_DEVICE_KEYS = listOf(
        "rtl_pixel_mirror_baseline",
        "pseudolocale_screenshot_baseline",
        "activity_recreate_locale_replay",
        "background_notification_locale_replay",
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
        val (provided, partial, absentGaps) = I18nSurfaceContract.counts()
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
            append(",\"board22_implemented\":true")
            append(",\"drift_rows\":").append(I18nTruthSnapshot.SHIPPED.count { it.drift })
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
