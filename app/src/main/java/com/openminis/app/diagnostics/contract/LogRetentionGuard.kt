package com.openminis.app.diagnostics.contract

/**
 * Retention / bounds boundary for DIAGNOSTICS AND OBSERVABILITY
 * (user-sequence board 20 / board20-1).
 *
 * A diagnostic writer that cannot bound itself is a storage bug waiting for
 * a long agent run. The repo already bounds every exit; this object makes
 * the whole table machine-readable instead of scattering constants across
 * seven files.
 *
 * | Bound | Value | Owner |
 * |---|---|---|
 * | per-day app log file | 64 MB, newest half kept on truncate | `AppLogger.MAX_LOG_FILE_BYTES` |
 * | size-check interval | 1 MB | `AppLogger.SIZE_CHECK_EVERY_BYTES` |
 * | log retention | 15 days | `AppLogger.MAX_AGE_DAYS` / `pruneOldLogs()` |
 * | head read | 2 MB | `TextFiles.DEFAULT_LOG_CAP_BYTES` |
 * | log-screen char read | 100 000 chars | `LogManagementScreen.shareLogFile` |
 * | crash line / total | 400 chars / 24 000 chars | `CrashLogRedactor` |
 * | exit records per collect | 16 | `ExitInfoCollector.MAX_RECORDS` |
 * | tombstone head per report | 256 kB | `ExitInfoCollector.MAX_TRACE_BYTES` |
 * | tombstone parser global cap | 64 MB | `TombstoneSummary.MAX_TOTAL_BYTES` |
 * | tombstone thread entry | 1 MB | `TombstoneSummary` |
 * | flat trace ring | 2 000 events | `TraceLog` |
 * | span tree | 4 096 spans | `RunTrace` |
 * | attributes per span | 32 / key 64 / value 512 | `TraceRedaction` |
 * | audit-chain sink | 2 MB rotation | `docs/observability.md` board 04 |
 *
 * Android's own log buffer is a separate, device-dependent ring: `logcat -g`
 * reports per-buffer sizes and `logcat -G` changes them at runtime; increasing
 * capacity only lengthens the retention window, it does not remove the write
 * cost or the socket-drop risk [citation:9][citation:3][citation:15]. So the
 * app's own file caps are the ones it actually controls. Writing sensitive
 * values into logcat at all is a disclosure risk: since API 16 only
 * privileged system apps can read `READ_LOGS`, but app-generated logs can
 * still carry credentials into any exported file, and the general guidance is
 * not to log secrets or unpredictable error text [citation:4][citation:16].
 *
 * Board 20 adds one new bound: `CrashLogRedactor.redactUnbounded()` has NO
 * internal cap by design, because its caller (`ExitInfoCollector`) already
 * caps the tombstone at 256 kB. Applying the 24 kB crash-file cap there
 * would silently destroy the evidence. "Bounded" therefore means the
 * composite path is bounded, not that every function truncates.
 *
 * Pure JVM, state-free, ADVISORY. Every line is redacted NDJSON with
 * `security_boundary: false`; no path or file name is logged.
 */
object LogRetentionGuard {

    const val TAG = "log-retention"
    const val POLICY_VERSION = "board20-1"

    const val LOG_FILE_CAP_BYTES = 64L * 1024 * 1024
    const val LOG_SIZE_CHECK_EVERY_BYTES = 1L * 1024 * 1024
    const val LOG_MAX_AGE_DAYS = 15
    const val TEXT_READ_HEAD_CAP_BYTES = 2 * 1024 * 1024
    const val LOG_SHARE_CHAR_CAP = 100_000
    const val CRASH_MAX_LINE_CHARS = 400
    const val CRASH_MAX_TOTAL_CHARS = 24_000
    const val EXIT_INFO_MAX_RECORDS = 16
    const val EXIT_INFO_TRACE_CAP_BYTES = 256 * 1024
    const val TOMBSTONE_GLOBAL_CAP_BYTES = 64L * 1024 * 1024
    const val TOMBSTONE_THREAD_ENTRY_CAP_BYTES = 1 shl 20
    const val TRACELOG_RING_EVENTS = 2_000
    const val RUNTRACE_MAX_SPANS = 4_096
    const val MAX_ATTRIBUTES = 32
    const val MAX_KEY_LENGTH = 64
    const val MAX_VALUE_LENGTH = 512
    const val AUDIT_CHAIN_ROTATE_BYTES = 2 * 1024 * 1024
    const val BOUND_COUNT = 17

    enum class Bound {
        APP_LOG_FILE, SIZE_CHECK_INTERVAL, LOG_AGE, TEXT_READ_HEAD, LOG_SHARE_CHARS,
        CRASH_LINE, CRASH_TOTAL, EXIT_RECORDS, EXIT_TOMBSTONE_HEAD,
        TOMBSTONE_GLOBAL, TOMBSTONE_THREAD_ENTRY, TRACE_RING, SPAN_TREE,
        SPAN_ATTRIBUTES, SPAN_KEY, SPAN_VALUE, AUDIT_CHAIN_ROTATION,
    }

