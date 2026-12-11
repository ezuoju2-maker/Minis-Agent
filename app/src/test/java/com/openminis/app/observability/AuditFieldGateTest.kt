package com.openminis.app.observability

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AuditFieldGateTest {

    @Before
    fun setUp() = AuditFieldGate.reset()

    /** The 6 contract keys the shipped 14-field legacy chain actually emits. */
    private val legacyLine: String = buildString {
        append('{')
        append("\"seq\":1,\"ts\":1700000000000,\"trace_id\":\"t1\",\"kind\":\"guard\",")
        append("\"tool\":\"shell_execute\",\"args_hash\":\"ab\",\"irreversible\":false,")
        append("\"decision_inputs\":\"\",\"guardrail_policy\":\"\",\"guardrail_verdict\":\"allow\",")
        append("\"coverage\":\"\",\"outcome\":\"success\",\"result_hash\":\"cd\",")
        append("\"prev_hash\":\"genesis\",\"hash\":\"ef\"}")
    }

    private val fullLine: String = AuditFieldGate.REQUIRED
        .joinToString(",", "{", "}") { "\"$it\":\"x\"" }

    @Test
    fun `the contract is the shipped 28 field list`() {
        assertEquals(28, AuditFieldGate.REQUIRED.size)
        assertEquals(AuditIntegrity.REQUIRED_FIELDS, AuditFieldGate.REQUIRED)
    }

    @Test
    fun `a real legacy chain line is measured as incomplete, not silently accepted`() {
        val r = AuditFieldGate.check(legacyLine)
        assertEquals(6, r.present)
        assertEquals(28, r.required)
        assertEquals(22, r.missing.size)
        assertTrue(r.missing.contains("args_digest"))
        assertTrue(r.missing.contains("policy_version"))
        assertFalse(r.complete)
        assertEquals(6.0 / 28.0, r.completeness, 1e-9)
    }

    @Test
    fun `enforcement is off and honestly reported because producers are still legacy`() {
        assertFalse(AuditFieldGate.ENFORCED)
        val r = AuditFieldGate.check(legacyLine)
        assertFalse(r.wouldReject)
        assertFalse(r.enforce)
        val line = AuditFieldGate.line()
        assertTrue(line.contains("\"enforced\":false"))
        assertTrue(line.contains("producer-still-emits-legacy-14-field-line"))
    }

    @Test
    fun `requesting enforcement would reject the legacy line`() {
        val r = AuditFieldGate.check(legacyLine, enforce = true)
        assertTrue(r.wouldReject)
        assertTrue(r.enforce)
        assertFalse(r.complete)
    }

    @Test
    fun `a line carrying all 28 fields is complete and would not be rejected`() {
        val r = AuditFieldGate.check(fullLine, enforce = true)
        assertTrue("missing=${r.missing}", r.complete)
        assertEquals(28, r.present)
        assertEquals(1.0, r.completeness, 0.0)
        assertFalse(r.wouldReject)
    }

    @Test
    fun `a malformed or blank line counts as zero fields and never throws`() {
        assertEquals(0, AuditFieldGate.check("").present)
        assertEquals(0, AuditFieldGate.check("not json at all").present)
        assertEquals(0, AuditFieldGate.check("{broken").present)
        val r = AuditFieldGate.record("not-json")
        assertEquals(0, r.present)
        assertFalse(r.wouldReject)
        assertEquals(22 + 6, r.missing.size + r.present)
    }

    @Test
    fun `aggregate completeness and missing histogram accumulate across events`() {
        AuditFieldGate.record(legacyLine)
        AuditFieldGate.record(fullLine)
        val a = AuditFieldGate.report()
        assertEquals(2, a.events)
        assertEquals(1, a.completeEvents)
        assertEquals(56, a.fieldSlots)
        assertEquals(34, a.presentSlots)
        assertEquals(34.0 / 56.0, a.completeness, 1e-9)
        assertEquals(1, a.missingHistogram["args_digest"])
        assertEquals(0, a.wouldRejectCount)
        assertFalse(a.enforced)
    }

    @Test
    fun `would-reject is counted only when enforcement is explicitly requested`() {
        AuditFieldGate.record(legacyLine)
        assertEquals(0, AuditFieldGate.report().wouldRejectCount)
        AuditFieldGate.record(legacyLine, enforce = true)
        assertEquals(1, AuditFieldGate.report().wouldRejectCount)
    }

    @Test
    fun `the aggregate line is bounded NDJSON with no event values`() {
        AuditFieldGate.record(legacyLine)
        val line = AuditFieldGate.line()
        assertTrue(line.startsWith("{\"event\":\"audit-field-completeness\""))
        assertTrue(line.contains("\"events\":1"))
        assertTrue(line.contains("\"required_fields\":28"))
        assertTrue(line.contains("\"completeness\":0.214"))
        assertTrue(line.contains("\"would_reject\":0"))
        assertFalse(line.contains("trace_id\":\"t1"))
        assertTrue(line.length < 700)
    }

    @Test
    fun `reset clears the aggregate`() {
        AuditFieldGate.record(fullLine)
        assertEquals(1, AuditFieldGate.report().events)
        AuditFieldGate.reset()
        assertEquals(0, AuditFieldGate.report().events)
        assertEquals(0.0, AuditFieldGate.report().completeness, 0.0)
    }
}
