package com.openminis.app.account.contract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountCredentialBridgeTest {

    @Test
    fun `eight threads produce exactly one LEAD and seven merged WAITs`() {
        val r = AccountCredentialBridge.concurrentRefresh()
        assertEquals(8, r.threads)
        assertEquals(1, r.leads)
        assertEquals(7, r.waits)
        assertEquals(0, r.other)
        assertTrue("report: $r", r.clean)
    }

    @Test
    fun `stale generation cannot write back a token`() {
        val r = AccountCredentialBridge.concurrentRefresh()
        assertTrue(r.staleWriteBackRejected)
    }

    @Test
    fun `a rotation conflict never marks the account as needing re-login`() {
        val r = AccountCredentialBridge.concurrentRefresh()
        assertTrue(r.rotationConflictNotReauth)
    }

    @Test
    fun `every thread refreshing independently drifts and turns red`() {
        val r = AccountCredentialBridge.concurrentRefresh()
        assertEquals(8, r.mutationLeads)
        assertNotEquals(r.mutationLeads, r.leads)
        assertTrue(r.mutationRed)
    }

    @Test
    fun `credentialRef is the first 8 bytes of SHA-256 for keys and oauth tokens`() {
        val a = AccountCredentialBridge.credentialRef("sk-or-v1-example")
        val b = AccountCredentialBridge.credentialRef("oauth-access-token-example")
        assertEquals(16, a.length)
        assertEquals(16, b.length)
        assertTrue(a.all { it in '0'..'9' || it in 'a'..'f' })
        assertNotEquals(a, b)
        assertEquals(a, AccountCredentialBridge.credentialRef("sk-or-v1-example"))
        assertEquals(8, AccountCredentialBridge.CREDENTIAL_REF_BYTES)
    }

    @Test
    fun `401 emits CredentialInvalidated and never self refreshes`() {
        val e = AccountCredentialBridge.invalidatedOn401("aabbccddeeff0011")
        assertEquals(401, e.httpStatus)
        assertEquals("cool-ref-only-no-self-refresh", e.action)
        assertTrue(e.reason.contains("credential"))
    }

    @Test
    fun `UNSUPPORTED plus reason routes to VENDOR fallback`() {
        val hint = AccountCredentialBridge.vendorFallbackHint(
            AccountCredentialBridge.CapabilityState.UNSUPPORTED,
            "model_unavailable_for_this_account", "qoder")
        assertEquals("VENDOR:qoder:model_unavailable_for_this_account", hint)
        assertNull(AccountCredentialBridge.vendorFallbackHint(
            AccountCredentialBridge.CapabilityState.UNSUPPORTED, "", "qoder"))
        assertNull(AccountCredentialBridge.vendorFallbackHint(
            AccountCredentialBridge.CapabilityState.SUPPORTED, "reason", "qoder"))
    }

    @Test
    fun `Qoder has exactly two client side fixes and one unexcluded platform factor`() {
        assertEquals(2, AccountCredentialBridge.QODER_CLIENT_SIDE_DEFECTS.size)
        assertEquals(1, AccountCredentialBridge.QODER_PLATFORM_SIDE_FACTORS.size)
        assertTrue(AccountCredentialBridge.QODER_CLIENT_SIDE_DEFECTS.all { it.clientSide })
        assertFalse(AccountCredentialBridge.QODER_PLATFORM_SIDE_EXCLUDED)
        assertFalse(AccountCredentialBridge.QODER_FULLY_FIXED_CLAIM)
        assertEquals(3, AccountCredentialBridge.QODER_REPLAY_CRITERIA.size)
    }

    @Test
    fun `job token fallback is labelled instead of silent`() {
        assertEquals(AccountCredentialBridge.ChatTokenSource.JOB_TOKEN,
            AccountCredentialBridge.chatTokenSource("job-token", "device").second)
        assertEquals(AccountCredentialBridge.ChatTokenSource.DEVICE_TOKEN_FALLBACK,
            AccountCredentialBridge.chatTokenSource(null, "device").second)
        assertEquals(AccountCredentialBridge.ChatTokenSource.MISSING,
            AccountCredentialBridge.chatTokenSource(null, null).second)
        assertNull(AccountCredentialBridge.chatTokenSource("", "").first)
    }

    @Test
    fun `board11 four contracts are actually implemented in board12`() {
        assertEquals(4, AccountCredentialBridge.BOARD11_CONTRACT_ITEMS)
        assertTrue(AccountCredentialBridge.BOARD12_IMPLEMENTED)
        val line = AccountCredentialBridge.line()
        assertTrue(line.contains("\"board12_implemented\":true"))
        assertTrue(line.contains("\"refresh_leads\":1"))
        assertTrue(line.contains("\"refresh_waits\":7"))
        assertTrue(line.contains("\"stale_writeback_rejected\":true"))
        assertTrue(line.contains("\"rotation_conflict_not_reauth\":true"))
        assertTrue(line.contains("\"mutation_red\":true"))
        assertTrue(line.contains("\"qoder_client_side_defects_fixed\":2"))
        assertTrue(line.contains("\"qoder_platform_side_excluded\":false"))
        assertTrue(line.contains("\"qoder_fully_fixed_claim\":false"))
        assertTrue(line.contains("\"raw_token_in_audit\":false"))
        assertTrue(line.contains("real-synchronized-coordinator-jvm-threads-no-real-account-replay"))
        assertTrue(line.length < 1100)
    }
}
