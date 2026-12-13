package com.openminis.app.board24.contract

/**
 * Board 24 (final board) full-rewalk contract.
 *
 * The board has two obligations: register the packages that boards 01-23
 * never named (24-A..24-G), and add globally researched, integrable new
 * surfaces (24-H..24-K). Each group is a set of Gap facts with a status,
 * so "not done" stays visible instead of being folded into prose.
 *
 * This object is a pure JVM declaration, not an implementation claim.
 * The shipped `SecuritySurfaceContract` (board24-1) is NOT modified: its
 * 33 gaps, 55 gates and six ABSENT capabilities stay as they were.
 *
 * Pure JVM: no Android, no org.json.
 */
object Board24SurfaceContract {

    const val TAG = "board24-surface"
    const val POLICY_VERSION = "board24-2"
    const val BOARD_COUNT = 24
    const val SHIPPED_SECURITY_VERSION = "board24-1"
    const val SHIPPED_SECURITY_GAPS = 33
    const val SHIPPED_SECURITY_GATES = 55
    const val SHIPPED_SECURITY_TOOLS = 48
    const val SHIPPED_SECURITY_DOMAINS = 16
    const val PACKAGE_UNITS = 47
    const val MAIN_KT_FILES = 1192
    const val MAIN_KT_LINES_REPORTED = 291843
    const val MAIN_KT_LINES_MEASURED = 291845
    const val TOP_LEVEL_PACKAGES = 44
    const val COVERED_UNITS = 34
    const val ADDED_UNITS = 7
    const val NEW_PROPOSALS = 4
    const val TRUE_ORPHANS = 0
    const val EVAL_ACCEPTANCE_DOCS = 24

    enum class Group { A, B, C, D, E, F, G, H, I, J, K }

    enum class Status { PROVIDED, PARTIAL, ABSENT }

    enum class Gap {
        // 24-A speech and capability negotiation
        SPEECH_OFFLINE_DEGRADE_TRUTH_TABLE,
        SPEECH_RELEASE_LEDGER,
        CAPABILITY_NEGOTIATOR,
        // 24-B non-session data assets
        DATA_ASSET_RETENTION,
        MOUNT_SCOPE_GUARD,
        PAYLOAD_BUDGET_GATE,
        // 24-C offload and alarm rearm
        OFFLOAD_DEGRADE_POLICY,
        ALARM_REARM_LEDGER,
        // 24-D debug surface and tool-result redaction
        DEBUG_SURFACE_GATE,
        TOOL_RESULT_REDACTION,
        // 24-E inbound and local trust
        TRUST_ORIGIN_POLICY,
        DEEP_LINK_ALLOWLIST_GATE,
        // 24-F small utilities
        URL_MARKER_POLICY,
        SEGMENT_BOUNDARY_GUARD,
        USAGE_UNIT_GUARD,
        // 24-G cleanup candidate ledger (does not execute wrap-up A/B)
        CLEANUP_CANDIDATE_LEDGER,
        // 24-H replay and golden-trace gate
        REPLAY_VERIFIER,
        REPLAY_CORPUS,
        REPLAY_BUDGET,
        REPLAY_DETERMINISM_GATE,
        // 24-I response cache governance
        CACHE_KEY_CANONICALIZER,
        CACHE_INTEGRITY_GATE,
        CACHE_INVALIDATION_POLICY,
        CACHE_SENSITIVITY_GATE,
        // 24-J structured output and bounded repair
        OUTPUT_CODEC,
        TOOL_SCHEMA,
        REPAIR_BUDGET,
        // 24-K resource budget and global cancellation
        RESOURCE_BUDGET_LEDGER,
        CANCELLATION_PROPAGATION_POLICY,
        // cross-cutting
        AUDIT_BRIDGE_DELEGATION,
        SCORECARD_AND_DOCS_TRUTH,
        CI_MUTATION_SELFTEST,
        SECURITY_CONTRACT_FREEZE,
        DEVICE_LEVEL_EVIDENCE,
        HOT_PATH_INSTALLATION,
        WRAPUP_A_B_C_D,
    }

    data class GapFact(val gap: Gap, val group: Group, val status: Status,
        val evidence: String)

