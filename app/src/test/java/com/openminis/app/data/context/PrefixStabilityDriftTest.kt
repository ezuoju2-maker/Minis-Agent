package com.openminis.app.data.context

import com.openminis.app.data.model.AgentToolDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrefixStabilityDriftTest {

    @Test
    fun `the first turn and a stable turn are not anomalies`() {
        assertEquals(PrefixStability.DriftReason.FIRST_TURN,
            PrefixStability.classify(null, "a", 0, 3, -1))
        assertEquals(PrefixStability.DriftReason.UNCHANGED,
            PrefixStability.classify("a", "a", 0, 3, 3))
    }

    @Test
    fun `a model tier switch is an expected miss even when the hash is unchanged`() {
        assertEquals(PrefixStability.DriftReason.MODEL_TIER_SWITCH,
            PrefixStability.classify("a", "a", 0, 3, 3, modelTierChanged = true))
    }

    @Test
    fun `tool set changes, volatile fragments and compaction are attributed`() {
        assertEquals(PrefixStability.DriftReason.TOOL_SET_CHANGED,
            PrefixStability.classify("a", "b", 0, 4, 3))
        assertEquals(PrefixStability.DriftReason.SYSTEM_TEMPLATE,
            PrefixStability.classify("a", "b", 2, 3, 3))
        assertEquals(PrefixStability.DriftReason.COMPACTION,
            PrefixStability.classify("a", "b", 0, 3, 3, compactionHappened = true))
        assertEquals(PrefixStability.DriftReason.UNKNOWN,
            PrefixStability.classify("a", "b", 0, 3, 3))
    }

    @Test
    fun `repeated construction keeps one fingerprint across wall clock changes`() {
        val tools = emptyList<AgentToolDefinition>()
        val hashes = (1..100).map { PrefixStability.fingerprint("system", tools) }.toSet()
        assertEquals(1, hashes.size)
    }

    @Test
    fun `the drift line is one parseable object carrying the reason`() {
        val line = PrefixStability.driftLine(
            7, 7, PrefixStability.DriftReason.MODEL_TIER_SWITCH, false, "ab\"c",
        )
        assertTrue(line.startsWith("{"))
        assertTrue(line.endsWith("}"))
        assertTrue(line.contains("\"reason\":\"model_tier_switch\""))
        assertTrue(line.contains("ab\\\"c"))
        assertFalse(line.contains("\n"))
    }
}
