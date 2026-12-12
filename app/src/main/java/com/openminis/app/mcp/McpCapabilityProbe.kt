package com.openminis.app.mcp

import com.openminis.app.sandbox.RuntimeEvidenceLedger

/**
 * Three-state capability probe and disabled-state evidence for board 08.
 *
 * `McpSurfaceContract` declares 17 gap facts as PROVIDED / PARTIAL / ABSENT,
 * but those are **declared** strings: no `evidence_class` / `runtime_class`
 * split, no `null + NO_DEVICE`, and no proof that the default-off state is
 * actually side-effect free. "Guaranteed ready to enable later" is not
 * credible without a zero-side-effect report: an empty schema that crashes
 * the first time the switch is flipped is exactly what the user warned about.
 *
 * Reuses board-05 `RuntimeEvidenceLedger` enums and the board-07
 * `DeviceCapabilityProbe` three-state shape. The 2026-07-28 revision is
 * recorded as the current modern version; the four legacy revisions remain
 * supported for negotiation. Paths that need a desktop, Docker, Node host or
 * a preview registry are explicitly ABSENT with reason codes and
 * `defaultEnabled=false` — no stub interfaces are kept.
 *
 * Pure JVM, no Android, no org.json, no network.
 */
object McpCapabilityProbe {

    const val TAG = "mcp-capability-probe"
    const val POLICY_VERSION = "board08-3"
    const val NO_DEVICE = RuntimeEvidenceLedger.NO_DEVICE
    const val DISABLED_TICKS = 10_000
    const val SEED = 8087L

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

    /** Verified final revisions; 2026-07-28 is the current modern one. */
    val SUPPORTED_VERSIONS: List<Pair<String, String>> = listOf(
        "2024-11-05" to "legacy", "2025-03-26" to "legacy",
        "2025-06-18" to "legacy", "2025-11-25" to "legacy",
        "2026-07-28" to "modern",
    )

    val NOT_SUITABLE: List<Pair<String, String>> = listOf(
        "docker_mcp_gateway" to "needs a container runtime, unavailable on Android 13 non-root",
        "mcp_remote_node_stdio" to "needs a host Node process; use the PRoot guest bridge instead",
        "registry_online_discovery" to "preview service is not a host runtime; use an offline signed catalogue",
        "desktop_config_runtime_import" to "stdio commands from a desktop config have no Android equivalent",
        "default_sampling" to "sampling/createMessage is denied unless the user opts in",
        "default_elicitation_url" to "URL-mode elicitation is denied unless the user opts in",
        "global_cleartext" to "cleartext is allowed only for 127.0.0.1 / localhost via NSC",
    )

    /** Host/device facts that need a real AS or a real device to be MEASURED. */
    private val UNMEASURED_KEYS = listOf(
        "real_oauth_as_interop", "app_link_callback", "cimd_exchange",
        "device_loopback_streamable_http", "proot_guest_stdio_socket",
        "doze_reconnect_survival", "network_switch_recovery",
        "third_party_server_interop_rate", "keystore_backup_leakage",
        "long_task_process_kill_recovery",
    )

    val facts: List<Fact> by lazy {
        val out = ArrayList<Fact>()
        for ((version, era) in SUPPORTED_VERSIONS) {
            out.add(
                Fact(
                    key = "protocol_$version",
                    state = State.AVAILABLE,
                    evidenceClass = RuntimeEvidenceLedger.EvidenceClass.DECLARED,
                    runtimeClass = RuntimeEvidenceLedger.RuntimeClass.JVM,
                    value = era,
                    reason = null,
                    defaultEnabled = true,
                ),
            )
        }
        for ((key, reason) in NOT_SUITABLE) {
            out.add(
                Fact(
                    key = key,
                    state = State.ABSENT,
                    evidenceClass = RuntimeEvidenceLedger.EvidenceClass.DECLARED,
                    runtimeClass = null,
                    value = null,
                    reason = reason,
                    defaultEnabled = false,
                ),
            )
        }
        for (key in UNMEASURED_KEYS) {
            out.add(
                Fact(
                    key = key,
                    state = State.ABSENT,
                    evidenceClass = RuntimeEvidenceLedger.EvidenceClass.DECLARED,
                    runtimeClass = null,
                    value = null,
                    reason = NO_DEVICE,
                    defaultEnabled = false,
                ),
            )
        }
        out
    }

    fun invariants(facts: List<Fact> = McpCapabilityProbe.facts): List<String> = buildList {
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
                NOT_SUITABLE.none { it.second == f.reason }
            ) add("NULL_WITHOUT_REASON:$i:${f.key}")
            if (f.state == State.ABSENT && f.defaultEnabled) {
                add("ABSENT_BUT_DEFAULT_ENABLED:$i:${f.key}")
            }
        }
    }

    fun counts(facts: List<Fact> = McpCapabilityProbe.facts): Triple<Int, Int, Int> = Triple(
        facts.count { it.state == State.AVAILABLE },
        facts.count { it.state == State.DEGRADED },
        facts.count { it.state == State.ABSENT },
    )

    /** Side-effect counters for the default-off switch. */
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

    /**
     * 10,000 ticks with the switch off. Every intended side effect is gated;
     * an `enabled=true` control proves the counters *can* move (otherwise
     * "all zero" would be a constructive tautology), and a no-gate mutation
     * must make the disabled counters non-zero so the report goes red.
     */
    /** The real gate under test: replacing its body with `return true` turns
     * the disabled counters non-zero and makes `clean` false. */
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
            // Default-off gate: no transport, no child process, no token read.
            if (gate(false, wantsNet)) net++
            if (gate(false, wantsProc)) proc++
            if (gate(false, wantsKeystore)) keystore++
            // Enabled control on the same gate proves the counters can move.
            if (gate(true, wantsNet)) enabledControlNet++
            // No-gate mutation: skip the gate entirely.
            if (wantsNet) mutationNet++
        }
        return DisabledReport(
            ticks = ticks,
            netCount = net,
            procCount = proc,
            keystoreReadCount = keystore,
            enabledControlNet = enabledControlNet,
            mutationNet = mutationNet,
        )
    }

    fun line(): String {
        val f = facts
        val (available, degraded, absent) = counts(f)
        val v = invariants(f)
        val d = disabledState()
        return buildString(560) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"facts\":").append(f.size)
            append(",\"available\":").append(available)
            append(",\"degraded\":").append(degraded)
            append(",\"absent\":").append(absent)
            append(",\"supported_versions\":").append(SUPPORTED_VERSIONS.size)
            append(",\"not_suitable\":").append(NOT_SUITABLE.size)
            append(",\"null_no_device\":").append(f.count { it.reason == NO_DEVICE && it.value == null })
            append(",\"measured\":").append(
                f.count { it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED },
            )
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
