package com.openminis.app.sandbox

import com.openminis.app.observability.AuditChain

/**
 * Connects the structured `sandbox_exec` line to the board-04 hash chain.
 *
 * `SandboxRunAudit.emit()` already feeds one `sandbox` TraceEvent into
 * `TraceLog`, and the `installEventSink` writer already chains every
 * TraceEvent. But the chained record was a thin 14-field wide event derived
 * from the TraceEvent: the rich per-execution facts — termination reason,
 * supervisor-initiated flag, seccomp fallback, real stdout/stderr byte stats,
 * and the new resource attribution — stayed only in AppLogger. An auditor
 * replaying `audit-chain.jsonl` could not recompute what actually happened.
 *
 * This bridge publishes the full redacted line before the TraceEvent is
 * emitted and lets the sink consume it exactly once:
 *  - `coverage` names the runtime controls that produced the record;
 *  - `decisionInputs` carries the bounded numeric facts;
 *  - `resultHash` is sha256 over the whole `sandbox_exec` line, so the chain
 *    commits to the record instead of only to a summary;
 *  - `outcome` uses the single `ShellTermination` vocabulary rather than a
 *    success/failure boolean.
 *
 * Single-consumption matters: a second event must never inherit a previous
 * execution's digest. Pure JVM, no Android, no org.json.
 */
object SandboxChainBridge {

    const val TAG = "sandbox-chain-bridge"
    const val POLICY_VERSION = "board05-3"

    data class Extras(
        val coverage: String,
        val decisionInputs: String,
        val guardrailPolicy: String,
        val guardrailVerdict: String,
        val outcome: String,
        val resultHash: String,
    )

    private val lock = Any()
    private var pending: Extras? = null
    private var published = 0L
    private var consumed = 0L
    private var dropped = 0L

    private val TERMINATION = Regex("\"termination\":\"([^\"]+)\"")
    private val SUPERVISOR = Regex("\"supervisor_initiated\":(true|false)")
    private val SECCOMP = Regex("\"seccomp_fallback\":(true|false)")
    private val TRUNCATED = Regex("\"truncated\":(true|false)")
    private val TOTAL = Regex("\"total_bytes\":(\\d+)")
    private val KEPT = Regex("\"kept_bytes\":(\\d+)")
    private val DURATION = Regex("\"duration_ms\":(\\d+)")
    private val CPU = Regex("\"cpu_ms\":(\\d+)")
    private val FILE_BYTES = Regex("\"file_bytes\":(\\d+)")
    private val RSS = Regex("\"rss_mib\":(-?\\d+)")
    private val MONOTONIC = Regex("\"monotonic\":(true|false)")

    private fun find(re: Regex, line: String, default: String): String =
        re.find(line)?.groupValues?.get(1) ?: default

    /** Parse the redacted structured line. Never throws on a malformed record. */
    fun fromAuditLine(line: String): Extras {
        val termination = find(TERMINATION, line, "unknown")
        val supervisor = find(SUPERVISOR, line, "false")
        val seccomp = find(SECCOMP, line, "false")
        val truncated = find(TRUNCATED, line, "false")
        val hasResource = line.contains("\"resource\":{")
        val total = find(TOTAL, line, "0")
        val kept = find(KEPT, line, "0")
        val duration = find(DURATION, line, "0")
        val cpu = find(CPU, line, "0")
        val fileBytes = find(FILE_BYTES, line, "0")
        val rss = find(RSS, line, "-1")
        val monotonic = find(MONOTONIC, line, "false")

        val coverage = buildString(150) {
            append("sandbox,termination=").append(termination)
            append(",supervisor=").append(supervisor)
            append(",seccomp=").append(seccomp)
            append(",truncated=").append(truncated)
            append(",resource=").append(if (hasResource) "proxy" else "absent")
        }.take(160)

        val decisionInputs = buildString(150) {
            append("dur_ms=").append(duration)
            append(",stdout_total=").append(total)
            append(",kept=").append(kept)
            append(",mono=").append(monotonic)
            append(",cpu_ms=").append(cpu)
            append(",file_bytes=").append(fileBytes)
            append(",rss_mib=").append(rss)
        }.take(128)

        return Extras(
            coverage = coverage,
            decisionInputs = decisionInputs,
            guardrailPolicy = "sandbox_runtime/$POLICY_VERSION",
            guardrailVerdict = "",
            outcome = termination,
            resultHash = AuditChain.hash(line),
        )
    }

    /** Called by `SandboxRunAudit.emit` before the TraceEvent is dispatched. */
    fun publish(line: String) = synchronized(lock) {
        val previous = pending
        if (previous != null) dropped++ // an unconsumed record is never reused
        pending = fromAuditLine(line)
        published++
    }

    /** Consume once. A second call returns null instead of repeating a digest. */
    fun take(): Extras? = synchronized(lock) {
        val e = pending
        pending = null
        if (e != null) consumed++
        e
    }

    fun stats(): Triple<Long, Long, Long> = synchronized(lock) {
        Triple(published, consumed, dropped)
    }

    fun reset() = synchronized(lock) {
        pending = null; published = 0L; consumed = 0L; dropped = 0L
    }

    /** One bounded NDJSON line for the run report. */
    fun line(): String = buildString(220) {
        val (p, c, d) = stats()
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"published\":").append(p)
        append(",\"consumed\":").append(c)
        append(",\"dropped\":").append(d)
        append(",\"single_consumption\":true")
        append(",\"result_hash\":\"sha256\"")
        append('}')
    }
}
