package com.openminis.app.account.contract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceFlowPollingEvidenceTest {

    @Test
    fun `startup polling report is clean`() {
        val r = DeviceFlowPollingEvidence.evaluate()
        assertEquals(DeviceFlowPollingEvidence.STARTUP_CASES, r.cases)
        assertEquals(0, r.labelMismatches)
        assertTrue(r.slowDowns > 0)
        assertTrue(r.terminalSteps > 0)
        assertTrue(r.slowDownUndersteerRed)
        assertTrue(r.pendingBackoffRed)
        assertTrue(r.fatalContinuesRed)
        assertTrue("report: $r", r.clean)
    }

    @Test
    fun `full 1000 case sequence stays self consistent`() {
        val r = DeviceFlowPollingEvidence.evaluate(
            cases = DeviceFlowPollingEvidence.FULL_SUITE_CASES)
        assertEquals(1_000, r.cases)
        assertEquals(0, r.labelMismatches)
        assertTrue(r.clean)
    }

    @Test
    fun `pending keeps the interval slow_down adds five permanently`() {
        var interval = 5L
        assertEquals(5L, DeviceFlowPollingEvidence.nextInterval(
            interval, DeviceFlowPollingEvidence.Event.PENDING))
        interval = DeviceFlowPollingEvidence.nextInterval(
            interval, DeviceFlowPollingEvidence.Event.SLOW_DOWN)
        assertEquals(10L, interval)
        interval = DeviceFlowPollingEvidence.nextInterval(
            interval, DeviceFlowPollingEvidence.Event.PENDING)
        assertEquals(10L, interval)
        interval = DeviceFlowPollingEvidence.nextInterval(
            interval, DeviceFlowPollingEvidence.Event.SLOW_DOWN)
        assertEquals(15L, interval)
    }

    @Test
    fun `network failure backs off with a cap`() {
        val next = DeviceFlowPollingEvidence.nextInterval(
            28L, DeviceFlowPollingEvidence.Event.NETWORK_FAILURE)
        assertEquals(30L, next)
        // slow_down is not capped by the network-failure ceiling.
        assertEquals(35L, DeviceFlowPollingEvidence.nextInterval(
            30L, DeviceFlowPollingEvidence.Event.SLOW_DOWN))
    }

    @Test
    fun `fatal errors terminate and pending does not`() {
        assertTrue(DeviceFlowPollingEvidence.isTerminal(
            DeviceFlowPollingEvidence.Event.FATAL))
        assertTrue(DeviceFlowPollingEvidence.isTerminal(
            DeviceFlowPollingEvidence.Event.DONE))
        assertFalse(DeviceFlowPollingEvidence.isTerminal(
            DeviceFlowPollingEvidence.Event.PENDING))
        assertFalse(DeviceFlowPollingEvidence.isTerminal(
            DeviceFlowPollingEvidence.Event.FATAL,
            DeviceFlowPollingEvidence.Mutation.FATAL_CONTINUES))
    }

    @Test
    fun `official error vocabularies are pinned`() {
        assertEquals(8, DeviceFlowPollingEvidence.GITHUB_OFFICIAL_ERRORS.size)
        assertEquals(10, DeviceFlowPollingEvidence.CLOUDFLARE_OFFICIAL_ERRORS.size)
        assertTrue(DeviceFlowPollingEvidence.GITHUB_OFFICIAL_ERRORS.contains("incorrect_device_code"))
        assertTrue(DeviceFlowPollingEvidence.GITHUB_OFFICIAL_ERRORS.contains("device_flow_disabled"))
        assertTrue(DeviceFlowPollingEvidence.CLOUDFLARE_OFFICIAL_ERRORS.contains("device_flow_disabled"))
        assertTrue(DeviceFlowPollingEvidence.FATAL_ERRORS.contains("expired_token"))
        assertTrue(DeviceFlowPollingEvidence.FATAL_ERRORS.contains("access_denied"))
        assertEquals("urn:ietf:params:oauth:grant-type:device_code",
            DeviceFlowPollingEvidence.GRANT_TYPE_URN)
    }

    @Test
    fun `three broken polling variants all go red`() {
        val r = DeviceFlowPollingEvidence.evaluate()
        assertTrue(r.slowDownUndersteerRed)
        assertTrue(r.pendingBackoffRed)
        assertTrue(r.fatalContinuesRed)
    }

    @Test
    fun `startup line states the shipped loops were not rewritten`() {
        val line = DeviceFlowPollingEvidence.line()
        assertTrue(line.startsWith("{\"event\":\"device-flow-polling-evidence\""))
        assertTrue(line.contains("\"github_official_errors\":8"))
        assertTrue(line.contains("\"cloudflare_official_errors\":10"))
        assertTrue(line.contains("\"slow_down_permanent\":true"))
        assertTrue(line.contains("\"pending_keeps_interval\":true"))
        assertTrue(line.contains("\"accept_json_header_locked\":true"))
        assertTrue(line.contains("\"production_polling_rewritten\":false"))
        assertTrue(line.contains("\"label_mismatches\":0"))
        assertTrue(line.contains("jvm-official-error-vocabulary-and-interval-policy-no-live-connector"))
        assertTrue(line.length < 1050)
    }
}