    val GAPS: List<GapFact> = listOf(
        GapFact(Gap.SPEECH_OFFLINE_DEGRADE_TRUTH_TABLE, Group.A, Status.PROVIDED,
            "Board24DecisionsTest.speech offline degrade truth table"),
        GapFact(Gap.SPEECH_RELEASE_LEDGER, Group.A, Status.PROVIDED,
            "Board24DecisionsTest.speech release ledger reentrant"),
        GapFact(Gap.CAPABILITY_NEGOTIATOR, Group.A, Status.PARTIAL,
            "CapabilityNegotiator stays PARTIAL; no 16-combination table, no live probe"),
        GapFact(Gap.DATA_ASSET_RETENTION, Group.B, Status.PROVIDED,
            "Board24DecisionsTest.plaintext env never persisted"),
        GapFact(Gap.MOUNT_SCOPE_GUARD, Group.B, Status.PROVIDED,
            "Board24DecisionsTest.traversal path denied"),
        GapFact(Gap.PAYLOAD_BUDGET_GATE, Group.B, Status.PROVIDED,
            "Board24DecisionsTest.payload size ceiling"),
        GapFact(Gap.OFFLOAD_DEGRADE_POLICY, Group.C, Status.PROVIDED,
            "Board24DecisionsTest.no-shizuku must degrade"),
        GapFact(Gap.ALARM_REARM_LEDGER, Group.C, Status.PROVIDED,
            "Board24DecisionsTest.rearm idempotent"),
        GapFact(Gap.DEBUG_SURFACE_GATE, Group.D, Status.PROVIDED,
            "Board24DecisionsTest.release build denies debug rpc"),
        GapFact(Gap.TOOL_RESULT_REDACTION, Group.D, Status.PROVIDED,
            "Board24DecisionsTest.failed result never echoes payload"),
        GapFact(Gap.TRUST_ORIGIN_POLICY, Group.E, Status.PROVIDED,
            "Board24DecisionsTest.non-https and non-asset blocked"),
        GapFact(Gap.DEEP_LINK_ALLOWLIST_GATE, Group.E, Status.PROVIDED,
            "Board24DecisionsTest.shortcut target validated"),
        GapFact(Gap.URL_MARKER_POLICY, Group.F, Status.PROVIDED,
            "Board24DecisionsTest.unknown scheme rejected"),
        GapFact(Gap.SEGMENT_BOUNDARY_GUARD, Group.F, Status.PROVIDED,
            "Board24DecisionsTest.segment boundary stable"),
        GapFact(Gap.USAGE_UNIT_GUARD, Group.F, Status.PROVIDED,
            "Board24DecisionsTest.usage unit drift red"),
        GapFact(Gap.CLEANUP_CANDIDATE_LEDGER, Group.G, Status.PROVIDED,
            "Board24DecisionsTest.cleanup candidate carries refcount"),
        GapFact(Gap.REPLAY_VERIFIER, Group.H, Status.PROVIDED,
            "Board24NewSurfacesTest.tool call order swap fails with index"),
        GapFact(Gap.REPLAY_CORPUS, Group.H, Status.PROVIDED,
            "Board24NewSurfacesTest.bad ndjson row cannot empty corpus"),
        GapFact(Gap.REPLAY_BUDGET, Group.H, Status.PROVIDED,
            "Board24NewSurfacesTest.budget exceeded is bounded"),
        GapFact(Gap.REPLAY_DETERMINISM_GATE, Group.H, Status.PROVIDED,
            "Board24NewSurfacesTest.replay twice byte identical"),
        GapFact(Gap.CACHE_KEY_CANONICALIZER, Group.I, Status.PROVIDED,
            "Board24NewSurfacesTest.field order stable / system prompt changes key"),
        GapFact(Gap.CACHE_INTEGRITY_GATE, Group.I, Status.PROVIDED,
            "Board24NewSurfacesTest.digest mismatch evicts and counts poison"),
        GapFact(Gap.CACHE_INVALIDATION_POLICY, Group.I, Status.PROVIDED,
            "Board24NewSurfacesTest.stale policy version evicts"),
        GapFact(Gap.CACHE_SENSITIVITY_GATE, Group.I, Status.PROVIDED,
            "Board24NewSurfacesTest.credential-shaped request may not store"),
        GapFact(Gap.OUTPUT_CODEC, Group.J, Status.PROVIDED,
            "Board24NewSurfacesTest.legal json passes with zero repairs"),
        GapFact(Gap.TOOL_SCHEMA, Group.J, Status.PROVIDED,
            "Board24NewSurfacesTest.missing required field never invented"),
        GapFact(Gap.REPAIR_BUDGET, Group.J, Status.PROVIDED,
            "Board24NewSurfacesTest.second failure asks user, no loop"),
        GapFact(Gap.RESOURCE_BUDGET_LEDGER, Group.K, Status.PROVIDED,
            "Board24NewSurfacesTest.unbalanced and dup release detected"),
        GapFact(Gap.CANCELLATION_PROPAGATION_POLICY, Group.K, Status.PROVIDED,
            "Board24NewSurfacesTest.reverse order release continues on failure"),
        GapFact(Gap.AUDIT_BRIDGE_DELEGATION, Group.K, Status.PROVIDED,
            "Board24ObservabilityTest.twentieth bridge delegates board 23"),
        GapFact(Gap.SCORECARD_AND_DOCS_TRUTH, Group.K, Status.PROVIDED,
            "Board24ObservabilityTest.scorecard reproduces csv"),
        GapFact(Gap.CI_MUTATION_SELFTEST, Group.K, Status.PARTIAL,
            "verify_board24_other.py --mutation SELFTEST; workflow auto step absent"),
        GapFact(Gap.SECURITY_CONTRACT_FREEZE, Group.K, Status.PROVIDED,
            "Board24FullRewalkWiringTest.shipped constants unchanged"),
    )

