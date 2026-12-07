package com.openminis.app.agent.loop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CompletionContractTest {

    @Test
    fun `no active goal is already satisfied`() {
        assertEquals(
            ContractState.SATISFIED,
            CompletionContract.evaluate(GoalEvidence("", false, true, 3)),
        )
    }

    @Test
    fun `a cleared goal with clean checkpoints is satisfied`() {
        assertEquals(
            ContractState.SATISFIED,
            CompletionContract.evaluate(GoalEvidence("ship the build", true, true, 0)),
        )
    }

    @Test
    fun `an active goal that was not cleared is pending`() {
        assertEquals(
            ContractState.PENDING,
            CompletionContract.evaluate(GoalEvidence("ship the build", false, true, 0)),
        )
    }

    @Test
    fun `open checkpoints keep the contract pending`() {
        assertEquals(
            ContractState.PENDING,
            CompletionContract.evaluate(GoalEvidence("ship the build", true, false, 0)),
        )
    }

    @Test
    fun `a single failure is pending while two are blocked`() {
        assertEquals(
            ContractState.PENDING,
            CompletionContract.evaluate(GoalEvidence("ship the build", false, true, 1)),
        )
        assertEquals(
            ContractState.BLOCKED,
            CompletionContract.evaluate(GoalEvidence("ship the build", false, true, 2)),
        )
    }

    @Test
    fun `the nudge names the goal and the clearing action`() {
        val text = CompletionContract.nudge(GoalEvidence("ship the build", false, false, 2))
        assertTrue(text.contains("ship the build"))
        assertTrue(text.contains("session_goal"))
        assertTrue(text.contains("action=clear"))
        assertTrue(text.contains("failures"))
        assertTrue(text.contains("checkpoints"))
    }

    @Test
    fun `a very long goal is bounded`() {
        val long = "x".repeat(2000)
        val text = CompletionContract.nudge(GoalEvidence(long, false, true, 0))
        assertTrue(text.length < 700)
        assertTrue(text.contains("xxxx"))
    }
}
