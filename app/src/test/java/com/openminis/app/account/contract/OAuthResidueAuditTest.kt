package com.openminis.app.account.contract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OAuthResidueAuditTest {

    @Test
    fun `all eight managers are in use and none is deleted`() {
        assertEquals(8, OAuthResidueAudit.MANAGER_COUNT)
        assertEquals(8, OAuthResidueAudit.MANAGERS.size)
        assertTrue(OAuthResidueAudit.MANAGERS.all {
            it.verdict == OAuthResidueAudit.Verdict.IN_USE })
        assertEquals(0, OAuthResidueAudit.DELETED_FILES)
        assertTrue(OAuthResidueAudit.MANAGERS.all { it.productionReferences.isNotEmpty() })
    }

    @Test
    fun `the nine OAuth label mixes one base class with eight managers`() {
        assertEquals(8, OAuthResidueAudit.MANAGER_COUNT)
        assertEquals(3, OAuthResidueAudit.BUILTIN_PLATFORM_COUNT)
        assertEquals(listOf("workbuddy", "qoder", "minimax"),
            OAuthResidueAudit.BUILTIN_PLATFORMS)
        assertTrue(OAuthResidueAudit.line().contains(
            "nine-oauth-was-a-mixed-label-eight-custom-provider-managers-plus-base-class-none-dead"))
    }

    @Test
    fun `deletion gates and regression groups are explicit`() {
        assertEquals(4, OAuthResidueAudit.DELETION_GATES.size)
        assertEquals(8, OAuthResidueAudit.REGRESSION_GROUPS)
        assertEquals(8, OAuthResidueAudit.REGRESSION_CHECKS.size)
        assertEquals("reference_count_is_zero", OAuthResidueAudit.DELETION_GATES.first())
        assertTrue(OAuthResidueAudit.REGRESSION_CHECKS.contains(
            "AndroidManifest.OAuthRedirectActivity"))
    }

    @Test
    fun `no invariant violations`() {
        assertTrue(OAuthResidueAudit.invariants().isEmpty())
    }

    @Test
    fun `invariants catch a dead class with references and a live class without`() {
        val bad = OAuthResidueAudit.MANAGERS.first().copy(
            verdict = OAuthResidueAudit.Verdict.DEAD)
        assertTrue(OAuthResidueAudit.invariants(listOf(bad))
            .any { it.startsWith("DEAD_WITH_REFERENCES") })
        val bare = OAuthResidueAudit.MANAGERS.first().copy(productionReferences = emptyList())
        assertTrue(OAuthResidueAudit.invariants(listOf(bare))
            .any { it.startsWith("IN_USE_WITHOUT_REFERENCES") })
        assertTrue(OAuthResidueAudit.invariants(
            OAuthResidueAudit.MANAGERS + OAuthResidueAudit.MANAGERS.first())
            .any { it.startsWith("MANAGER_COUNT_MISMATCH") })
    }

    @Test
    fun `the only zero reference class belongs to board 17 and is untouched`() {
        assertTrue(OAuthResidueAudit.OUT_OF_SCOPE_ZERO_REFERENCE.contains("board 17"))
        assertFalse(OAuthResidueAudit.OUT_OF_SCOPE_ZERO_REFERENCE.contains("OAuth"))
    }

    @Test
    fun `startup line publishes zero deletion as a first class result`() {
        val line = OAuthResidueAudit.line()
        assertTrue(line.startsWith("{\"event\":\"oauth-residue-audit\""))
        assertTrue(line.contains("\"managers_audited\":8"))
        assertTrue(line.contains("\"managers_in_use\":8"))
        assertTrue(line.contains("\"managers_dead\":0"))
        assertTrue(line.contains("\"deleted_files\":0"))
        assertTrue(line.contains("\"regression_groups\":8"))
        assertTrue(line.contains("\"invariant_violations\":0"))
        assertTrue(line.contains("\"builtin_browser_login_platforms\":3"))
        assertTrue(line.contains("per-file-reference-count-from-main-source-no-destructive-cleanup"))
        assertTrue(line.length < 1000)
    }
}