    enum class Verdict { ALL_BOUNDED, UNBOUNDED_WRITER, UNKNOWN }
    enum class Risk { READY, BLOCKED, UNKNOWN }

    data class Decision(
        val verdict: Verdict,
        val risk: Risk,
        val bounds: Int,
        val logCapBytes: Long,
        val exitTraceCapBytes: Int,
        val crashTotalCapChars: Int,
        val everyWriterBounded: Boolean,
        val redactUnboundedHasOwnCap: Boolean,
        val reason: String,
    ) {
        val shippable: Boolean get() = risk == Risk.READY
    }

    fun bounds(): List<Bound> = Bound.values().toList()

    /** The composite exit-info path: 16 records × (header + 256 kB head). */
    fun exitInfoWorstCaseBytes(): Long =
        EXIT_INFO_MAX_RECORDS.toLong() *
            (EXIT_INFO_TRACE_CAP_BYTES + 4L * 1024)

    fun evaluate(everyWriterBounded: Boolean = true): Decision {
        val verdict = if (everyWriterBounded) Verdict.ALL_BOUNDED else Verdict.UNBOUNDED_WRITER
        val risk = if (everyWriterBounded) Risk.READY else Risk.BLOCKED
        val reason = if (everyWriterBounded)
            "seventeen-explicit-bounds-and-one-composite-path-cap"
        else "an-evidence-writer-has-no-bound"
        return Decision(verdict, risk, BOUND_COUNT, LOG_FILE_CAP_BYTES,
            EXIT_INFO_TRACE_CAP_BYTES, CRASH_MAX_TOTAL_CHARS,
            everyWriterBounded, false, reason)
    }

    fun shipped(): Decision = evaluate()
    fun unbounded(): Decision = evaluate(false)

    fun line(d: Decision): String = buildString(560) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verdict\":\"").append(d.verdict.name.lowercase()).append('"')
        append(",\"risk\":\"").append(d.risk.name.lowercase()).append('"')
        append(",\"bounds\":").append(d.bounds)
        append(",\"log_cap_bytes\":").append(d.logCapBytes)
        append(",\"exit_trace_cap_bytes\":").append(d.exitTraceCapBytes)
        append(",\"crash_total_cap_chars\":").append(d.crashTotalCapChars)
        append(",\"exit_info_worst_case_bytes\":").append(exitInfoWorstCaseBytes())
        append(",\"every_writer_bounded\":").append(d.everyWriterBounded)
        append(",\"redact_unbounded_has_own_cap\":").append(d.redactUnboundedHasOwnCap)
        append(",\"shippable\":").append(d.shippable)
        append(",\"reason\":\"").append(esc(d.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(520) {
        append("{\"bound_count\":").append(BOUND_COUNT)
        append(",\"bound_kinds\":").append(Bound.values().size)
        append(",\"log_file_cap_bytes\":").append(LOG_FILE_CAP_BYTES)
        append(",\"log_size_check_every_bytes\":").append(LOG_SIZE_CHECK_EVERY_BYTES)
        append(",\"log_max_age_days\":").append(LOG_MAX_AGE_DAYS)
        append(",\"text_read_head_cap_bytes\":").append(TEXT_READ_HEAD_CAP_BYTES)
        append(",\"log_share_char_cap\":").append(LOG_SHARE_CHAR_CAP)
        append(",\"crash_max_line_chars\":").append(CRASH_MAX_LINE_CHARS)
        append(",\"crash_max_total_chars\":").append(CRASH_MAX_TOTAL_CHARS)
        append(",\"exit_info_max_records\":").append(EXIT_INFO_MAX_RECORDS)
        append(",\"exit_info_trace_cap_bytes\":").append(EXIT_INFO_TRACE_CAP_BYTES)
        append(",\"tombstone_global_cap_bytes\":").append(TOMBSTONE_GLOBAL_CAP_BYTES)
        append(",\"tombstone_thread_entry_cap_bytes\":").append(TOMBSTONE_THREAD_ENTRY_CAP_BYTES)
        append(",\"tracelog_ring_events\":").append(TRACELOG_RING_EVENTS)
        append(",\"runtrace_max_spans\":").append(RUNTRACE_MAX_SPANS)
        append(",\"max_attributes\":").append(MAX_ATTRIBUTES)
        append(",\"max_key_length\":").append(MAX_KEY_LENGTH)
        append(",\"max_value_length\":").append(MAX_VALUE_LENGTH)
        append(",\"audit_chain_rotate_bytes\":").append(AUDIT_CHAIN_ROTATE_BYTES)
        append(",\"exit_info_worst_case_bytes\":").append(exitInfoWorstCaseBytes())
        append(",\"verdicts\":").append(Verdict.values().size)
        append(",\"risks\":").append(Risk.values().size)
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append('}')
    }

    private fun esc(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (ch < ' ') sb.append(' ') else sb.append(ch)
        }
        return sb.toString()
    }
}
