package com.openminis.app.browser.cdp

import com.openminis.app.ProductionSources
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CdpSessionScopeTest {

    @Test
    fun `a reconnect epoch changes the key even for the same id and session`() {
        val a = CdpSessionScope.key(1, "session-A", 7)
        val b = CdpSessionScope.key(2, "session-A", 7)
        assertNotEquals(a.wire(), b.wire())
        assertTrue(a.wire().startsWith("e1:"))
        assertTrue(b.wire().startsWith("e2:"))
    }

    @Test
    fun `flat session ids do not collide on the same numeric command id`() {
        val a = CdpSessionScope.key(1, "session-A", 7)
        val b = CdpSessionScope.key(1, "session-B", 7)
        assertNotEquals(a.wire(), b.wire())
        assertEquals(a.wire(), CdpSessionScope.key(1, "session-A", 7).wire())
    }

    @Test
    fun `root and attached sessions are distinct and no session id leaks`() {
        val root = CdpSessionScope.key(3, null, 7)
        val attached = CdpSessionScope.key(3, "SECRET-SESSION-ID-1234", 7)
        assertNotEquals(root.wire(), attached.wire())
        assertTrue(root.wire().contains(":sroot:"))
        assertFalse(attached.wire().contains("SECRET-SESSION-ID-1234"))
        assertTrue(attached.wire().endsWith(":i7"))
    }

    @Test
    fun `an unknown outcome is never replayed for any effect class`() {
        for (effect in CdpRetryPolicy.Effect.values()) {
            val d = CdpRetryPolicy.decide(
                effect = effect,
                ledgerAllows = true,
                unknownOutcome = true,
                idempotencyKey = "business-key",
            )
            assertFalse("$effect must not be replayed", d.allowed)
            assertEquals("unknown-outcome-never-replayed", d.reason)
        }
    }

    @Test
    fun `a destructive command is never resent even when the ledger allows it`() {
        val d = CdpRetryPolicy.decide(
            CdpRetryPolicy.Effect.DESTRUCTIVE,
            ledgerAllows = true,
            unknownOutcome = false,
        )
        assertFalse(d.allowed)
        assertEquals("destructive-never-replayed", d.reason)
    }

    @Test
    fun `an idempotent command needs a business key`() {
        val without = CdpRetryPolicy.decide(
            CdpRetryPolicy.Effect.IDEMPOTENT,
            ledgerAllows = true,
            unknownOutcome = false,
        )
        assertFalse(without.allowed)
        assertEquals("idempotent-needs-business-key", without.reason)
        val withKey = CdpRetryPolicy.decide(
            CdpRetryPolicy.Effect.IDEMPOTENT,
            ledgerAllows = true,
            unknownOutcome = false,
            idempotencyKey = "order-42",
        )
        assertTrue(withKey.allowed)
        assertEquals("idempotent-with-business-key", withKey.reason)
    }

    @Test
    fun `a read only resend is allowed and a ledger refusal still wins`() {
        assertTrue(CdpRetryPolicy.decide(
            CdpRetryPolicy.Effect.READ_ONLY, true, false).allowed)
        val refused = CdpRetryPolicy.decide(
            CdpRetryPolicy.Effect.READ_ONLY, false, false)
        assertFalse(refused.allowed)
        assertEquals("ledger-refused", refused.reason)
    }

    @Test
    fun `closeTarget success is a note not an unlock`() {
        val unknown = CdpRetryPolicy.decide(
            CdpRetryPolicy.Effect.READ_ONLY,
            ledgerAllows = true,
            unknownOutcome = true,
            closeTargetSuccess = true,
        )
        assertFalse(unknown.allowed)
        assertEquals("closeTarget-success-is-not-action-termination", unknown.closeTargetNote)
        val safe = CdpRetryPolicy.decide(
            CdpRetryPolicy.Effect.READ_ONLY,
            ledgerAllows = true,
            unknownOutcome = false,
            closeTargetSuccess = true,
        )
        assertTrue(safe.allowed)
        assertEquals("closeTarget-success-is-not-action-termination", safe.closeTargetNote)
    }

    @Test
    fun `the evidence line is parseable NDJSON and leaks neither scope nor key`() {
        val scope = CdpSessionScope.key(4, "SECRET-SESSION-ID-1234", 7)
        val d = CdpRetryPolicy.decide(
            CdpRetryPolicy.Effect.DESTRUCTIVE, true, false,
            closeTargetSuccess = true, idempotencyKey = "SECRET-BUSINESS-KEY",
        )
        val line = CdpRetryPolicy.line(d, scope)
        val j = JSONObject(line)
        assertEquals("cdp-retry", j.getString("event"))
        assertEquals("board06-3", j.getString("policy_version"))
        assertEquals("destructive", j.getString("effect"))
        assertFalse(j.getBoolean("allowed"))
        assertEquals("closeTarget-success-is-not-action-termination",
            j.getString("close_target_note"))
        assertEquals(scope.wire(), j.getString("inflight_key"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(line.contains("SECRET-SESSION-ID-1234"))
        assertFalse(line.contains("SECRET-BUSINESS-KEY"))
        assertFalse(line.contains("\n"))
    }

    @Test
    fun `the scope and policy are wired into the shipped CDP client`() {
        val client = ProductionSources.read("browser/cdp/CdpClient.kt")
        assertTrue(client.contains("CdpSessionScope.key("))
        assertTrue(client.contains("CdpRetryPolicy.decide("))
        assertTrue(client.contains("fun inflightKey("))
        assertTrue(client.contains("epoch.incrementAndGet()"))
        assertTrue("existing wiring must survive",
            client.contains("ledger.unknown(id, \"timeout\")"))
        val src = ProductionSources.read("browser/cdp/CdpSessionScope.kt")
        assertFalse(src.contains("import android."))
        assertTrue(src.contains("fun wire(): String"))
        assertTrue(src.contains("security_boundary"))
    }
}
