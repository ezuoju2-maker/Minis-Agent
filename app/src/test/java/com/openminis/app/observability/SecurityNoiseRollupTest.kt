package com.openminis.app.observability

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SecurityNoiseRollupTest {

    @Before fun reset() = SecurityNoiseRollup.reset()

    @Test
    fun `stable rule ids pass through unchanged`() {
        assertEquals("outbound-secret", SecurityNoiseRollup.normalizeRule("outbound-secret"))
        assertEquals("warn:git_clean_force", SecurityNoiseRollup.normalizeRule("warn:git_clean_force"))
        assertEquals("rm_escape", SecurityNoiseRollup.normalizeRule("  rm_escape  "))
    }

    @Test
    fun `prose summaries collapse into one bounded bucket`() {
        val a = SecurityNoiseRollup.normalizeRule("Blocked by the file access guard: /etc/passwd is protected")
        val b = SecurityNoiseRollup.normalizeRule("Blocked by the file access guard: /etc/shadow is protected")
        assertTrue(a.startsWith("prose:"))
        assertEquals(18, a.length)
        assertEquals(a, SecurityNoiseRollup.normalizeRule("Blocked by the file access guard: /etc/passwd is protected"))
        assertTrue(a != b)
    }

    @Test
    fun `an empty rule becomes unnamed`() {
        assertEquals("unnamed", SecurityNoiseRollup.normalizeRule(""))
        assertEquals("unnamed", SecurityNoiseRollup.normalizeRule("   "))
    }

    @Test
    fun `observe counts allow deny and ask per rule`() {
        SecurityNoiseRollup.observe("outbound-secret", "deny", "mcp_call")
        SecurityNoiseRollup.observe("outbound-secret", "deny", "mcp_call")
        SecurityNoiseRollup.observe("outbound-secret", "allow", "mcp_call")
        SecurityNoiseRollup.observe("outbound-secret", "warn", "shell_execute")
        val b = SecurityNoiseRollup.bucket("outbound-secret")!!
        assertEquals(4, b.total)
        assertEquals(2, b.deny)
        assertEquals(1, b.allow)
        assertEquals(1, b.ask)
        assertEquals(setOf("mcp_call", "shell_execute"), b.tools)
    }

    @Test
    fun `action aliases normalise to the three buckets`() {
        SecurityNoiseRollup.observe("r", "blocked", "x")
        SecurityNoiseRollup.observe("r", "refuse", "x")
        SecurityNoiseRollup.observe("r", "warned", "x")
        SecurityNoiseRollup.observe("r", "something-else", "x")
        val b = SecurityNoiseRollup.bucket("r")!!
        assertEquals(2, b.deny)
        assertEquals(1, b.ask)
        assertEquals(1, b.allow)
    }

    @Test
    fun `top returns the noisiest rules in a stable order`() {
        repeat(3) { SecurityNoiseRollup.observe("a", "deny", "x") }
        repeat(7) { SecurityNoiseRollup.observe("b", "allow", "y") }
        repeat(5) { SecurityNoiseRollup.observe("c", "ask", "z") }
        assertEquals(listOf("b", "c", "a"), SecurityNoiseRollup.top(3).map { it.rule })
    }

    @Test
    fun `a high volume single tool deny with no allows is a false positive candidate`() {
        repeat(6) { SecurityNoiseRollup.observe("warn:git_clean", "deny", "shell_execute") }
        val c = SecurityNoiseRollup.falsePositiveCandidates()
        assertEquals(1, c.size)
        assertEquals("warn:git_clean", c[0].rule)
        assertTrue(c[0].falsePositiveCandidate)
    }

    @Test
    fun `a rule with allows or multiple tools is not a false positive candidate`() {
        repeat(6) { SecurityNoiseRollup.observe("r1", "deny", "shell_execute") }
        SecurityNoiseRollup.observe("r1", "allow", "shell_execute")
        repeat(6) { i -> SecurityNoiseRollup.observe("r2", "deny", "tool_$i") }
        assertTrue(SecurityNoiseRollup.falsePositiveCandidates().isEmpty())
    }

    @Test
    fun `a report line arrives every twenty observations`() {
        var reports = 0
        for (i in 1..40) {
            val r = SecurityNoiseRollup.observe("r$i", "deny", "x")
            if (i % 20 == 0) {
                assertNotNull("expected a report at $i", r)
                reports++
            } else {
                assertNull("unexpected report at $i", r)
            }
        }
        assertEquals(2, reports)
    }

    @Test
    fun `the report line is parseable NDJSON with no rule prose`() {
        repeat(6) { SecurityNoiseRollup.observe("warn:git_clean", "deny", "shell_execute") }
        repeat(14) { SecurityNoiseRollup.observe("allow", "allow", "file_read") }
        val json = org.json.JSONObject(SecurityNoiseRollup.line())
        assertEquals("security-noise", json.getString("event"))
        assertEquals(20, json.getInt("observations"))
        assertEquals(1, json.getInt("fp_candidates"))
        assertTrue(json.getString("fp_rules").contains("warn:git_clean"))
        assertFalse(json.toString().contains("Blocked by"))
    }

    @Test
    fun `the rule map is capped and drops are counted`() {
        repeat(300) { i -> SecurityNoiseRollup.observe("rule_$i", "deny", "x") }
        val json = org.json.JSONObject(SecurityNoiseRollup.line())
        assertEquals(256, json.getInt("rules"))
        assertEquals(44, json.getInt("dropped_rules"))
    }

    @Test
    fun `reset clears buckets and counters`() {
        repeat(25) { SecurityNoiseRollup.observe("r", "deny", "x") }
        SecurityNoiseRollup.reset()
        assertNull(SecurityNoiseRollup.bucket("r"))
        val json = org.json.JSONObject(SecurityNoiseRollup.line())
        assertEquals(0, json.getInt("observations"))
        assertEquals(0, json.getInt("rules"))
    }

    @Test
    fun `the rollup is wired at all three decision sites`() {
        val vm = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(vm.contains("SecurityNoiseRollup.observe("))
        assertTrue(vm.contains("SecurityNoiseRollup.TAG"))
        // shell-risk BLOCK/WARN and the guard event sink.
        assertTrue(vm.contains("[shell-risk] BLOCKED rule="))
        assertTrue(vm.contains("[shell-risk] warned rule="))
        assertTrue(vm.contains("e.kind == \"guard\""))
    }

    @Test
    fun `the rollup stays a pure JVM object`() {
        val s = ProductionSources.read("observability/SecurityNoiseRollup.kt")
        assertFalse(s.contains("import android"))
        assertTrue(s.contains("fun falsePositiveCandidates("))
        assertTrue(s.contains("REPORT_EVERY"))
        assertTrue(s.contains("MAX_RULES"))
    }
}
