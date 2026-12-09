package com.openminis.app.diagnostics.contract

import com.openminis.app.ProductionSources
import com.openminis.app.diagnostics.contract.DiagnosticSignalGuard.Evidence
import com.openminis.app.diagnostics.contract.DiagnosticSignalGuard.Pillar
import com.openminis.app.diagnostics.contract.DiagnosticSignalGuard.Risk as SRisk
import com.openminis.app.diagnostics.contract.DiagnosticSignalGuard.Verdict as SVerdict
import com.openminis.app.diagnostics.contract.LogRetentionGuard.Bound
import com.openminis.app.diagnostics.contract.LogRetentionGuard.Risk as RRisk
import com.openminis.app.diagnostics.contract.LogRetentionGuard.Verdict as RVerdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticSignalAndRetentionGuardTest {

    private val S = DiagnosticSignalGuard
    private val L = LogRetentionGuard

    // ---- signal constants ---------------------------------------------------

    @Test fun `three pillars and five evidence kinds`() {
        assertEquals(3, S.PILLAR_COUNT)
        assertEquals(3, Pillar.values().size)
        assertEquals(5, Evidence.values().size)
        assertEquals(3, S.pillars().size)
        assertEquals(5, S.evidence().size)
        for (p in listOf(Pillar.LOGS, Pillar.METRICS, Pillar.TRACES)) {
            assertTrue(S.pillars().contains(p))
        }
    }

    @Test fun `fourteen probes and eight environment check rules`() {
        assertEquals(14, S.DIAGNOSTIC_PROBE_COUNT)
        assertEquals(8, S.ENVIRONMENT_CHECK_RULES)
        assertEquals(10, S.ENVIRONMENT_CHECK_TESTS)
    }

    @Test fun `crash observability and logging object counts`() {
        assertEquals(6, S.CRASH_OBJECT_COUNT)
        assertEquals(11, S.OBSERVABILITY_OBJECT_COUNT)
        assertEquals(2, S.LOGGING_OBJECT_COUNT)
        assertEquals(3, S.LOG_TEST_COUNT)
        assertEquals(12, S.OBSERVABILITY_TEST_COUNT)
    }

    @Test fun `trace and exit info baseline numbers`() {
        assertEquals(2_000, S.TRACELOG_RING_EVENTS)
        assertEquals(16, S.EXIT_INFO_MAX_RECORDS)
        assertEquals(229, S.OBSERVABILITY_DOC_LINES_AT_BASE)
    }

    @Test fun `four signal verdicts four signal risks`() {
        assertEquals(4, SVerdict.values().size)
        assertEquals(4, SRisk.values().size)
    }

    // ---- signal decisions ---------------------------------------------------

    @Test fun `the shipped signal state is metrics degraded but shippable`() {
        val d = S.shipped()
        assertEquals(SVerdict.METRICS_DEGRADED, d.verdict)
        assertEquals(SRisk.DEGRADED, d.risk)
        assertTrue(d.shippable)
        assertEquals(3, d.pillars)
        assertEquals(14, d.probes)
        assertTrue(d.logsReady)
        assertTrue(d.tracesReady)
        assertTrue(d.crashReady)
        assertFalse(d.metricsAggregated)
        assertTrue(d.correlationIdPresent)
        assertEquals(5, d.evidenceKinds)
        assertEquals("logs-traces-and-crash-evidence-present-no-aggregate-metrics-layer",
            d.reason)
    }

    @Test fun `with metrics the signals are ready`() {
        val d = S.withMetrics()
        assertEquals(SVerdict.SIGNALS_READY, d.verdict)
        assertEquals(SRisk.READY, d.risk)
        assertTrue(d.metricsAggregated)
        assertEquals("all-three-pillars-correlated-and-aggregated", d.reason)
    }

    @Test fun `losing a pillar or the correlation id is blocked`() {
        for (d in listOf(S.signalLost(),
            S.evaluate(correlationIdPresent = false),
            S.evaluate(logsReady = false),
            S.evaluate(crashReady = false))) {
            assertEquals(SVerdict.SIGNAL_LOST, d.verdict)
            assertEquals(SRisk.BLOCKED, d.risk)
            assertFalse(d.shippable)
        }
    }

    @Test fun `the signal line is parseable NDJSON`() {
        val j = org.json.JSONObject(S.line(S.shipped()))
        assertEquals("diagnostic-signal", j.getString("event"))
        assertEquals("board20-1", j.getString("policy_version"))
        assertEquals("metrics_degraded", j.getString("verdict"))
        assertEquals("degraded", j.getString("risk"))
        assertEquals(3, j.getInt("pillars"))
        assertEquals(14, j.getInt("probes"))
        assertTrue(j.getBoolean("logs_ready"))
        assertTrue(j.getBoolean("traces_ready"))
        assertTrue(j.getBoolean("crash_ready"))
        assertFalse(j.getBoolean("metrics_aggregated"))
        assertTrue(j.getBoolean("correlation_id_present"))
        assertEquals(5, j.getInt("evidence_kinds"))
        assertTrue(j.getBoolean("shippable"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the signal audit pins the baseline`() {
        val j = org.json.JSONObject(S.audit())
        assertEquals(3, j.getInt("pillars"))
        assertEquals(5, j.getInt("evidence_kinds"))
        assertEquals(14, j.getInt("diagnostic_probes"))
        assertEquals(8, j.getInt("environment_check_rules"))
        assertEquals(10, j.getInt("environment_check_tests"))
        assertEquals(6, j.getInt("crash_objects"))
        assertEquals(11, j.getInt("observability_objects"))
        assertEquals(2, j.getInt("logging_objects"))
        assertEquals(3, j.getInt("log_tests"))
        assertEquals(12, j.getInt("observability_tests"))
        assertEquals(2000, j.getInt("tracelog_ring_events"))
        assertEquals(16, j.getInt("exit_info_max_records"))
        assertEquals(229, j.getInt("observability_doc_lines"))
        assertEquals(4, j.getInt("verdicts"))
        assertEquals(4, j.getInt("risks"))
        assertEquals("board20-1", j.getString("policy_version"))
    }

    // ---- retention constants ------------------------------------------------

    @Test fun `seventeen explicit bounds match the enum`() {
        assertEquals(17, L.BOUND_COUNT)
        assertEquals(17, Bound.values().size)
        assertEquals(17, L.bounds().size)
    }

    @Test fun `the app log and text read caps`() {
        assertEquals(64L * 1024 * 1024, L.LOG_FILE_CAP_BYTES)
        assertEquals(1L * 1024 * 1024, L.LOG_SIZE_CHECK_EVERY_BYTES)
        assertEquals(15, L.LOG_MAX_AGE_DAYS)
        assertEquals(2 * 1024 * 1024, L.TEXT_READ_HEAD_CAP_BYTES)
        assertEquals(100_000, L.LOG_SHARE_CHAR_CAP)
    }

    @Test fun `the crash and exit info caps`() {
        assertEquals(400, L.CRASH_MAX_LINE_CHARS)
        assertEquals(24_000, L.CRASH_MAX_TOTAL_CHARS)
        assertEquals(16, L.EXIT_INFO_MAX_RECORDS)
        assertEquals(256 * 1024, L.EXIT_INFO_TRACE_CAP_BYTES)
        assertEquals(64L * 1024 * 1024, L.TOMBSTONE_GLOBAL_CAP_BYTES)
        assertEquals(1 shl 20, L.TOMBSTONE_THREAD_ENTRY_CAP_BYTES)
    }

    @Test fun `trace span and audit chain caps`() {
        assertEquals(2_000, L.TRACELOG_RING_EVENTS)
        assertEquals(4_096, L.RUNTRACE_MAX_SPANS)
        assertEquals(32, L.MAX_ATTRIBUTES)
        assertEquals(64, L.MAX_KEY_LENGTH)
        assertEquals(512, L.MAX_VALUE_LENGTH)
        assertEquals(2 * 1024 * 1024, L.AUDIT_CHAIN_ROTATE_BYTES)
    }

    @Test fun `the composite exit info worst case is sixteen records`() {
        val per = 256 * 1024 + 4L * 1024
        assertEquals(16L * per, L.exitInfoWorstCaseBytes())
        assertEquals(16L * (256 * 1024 + 4096), L.exitInfoWorstCaseBytes())
    }

    @Test fun `three retention verdicts and three risks`() {
        assertEquals(3, RVerdict.values().size)
        assertEquals(3, RRisk.values().size)
    }

    @Test fun `the shipped retention state is all bounded`() {
        val d = L.shipped()
        assertEquals(RVerdict.ALL_BOUNDED, d.verdict)
        assertEquals(RRisk.READY, d.risk)
        assertTrue(d.shippable)
        assertEquals(17, d.bounds)
        assertEquals(64L * 1024 * 1024, d.logCapBytes)
        assertEquals(256 * 1024, d.exitTraceCapBytes)
        assertEquals(24_000, d.crashTotalCapChars)
        assertTrue(d.everyWriterBounded)
        assertFalse("redactUnbounded must NOT truncate", d.redactUnboundedHasOwnCap)
    }

    @Test fun `an unbounded writer is blocked`() {
        val d = L.unbounded()
        assertEquals(RVerdict.UNBOUNDED_WRITER, d.verdict)
        assertEquals(RRisk.BLOCKED, d.risk)
        assertFalse(d.shippable)
    }

    @Test fun `the retention line is parseable NDJSON`() {
        val j = org.json.JSONObject(L.line(L.shipped()))
        assertEquals("log-retention", j.getString("event"))
        assertEquals("board20-1", j.getString("policy_version"))
        assertEquals("all_bounded", j.getString("verdict"))
        assertEquals("ready", j.getString("risk"))
        assertEquals(17, j.getInt("bounds"))
        assertEquals(67108864L, j.getLong("log_cap_bytes"))
        assertEquals(262144, j.getInt("exit_trace_cap_bytes"))
        assertEquals(24000, j.getInt("crash_total_cap_chars"))
        assertEquals(16L * (256 * 1024 + 4096),
            j.getLong("exit_info_worst_case_bytes"))
        assertTrue(j.getBoolean("every_writer_bounded"))
        assertFalse(j.getBoolean("redact_unbounded_has_own_cap"))
        assertTrue(j.getBoolean("shippable"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the retention audit pins all seventeen bounds`() {
        val j = org.json.JSONObject(L.audit())
        assertEquals(17, j.getInt("bound_count"))
        assertEquals(17, j.getInt("bound_kinds"))
        assertEquals(67108864L, j.getLong("log_file_cap_bytes"))
        assertEquals(1048576L, j.getLong("log_size_check_every_bytes"))
        assertEquals(15, j.getInt("log_max_age_days"))
        assertEquals(2097152, j.getInt("text_read_head_cap_bytes"))
        assertEquals(100000, j.getInt("log_share_char_cap"))
        assertEquals(400, j.getInt("crash_max_line_chars"))
        assertEquals(24000, j.getInt("crash_max_total_chars"))
        assertEquals(16, j.getInt("exit_info_max_records"))
        assertEquals(262144, j.getInt("exit_info_trace_cap_bytes"))
        assertEquals(67108864L, j.getLong("tombstone_global_cap_bytes"))
        assertEquals(1048576, j.getInt("tombstone_thread_entry_cap_bytes"))
        assertEquals(2000, j.getInt("tracelog_ring_events"))
        assertEquals(4096, j.getInt("runtrace_max_spans"))
        assertEquals(32, j.getInt("max_attributes"))
        assertEquals(64, j.getInt("max_key_length"))
        assertEquals(512, j.getInt("max_value_length"))
        assertEquals(2097152, j.getInt("audit_chain_rotate_bytes"))
        assertEquals(3, j.getInt("verdicts"))
        assertEquals(3, j.getInt("risks"))
        assertEquals("board20-1", j.getString("policy_version"))
    }

    // ---- source contracts ---------------------------------------------------

    @Test fun `the shipped source really carries the pinned caps`() {
        val log = ProductionSources.read("logging/AppLogger.kt")
        assertTrue(log.contains("64L * 1024 * 1024"))
        assertTrue(log.contains("MAX_AGE_DAYS = 15"))
        assertTrue(log.contains("fun drainStats()"))
        val text = ProductionSources.read("util/TextFiles.kt")
        assertTrue(text.contains("2 * 1024 * 1024"))
        assertTrue(text.contains("fun readHeadChars("))
        val exit = ProductionSources.read("crash/ExitInfoCollector.kt")
        assertTrue(exit.contains("MAX_RECORDS = 16"))
        assertTrue(exit.contains("256 * 1024"))
        val tomb = ProductionSources.read("crash/TombstoneSummary.kt")
        assertTrue(tomb.contains("64L * 1024 * 1024"))
    }

    @Test fun `JankDiag is the one consumer of drainStats`() {
        val j = ProductionSources.read("diagnostics/JankDiag.kt")
        assertTrue(j.contains("AppLogger.drainStats()"))
    }

    @Test fun `neither guard logs a secret or a path`() {
        for (s in listOf(S.line(S.shipped()), S.audit(),
            L.line(L.shipped()), L.audit())) {
            assertFalse(s.contains("password="))
            assertFalse(s.contains("https://"))
            assertFalse(s.contains("filesDir"))
            assertFalse(s.contains("\n"))
        }
    }
}
