package com.openminis.app.diagnostics.contract

/**
 * Signal-completeness boundary for DIAGNOSTICS AND OBSERVABILITY
 * (user-sequence board 20 / board20-1).
 *
 * The three pillars [citation:7][citation:19]: logs answer "what happened",
 * metrics answer "how much / how often / how fast", traces answer "where did
 * the time go". A request that cannot be traced by a correlation id is a bug
 * that cannot be fixed; structured NDJSON beats prose, redaction belongs at
 * the logger rather than at the call site, and metric labels must stay
 * low-cardinality [citation:7][citation:11][citation:4][citation:16].
 *
 * What this repo ALREADY has:
 *
 *  - **Logs**: `logging/AppLogger` (opt-in, 64 MB per-file cap, 15-day prune,
 *    INFO by default, DEBUG only when verbose, main-thread write-cost stats
 *    via `drainStats()`), `logging/LogcatTailer` (stdout/stderr + logcat with
 *    an echo filter), `util/TextFiles.readHead/readHeadChars` (bounded reads
 *    so a 200 MB file cannot OOM before truncation). Three dedicated tests:
 *    `LogHotPathTest`, `LogRetentionAndLevelTest`, `LogcatEchoFilterTest`.
 *  - **Traces**: `observability/` — `TraceIds` (W3C-width 32/16 hex),
 *    `TraceContext` (`traceparent` parse/format + sampled flag),
 *    `TraceRedaction`, `RunTrace` (span tree, retries as children, bounded
 *    NDJSON), `OtlpTrace` (GenAI attributes), `TraceLog` (2 000-event ring
 *    + migration bridge), `SamplingPolicy` (FNV-1a + splitmix64, once per
 *    trace), `CostAttribution`, `RunTraceCollector`, plus `AuditChain`,
 *    `SecurityNoiseRollup` from the board-04 audit pass. 12 HEAD
 *    observability tests plus 2 local board-04 audit-chain tests.
 *  - **Crash evidence**: `crash/` — `CrashFileWriter` (redacted stack),
 *    `CrashLogRedactor`, `CrashFrequencyDetector`, `ExitInfoCollector`
 *    (`ApplicationExitInfo` on API 31+, high-water de-dup, 16 records,
 *    256 kB tombstone head), `NativeCrashHandler`, `TombstoneSummary`
 *    (proto + text parsers, 64 MB global cap). `ApplicationExitInfo` exposes
 *    REASON_ANR / REASON_CRASH / REASON_CRASH_NATIVE and the ANR trace
 *    stream on API 30+ [citation:8].
 *  - **Diagnostics**: `diagnostics/` — 14 objects including
 *    `EnvironmentCheck` (8 pure snapshot rules, 10 JVM tests, surfaced by
 *    `CompatibilityScreen`), `HangDetector`, `JankDiag` + `JankDiagStats`
 *    (frame/stream windows; JankStats-style frame duration reporting
 *    [citation:6][citation:18]), `StreamPerfMonitor`, `ResourceWatermark`,
 *    `LaunchCycleBeacon`, `MemorySnapshot`, `ContentDiag`, `LargeAllocProbe`,
 *    `PerfLongCtx`, `StreamJitterProbe`, `EnvironmentProbe/Banner`.
 *  - **UI**: `ui/settings/LogManagementScreen` lists, opens, shares and
 *    clears `minis-*.log` / `crash-*.log` / `native-crash-*.log` and exports
 *    OTLP / NDJSON; `CompatibilityScreen` renders the 8 self-checks.
 *
 * What is genuinely WEAK: there is no aggregate metrics layer (no RED/USE,
 * no p50/p95/p99 dashboard, no SLO/error budget). `AppLogger.drainStats()`
 * has exactly one consumer (`JankDiag.summarize()`), and the log screen does
 * not display logger self-telemetry. Traces are correlated by a real
 * `traceId` but the legacy OTLP exporter still has synthetic parents, and
 * `TraceLog.record()` sites all emit `turn=0` — both are documented in
 * `docs/observability.md` "Known gaps". Cross-process W3C propagation into
 * the sandbox guest and MCP servers is absent [citation:7][citation:11].
 *
 * This object makes the pillar-by-pillar state assertable. It does NOT add a
 * metrics pipeline, a receiver, an SLO or a new probe.
 *
 * Pure JVM, state-free, ADVISORY. Every line is redacted NDJSON with
 * `security_boundary: false`; no path, id, message or user value is logged.
 */
object DiagnosticSignalGuard {

    const val TAG = "diagnostic-signal"
    const val POLICY_VERSION = "board20-1"

    const val PILLAR_COUNT = 3
    const val DIAGNOSTIC_PROBE_COUNT = 14
    const val ENVIRONMENT_CHECK_RULES = 8
    const val ENVIRONMENT_CHECK_TESTS = 10
    const val CRASH_OBJECT_COUNT = 6
    const val OBSERVABILITY_OBJECT_COUNT = 11
    const val LOGGING_OBJECT_COUNT = 2
    const val LOG_TEST_COUNT = 3
    const val OBSERVABILITY_TEST_COUNT = 12
    const val TRACELOG_RING_EVENTS = 2_000
    const val EXIT_INFO_MAX_RECORDS = 16
    const val OBSERVABILITY_DOC_LINES_AT_BASE = 229

