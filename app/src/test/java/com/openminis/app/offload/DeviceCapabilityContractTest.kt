package com.openminis.app.offload

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceCapabilityContractTest {

    @Test
    fun `there are 17 capabilities with 7 provided 2 partial and 8 absent`() {
        val (p, part, a) = DeviceCapabilityContract.counts()
        assertEquals(17, DeviceCapabilityContract.GAPS.size)
        assertEquals(7, p)
        assertEquals(2, part)
        assertEquals(8, a)
        assertEquals(DeviceCapabilityContract.GAPS.size, p + part + a)
    }

    @Test
    fun `every gap has exactly one fact with evidence`() {
        val all = DeviceCapabilityContract.Gap.values().toList()
        assertEquals(all.size, DeviceCapabilityContract.GAPS.size)
        assertEquals(all.size, DeviceCapabilityContract.BY_GAP.size)
        assertEquals(all.toSet(), DeviceCapabilityContract.GAPS.map { it.gap }.toSet())
        for (f in DeviceCapabilityContract.GAPS) assertTrue("${f.gap}", f.evidence.isNotBlank())
    }

    @Test
    fun `every non provided capability names a residual risk`() {
        for (f in DeviceCapabilityContract.GAPS) {
            if (f.status != DeviceCapabilityContract.Status.PROVIDED) {
                assertTrue("${f.gap} must name a residual", f.residual.isNotBlank())
            }
        }
    }

    @Test
    fun `the board 07 controls are provided`() {
        for (g in listOf(
            DeviceCapabilityContract.Gap.UNIFIED_DISPATCH_GATE,
            DeviceCapabilityContract.Gap.ACTION_LEVEL_CLASSIFICATION,
            DeviceCapabilityContract.Gap.INTENT_SCHEME_ALLOWLIST,
            DeviceCapabilityContract.Gap.TAINT_AWARE_DEVICE_GATE,
        )) {
            assertEquals("$g", DeviceCapabilityContract.Status.PROVIDED,
                DeviceCapabilityContract.status(g))
        }
    }

    @Test
    fun `the two partial capabilities are gate coverage and the HITL channel`() {
        assertEquals(DeviceCapabilityContract.Status.PARTIAL,
            DeviceCapabilityContract.status(DeviceCapabilityContract.Gap.OFFLOAD_GATE_COVERAGE))
        assertEquals(DeviceCapabilityContract.Status.PARTIAL,
            DeviceCapabilityContract.status(DeviceCapabilityContract.Gap.HITL_APPROVAL_CHANNEL))
    }

    @Test
    fun `the eight kernel level gaps stay absent`() {
        for (g in listOf(
            DeviceCapabilityContract.Gap.CLIPBOARD_SENSITIVE_FLAG,
            DeviceCapabilityContract.Gap.OVERLAY_TAPJACKING_PROTECTION,
            DeviceCapabilityContract.Gap.INTENT_EXPLICIT_COMPONENT,
            DeviceCapabilityContract.Gap.A11Y_KERNEL_ISOLATION,
            DeviceCapabilityContract.Gap.STRUCTURED_CONFIRMATION_PREVIEW,
            DeviceCapabilityContract.Gap.ACTION_LIMITS_AND_ROLLBACK,
            DeviceCapabilityContract.Gap.CROSS_SURFACE_IFC,
            DeviceCapabilityContract.Gap.DEVICE_RECEIPT_EXTERNAL_ANCHOR,
        )) {
            assertEquals("$g", DeviceCapabilityContract.Status.ABSENT,
                DeviceCapabilityContract.status(g))
        }
        assertEquals(8, DeviceCapabilityContract.absent().size)
    }

    @Test
    fun `the evidence records the repository wide zero occurrences`() {
        val clip = DeviceCapabilityContract.BY_GAP.getValue(
            DeviceCapabilityContract.Gap.CLIPBOARD_SENSITIVE_FLAG)
        assertTrue(clip.evidence.contains("EXTRA_IS_SENSITIVE"))
        val overlay = DeviceCapabilityContract.BY_GAP.getValue(
            DeviceCapabilityContract.Gap.OVERLAY_TAPJACKING_PROTECTION)
        assertTrue(overlay.evidence.contains("filterTouchesWhenObscured"))
        assertTrue(overlay.evidence.contains("FLAG_SECURE"))
        val intent = DeviceCapabilityContract.BY_GAP.getValue(
            DeviceCapabilityContract.Gap.INTENT_EXPLICIT_COMPONENT)
        assertTrue(intent.evidence.contains("IntentSanitizer"))
    }

    @Test
    fun `the a11y fact names the OTP and sandbox boundary`() {
        val f = DeviceCapabilityContract.BY_GAP.getValue(
            DeviceCapabilityContract.Gap.A11Y_KERNEL_ISOLATION)
        assertTrue(f.residual.contains("OTP"))
        assertTrue(f.residual.contains("sandbox"))
    }

    @Test
    fun `required gates are derived from the missing capabilities`() {
        val gates = DeviceCapabilityContract.requiredGates()
        for (g in listOf("manifest_permission_budget", "offload_permission_manager",
            "unified_dispatch_gate", "data_flow_guard", "external_content_boundary",
            "device_action_gate", "device_intent_policy", "taint_ledger",
            "fail_closed_confirm", "confirmation_ui_gap", "action_limits_gap",
            "overlay_gap", "audit_chain_gap", "real_device_validation_gap",
            "outbound_fetch_audit")) {
            assertTrue("missing derived gate $g", gates.contains(g))
        }
        assertEquals(gates.size, gates.toSet().size)
    }

    @Test
    fun `the line is parseable NDJSON and never claims a security boundary`() {
        val line = DeviceCapabilityContract.line()
        val j = org.json.JSONObject(line)
        assertEquals("device-capability", j.getString("event"))
        assertEquals("board07-1", j.getString("policy_version"))
        assertEquals(21, j.getInt("registered_commands"))
        assertEquals(21, j.getInt("classified_commands"))
        assertEquals(0, j.getInt("unmapped"))
        assertEquals(7, j.getInt("gated_handlers"))
        assertEquals(14, j.getInt("ungated_handlers"))
        assertEquals(17, j.getInt("capabilities"))
        assertEquals(8, j.getInt("absent"))
        assertFalse(j.getBoolean("security_boundary"))
        assertTrue(j.getString("absent_names").contains("a11y_kernel_isolation"))
        assertTrue(j.getInt("required_gates") > 0)
        assertFalse(line.contains("\n"))
    }

    @Test
    fun `the line carries no URL argv value or page body`() {
        val line = DeviceCapabilityContract.line()
        assertFalse(line.contains("https://"))
        assertFalse(line.contains("tel:"))
        assertFalse(line.contains("/data/user"))
        assertFalse(line.contains("example.com"))
    }

    @Test
    fun `status and absent agree with the table`() {
        for (f in DeviceCapabilityContract.GAPS) {
            assertEquals(f.gap.name, f.status, DeviceCapabilityContract.status(f.gap))
        }
        assertEquals(DeviceCapabilityContract.GAPS.filter {
            it.status == DeviceCapabilityContract.Status.ABSENT }.size,
            DeviceCapabilityContract.absent().size)
    }

    @Test
    fun `the HITL partial fact names the shell coordinator and the socket gap`() {
        val f = DeviceCapabilityContract.BY_GAP.getValue(
            DeviceCapabilityContract.Gap.HITL_APPROVAL_CHANNEL)
        assertTrue(f.evidence.contains("ApprovalCoordinator"))
        assertTrue(f.residual.contains("shell_execute"))
        assertTrue(f.mitigation.contains("fail-closed"))
    }

    @Test
    fun `the coverage fact records 7 of 21`() {
        val f = DeviceCapabilityContract.BY_GAP.getValue(
            DeviceCapabilityContract.Gap.OFFLOAD_GATE_COVERAGE)
        assertTrue(f.evidence.contains("7 of 21"))
        assertTrue(f.residual.contains("14 commands"))
    }

    @Test
    fun `the contract line is wired at the offload dispatcher`() {
        val s = ProductionSources.read("sandbox/NativeOffload.kt")
        assertTrue(s.contains("DeviceCapabilityContract.line()"))
        assertTrue("board 07 must not remove the peer uid check",
            s.contains("PeerCheck.allowed(peerUid"))
        assertTrue("the original 127 reply must survive",
            s.contains("native_offload: no handler for"))
    }

    @Test
    fun `the object stays pure JVM`() {
        val s = ProductionSources.read("offload/DeviceCapabilityContract.kt")
        assertFalse(s.contains("import android."))
        assertTrue(s.contains("enum class Status"))
        assertTrue(s.contains("fun requiredGates("))
        assertTrue(s.contains("security_boundary"))
    }

    @Test
    fun `the document keeps the original permission budget table`() {
        val doc = listOf(
            java.io.File("../docs/permissions.md"),
            java.io.File("docs/permissions.md"),
        ).firstOrNull { it.isFile } ?: return
        val s = doc.readText()
        assertTrue(s.contains("| permission | why | triggered by |"))
        assertTrue(s.contains("moe.shizuku.manager.permission.API_V23"))
        assertTrue(s.contains("MANAGE_EXTERNAL_STORAGE"))
        assertTrue(s.contains("## Rules"))
        assertTrue(s.contains("## Device action budget (board 07)"))
        assertTrue(s.contains("## Known gaps"))
        assertTrue(s.contains("EXTRA_IS_SENSITIVE"))
        assertTrue(s.contains("IntentSanitizer"))
        assertTrue(s.contains("security_boundary: false"))
    }
}
