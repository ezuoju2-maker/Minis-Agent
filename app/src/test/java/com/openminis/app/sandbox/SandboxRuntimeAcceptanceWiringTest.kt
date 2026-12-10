package com.openminis.app.sandbox

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The new acceptance ledger must coexist with the existing capability contract. */
class SandboxRuntimeAcceptanceWiringTest {

    private val acceptance: String by lazy {
        ProductionSources.read("sandbox/SandboxRuntimeAcceptance.kt")
    }
    private val contract: String by lazy {
        ProductionSources.read("sandbox/SandboxCapabilityContract.kt")
    }


    @Test
    fun `the acceptance object exposes matrix ceilings reconciliation and checks`() {
        for (marker in listOf(
            "MATRIX", "fun ceilingFor(", "fun compositeCeiling(", "fun structuralGaps(",
            "fun reconcile(", "fun evaluate(", "val CHECKS", "R-01", "R-25",
            "capability_downgrade", "board05-2", "compatibility_only",
        )) {
            assertTrue("SandboxRuntimeAcceptance missing $marker", acceptance.contains(marker))
        }
    }

    @Test
    fun `the existing capability contract keeps its facts and required gates`() {
        for (marker in listOf(
            "val FACTS", "fun requiredGates(", "fun absent()", "fun counts()", "fun line(",
            "security_boundary", ":false", "board05-1", "proot-ptrace",
        )) {
            assertTrue("SandboxCapabilityContract missing $marker", contract.contains(marker))
        }
    }

    @Test
    fun `the capability contract still states the ptrace boundary`() {
        assertTrue(contract.contains("ptrace"))
        assertTrue(contract.contains("**not** an OS security"))
        assertTrue(contract.contains("boundary;"))
        assertTrue(contract.contains("NET_NAMESPACE, Status.ABSENT"))
        assertFalse("the contract must not claim a network namespace",
            contract.contains("NET_NAMESPACE, Status.PROVIDED"))
    }

    @Test
    fun `the new object stays pure JVM`() {
        assertFalse("no Android import", acceptance.contains("import android"))
        assertFalse("no org.json import", acceptance.contains("import org.json"))
    }
}
