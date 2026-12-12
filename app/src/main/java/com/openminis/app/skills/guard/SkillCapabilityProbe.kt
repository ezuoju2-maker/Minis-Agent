package com.openminis.app.skills.guard

import com.openminis.app.sandbox.RuntimeEvidenceLedger
import com.openminis.app.skills.remote.SkillPackageIntegrity

/**
 * Three-state capability probe and disabled-state evidence (board 09).
 *
 * `SkillSurfaceContract` declares 18 gap facts as PROVIDED / PARTIAL /
 * ABSENT, but those are DECLARED strings: no `EvidenceClass × RuntimeClass`
 * split, no `null + NO_DEVICE`, and no proof that the default-off switches
 * (remote sources, guest script execution) are actually side-effect free.
 * "Optimise / complete / restructure if needed" is not credible while the
 * disabled state is only a comment.
 *
 * Reuses board-05 `RuntimeEvidenceLedger` enums and the board-07/08 probe
 * shape. The Agent Skills open standard date and its two required frontmatter
 * fields were independently re-verified against the Claude Platform docs;
 * `allowed-tools` is Experimental, so it is never recorded as an enforced
 * boundary. Paths needing Docker, a host Node process, an online marketplace
 * or an external signing root are ABSENT with reason codes and
 * `defaultEnabled=false` — no stub interfaces.
 *
 * Pure JVM, no Android, no org.json, no network.
 */
object SkillCapabilityProbe {

    const val TAG = "skill-capability-probe"
    const val POLICY_VERSION = "board09-3"
    const val NO_DEVICE = RuntimeEvidenceLedger.NO_DEVICE
    const val DISABLED_TICKS = 10_000
    const val SEED = 9101L
    const val OPEN_STANDARD_DATE = "2025-12-18"
    const val REQUIRED_FRONTMATTER_FIELDS = 2

    enum class State { AVAILABLE, DEGRADED, ABSENT }

    data class Fact(
        val key: String,
        val state: State,
        val evidenceClass: RuntimeEvidenceLedger.EvidenceClass,
        val runtimeClass: RuntimeEvidenceLedger.RuntimeClass?,
        val value: String?,
        val reason: String?,
        val defaultEnabled: Boolean,
    ) {
        val missing: Boolean get() = value == null
    }

    /** Independently re-verified platform / protocol facts. */
    val PLATFORM_FACTS: List<Pair<String, String>> = listOf(
        "agent_skills_open_standard_$OPEN_STANDARD_DATE" to "legacy-compatible",
        "required_frontmatter_name_description" to "2-required-fields",
        "allowed_tools_experimental" to "never-an-authorisation-boundary",
        "mcp_sep2640_skills_extension_final" to "transport-only-not-activation",
    )

    val SOURCE_STATES: List<Pair<String, String>> = listOf(
        "bundled_apk_pinned" to "apk-signature-plus-build-time-pin",
        "user_imported" to "app-private-dir-guard-required",
        "remote_unverified" to "default-off-no-signing-root",
    )

    val NOT_SUITABLE: List<Pair<String, String>> get() = SkillManifestGuard.NOT_SUITABLE

    /** Facts that need a real device or a real Keystore root to be MEASURED. */
    private val UNMEASURED_KEYS = listOf(
        "real_keystore_ed25519_root", "builtin_package_version_pin",
        "android13_guest_skills_py_probe", "doze_no_replay_device_trace",
        "chinese_path_landing", "low_storage_import_rejection",
        "fd_pressure_64_references", "per_skill_sandbox_namespace",
        "audit_external_anchor", "runtime_per_call_tool_enforcement",
    )

    val facts: List<Fact> by lazy {
        val out = ArrayList<Fact>()
        for ((key, value) in PLATFORM_FACTS) {
            out.add(Fact(key, State.AVAILABLE,
                RuntimeEvidenceLedger.EvidenceClass.DECLARED,
                RuntimeEvidenceLedger.RuntimeClass.JVM, value, null, true))
        }
        for ((key, reason) in SOURCE_STATES) {
            out.add(Fact(key, State.DEGRADED,
                RuntimeEvidenceLedger.EvidenceClass.DECLARED, null, null, reason, false))
        }
        for ((key, reason) in NOT_SUITABLE) {
            out.add(Fact(key, State.ABSENT,
                RuntimeEvidenceLedger.EvidenceClass.DECLARED, null, null, reason, false))
        }
        for (key in UNMEASURED_KEYS) {
            out.add(Fact(key, State.ABSENT,
                RuntimeEvidenceLedger.EvidenceClass.DECLARED, null, null, NO_DEVICE, false))
        }
        out
    }