    enum class Pillar { LOGS, METRICS, TRACES }
    enum class Evidence { LOG_FILE, TRACE_EXPORT, CRASH_REPORT, COMPATIBILITY_SELF_CHECK, STDOUT_STDERR_TAIL }
    enum class Verdict { SIGNALS_READY, METRICS_DEGRADED, SIGNAL_LOST, UNKNOWN }
    enum class Risk { READY, DEGRADED, BLOCKED, UNKNOWN }

    data class Decision(
        val verdict: Verdict,
        val risk: Risk,
        val pillars: Int,
        val probes: Int,
        val logsReady: Boolean,
        val tracesReady: Boolean,
        val crashReady: Boolean,
        val metricsAggregated: Boolean,
        val correlationIdPresent: Boolean,
        val evidenceKinds: Int,
        val reason: String,
    ) {
        val shippable: Boolean get() = risk != Risk.BLOCKED
    }

    fun pillars(): List<Pillar> = Pillar.values().toList()
    fun evidence(): List<Evidence> = Evidence.values().toList()

    fun evaluate(
        logsReady: Boolean = true,
        tracesReady: Boolean = true,
        crashReady: Boolean = true,
        metricsAggregated: Boolean = false,
        correlationIdPresent: Boolean = true,
    ): Decision {
        val verdict = when {
            !logsReady || !tracesReady || !crashReady -> Verdict.SIGNAL_LOST
            !correlationIdPresent -> Verdict.SIGNAL_LOST
            !metricsAggregated -> Verdict.METRICS_DEGRADED
            else -> Verdict.SIGNALS_READY
        }
        val risk = when (verdict) {
            Verdict.SIGNAL_LOST -> Risk.BLOCKED
            Verdict.METRICS_DEGRADED -> Risk.DEGRADED
            Verdict.SIGNALS_READY -> Risk.READY
            Verdict.UNKNOWN -> Risk.UNKNOWN
        }
        val reason = when (verdict) {
            Verdict.SIGNAL_LOST -> "a-primary-evidence-pillar-or-correlation-id-is-missing"
            Verdict.METRICS_DEGRADED ->
                "logs-traces-and-crash-evidence-present-no-aggregate-metrics-layer"
            Verdict.SIGNALS_READY -> "all-three-pillars-correlated-and-aggregated"
            Verdict.UNKNOWN -> "no-signal-requested"
        }
        return Decision(verdict, risk, PILLAR_COUNT, DIAGNOSTIC_PROBE_COUNT,
            logsReady, tracesReady, crashReady, metricsAggregated,
            correlationIdPresent, Evidence.values().size, reason)
    }

    fun shipped(): Decision = evaluate()
    fun withMetrics(): Decision = evaluate(metricsAggregated = true)
    fun signalLost(): Decision = evaluate(tracesReady = false)

    fun line(d: Decision): String = buildString(620) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verdict\":\"").append(d.verdict.name.lowercase()).append('"')
        append(",\"risk\":\"").append(d.risk.name.lowercase()).append('"')
        append(",\"pillars\":").append(d.pillars)
        append(",\"probes\":").append(d.probes)
        append(",\"logs_ready\":").append(d.logsReady)
        append(",\"traces_ready\":").append(d.tracesReady)
        append(",\"crash_ready\":").append(d.crashReady)
        append(",\"metrics_aggregated\":").append(d.metricsAggregated)
        append(",\"correlation_id_present\":").append(d.correlationIdPresent)
        append(",\"evidence_kinds\":").append(d.evidenceKinds)
        append(",\"shippable\":").append(d.shippable)
        append(",\"reason\":\"").append(esc(d.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(440) {
        append("{\"pillars\":").append(Pillar.values().size)
        append(",\"evidence_kinds\":").append(Evidence.values().size)
        append(",\"diagnostic_probes\":").append(DIAGNOSTIC_PROBE_COUNT)
        append(",\"environment_check_rules\":").append(ENVIRONMENT_CHECK_RULES)
        append(",\"environment_check_tests\":").append(ENVIRONMENT_CHECK_TESTS)
        append(",\"crash_objects\":").append(CRASH_OBJECT_COUNT)
        append(",\"observability_objects\":").append(OBSERVABILITY_OBJECT_COUNT)
        append(",\"logging_objects\":").append(LOGGING_OBJECT_COUNT)
        append(",\"log_tests\":").append(LOG_TEST_COUNT)
        append(",\"observability_tests\":").append(OBSERVABILITY_TEST_COUNT)
        append(",\"tracelog_ring_events\":").append(TRACELOG_RING_EVENTS)
        append(",\"exit_info_max_records\":").append(EXIT_INFO_MAX_RECORDS)
        append(",\"observability_doc_lines\":").append(OBSERVABILITY_DOC_LINES_AT_BASE)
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
