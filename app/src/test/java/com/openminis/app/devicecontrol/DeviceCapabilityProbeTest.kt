package com.openminis.app.devicecontrol

import com.openminis.app.sandbox.RuntimeEvidenceLedger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceCapabilityProbeTest {

    @Test
    fun `the API 33 global action matrix is explicit`() {
        val m = DeviceCapabilityProbe.API33_GLOBAL_ACTIONS
        assertEquals(8, m.size)
        assertTrue(m.any { it.first == "GLOBAL_ACTION_BACK" && it.second == 16 })
        assertTrue(m.any { it.first == "GLOBAL_ACTION_LOCK_SCREEN" && it.second == 28 })
        assertTrue(m.any { it.first == "GLOBAL_ACTION_POWER_DIALOG" && it.second == 30 })
        assertTrue(m.all { it.second <= 33 })
        assertFalse(m.any { it.first == "GLOBAL_ACTION_TAKE_SCREENSHOT" })
    }

    @Test
    fun `take screenshot global action is marked not suitable on API 33`() {
        val entry = DeviceCapabilityProbe.NOT_SUITABLE.first {
            it.first == "GLOBAL_ACTION_TAKE_SCREENSHOT"
        }
        assertTrue(entry.second.contains("API 34"))
        assertTrue(entry.second.contains("takeScreenshot"))
        val fact = DeviceCapabilityProbe.facts().first {
            it.key == "global_action_take_screenshot"
        }
        assertEquals(DeviceCapabilityProbe.State.ABSENT, fact.state)
        assertFalse(fact.defaultEnabled)
    }

    @Test
    fun `infeasible paths are absent and never default enabled`() {
        val facts = DeviceCapabilityProbe.facts()
        for (key in listOf(
            "uiautomator2_appium_maestro", "inject_events", "sendevent_dev_input",
            "shizuku_wireless_adb", "remote_vlm_grounding",
            "default_accessibility_autogrant",
        )) {
            val f = facts.first { it.key == key }
            assertEquals(DeviceCapabilityProbe.State.ABSENT, f.state)
            assertFalse("$key must not be on the default surface", f.defaultEnabled)
            assertTrue(f.reason!!.isNotBlank())
        }
    }

    @Test
    fun `unmeasured device fields are null with NO_DEVICE not minus one`() {
        val facts = DeviceCapabilityProbe.facts()
        val deviceFacts = facts.filter { it.value == null && it.reason == DeviceCapabilityProbe.NO_DEVICE }
        assertTrue(deviceFacts.size >= 10)
        assertTrue(deviceFacts.all { it.runtimeClass == null })
        assertFalse(facts.any { it.value == "-1" })
        assertFalse(facts.any { it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED })
    }

    @Test
    fun `facts have no invariant violations`() {
        val facts = DeviceCapabilityProbe.facts()
        assertTrue("violations: ${DeviceCapabilityProbe.invariants(facts)}",
            DeviceCapabilityProbe.invariants(facts).isEmpty())
        assertEquals(29, facts.size)
        val (available, degraded, absent) = DeviceCapabilityProbe.counts(facts)
        assertEquals(9, available)
        assertEquals(1, degraded)
        assertEquals(19, absent)
    }

    @Test
    fun `invariants catch a forbidden combination`() {
        val facts = DeviceCapabilityProbe.facts()
        val bad = facts.first().copy(
            state = DeviceCapabilityProbe.State.ABSENT,
            evidenceClass = RuntimeEvidenceLedger.EvidenceClass.MEASURED,
            runtimeClass = RuntimeEvidenceLedger.RuntimeClass.JVM,
            defaultEnabled = true,
        )
        val v = DeviceCapabilityProbe.invariants(listOf(bad))
        assertTrue(v.any { it.startsWith("ABSENT_MARKED_MEASURED") })
        assertTrue(v.any { it.startsWith("MEASURED_WITHOUT_DEVICE_CLASS") })
        assertTrue(v.any { it.startsWith("ABSENT_BUT_DEFAULT_ENABLED") })
        val minusOne = facts.first().copy(value = "-1")
        assertTrue(DeviceCapabilityProbe.invariants(listOf(minusOne))
            .any { it.startsWith("MINUS_ONE_SENTINEL") })
    }

    @Test
    fun `a fingerprint alone does not upgrade any evidence class`() {
        val plain = DeviceCapabilityProbe.facts()
        assertEquals(0, plain.count {
            it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED
        })
        val line = DeviceCapabilityProbe.line("test-fingerprint-only")
        assertTrue(line.contains("\"device_fingerprint_present\":true"))
        assertTrue(line.contains("\"measured\":0"))
    }

    @Test
    fun `the startup line reports the three states honestly`() {
        val line = DeviceCapabilityProbe.line()
        assertTrue(line.startsWith("{\"event\":\"device-capability-probe\""))
        assertTrue(line.contains("\"api_baseline\":33"))
        assertTrue(line.contains("\"facts\":29"))
        assertTrue(line.contains("\"available\":9"))
        assertTrue(line.contains("\"degraded\":1"))
        assertTrue(line.contains("\"absent\":19"))
        assertTrue(line.contains("\"not_suitable\":7"))
        assertTrue(line.contains("\"null_no_device\":12"))
        assertTrue(line.contains("\"measured\":0"))
        assertTrue(line.contains("\"invariant_violations\":0"))
        assertTrue(line.contains("\"device_fingerprint_present\":false"))
        assertTrue(line.contains("\"simulated_evidence\":true"))
        assertTrue(line.contains("declared-static-matrix-jvm-only-no-device-measurement"))
        assertTrue(line.length < 800)
    }
}
