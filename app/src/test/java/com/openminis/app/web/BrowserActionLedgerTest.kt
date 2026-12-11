package com.openminis.app.web

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserActionLedgerTest {

    @Test
    fun `the ring keeps the last two hundred actions in order`() {
        BrowserActionLedger.clear()
        for (i in 1..250) {
            BrowserActionLedger.record("click", "allow", "gate", sideEffect = true)
        }
        val snap = BrowserActionLedger.snapshot()
        assertEquals(BrowserActionLedger.CAPACITY, snap.size)
        assertEquals(51L, snap.first().seq)
        assertEquals(250L, snap.last().seq)
        assertTrue(BrowserActionLedger.verify().ok)
    }

    @Test
    fun `replay catches injected order field and outcome defects`() {
        val good = BrowserActionLedger.Record(1L, "browser_use", "click", "allow", "gate", true, 1L)
        val bad = listOf(
            good,                                      // valid seq=1 baseline
            good.copy(seq = 1L),                       // duplicate seq
            good.copy(seq = 2L, outcome = ""),         // empty outcome
            good.copy(seq = 3L, outcome = "made-up"),  // unknown outcome value
            good.copy(seq = 4L, decision = ""),        // missing decision
            good.copy(seq = 5L, outcome = "unknown"),  // honest unknown is allowed
        )
        val v = BrowserActionLedger.verify(bad)
        assertFalse(v.ok)
        assertEquals(4, v.violations.size)
        assertEquals(1, v.unknownOutcomes)
        assertEquals(6, v.sideEffects)
        val json = org.json.JSONObject(BrowserActionLedger.line(v))
        assertEquals(4, json.getInt("violations"))
        assertFalse(json.getBoolean("ok"))
    }

    @Test
    fun `an unknown side effect is never replayable`() {
        BrowserActionLedger.clear()
        val r = BrowserActionLedger.record("click", "allow", "unknown", sideEffect = true)
        val line = BrowserActionLedger.line(r)
        val json = org.json.JSONObject(line)
        assertEquals("unknown", json.getString("outcome"))
        assertTrue(json.getBoolean("side_effect"))
        assertFalse(json.getBoolean("replay_allowed"))
        assertFalse(line.contains("\n"))
        assertFalse(line.contains("https://"))
        assertFalse(line.contains("#password"))
        assertEquals(1, BrowserActionLedger.verify().unknownOutcomes)
    }

    @Test
    fun `clear starts a new run`() {
        BrowserActionLedger.record("get_text", "allow", "ok", sideEffect = false)
        BrowserActionLedger.clear()
        assertTrue(BrowserActionLedger.snapshot().isEmpty())
        assertEquals(1L, BrowserActionLedger.record("get_text", "allow", "ok", false).seq)
    }

    @Test
    fun `the ledger stays pure JVM and is wired at the single action entry point`() {
        val src = ProductionSources.read("web/BrowserActionLedger.kt")
        assertFalse(src.contains("import android."))
        assertTrue(src.contains("const val CAPACITY = 200"))
        val pool = ProductionSources.read("browser/BrowserTabPool.kt")
        assertTrue(pool.contains("BrowserActionLedger.record("))
        assertTrue(pool.contains("BrowserActionLedger.line(ledgerRecord)"))
        assertTrue(pool.contains("BrowserActionPolicy.decide("))
    }
}