    // Three enum constants are deliberately NOT registered in GAPS: they
    // are the capabilities that still need a device, a production caller
    // or the wrap-up steps. enum.size - GAPS.size is the ABSENT count.
    val BY_GAP: Map<Gap, GapFact> = GAPS.associateBy { it.gap }

    val PROVIDED_COUNT: Int get() = GAPS.count { it.status == Status.PROVIDED }
    val PARTIAL_COUNT: Int get() = GAPS.count { it.status == Status.PARTIAL }
    val ABSENT_COUNT: Int get() = GAPS.count { it.status == Status.ABSENT }

    fun status(g: Gap): Status = BY_GAP[g]?.status ?: Status.ABSENT

    fun counts(): Triple<Int, Int, Int> =
        Triple(PROVIDED_COUNT, PARTIAL_COUNT,
            Gap.values().size - GAPS.size)

    fun byGroup(g: Group): List<GapFact> = GAPS.filter { it.group == g }

    /** Upstream 55 gates are untouched; only board-24 gates are appended. */
    fun requiredGates(): List<String> {
        val gates = LinkedHashSet<String>()
        gates.add("board24_surface_contract_aligned")
        gates.add("board24_chain_seq_gate")
        gates.add("replay_determinism_gate")
        gates.add("cache_poison_gate")
        gates.add("repair_budget_gate")
        gates.add("resource_balance_gate")
        gates.add("security_contract_freeze")
        gates.add("board24_mutation_selftest")
        return gates.toList()
    }

    fun line(): String = buildString(900) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"board_count\":").append(BOARD_COUNT)
        append(",\"shipped_security_version\":\"").append(SHIPPED_SECURITY_VERSION).append('"')
        append(",\"gap_enum_count\":").append(Gap.values().size)
        append(",\"gap_rows\":").append(GAPS.size)
        append(",\"provided\":").append(PROVIDED_COUNT)
        append(",\"partial\":").append(PARTIAL_COUNT)
        append(",\"absent\":").append(counts().third)
        append(",\"groups\":").append(Group.values().size)
        append(",\"gates\":").append(requiredGates().size)
        append(",\"package_units\":").append(PACKAGE_UNITS)
        append(",\"covered_units\":").append(COVERED_UNITS)
        append(",\"added_units\":").append(ADDED_UNITS)
        append(",\"new_proposals\":").append(NEW_PROPOSALS)
        append(",\"true_orphans\":").append(TRUE_ORPHANS)
        append(",\"main_kt_files\":").append(MAIN_KT_FILES)
        append(",\"main_kt_lines_measured\":").append(MAIN_KT_LINES_MEASURED)
        append(",\"shipped_contract_rewritten\":false")
        append(",\"security_boundary\":false")
        append('}')
    }
}
