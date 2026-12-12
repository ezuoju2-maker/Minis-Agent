package com.openminis.app.memory.guard

import com.openminis.app.memory.governor.MemoryLifecycle
import com.openminis.app.sandbox.RuntimeEvidenceLedger

/**
 * Three-state capability probe and disabled-state evidence (board 10).
 *
 * `MemorySurfaceContract` declares 20 gap facts as PROVIDED / PARTIAL /
 * ABSENT, but those are DECLARED strings: no `EvidenceClass × RuntimeClass`
 * split, no `null + NO_DEVICE`, and no proof that the default-off switches
 * (memory global enable, write enable, on-device embedding) are actually
 * side-effect free. "Complete what should be completed" is not credible
 * while the disabled state is only a comment.
 *
 * Reuses board-05 `RuntimeEvidenceLedger` enums and the board-07/08/09 probe
 * shape. Platform facts were re-verified first-hand this round: CoALA
 * (Sumers et al., TMLR 2024 / arXiv 2309.02427) defines working / episodic /
 * semantic / procedural memory; MINJA (NeurIPS 2025) is a query-only memory
 * injection attack; MediaPipe Text Embedder has an official Android (Kotlin)
 * path but no measured latency here; mem0 / Zep / Graphiti are real products
 * whose benchmark numbers are vendor self-reports and are NOT this project's
 * evidence. No exact MINJA / vendor success rates are asserted — the research
 * draft's "98.2% / 76.8%" and "94.7% / 90.2%" figures were not verified
 * against a primary table and are excluded.
 *
 * Pure JVM, no Android, no org.json, no network.
 */
object MemoryCapabilityProbe {

    const val TAG = "memory-capability-probe"
    const val POLICY_VERSION = "board10-3"
    const val NO_DEVICE = RuntimeEvidenceLedger.NO_DEVICE
    const val DISABLED_TICKS = 10_000
    const val SEED = 10099L
    const val COALA_YEAR = 2024
    const val MINJA_YEAR = 2025
    const val SOURCE_STATES = 3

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
        "coala_${COALA_YEAR}_four_memory_types" to "working-episodic-semantic-procedural",
        "minja_${MINJA_YEAR}_query_only_poisoning" to "bridging-steps-plus-progressive-shortening",
        "mediapipe_text_embedder_android" to "official-kotlin-path-exists-no-device-trace-here",
        "vendor_memory_benchmarks" to "mem0-zep-graphiti-real-but-self-reported-not-our-evidence",
    )

    val SOURCE_FACTS: List<Pair<String, String>> = listOf(
        "user_explicit" to "default-allow-after-gate",
        "assistant_inferred" to "default-review",
        "untrusted_tool_output" to "default-deny-never-long-term-memory",
    )

    val NOT_SUITABLE: List<Pair<String, String>> get() = MemoryWriteGuard.NOT_SUITABLE

    /** Facts that need a real device or a real signing root to be MEASURED. */
    private val UNMEASURED_KEYS = listOf(
        "android13_real_device_trace", "doze_no_replay", "chinese_fts5_icu_trigram",
        "low_storage_rejection", "large_db_2gb", "ondevice_embedding_p50_p95",
        "room_migration_roundtrip", "backup_migration_contains_memory",
        "semantic_intent_review", "detached_signature_provenance",
    )

    val facts: List<Fact> by lazy {
        val out = ArrayList<Fact>()
        for ((key, value) in PLATFORM_FACTS) {
            out.add(Fact(key, State.AVAILABLE,
                RuntimeEvidenceLedger.EvidenceClass.DECLARED,
                RuntimeEvidenceLedger.RuntimeClass.JVM, value, null, true))
        }
        for ((key, reason) in SOURCE_FACTS) {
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

    fun invariants(facts: List<Fact> = MemoryCapabilityProbe.facts): List<String> = buildList {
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
                SOURCE_FACTS.none { it.second == f.reason }
            ) add("NULL_WITHOUT_REASON:$i:${f.key}")
            if (f.state == State.ABSENT && f.defaultEnabled) {
                add("ABSENT_BUT_DEFAULT_ENABLED:$i:${f.key}")
            }
        }
    }

    fun counts(facts: List<Fact> = MemoryCapabilityProbe.facts): Triple<Int, Int, Int> = Triple(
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
        return buildString(660) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"facts\":").append(f.size)
            append(",\"available\":").append(available)
            append(",\"degraded\":").append(degraded)
            append(",\"absent\":").append(absent)
            append(",\"platform_facts\":").append(PLATFORM_FACTS.size)
            append(",\"source_states\":").append(SOURCE_FACTS.size)
            append(",\"not_suitable\":").append(NOT_SUITABLE.size)
            append(",\"null_no_device\":").append(
                f.count { it.reason == NO_DEVICE && it.value == null })
            append(",\"measured\":").append(
                f.count { it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED })
            append(",\"keystore_root_present\":").append(
                MemoryLifecycle.KEYSTORE_ROOT_PRESENT)
            append(",\"invariant_violations\":").append(v.size)
            append(",\"disabled_ticks\":").append(d.ticks)
            append(",\"disabled_zero_side_effects\":").append(d.zeroSideEffects)
            append(",\"enabled_control_net\":").append(d.enabledControlNet)
            append(",\"mutation_net\":").append(d.mutationNet)
            append(",\"simulated_evidence\":true")
            append(",\"evidence_note\":\"declared-static-matrix-jvm-gate-model-no-device-measurement-no-vendor-rates\"")
            append('}')
        }
    }
}
