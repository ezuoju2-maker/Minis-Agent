package com.openminis.app.devicecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceActionEvidenceTest {

    @Test
    fun `startup actionability probe is clean`() {
        val r = DeviceActionEvidence.actionability(samples = DeviceActionEvidence.STARTUP_SAMPLES)
        assertEquals(0, r.violations)
        assertEquals(0, r.crashCount)
        assertTrue(r.actualAllow > 0)
        assertTrue(r.actualDeny > 0)
        assertFalse(r.allDenyTautology)
        assertFalse(r.allAllowTautology)
        assertTrue(r.mutationRed)
        assertTrue(r.clean)
    }

    /** The 10,000-case acceptance report. */
    @Test
    fun `full 10k actionability suite has zero violations`() {
        val r = DeviceActionEvidence.actionability(samples = DeviceActionEvidence.FULL_SUITE_SAMPLES)
        assertEquals(DeviceActionEvidence.FULL_SUITE_SAMPLES, r.samples)
        assertEquals(0, r.violations)
        assertEquals(0, r.crashCount)
        assertEquals(r.expectedAllow, r.actualAllow)
        assertEquals(r.expectedDeny, r.actualDeny)
        assertTrue(r.clean)
    }

    @Test
    fun `each failing precondition is refused with a distinct reason`() {
        val base = DeviceActionEvidence.UiNode(
            "n", 1, "OK", true, true, true, true, false, false,
        )
        assertEquals("not-visible", DeviceActionEvidence.check(base.copy(visible = false)).second)
        assertEquals("not-enabled", DeviceActionEvidence.check(base.copy(enabled = false)).second)
        assertEquals("not-clickable", DeviceActionEvidence.check(base.copy(clickable = false)).second)
        assertEquals("invalid-bounds", DeviceActionEvidence.check(base.copy(boundsValid = false)).second)
        assertEquals("occluded", DeviceActionEvidence.check(base.copy(occluded = true)).second)
        assertEquals("password-field", DeviceActionEvidence.check(base.copy(password = true)).second)
        assertEquals(DeviceActionEvidence.Verdict.ALLOW, DeviceActionEvidence.check(base).first)
    }

    @Test
    fun `always allow mutation makes the suite go red`() {
        val r = DeviceActionEvidence.actionability(samples = 2_000, mutation = true)
        assertTrue(r.violations > 0)
        assertTrue(r.allAllowTautology)
        assertFalse(r.mutationRed)
        assertFalse(r.clean)
    }

    @Test
    fun `a deny all report is flagged as a tautology`() {
        val tautology = DeviceActionEvidence.ActionabilityReport(
            samples = 10, violations = 0, expectedAllow = 5, actualAllow = 0,
            expectedDeny = 5, actualDeny = 10, allDenyTautology = true,
            allAllowTautology = false, mutationRed = true, crashCount = 0,
        )
        assertTrue(tautology.allDenyTautology)
        assertFalse(tautology.clean)
    }

    @Test
    fun `100 reorder cases detect every stale ref without rejecting true same`() {
        val r = DeviceActionEvidence.reorder()
        assertEquals(DeviceActionEvidence.REORDER_CASES, r.cases)
        assertEquals(r.staleCases, r.staleDetected)
        assertEquals(r.sameCases, r.sameAccepted)
        assertEquals(0, r.falseStale)
        assertEquals(0, r.falseSame)
        assertTrue(r.mutationRed)
        assertTrue("violations: $r", r.clean)
    }

    @Test
    fun `the legacy key control proves the old check misses some reorders`() {
        val r = DeviceActionEvidence.reorder()
        assertTrue("legacy collisions must be > 0", r.legacyKeyCollisions > 0)
        assertTrue(
            "legacy collisions must not cover every stale case (that would be a tautology)",
            r.legacyKeyCollisions < r.staleCases,
        )
    }

    @Test
    fun `identity and epoch both gate the ref`() {
        val resolver = DeviceActionEvidence.RefResolver()
        val n = DeviceActionEvidence.UiNode("a", 1, "Alpha", true, true, true, true, false, false)
        resolver.publish("f", listOf(DeviceActionEvidence.Ref("f", 0, "a", 1)), 1)
        assertEquals(DeviceActionEvidence.Verdict.ALLOW, resolver.resolve("f", 0, n, epoch = 1))
        assertEquals(
            DeviceActionEvidence.Verdict.DENY,
            resolver.resolve("f", 0, n.copy(identity = "b"), epoch = 1),
        )
        assertEquals(
            DeviceActionEvidence.Verdict.DENY,
            resolver.resolve("f", 0, n.copy(epoch = 2), epoch = 1),
        )
        assertEquals(
            DeviceActionEvidence.Verdict.DENY,
            resolver.resolve("f", 0, n, epoch = 2),
        )
        assertEquals(
            DeviceActionEvidence.Verdict.DENY,
            resolver.resolve("missing", 0, n, epoch = 1),
        )
    }

    @Test
    fun `always OK mutation stops detecting a stale ref`() {
        val resolver = DeviceActionEvidence.RefResolver()
        val n = DeviceActionEvidence.UiNode("a", 1, "Alpha", true, true, true, true, false, false)
        resolver.publish("f", listOf(DeviceActionEvidence.Ref("f", 0, "a", 1)), 1)
        assertEquals(
            DeviceActionEvidence.Verdict.DENY,
            resolver.resolve("f", 0, n.copy(identity = "b", epoch = 2), epoch = 1),
        )
        assertEquals(
            DeviceActionEvidence.Verdict.ALLOW,
            resolver.resolve("f", 0, n.copy(identity = "b", epoch = 2), epoch = 1, mutation = true),
        )
    }

    @Test
    fun `the startup line separates the probe from the full suite`() {
        val line = DeviceActionEvidence.line()
        assertTrue(line.startsWith("{\"event\":\"device-action-evidence\""))
        assertTrue(line.contains("\"startup_probe_samples\":2000"))
        assertTrue(line.contains("\"full_suite_samples\":10000"))
        assertTrue(line.contains("\"reorder_cases\":100"))
        assertTrue(line.contains("\"stale_detected\":50"))
        assertTrue(line.contains("\"same_accepted\":50"))
        assertTrue(line.contains("\"false_stale\":0"))
        assertTrue(line.contains("\"false_same\":0"))
        assertTrue(line.contains("\"all_deny_tautology\":false"))
        assertTrue(line.contains("\"mutation_red\":true"))
        assertTrue(line.contains("startup-probe-only-full-suite-in-CI-jvm-model-not-device"))
        assertTrue(line.length < 800)
    }
}
