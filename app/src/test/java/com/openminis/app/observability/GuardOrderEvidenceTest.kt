package com.openminis.app.observability

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unlike the closed arithmetic model, these checks can actually fail. */
class GuardOrderEvidenceTest {

    @Test
    fun `one thousand recorded pairs are all guard-first`() {
        val lines = GuardOrderEvidence.synthetic(runs = 1_000, seed = 4041L)
        val r = GuardOrderEvidence.replay(lines)
        assertEquals(2_000, r.events)
        assertEquals(1_000, r.pairedCalls)
        assertEquals(1_000, r.ordered)
        assertEquals(0, r.missingGuard)
        assertEquals(0, r.orderViolations)
        assertEquals(0, r.unparseable)
        assertTrue(r.reasons.toString(), r.clean)
    }

    @Test
    fun `thirty seeded replays are all clean`() {
        repeat(30) { i ->
            val r = GuardOrderEvidence.replay(
                GuardOrderEvidence.synthetic(runs = 40 + i * 7, seed = 9000L + i),
            )
            assertTrue("seed $i: ${r.reasons}", r.clean)
        }
    }

    @Test
    fun `a side effect with no guard is detected`() {
        val r = GuardOrderEvidence.replay(
            GuardOrderEvidence.synthetic(
                runs = 100, fault = GuardOrderEvidence.Fault.MISSING_GUARD, faultAt = 50,
            ),
        )
        assertFalse(r.clean)
        assertEquals(1, r.missingGuard)
        assertTrue(r.reasons.any { it.startsWith("missing-guard") })
    }

    @Test
    fun `a reordered pair is detected`() {
        val r = GuardOrderEvidence.replay(
            GuardOrderEvidence.synthetic(
                runs = 100, fault = GuardOrderEvidence.Fault.REORDERED, faultAt = 50,
            ),
        )
        assertFalse(r.clean)
        assertEquals(1, r.orderViolations)
        assertTrue(r.reasons.any { it.startsWith("order-violations") ||
            it.startsWith("guard-after-effect") })
    }

    @Test
    fun `an unparseable line is counted not repaired`() {
        val r = GuardOrderEvidence.replay(
            GuardOrderEvidence.synthetic(
                runs = 100, fault = GuardOrderEvidence.Fault.BAD_LINE, faultAt = 20,
            ),
        )
        assertFalse(r.clean)
        assertEquals(1, r.unparseable)
        assertTrue(r.reasons.any { it.startsWith("unparseable-lines") })
    }

    @Test
    fun `a duplicate sequence number is detected`() {
        val r = GuardOrderEvidence.replay(
            GuardOrderEvidence.synthetic(
                runs = 100, fault = GuardOrderEvidence.Fault.DUPLICATE_SEQ, faultAt = 50,
            ),
        )
        assertFalse(r.clean)
        assertEquals(1, r.duplicateSeq)
    }

    @Test
    fun `all four fault families are caught in one matrix`() {
        val faults = listOf(
            GuardOrderEvidence.Fault.MISSING_GUARD,
            GuardOrderEvidence.Fault.REORDERED,
            GuardOrderEvidence.Fault.BAD_LINE,
            GuardOrderEvidence.Fault.DUPLICATE_SEQ,
        )
        faults.forEach { fault ->
            val r = GuardOrderEvidence.replay(
                GuardOrderEvidence.synthetic(runs = 60, fault = fault, faultAt = 30),
            )
            assertFalse("$fault was not detected", r.clean)
        }
    }

    @Test
    fun `an empty stream is not reported as clean`() {
        val r = GuardOrderEvidence.replay(emptyList())
        assertFalse(r.clean)
        assertEquals(0, r.pairedCalls)
        assertTrue(r.reasons.contains("no-paired-calls"))
    }

    @Test
    fun `hand written production shaped lines parse correctly`() {
        val lines = listOf(
            "{\"seq\":1,\"call_id\":\"c1\",\"kind\":\"guard\",\"duration_ns\":10}",
            "{\"seq\":2,\"call_id\":\"c1\",\"kind\":\"side_effect\",\"duration_ns\":30}",
            "{\"seq\":3,\"call_id\":\"c2\",\"kind\":\"guard\",\"duration_ns\":5}",
        )
        val r = GuardOrderEvidence.replay(lines)
        assertTrue(r.reasons.toString(), r.clean)
        assertEquals(1, r.pairedCalls) // c2 has no side effect, which is fine
        assertNull(GuardOrderEvidence.parse("{\"seq\":1,\"call_id\":\"\",\"kind\":\"guard\"}"))
        assertNull(GuardOrderEvidence.parse("garbage"))
    }

    @Test
    fun `the verdict line is bounded NDJSON`() {
        val r = GuardOrderEvidence.replay(GuardOrderEvidence.synthetic(10))
        val line = GuardOrderEvidence.line(r)
        assertTrue(line.startsWith("{\"event\":\"guard-order\""))
        assertTrue(line.contains("\"clean\":true"))
        assertTrue(line.contains("\"reasons\":\"\""))
        assertEquals(1, line.count { it == '{' })
        assertFalse(line.contains("\n"))
    }
}