    fun invariants(facts: List<Fact> = SkillCapabilityProbe.facts): List<String> = buildList {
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
            if (f.value == null && f.reason != NO_DEVICE &&
                NOT_SUITABLE.none { it.second == f.reason } &&
                SOURCE_STATES.none { it.second == f.reason }
            ) add("NULL_WITHOUT_REASON:$i:${f.key}")
            if (f.state == State.ABSENT && f.defaultEnabled) {
                add("ABSENT_BUT_DEFAULT_ENABLED:$i:${f.key}")
            }
        }
    }

    fun counts(facts: List<Fact> = SkillCapabilityProbe.facts): Triple<Int, Int, Int> = Triple(
        facts.count { it.state == State.AVAILABLE },
        facts.count { it.state == State.DEGRADED },
        facts.count { it.state == State.ABSENT },
    )

    data class DisabledReport(
        val ticks: Int,
        val netCount: Int,
        val procCount: Int,
        val keystoreReadCount: Int,
        val enabledControlNet: Int,
        val mutationNet: Int,
    ) {
        val zeroSideEffects: Boolean get() =
            netCount == 0 && procCount == 0 && keystoreReadCount == 0
        val clean: Boolean get() =
            zeroSideEffects && enabledControlNet > 0 && mutationNet > 0
    }

    /** The real gate: replacing its body with `return true` turns the disabled
     * counters non-zero and makes `clean` false. */
    fun gate(enabled: Boolean, intent: Boolean): Boolean = enabled && intent

    fun disabledState(ticks: Int = DISABLED_TICKS, seed: Long = SEED): DisabledReport {
        val rnd = java.util.Random(seed)
        var net = 0
        var proc = 0
        var keystore = 0
        var enabledControlNet = 0
        var mutationNet = 0
        repeat(ticks) {
            val wantsNet = rnd.nextInt(3) == 0
            val wantsProc = rnd.nextInt(5) == 0
            val wantsKeystore = rnd.nextInt(7) == 0
            if (gate(false, wantsNet)) net++
            if (gate(false, wantsProc)) proc++
            if (gate(false, wantsKeystore)) keystore++
            if (gate(true, wantsNet)) enabledControlNet++
            if (wantsNet) mutationNet++
        }
        return DisabledReport(
            ticks = ticks, netCount = net, procCount = proc,
            keystoreReadCount = keystore, enabledControlNet = enabledControlNet,
            mutationNet = mutationNet,
        )
    }

    fun line(): String {
        val f = facts
        val (available, degraded, absent) = counts(f)
        val v = invariants(f)
        val d = disabledState()
        return buildString(620) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"facts\":").append(f.size)
            append(",\"available\":").append(available)
            append(",\"degraded\":").append(degraded)
            append(",\"absent\":").append(absent)
            append(",\"platform_facts\":").append(PLATFORM_FACTS.size)
            append(",\"source_states\":").append(SOURCE_STATES.size)
            append(",\"not_suitable\":").append(NOT_SUITABLE.size)
            append(",\"null_no_device\":").append(
                f.count { it.reason == NO_DEVICE && it.value == null })
            append(",\"measured\":").append(
                f.count { it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED })
            append(",\"keystore_root_present\":").append(
                SkillPackageIntegrity.KEYSTORE_ROOT_PRESENT)
            append(",\"invariant_violations\":").append(v.size)
            append(",\"disabled_ticks\":").append(d.ticks)
            append(",\"disabled_zero_side_effects\":").append(d.zeroSideEffects)
            append(",\"enabled_control_net\":").append(d.enabledControlNet)
            append(",\"mutation_net\":").append(d.mutationNet)
            append(",\"simulated_evidence\":true")
            append(",\"evidence_note\":\"declared-static-matrix-jvm-gate-model-no-device-measurement\"")
            append('}')
        }
    }
}
