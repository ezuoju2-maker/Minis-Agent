package com.openminis.app.account.contract

import com.openminis.app.devicecontrol.DeviceOutcomePolicy
import com.openminis.app.provider.contract.ProviderAuditBridge
import com.openminis.app.sandbox.RuntimeEvidenceLedger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountAuditBridgeTest {

    private fun countKey(line: String, key: String): Int {
        val marker = "\"" + key + "\":"
        var count = 0
        var at = line.indexOf(marker)
        while (at >= 0) {
            count++
            at = line.indexOf(marker, at + marker.length)
        }
        return count
    }

    @Test
    fun `the eighth zero correlation field instance is proven`() {
        val lines = AccountAuditBridge.shippedEvidenceLines()
        assertEquals(5, lines.size)
        for (line in lines) {
            for (key in listOf("trace_id", "span_id", "session_id", "chain_seq", "event_hash")) {
                assertFalse(AccountAuditBridge.hasValue(line, key))
            }
        }
        assertEquals(0, AccountAuditBridge.ACCOUNT_OVERLAP_BEFORE)
        assertEquals(6, AccountAuditBridge.ACCOUNT_OVERLAP_AFTER)
    }

    @Test
    fun `attach adds every chain field exactly once`() {
        val bare = AccountAuditBridge.shippedEvidenceLines().first()
        val block = AccountAuditBridge.buildChain(1).first()
        val bridged = AccountAuditBridge.attach(
            bare, block, DeviceOutcomePolicy.SideEffect.READ_ONLY)
        for (key in listOf("trace_id", "span_id", "session_id", "chain_seq",
            "event_hash", "evidence_class", "runtime_class",
            "token_or_code_in_audit", "account_replay", "board12_implemented")) {
            assertEquals("$key must appear once", 1, countKey(bridged, key))
            assertTrue(AccountAuditBridge.hasValue(bridged, key))
        }
        assertFalse(bridged.contains("board12_contract_only"))
        assertTrue(bridged.contains("\"event_hash\":\"${block.hash}\""))
    }

    @Test
    fun `attaching twice stays idempotent`() {
        val bare = AccountAuditBridge.shippedEvidenceLines()[1]
        val block = AccountAuditBridge.buildChain(1).first()
        val once = AccountAuditBridge.attach(
            bare, block, DeviceOutcomePolicy.SideEffect.IDEMPOTENT)
        val twice = AccountAuditBridge.attach(
            once, block, DeviceOutcomePolicy.SideEffect.IDEMPOTENT)
        assertEquals(once, twice)
        for (key in listOf("trace_id", "chain_seq", "event_hash",
            "token_or_code_in_audit")) {
            assertEquals("$key duplicated", 1, countKey(twice, key))
        }
    }

    @Test
    fun `a null valued chain key counts as missing`() {
        val withNull = "{\"event\":\"account-x\",\"chain_seq\":null}"
        assertFalse(AccountAuditBridge.hasValue(withNull, "chain_seq"))
    }

    @Test
    fun `startup and full 1000 row back references are clean`() {
        val small = AccountAuditBridge.backref(rows = 200)
        assertEquals(200, small.rows)
        assertEquals(1.0, small.backrefUniqueRate, 0.0)
        assertTrue(small.clean)
        val full = AccountAuditBridge.backref(rows = 1_000)
        assertEquals(1_000, full.rows)
        assertEquals(1_000, full.backrefUnique)
        assertTrue(full.bidirectionalUnique)
        assertTrue(full.clean)
    }

    @Test
    fun `dropping chain seq collapses the back reference`() {
        val r = AccountAuditBridge.backref(rows = 200, mutation = true)
        assertEquals(0, r.backrefUnique)
        assertFalse(r.clean)
    }

    @Test
    fun `SIMULATED on DEVICE is rejected by the reused invariants`() {
        val bad = AccountAuditBridge.buildChain(1).first().let {
            ProviderAuditBridge.rowFor(it, DeviceOutcomePolicy.SideEffect.READ_ONLY).copy(
                evidenceClass = RuntimeEvidenceLedger.EvidenceClass.SIMULATED,
                runtimeClass = RuntimeEvidenceLedger.RuntimeClass.DEVICE,
                deviceFingerprint = "fp",
            )
        }
        assertTrue(AccountAuditBridge.invariants(listOf(bad))
            .any { it.startsWith("SIMULATED_ON_DEVICE") })
    }

    @Test
    fun `the bridge delegates to board eleven and does not build an eighth chain`() {
        assertEquals(ProviderAuditBridge.CHAIN_FIELD_NAMES,
            AccountAuditBridge.CHAIN_FIELD_NAMES)
        assertEquals(3, AccountAuditBridge.buildChain(3).size)
    }

    @Test
    fun `startup line states the zero to six overlap change`() {
        val line = AccountAuditBridge.line(rows = 200)
        assertTrue(line.startsWith("{\"event\":\"account-audit-bridge\""))
        assertTrue(line.contains("\"wide_contract_fields\":28"))
        assertTrue(line.contains("\"chain_fields\":6"))
        assertTrue(line.contains("\"account_overlap_before\":0"))
        assertTrue(line.contains("\"account_overlap_after\":6"))
        assertTrue(line.contains("\"backref_unique_rate\":1.000"))
        assertTrue(line.contains("\"mutation_red\":true"))
        assertTrue(line.contains("\"token_or_code_in_audit\":false"))
        assertTrue(line.contains("\"board12_implemented\":true"))
        assertTrue(line.contains("delegates-board11-to-board10-to-board06-no-eighth-bridge"))
        assertTrue(line.length < 1000)
    }
}
