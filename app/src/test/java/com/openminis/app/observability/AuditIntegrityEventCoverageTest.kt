package com.openminis.app.observability

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The wide-event contract must be measurable against a real recorded line. */
class AuditIntegrityEventCoverageTest {

    private fun jsonOf(fields: List<String>): String = buildString {
        append('{')
        fields.forEachIndexed { i, f ->
            if (i > 0) append(',')
            append('"').append(f).append("\":\"v\"")
        }
        append('}')
    }

    @Test
    fun `a full wide event is complete`() {
        val c = AuditIntegrity.eventFieldCoverage(jsonOf(AuditIntegrity.REQUIRED_FIELDS))
        assertEquals(28, c.total)
        assertEquals(28, c.present)
        assertEquals(100, c.percent)
        assertTrue(c.complete)
        assertTrue(c.missing.isEmpty())
    }

    @Test
    fun `a blank or malformed line reports zero fields instead of throwing`() {
        for (raw in listOf("", "not-json", "{", "{\"seq\":1")) {
            val c = AuditIntegrity.eventFieldCoverage(raw)
            assertEquals("raw=$raw", 0, c.present)
            assertEquals(28, c.total)
            assertFalse(c.complete)
            assertEquals(28, c.missing.size)
        }
    }

    @Test
    fun `a partially populated event names exactly the missing fields`() {
        val c = AuditIntegrity.eventFieldCoverage(jsonOf(listOf("seq", "ts", "outcome")))
        assertEquals(3, c.present)
        assertEquals(25, c.missing.size)
        assertFalse(c.missing.contains("seq"))
        assertTrue(c.missing.contains("span_id"))
    }

    @Test
    fun `the shipped chain shape exposes the real contract gap`() {
        val c = AuditIntegrity.eventFieldCoverage(jsonOf(AuditIntegrity.LEGACY_CHAIN_FIELDS))
        // Only seq, ts, trace_id, tool, prev_hash, outcome overlap the contract.
        assertEquals(14, AuditIntegrity.LEGACY_CHAIN_FIELDS.size)
        assertEquals(6, c.present)
        assertEquals(28, c.total)
        assertEquals(21, c.percent)
        assertFalse("the legacy chain must NOT be reported as complete", c.complete)
        assertTrue(c.missing.contains("tool_schema_sha256"))
        assertTrue(c.missing.contains("token_in"))
    }

    @Test
    fun `the scorecard reports the same gap through its legacy helper`() {
        val c = SecurityAcceptance.legacyEventCoverage()
        assertEquals(6, c.present)
        assertEquals(28, c.total)
        assertFalse(c.complete)
        // The contract self-check is a different thing and stays at 1.0.
        assertTrue(SecurityAcceptance.fieldCoverage().values.all { it == 1.0 })
    }

    @Test
    fun `one thousand random field subsets are all measured consistently`() {
        val all = AuditIntegrity.REQUIRED_FIELDS
        val rnd = java.util.Random(20261210L)
        repeat(1_000) {
            val subset = all.filter { rnd.nextBoolean() }
            val c = AuditIntegrity.eventFieldCoverage(jsonOf(subset))
            assertEquals(subset.size, c.present)
            assertEquals(all.size - subset.size, c.missing.size)
            assertEquals(subset.size * 100 / all.size, c.percent)
        }
    }
}
