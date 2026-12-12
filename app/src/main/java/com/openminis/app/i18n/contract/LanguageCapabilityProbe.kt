package com.openminis.app.i18n.contract

import com.openminis.app.sandbox.RuntimeEvidenceLedger

/**
 * Three-state probe and default-off evidence (board 15 full rewalk).
 *
 * Reuses the board-07..14 probe shape and board-05 enums. Platform facts are
 * the board-15 research conclusions, not measurements: no vendor benchmark,
 * no device fingerprint and no screenshot baseline enters any field.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object LanguageCapabilityProbe {

    const val TAG = "language-capability-probe"
    const val POLICY_VERSION = "board15-2"
    const val NO_DEVICE = RuntimeEvidenceLedger.NO_DEVICE
    const val DISABLED_TICKS = 10_000
    const val SEED = 15009L
    const val PLATFORM_FACTS_COUNT = 6
    const val INSTALLED_GAPS_COUNT = 5
    const val NOT_SUITABLE_COUNT = 8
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
        "bcp47_locale_keys" to "23-ui-tags-normalised-to-language-tag",
        "api33_locale_manager" to "per-app-language-framework-path",
        "legacy_configuration_fidelity" to "density-fontScale-preserved-in-LocaleWrap",
        "reply_directive_in_prompt" to "SoulStore-identitySection-calls-ReplyLanguageGuard-directive",
        "tts_script_routing" to "9-script-regex-candidates-with-fallback-log",
        "asr_bcp47_tags" to "17-builtin-tags-via-recognizerTag",
    )

    /** P0/P1 seams shipped this round, all explicitly NOT installed. */
    val INSTALLED_GAPS: List<Pair<String, String>> = listOf(
        "reply_language_verifier" to "installed_in_production=false-needs-language-id-provider",
        "reply_language_policy_guard" to "static-source-audit-only-no-runtime-hook",
        "bidi_direction_policy" to "forceLtr-kept-degraded-declared-not-silent",
        "script_profile_sampler" to "installed_in_detector=false-head-blind-spot-fix",
        "reply_language_catalog" to "installed_in_config=false-ConfigBuiltins-unchanged",
    )

    val NOT_SUITABLE: List<Pair<String, String>> = listOf(
        "locale_default_as_persisted_key" to "explicitly-refused-use-normalised-bcp47-instead",
        "language_id_in_security_boundary" to "explicitly-refused-no-permission-sandbox-tool-gate",
        "rtl_before_isolation" to "explicitly-refused-isolate-spans-first-then-allow-rtl",
        "bidi_controls_in_persisted_text" to "explicitly-refused-render-copy-only",
        "retry_loop" to "explicitly-refused-at-most-one-retry-then-accept",
        "resource_literal_migration" to "explicitly-refused-board22-scope",
        "prompt_token_budget_change" to "explicitly-refused-board2-scope",
        "appcompat_auto_store_locales" to "explicitly-refused-board21-22-scope",
    )

    private val NO_DEVICE_KEYS = listOf(
        "api33_and_api28_locale_switch_replay",
        "fa_rtl_layout_and_icon_mirroring_pixels",
        "ar_xb_pseudolocale_screenshot_baseline",
        "tts_17_tags_first_speak_audible",
        "asr_zh_hant_produces_zh_tw",
    )

    val facts: List<Fact> by lazy {
        val out = ArrayList<Fact>(FACTS_COUNT)
        for ((key, value) in PLATFORM_FACTS) out.add(Fact(key, State.AVAILABLE,
            RuntimeEvidenceLedger.EvidenceClass.DECLARED,
            RuntimeEvidenceLedger.RuntimeClass.JVM, value, null, true))
        for ((key, reason) in INSTALLED_GAPS) out.add(Fact(key, State.DEGRADED,
            RuntimeEvidenceLedger.EvidenceClass.DECLARED, null, null, reason, false))
        for ((key, reason) in NOT_SUITABLE) out.add(Fact(key, State.ABSENT,
            RuntimeEvidenceLedger.EvidenceClass.DECLARED, null, null, reason, false))
        for (key in NO_DEVICE_KEYS) out.add(Fact(key, State.ABSENT,
            RuntimeEvidenceLedger.EvidenceClass.DECLARED, null, null, NO_DEVICE, false))
        out
    }

    fun invariants(facts: List<Fact> = LanguageCapabilityProbe.facts): List<String> = buildList {
        val allowedReasons = (INSTALLED_GAPS.map { it.second } +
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

    fun counts(facts: List<Fact> = LanguageCapabilityProbe.facts): Triple<Int, Int, Int> = Triple(
        facts.count { it.state == State.AVAILABLE },
        facts.count { it.state == State.DEGRADED },
        facts.count { it.state == State.ABSENT },
    )

    data class DisabledReport(
        val ticks: Int,
        val netCount: Int,
        val procCount: Int,
        val tokenReadCount: Int,
        val languageIdCount: Int,
        val enabledControlNet: Int,
        val mutationTokenReads: Int,
    ) {
        val zeroSideEffects: Boolean get() =
            netCount == 0 && procCount == 0 && tokenReadCount == 0 && languageIdCount == 0
        val clean: Boolean get() =
            zeroSideEffects && enabledControlNet > 0 && mutationTokenReads > 0
    }

    fun gate(enabled: Boolean, intent: Boolean): Boolean = enabled && intent

    fun disabledState(ticks: Int = DISABLED_TICKS, seed: Long = SEED): DisabledReport {
        val rnd = java.util.Random(seed)
        var net = 0; var proc = 0; var token = 0; var id = 0
        var enabledNet = 0; var mutationToken = 0
        repeat(ticks) {
            val wantsNet = rnd.nextInt(3) == 0
            val wantsProc = rnd.nextInt(5) == 0
            val wantsToken = rnd.nextInt(7) == 0
            val wantsId = rnd.nextInt(11) == 0
            if (gate(false, wantsNet)) net++
            if (gate(false, wantsProc)) proc++
            if (gate(false, wantsToken)) token++
            if (gate(false, wantsId)) id++
            if (gate(true, wantsNet)) enabledNet++
            if (wantsToken) mutationToken++
        }
        return DisabledReport(ticks, net, proc, token, id, enabledNet, mutationToken)
    }

    fun line(): String {
        val f = facts
        val (available, degraded, absent) = counts(f)
        val v = invariants(f)
        val d = disabledState()
        val (provided, partial, absentGaps) = LanguageSurfaceContract.counts()
        return buildString(780) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"facts\":").append(f.size)
            append(",\"available\":").append(available)
            append(",\"degraded\":").append(degraded)
            append(",\"absent\":").append(absent)
            append(",\"platform_facts\":").append(PLATFORM_FACTS_COUNT)
            append(",\"installed_gaps\":").append(INSTALLED_GAPS_COUNT)
            append(",\"not_suitable\":").append(NOT_SUITABLE_COUNT)
            append(",\"null_no_device\":").append(NO_DEVICE_COUNT)
            append(",\"surface_contract\":\"").append(provided).append('/')
                .append(partial).append('/').append(absentGaps).append('"')
            append(",\"board15_implemented\":true")
            append(",\"calibrations\":").append(LanguageContractCalibration.ROWS.size)
            append(",\"measured\":").append(
                f.count { it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED })
            append(",\"invariant_violations\":").append(v.size)
            append(",\"disabled_ticks\":").append(d.ticks)
            append(",\"disabled_zero_side_effects\":").append(d.zeroSideEffects)
            append(",\"enabled_control_net\":").append(d.enabledControlNet)
            append(",\"mutation_token_reads\":").append(d.mutationTokenReads)
            append(",\"simulated_evidence\":true")
            append(",\"security_boundary\":false")
            append(",\"evidence_note\":\"declared-static-matrix-jvm-gate-model-no-device-trace-no-production-install\"")
            append('}')
        }
    }
}
