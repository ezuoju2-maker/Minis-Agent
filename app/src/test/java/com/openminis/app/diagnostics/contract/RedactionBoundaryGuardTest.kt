package com.openminis.app.diagnostics.contract

import com.openminis.app.ProductionSources
import com.openminis.app.crash.CrashLogRedactor
import com.openminis.app.diagnostics.contract.RedactionBoundaryGuard.Exit
import com.openminis.app.diagnostics.contract.RedactionBoundaryGuard.Redactor
import com.openminis.app.diagnostics.contract.RedactionBoundaryGuard.Risk
import com.openminis.app.diagnostics.contract.RedactionBoundaryGuard.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RedactionBoundaryGuardTest {

    private val G = RedactionBoundaryGuard

    // ---- rule matrix --------------------------------------------------------

    @Test fun `four redactors and five evidence exits`() {
        assertEquals(4, G.REDACTOR_COUNT)
        assertEquals(5, G.EVIDENCE_EXITS)
        assertEquals(4, Redactor.values().size)
        assertEquals(5, Exit.values().size)
        assertEquals(4, G.redactors().size)
        assertEquals(5, G.exits().size)
    }

    @Test fun `the shared crash table has eleven rules`() {
        assertEquals(11, G.CRASH_RULE_COUNT)
        assertEquals(400, G.CRASH_MAX_LINE_CHARS)
        assertEquals(24_000, G.CRASH_MAX_TOTAL_CHARS)
    }

    @Test fun `trace redaction keeps twenty one sensitive and twenty seven safe keys`() {
        assertEquals(21, G.TRACE_SENSITIVE_KEY_COUNT)
        assertEquals(27, G.TRACE_SAFE_KEY_COUNT)
        assertEquals(6, G.TRACE_FREE_TEXT_PATTERN_COUNT)
        assertEquals(32, G.MAX_ATTRIBUTES)
        assertEquals(64, G.MAX_KEY_LENGTH)
        assertEquals(512, G.MAX_VALUE_LENGTH)
    }

    @Test fun `oauth and env redactors have their own counts`() {
        assertEquals(13, G.OAUTH_SECRET_PARAM_COUNT)
        assertEquals(5, G.ENV_MIN_MATCH_LEN)
        assertEquals(1, G.FIXED_LEAK_PATHS)
    }

    @Test fun `four verdicts and four risks`() {
        assertEquals(4, Verdict.values().size)
        assertEquals(4, Risk.values().size)
    }

    // ---- decisions ----------------------------------------------------------

    @Test fun `the shipped boundary is partial but shippable`() {
        val d = G.shipped()
        assertEquals(Verdict.BOUNDARY_PARTIAL, d.verdict)
        assertEquals(Risk.DEGRADED, d.risk)
        assertTrue(d.shippable)
        assertTrue(d.exitInfoRedacted)
        assertTrue(d.exitInfoUsesSharedRules)
        assertEquals(1, d.fixedLeakPaths)
        assertEquals(3, d.remainingDivergences)
        assertEquals(4, d.redactors)
        assertEquals(5, d.exits)
        assertEquals(11, d.crashRules)
        assertEquals("leak-path-closed-but-four-rule-tables-remain-independent",
            d.reason)
    }

    @Test fun `the before fix state is blocked and not shippable`() {
        val d = G.beforeFix()
        assertEquals(Verdict.LEAK_PATH_DETECTED, d.verdict)
        assertEquals(Risk.BLOCKED, d.risk)
        assertFalse(d.shippable)
        assertFalse(d.exitInfoRedacted)
        assertEquals(0, d.fixedLeakPaths)
        assertEquals("exit-info-report-bypassed-the-shared-crash-rules", d.reason)
    }

    @Test fun `zero remaining divergences would close the boundary`() {
        assertEquals(Verdict.BOUNDARY_CLOSED,
            G.evaluate(remainingDivergences = 0).verdict)
        assertEquals(Risk.READY, G.evaluate(remainingDivergences = 0).risk)
    }

    @Test fun `separate rule tables are degraded rather than blocked`() {
        val d = G.evaluate(exitInfoUsesSharedRules = false)
        assertEquals(Verdict.BOUNDARY_PARTIAL, d.verdict)
        assertEquals(Risk.DEGRADED, d.risk)
        assertTrue(d.shippable)
    }

    @Test fun `every decision keeps the same matrix counts`() {
        for (d in listOf(G.shipped(), G.beforeFix(),
            G.evaluate(remainingDivergences = 0))) {
            assertEquals(4, d.redactors)
            assertEquals(5, d.exits)
            assertEquals(11, d.crashRules)
        }
    }

    // ---- NDJSON -------------------------------------------------------------

    @Test fun `the verdict line is parseable NDJSON`() {
        val j = org.json.JSONObject(G.line(G.shipped()))
        assertEquals("redaction-boundary", j.getString("event"))
        assertEquals("board20-1", j.getString("policy_version"))
        assertEquals("boundary_partial", j.getString("verdict"))
        assertEquals("degraded", j.getString("risk"))
        assertEquals(4, j.getInt("redactors"))
        assertEquals(5, j.getInt("evidence_exits"))
        assertEquals(11, j.getInt("crash_rules"))
        assertTrue(j.getBoolean("exit_info_redacted"))
        assertTrue(j.getBoolean("exit_info_uses_shared_rules"))
        assertEquals(1, j.getInt("fixed_leak_paths"))
        assertEquals(3, j.getInt("remaining_divergences"))
        assertTrue(j.getBoolean("shippable"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the before fix line is blocked`() {
        val j = org.json.JSONObject(G.line(G.beforeFix()))
        assertEquals("leak_path_detected", j.getString("verdict"))
        assertEquals("blocked", j.getString("risk"))
        assertFalse(j.getBoolean("shippable"))
        assertFalse(j.getBoolean("exit_info_redacted"))
    }

    @Test fun `the audit pins the whole rule matrix`() {
        val j = org.json.JSONObject(G.audit())
        assertEquals(4, j.getInt("redactors"))
        assertEquals(5, j.getInt("evidence_exits"))
        assertEquals(1, j.getInt("leak_paths"))
        assertEquals(11, j.getInt("crash_rules"))
        assertEquals(21, j.getInt("trace_sensitive_keys"))
        assertEquals(27, j.getInt("trace_safe_keys"))
        assertEquals(13, j.getInt("oauth_secret_params"))
        assertEquals(6, j.getInt("trace_free_text_patterns"))
        assertEquals(5, j.getInt("env_min_match_len"))
        assertEquals(400, j.getInt("crash_max_line_chars"))
        assertEquals(24_000, j.getInt("crash_max_total_chars"))
        assertEquals(32, j.getInt("max_attributes"))
        assertEquals(64, j.getInt("max_key_length"))
        assertEquals(512, j.getInt("max_value_length"))
        assertEquals(4, j.getInt("verdicts"))
        assertEquals(4, j.getInt("risks"))
        assertEquals("board20-1", j.getString("policy_version"))
    }

    @Test fun `no line carries a secret or a path`() {
        for (s in listOf(G.line(G.shipped()), G.line(G.beforeFix()), G.audit())) {
            assertFalse(s.contains("password="))
            assertFalse(s.contains("filesDir"))
            assertFalse(s.contains("https://"))
            assertFalse(s.contains("\n"))
        }
    }

    // ---- REAL behaviour of the shared redactor ------------------------------

    @Test fun `redactUnbounded substitutes provider shaped credentials`() {
        val fake = "sk-" + "x".repeat(24)
        val out = CrashLogRedactor.redactUnbounded("cmd --key=$fake done")
        assertFalse("the constructed value must be gone", out.contains(fake))
        assertTrue(out.contains("<sk-key>"))
    }

    @Test fun `redactUnbounded handles bearer headers and key value pairs`() {
        val bearer = "Bearer " + "a".repeat(20)
        val out = CrashLogRedactor.redactUnbounded("$bearer api_key=abcdefgh12345")
        assertFalse(out.contains("a".repeat(20)))
        assertTrue(out.contains("Bearer <redacted>"))
        assertTrue(out.contains("<redacted>"))
    }

    @Test fun `redactUnbounded does NOT truncate a large payload`() {
        val big = "q".repeat(30_000)
        assertEquals(30_000, CrashLogRedactor.redactUnbounded(big).length)
        assertFalse(CrashLogRedactor.redactUnbounded(big).contains("truncated"))
    }

    @Test fun `redact still truncates at its own crash file caps`() {
        val big = "q".repeat(30_000)
        val out = CrashLogRedactor.redact(big)
        assertTrue(out.contains("truncated"))
        assertTrue("size=${out.length}", out.length <= 24_000 + 64)
    }

    @Test fun `redact and redactUnbounded share the same rules`() {
        val fake = "gh" + "p_" + "A".repeat(24)
        val input = "token=$fake tail"
        val a = CrashLogRedactor.redact(input)
        val b = CrashLogRedactor.redactUnbounded(input)
        assertFalse(a.contains(fake))
        assertFalse(b.contains(fake))
        assertTrue(a.contains(b.trim()))
    }

    @Test fun `empty input is returned untouched`() {
        assertEquals("", CrashLogRedactor.redact(""))
        assertEquals("", CrashLogRedactor.redactUnbounded(""))
    }

    // ---- source contracts ---------------------------------------------------

    @Test fun `the collector writes the redacted body`() {
        val s = ProductionSources.read("crash/ExitInfoCollector.kt")
        assertTrue(s.contains("CrashLogRedactor.redactUnbounded(body)"))
        assertFalse(s.contains("out.writeText(body)"))
        assertTrue(s.contains("MAX_TRACE_BYTES"))
        assertTrue(s.contains("info.description"))
        assertTrue(s.contains("traceInputStream"))
    }

    @Test fun `redact delegates to redactUnbounded`() {
        val s = ProductionSources.read("crash/CrashLogRedactor.kt")
        assertTrue(s.contains("fun redactUnbounded("))
        assertTrue(s.contains("redactUnbounded(text)"))
        assertTrue(s.contains("MAX_TOTAL"))
        assertEquals(11, s.split("Regex(\"\"\"").size - 1)
    }

    @Test fun `the crash stack writer is still redacted`() {
        val s = ProductionSources.read("crash/CrashFileReporter.kt")
        assertTrue(s.contains("CrashLogRedactor.redact(stack)"))
    }

    @Test fun `all four new main objects stay pure JVM`() {
        for (f in listOf(
            "diagnostics/contract/RedactionBoundaryGuard.kt",
            "diagnostics/contract/DiagnosticSignalGuard.kt",
            "diagnostics/contract/LogRetentionGuard.kt",
            "diagnostics/contract/DiagnosticsSurfaceContract.kt",
        )) {
            val s = ProductionSources.read(f)
            assertFalse("$f android", s.contains("import android."))
            assertFalse("$f androidx", s.contains("import androidx."))
            assertFalse("$f org.json", s.contains("import org.json"))
            assertFalse("$f buildList", s.contains("buildList"))
            assertTrue("$f audit", s.contains("security_boundary"))
            assertTrue("$f version", s.contains("board20-1"))
        }
    }

    @Test fun `the extended collector test is a superset of HEAD`() {
        val f = File(repoRoot(),
            "app/src/test/java/com/openminis/app/crash/ExitInfoCollectorTest.kt")
        assertTrue(f.isFile)
        val s = f.readText()
        for (m in listOf("native crashes are collected", "JVM crashes and ANRs",
            "ordinary exits are not written", "reason names are stable",
            "an unknown reason still renders", "the trace cap is bounded",
            "the collector asks the platform", "the abort message and the tombstone",
            "de-duplication keeps a persisted", "reports land where the log UI",
            "collection is gated on the API", "a diagnostic must never crash",
            "board 20 the exit-info report", "board 20 both crash writers")) {
            assertTrue("missing $m", s.contains(m))
        }
        assertTrue(s.split("@Test").size - 1 >= 16)
    }

    private fun repoRoot(): File {
        var dir: File? = ProductionSources.mainRoot()
        while (dir != null && !File(dir, "docs/observability.md").isFile) {
            dir = dir.parentFile
        }
        return dir ?: error("repo root with docs/observability.md not found")
    }
}
