package com.openminis.app.mcp

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class McpSurfaceContractTest {

    @Test
    fun `there are 17 capabilities with 9 provided 2 partial and 6 absent`() {
        val (p, part, a) = McpSurfaceContract.counts()
        assertEquals(17, McpSurfaceContract.GAPS.size)
        assertEquals(9, p)
        assertEquals(2, part)
        assertEquals(6, a)
        assertEquals(17, p + part + a)
    }

    @Test
    fun `every gap has exactly one fact with evidence`() {
        val all = McpSurfaceContract.Gap.values().toList()
        assertEquals(all.size, McpSurfaceContract.GAPS.size)
        assertEquals(all.size, McpSurfaceContract.BY_GAP.size)
        assertEquals(all.toSet(), McpSurfaceContract.GAPS.map { it.gap }.toSet())
        for (f in McpSurfaceContract.GAPS) assertTrue("${f.gap}", f.evidence.isNotBlank())
    }

    @Test
    fun `every non provided capability names a residual and a mitigation`() {
        for (f in McpSurfaceContract.GAPS) {
            if (f.status != McpSurfaceContract.Status.PROVIDED) {
                assertTrue("${f.gap} residual", f.residual.isNotBlank())
                assertTrue("${f.gap} mitigation", f.mitigation.isNotBlank())
            }
        }
    }

    @Test
    fun `the nine pre existing capabilities are provided`() {
        for (g in listOf(
            McpSurfaceContract.Gap.PROTOCOL_ERA_NEGOTIATION,
            McpSurfaceContract.Gap.CAPABILITY_GATE,
            McpSurfaceContract.Gap.SAMPLING_DENY_DEFAULT,
            McpSurfaceContract.Gap.ELICITATION_SECRET_REFUSAL,
            McpSurfaceContract.Gap.TASKS_AND_RESOURCE_WATCHER,
            McpSurfaceContract.Gap.CROSS_SERVER_ISOLATION,
            McpSurfaceContract.Gap.DEFINITION_PINNING,
            McpSurfaceContract.Gap.OAUTH_AUTHORIZATION,
            McpSurfaceContract.Gap.GUEST_PROTOCOL_CI,
        )) {
            assertEquals("$g", McpSurfaceContract.Status.PROVIDED, McpSurfaceContract.status(g))
        }
    }

    @Test
    fun `the two improved but unfinished capabilities are partial`() {
        assertEquals(McpSurfaceContract.Status.PARTIAL,
            McpSurfaceContract.status(McpSurfaceContract.Gap.TOOL_NAME_NAMESPACE))
        assertEquals(McpSurfaceContract.Status.PARTIAL,
            McpSurfaceContract.status(McpSurfaceContract.Gap.ANNOTATION_TRUST))
    }

    @Test
    fun `the six kernel level gaps stay absent`() {
        for (g in listOf(
            McpSurfaceContract.Gap.FULL_DESCRIPTION_UI,
            McpSurfaceContract.Gap.TOOLS_LIST_CHANGED_REAPPROVAL,
            McpSurfaceContract.Gap.CROSS_SERVER_IFC,
            McpSurfaceContract.Gap.KERNEL_MCP_ISOLATION,
            McpSurfaceContract.Gap.BOARD08_RECEIPT_EXTERNAL_ANCHOR,
            McpSurfaceContract.Gap.USER_CONFIG_VERSION_PINNING,
        )) {
            assertEquals("$g", McpSurfaceContract.Status.ABSENT, McpSurfaceContract.status(g))
        }
        assertEquals(6, McpSurfaceContract.absent().size)
    }

    @Test
    fun `the oauth fact records resource on every token request`() {
        val f = McpSurfaceContract.BY_GAP.getValue(McpSurfaceContract.Gap.OAUTH_AUTHORIZATION)
        assertTrue(f.evidence.contains("RFC 9728"))
        assertTrue(f.evidence.contains("PKCE"))
        assertTrue(f.evidence.contains("initial code exchange"))
    }

    @Test
    fun `the definition pinning fact records the full untruncated definition`() {
        val f = McpSurfaceContract.BY_GAP.getValue(McpSurfaceContract.Gap.DEFINITION_PINNING)
        assertTrue(f.evidence.contains("FULL untruncated"))
        assertTrue(f.evidence.contains("DEFINITION_CHANGED"))
    }

    @Test
    fun `the name namespace fact cites the flat namespace CVE`() {
        val f = McpSurfaceContract.BY_GAP.getValue(McpSurfaceContract.Gap.TOOL_NAME_NAMESPACE)
        assertTrue(f.evidence.contains("CVE-2026-76097") || f.residual.contains("CVE-2026-76097"))
        assertTrue(f.residual.contains("cross-server precedence"))
    }

    @Test
    fun `the annotation fact says annotations remain unverified`() {
        val f = McpSurfaceContract.BY_GAP.getValue(McpSurfaceContract.Gap.ANNOTATION_TRUST)
        assertTrue(f.residual.contains("unsigned"))
        assertTrue(f.residual.contains("readOnlyHint"))
    }

    @Test
    fun `the version pinning fact is honest about 6 out of 6 unpinned`() {
        val f = McpSurfaceContract.BY_GAP.getValue(
            McpSurfaceContract.Gap.USER_CONFIG_VERSION_PINNING)
        assertTrue(f.evidence.contains("6 built-in"))
        assertTrue(f.mitigation.contains("does NOT invent"))
        assertEquals(0, McpSurfaceContract.PINNED_BUILTIN_PLUGINS)
        assertEquals(6, McpSurfaceContract.BUILTIN_PLUGINS)
    }

    @Test
    fun `required gates are derived from the missing capabilities`() {
        val gates = McpSurfaceContract.requiredGates()
        for (g in listOf(
            "protocol_negotiation", "capability_gate", "sampling_guard",
            "elicitation_guard", "definition_pinning", "oauth_resource_indicator",
            "isolation_policy", "guest_protocol_ci",
            "data_flow_guard", "external_content_boundary", "taint_ledger",
            "tool_name_policy", "collision_reporting", "bare_ref_ambiguity",
            "annotation_trust_policy", "unannotated_fail_closed",
            "full_description_ui_gap", "tools_list_changed_gap",
            "reapproval_on_pin_change", "kernel_isolation_gap",
            "audit_chain_gap", "real_device_validation_gap",
            "user_config_pinning_gap", "outbound_fetch_audit",
        )) {
            assertTrue("missing derived gate $g", gates.contains(g))
        }
        assertEquals(gates.size, gates.toSet().size)
    }

    @Test
    fun `the contract line is parseable NDJSON and never claims a boundary`() {
        val j = org.json.JSONObject(McpSurfaceContract.line("notion"))
        assertEquals("mcp-surface", j.getString("event"))
        assertEquals("board08-1", j.getString("policy_version"))
        assertEquals("notion", j.getString("server"))
        assertEquals(6, j.getInt("builtin_plugins"))
        assertEquals(0, j.getInt("pinned_builtin_plugins"))
        assertEquals(17, j.getInt("capabilities"))
        assertEquals(9, j.getInt("provided"))
        assertEquals(2, j.getInt("partial"))
        assertEquals(6, j.getInt("absent"))
        assertFalse(j.getBoolean("security_boundary"))
        assertTrue(j.getString("absent_names").contains("full_description_ui"))
        assertTrue(j.getInt("required_gates") > 0)
        assertFalse(j.toString().contains("\n"))
    }

    @Test
    fun `the line carries no description token or URL`() {
        val s = McpSurfaceContract.line()
        assertFalse(s.contains("https://"))
        assertFalse(s.contains("GITHUB_TOKEN"))
        assertFalse(s.contains("mcp__"))
        assertFalse(s.contains("example.com"))
    }

    @Test
    fun `status and absent agree with the table`() {
        for (f in McpSurfaceContract.GAPS) {
            assertEquals(f.gap.name, f.status, McpSurfaceContract.status(f.gap))
        }
        assertEquals(McpSurfaceContract.GAPS.filter {
            it.status == McpSurfaceContract.Status.ABSENT }.size,
            McpSurfaceContract.absent().size)
    }

    @Test
    fun `the surface line is wired at registration and refresh`() {
        val reg = ProductionSources.read("tools/McpToolRegistry.kt")
        assertTrue(reg.contains("surfaceAuditLine = McpSurfaceContract.line(server)"))
        assertTrue(reg.contains("nameAuditLine = McpToolNamePolicy.line("))
        assertTrue("board 03 pinning must survive",
            reg.contains("ToolDefinitionGuard.inspect(tool, raw)"))
        assertTrue("board 12 isolation must survive",
            reg.contains("McpIsolationPolicy.register(server)"))
        val vm = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(vm.contains("McpToolRegistry.surfaceAuditLine"))
    }

    @Test
    fun `the object stays pure JVM`() {
        val s = ProductionSources.read("mcp/McpSurfaceContract.kt")
        assertFalse(s.contains("import android."))
        assertFalse(s.contains("import org.json"))
        assertTrue(s.contains("enum class Status"))
        assertTrue(s.contains("fun requiredGates("))
        assertTrue(s.contains("security_boundary"))
    }

    @Test
    fun `the document keeps the original MCP sections and adds board 08`() {
        val doc = listOf(File("../docs/mcp.md"), File("docs/mcp.md")).firstOrNull { it.isFile }
            ?: return
        val s = doc.readText()
        for (marker in listOf(
            "# MCP client and capability negotiation", "## Two protocol eras",
            "2026-07-28", "server/discover", "## Capability declaration and the gate",
            "## Server → client requests", "## Cross-server isolation (board 12)",
            "## Verification", "## Known gaps", "mcp-protocol.yml",
            "## Tool name namespace, annotation trust and surface contract (board 08)",
            "CVE-2026-76097", "9 provided", "6 absent", "security_boundary: false",
            "6/6 unpinned", "tools/list_changed", "RFC 8707",
        )) {
            assertTrue("docs/mcp.md missing $marker", s.contains(marker))
        }
    }
}
