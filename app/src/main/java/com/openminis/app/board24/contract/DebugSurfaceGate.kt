package com.openminis.app.board24.contract

/**
 * 24-D: debug surface gate and failed-tool-result redaction.
 * Release builds deny every debug RPC; failures never echo payloads.
 *
 * Pure JVM: no Android, no org.json.
 */
object DebugSurfaceGate {

    const val TAG = "debug-surface-gate"
    const val POLICY_VERSION = "board24-2"
    const val RPC_CASES = 6

    enum class Build { DEBUG, RELEASE, UNKNOWN }
    enum class Rpc { DUMP_TRACE, FORCE_GC, SET_FLAG, READ_DIAG, UNKNOWN }
    enum class Verdict { ALLOW, DENY, NEEDS_EVIDENCE }

    data class Decision(val verdict: Verdict, val loggedFields: Int,
        val reason: String)

    fun rpc(build: Build, rpc: Rpc): Decision = when {
        build == Build.UNKNOWN || rpc == Rpc.UNKNOWN ->
            Decision(Verdict.NEEDS_EVIDENCE, 0, "unknown-build-or-rpc")
        build == Build.RELEASE -> Decision(Verdict.DENY, 0,
            "release-build-denies-debug-rpc")
        else -> Decision(Verdict.ALLOW, 3, "debug-build-rpc-allowed")
    }

    /** Only counts, verdict and policy version survive a failed result. */
    fun redactFailedResult(payloadBytes: Int, verdict: String): String =
        buildString(260) {
            append("{\"event\":\"tool-result-redacted\"")
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"payload_bytes\":").append(payloadBytes)
            append(",\"verdict\":\"").append(verdict).append('"')
            append(",\"payload_echoed\":false")
            append(",\"security_boundary\":false")
            append('}')
        }

    fun corpus(): List<Decision> = listOf(
        rpc(Build.DEBUG, Rpc.DUMP_TRACE), rpc(Build.RELEASE, Rpc.DUMP_TRACE),
        rpc(Build.RELEASE, Rpc.SET_FLAG), rpc(Build.DEBUG, Rpc.READ_DIAG),
        rpc(Build.UNKNOWN, Rpc.FORCE_GC), rpc(Build.DEBUG, Rpc.UNKNOWN),
    )

    fun invariants(c: List<Decision> = corpus()): List<String> = buildList {
        if (c.size != RPC_CASES) add("RPC_CASES:" + c.size)
        for ((i, d) in c.withIndex()) {
            if (d.verdict == Verdict.DENY && d.loggedFields != 0)
                add("DENY_LOGS_FIELDS:" + i)
        }
        if (c.count { it.verdict == Verdict.DENY } != 2) add("DENY_CASES_MISSING")
        if (c.count { it.verdict == Verdict.NEEDS_EVIDENCE } != 2)
            add("UNKNOWN_CASES_MISSING")
        val r = redactFailedResult(4096, "failed")
        if (r.contains("payload\":") || !r.contains("\"payload_echoed\":false"))
            add("REDACTION_LEAKS_PAYLOAD")
    }

    fun line(): String = buildString(620) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"rpc_cases\":").append(RPC_CASES)
        append(",\"release_deny\":").append(
            corpus().count { it.verdict == Verdict.DENY })
        append(",\"needs_evidence\":").append(
            corpus().count { it.verdict == Verdict.NEEDS_EVIDENCE })
        append(",\"payload_echoed\":false")
        append(",\"invariant_violations\":").append(invariants().size)
        append(",\"debug_rpc_installed\":false")
        append(",\"model_only\":true")
        append(",\"security_boundary\":false")
        append('}')
    }
}
