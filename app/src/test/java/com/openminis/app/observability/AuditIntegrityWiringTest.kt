package com.openminis.app.observability

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The head-anchor and WAL primitives must stay reachable from the shipped chain object. */
class AuditIntegrityWiringTest {

    private val chain: String by lazy { ProductionSources.read("observability/AuditChain.kt") }
    private val integrity: String by lazy { ProductionSources.read("observability/AuditIntegrity.kt") }

    @Test
    fun `the shipped chain exposes head anchor and anchored verification`() {
        assertTrue(chain.contains("fun headAnchor("))
        assertTrue(chain.contains("fun verifyAnchored("))
        assertTrue(chain.contains("AuditIntegrity.commit("))
        assertTrue(chain.contains("AuditIntegrity.verify("))
    }

    @Test
    fun `the integrity primitive exposes anchor variance coverage and WAL recovery`() {
        for (marker in listOf(
            "fun commit(", "fun verify(", "fun fieldCompleteness(", "fun recover(",
            "REQUIRED_FIELDS", "GENESIS_ZERO", "TAIL_TRUNCATION", "ANCHOR_MISMATCH",
            "object PendingWAL", "Phase.UNKNOWN", "replayable = false",
        )) {
            assertTrue("AuditIntegrity missing $marker", integrity.contains(marker))
        }
    }

    @Test
    fun `the legacy chain keeps its own verifier and stays pure JVM`() {
        assertTrue(chain.contains("fun canonical("))
        assertTrue(chain.contains("fun verify("))
        assertTrue(chain.contains("fun resume("))
        assertTrue(chain.contains("fun heartbeat("))
        assertFalse("AuditChain must stay pure JVM", chain.contains("import android"))
        assertFalse("AuditIntegrity must stay pure JVM", integrity.contains("import android"))
    }
}
