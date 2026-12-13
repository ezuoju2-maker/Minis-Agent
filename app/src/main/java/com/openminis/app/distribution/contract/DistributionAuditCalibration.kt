package com.openminis.app.distribution.contract

/**
 * Board 19 P0: seven audit-mirror drifts recorded SIDE BY SIDE.
 *
 * `DistributionSurfaceContract` (board19-1) is structurally self-consistent,
 * but its `*_AT_HEAD` snapshot constants and `ReleaseIdentityGuard`'s version
 * mirror have moved on since that HEAD. Following boards 17/18 we record, not
 * rewrite: `shipped_contract_rewritten=false`. Nothing here changes a shipped
 * decision, a build config value or an evidence line.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object DistributionAuditCalibration {

    const val TAG = "distribution-audit-calibration"
    const val POLICY_VERSION = "board19-2"
    const val GAP_ENUM_ITEMS = 28
    const val GAPS_ROWS = 28
    const val REQUIRED_GATES = 50
    const val BASE_GATES = 34
    const val PARTIAL_GATE_GROUPS = 2
    const val GATES_PER_PARTIAL = 8
    const val VERSION_CODE_DECLARED = 250
    const val VERSION_CODE_MEASURED = 254
    const val VERSION_CODE_DELTA = 4
    const val SURFACE_TEST_LINES_DECLARED = 64
    const val SURFACE_TEST_LINES_MEASURED = 143
    const val CHANGELOG_LINES_DECLARED = 459
    const val CHANGELOG_LINES_MEASURED = 811
    const val DISTRIBUTION_DOC_LINES_DECLARED = 42
    const val DISTRIBUTION_DOC_LINES_MEASURED = 114
    const val ROADMAP_DOC_LINES_DECLARED = 91
    const val ROADMAP_DOC_LINES_MEASURED = 60

    enum class Kind { SNAPSHOT_DRIFT, SEMANTIC_DRIFT }

    enum class Item {
        VERSION_CODE, VERSION_NAME, SURFACE_TEST_LINES, CHANGELOG_LINES,
        DISTRIBUTION_DOC_LINES, ROADMAP_DOC_LINES,
        CHANGELOG_VERSION_CONSISTENCY,
    }

    data class Row(
        val item: Item,
        val kind: Kind,
        val declared: String,
        val measured: String,
        val note: String,
    )

    val ROWS: List<Row> = listOf(
        Row(Item.VERSION_CODE, Kind.SNAPSHOT_DRIFT, "250", "254",
            "ReleaseIdentityGuard.VERSION_CODE is emitted as current release identity"),
        Row(Item.VERSION_NAME, Kind.SNAPSHOT_DRIFT,
            "2.2.19-security-2026-12-07", "2.2.23",
            "gradle versionName moved on; audit line can mislead a reader"),
        Row(Item.SURFACE_TEST_LINES, Kind.SNAPSHOT_DRIFT, "64", "143",
            "DistributionSurfaceTest grew to 8 @Test"),
        Row(Item.CHANGELOG_LINES, Kind.SNAPSHOT_DRIFT, "459", "811",
            "board 17/18/19 entries appended"),
        Row(Item.DISTRIBUTION_DOC_LINES, Kind.SNAPSHOT_DRIFT, "42", "114",
            "docs/distribution.md board 19 section appended"),
        Row(Item.ROADMAP_DOC_LINES, Kind.SNAPSHOT_DRIFT, "91", "60",
            "roadmap was trimmed; drift direction is opposite"),
        Row(Item.CHANGELOG_VERSION_CONSISTENCY, Kind.SEMANTIC_DRIFT,
            "Gap=PROVIDED", "evidence premise no longer holds",
            "gradle is 254/2.2.23 while the gap asserts a matching CHANGELOG"),
    )

    /** Seven rows: six snapshot drifts and one semantic drift. */
    fun kinds(): Pair<Int, Int> = ROWS.count { it.kind == Kind.SNAPSHOT_DRIFT } to
        ROWS.count { it.kind == Kind.SEMANTIC_DRIFT }

    /** Structure is intact: 28/28 same name and order, 20/2/6, 50 gates. */
    fun contractSelfConsistent(): Boolean =
        GAP_ENUM_ITEMS == DistributionSurfaceContract.Gap.values().size &&
            GAPS_ROWS == DistributionSurfaceContract.GAPS.size &&
            DistributionSurfaceContract.Gap.values().toList() ==
                DistributionSurfaceContract.GAPS.map { it.gap } &&
            DistributionSurfaceContract.PROVIDED_COUNT == 20 &&
            DistributionSurfaceContract.PARTIAL_COUNT == 2 &&
            DistributionSurfaceContract.ABSENT_COUNT == 6 &&
            DistributionSurfaceContract.counts() == Triple(20, 2, 6) &&
            REQUIRED_GATES == DistributionSurfaceContract.requiredGates().size

    /** The shipped 50 gates are derived, not a magic constant. */
    fun derivedGateCount(partialAmongTwo: Int = PARTIAL_GATE_GROUPS): Int =
        BASE_GATES + GATES_PER_PARTIAL * partialAmongTwo.coerceIn(0, PARTIAL_GATE_GROUPS)

    /** False: the version mirror is four codes behind gradle. */
    fun releaseIdentityMirrorMatchesGradle(): Boolean =
        ReleaseIdentityGuard.VERSION_CODE == VERSION_CODE_MEASURED &&
            ReleaseIdentityGuard.VERSION_NAME == "2.2.23"

    /** False until the shipped snapshot constants are actually reconciled. */
    fun snapshotConstantsCurrent(): Boolean =
        DistributionSurfaceContract.SURFACE_TEST_LINES_AT_HEAD == SURFACE_TEST_LINES_MEASURED &&
            DistributionSurfaceContract.CHANGELOG_LINES_AT_HEAD == CHANGELOG_LINES_MEASURED &&
            DistributionSurfaceContract.DISTRIBUTION_DOC_LINES_AT_HEAD ==
                DISTRIBUTION_DOC_LINES_MEASURED &&
            DistributionSurfaceContract.ROADMAP_DOC_LINES_AT_HEAD == ROADMAP_DOC_LINES_MEASURED

    fun line(): String = buildString(680) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"shipped_policy\":\"").append(
            DistributionSurfaceContract.POLICY_VERSION).append('"')
        append(",\"drift_rows\":").append(ROWS.size)
        val (snap, sem) = kinds()
        append(",\"snapshot_drifts\":").append(snap)
        append(",\"semantic_drifts\":").append(sem)
        append(",\"version_code_delta\":").append(VERSION_CODE_DELTA)
        append(",\"gap_enum_items\":").append(GAP_ENUM_ITEMS)
        append(",\"gaps_rows\":").append(GAPS_ROWS)
        append(",\"required_gates\":").append(REQUIRED_GATES)
        append(",\"derived_gates\":").append(derivedGateCount())
        append(",\"contract_self_consistent\":").append(contractSelfConsistent())
        append(",\"identity_mirror_matches_gradle\":").append(
            releaseIdentityMirrorMatchesGradle())
        append(",\"snapshot_constants_current\":").append(snapshotConstantsCurrent())
        append(",\"shipped_contract_rewritten\":false")
        append(",\"shipped_version_rewritten\":false")
        append(",\"security_boundary\":false")
        append('}')
    }
}
