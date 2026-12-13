package com.openminis.app.board24.contract

/**
 * 24-G: read-only cleanup candidate ledger handed to wrap-up A/B.
 *
 * Board 24 does NOT execute cleanup. Each candidate carries a path, a
 * reference count and a reason; only zero-reference candidates may be
 * considered by wrap-up B. The research step found zero true orphans,
 * so every shipped candidate here is intentionally retained.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object CleanupCandidateLedger {

    const val TAG = "cleanup-candidate-ledger"
    const val POLICY_VERSION = "board24-2"
    const val CANDIDATES = 5
    const val TRUE_ORPHANS = 0

    enum class Owner { WRAPUP_A, WRAPUP_B, WRAPUP_C, RETAIN }

    data class Candidate(val path: String, val refCount: Int,
        val owner: Owner, val reason: String)

    val ROWS: List<Candidate> = listOf(
        Candidate("util/CopilotFeatureFlag.kt", 1, Owner.WRAPUP_A,
            "feature flag appears fixed; wording/flag review only"),
        Candidate("app/proguard-rules.pro", 3, Owner.WRAPUP_B,
            "keep rule width is a full-source scan candidate"),
        Candidate("gradle/libs.versions.toml", 8, Owner.WRAPUP_B,
            "dependency hygiene is a full-source scan candidate"),
        Candidate("docs/roadmap.md", 0, Owner.WRAPUP_A,
            "zero code references; documentation truth review only"),
        Candidate("scripts/verify_share_clipdata.py", 2, Owner.RETAIN,
            "live CI gate from board 23, must not be removed"),
    )

    fun zeroReference(): List<Candidate> = ROWS.filter { it.refCount == 0 }

    /** Only wrap-up B may turn a zero-ref candidate into a deletion. */
    fun mayEnterWrapupB(c: Candidate): Boolean =
        c.refCount == 0 && c.owner == Owner.WRAPUP_B

    fun invariants(r: List<Candidate> = ROWS): List<String> = buildList {
        if (r.size != CANDIDATES) add("CANDIDATE_COUNT:" + r.size)
        for ((i, c) in r.withIndex()) {
            if (c.path.isBlank()) add("NO_PATH:" + i)
            if (c.reason.isBlank()) add("NO_REASON:" + i)
            if (c.refCount < 0) add("NEGATIVE_REFCOUNT:" + i)
            if (mayEnterWrapupB(c)) add("ZERO_REF_DELETABLE_CANDIDATE:" + i)
        }
        if (r.map { it.path }.toSet().size != r.size) add("DUPLICATE_PATH")
    }

    fun line(): String = buildString(700) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"candidates\":").append(CANDIDATES)
        append(",\"zero_reference\":").append(zeroReference().size)
        append(",\"true_orphans\":").append(TRUE_ORPHANS)
        append(",\"wrapup_b_deletable\":").append(
            ROWS.count { mayEnterWrapupB(it) })
        append(",\"invariant_violations\":").append(invariants().size)
        append(",\"cleanup_executed\":false")
        append(",\"files_deleted\":0")
        append(",\"read_only\":true")
        append(",\"path_in_audit\":false")
        append(",\"security_boundary\":false")
        append('}')
    }
}
