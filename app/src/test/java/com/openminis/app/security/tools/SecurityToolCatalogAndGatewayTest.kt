package com.openminis.app.security.tools

import com.openminis.app.ProductionSources
import com.openminis.app.security.tools.SecurityToolCatalog.Backend
import com.openminis.app.security.tools.SecurityToolCatalog.Domain
import com.openminis.app.security.tools.SecurityToolGateway.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityToolCatalogAndGatewayTest {

    private val C = SecurityToolCatalog
    private val G = SecurityToolGateway
    private val D = SecurityToolDefinitions

    // ---- inventory ----------------------------------------------------------

    @Test fun `48 tools across 16 domains`() {
        assertEquals(48, C.ALL.size)
        assertEquals(16, C.domains().size)
        assertEquals(16, Domain.values().size)
        assertEquals(C.DOMAIN_COUNT, C.domains().size)
        assertEquals(C.TOOL_COUNT, C.ALL.size)
    }

    @Test fun `three backends are 25 15 8`() {
        assertEquals(25, C.byBackend(Backend.ON_DEVICE).size)
        assertEquals(15, C.byBackend(Backend.SANDBOX).size)
        assertEquals(8, C.byBackend(Backend.EXTERNAL).size)
        assertEquals(C.ON_DEVICE_COUNT, 25)
        assertEquals(C.SANDBOX_COUNT, 15)
        assertEquals(C.EXTERNAL_COUNT, 8)
    }

    @Test fun `thirteen authorized-only engines`() {
        assertEquals(13, C.authorizedOnly().size)
        assertEquals(C.AUTHORIZED_ONLY_COUNT, 13)
        for (t in C.authorizedOnly()) {
            assertTrue(t.name, t.tier == SecurityToolCatalog.Tier.REFUSE)
            assertFalse(t.name, t.backend == Backend.ON_DEVICE)
        }
    }

    @Test fun `no ON_DEVICE tool needs authorisation`() {
        for (t in C.byBackend(Backend.ON_DEVICE)) {
            assertFalse(t.name, t.authorizedOnly)
            assertTrue(t.name, t.offline)
            assertEquals(t.name, SecurityToolCatalog.Tier.AUTO, t.tier)
        }
    }

    @Test fun `every domain has at least one tool and one agent entry`() {
        for (d in Domain.values()) {
            assertTrue(d.name, C.byDomain(d).isNotEmpty())
            assertTrue(d.name, C.AGENT_TOOLS.contains(C.agentToolFor(d)))
        }
    }

    @Test fun `eighteen published names are unique and match definitions`() {
        assertEquals(18, C.AGENT_TOOLS.size)
        assertEquals(18, C.AGENT_TOOLS.toSet().size)
        assertEquals(C.AGENT_TOOL_COUNT, 18)
        assertEquals(C.AGENT_TOOLS, D.NAMES)
        assertTrue(D.consistent())
    }

    @Test fun `eighteen real AgentToolDefinitions`() {
        assertEquals(18, D.all().size)
        assertEquals(18, D.names().size)
        for (def in D.all()) {
            assertTrue(def.name, def.parameters.containsKey("tool_title"))
            assertTrue(def.name, def.required.contains("tool_title"))
            assertTrue(def.name, def.propertyOrdering!!.first() == "tool_title")
        }
    }

    @Test fun `offensive run definition has the six required parameters`() {
        val def = D.all().single { it.name == "sec_offensive_run" }
        assertEquals(6, def.required.size)
        for (p in listOf("engine", "target", "scope", "authorization", "allowlist")) {
            assertTrue(p, def.parameters.containsKey(p))
        }
    }

    @Test fun `tool lookup`() {
        assertTrue(C.tool("nmap")!!.authorizedOnly)
        assertFalse(C.tool("sec_cvss31")!!.authorizedOnly)
        assertEquals(Backend.EXTERNAL, C.tool("nuclei")!!.backend)
        assertEquals(null, C.tool("does-not-exist"))
    }

    @Test fun `offsec install command is pinned`() {
        assertEquals("minis-sandbox install offsec offsec-py", C.OFFSEC_INSTALL_COMMAND)
        assertEquals("minis-sandbox status", C.OFFSEC_CHECK_COMMAND)
        assertEquals(12, C.OFFSEC_APT_COUNT)
        assertEquals(3, C.OFFSEC_PIP_COUNT)
    }

    @Test fun `catalog audit is parseable NDJSON`() {
        val j = org.json.JSONObject(C.audit())
        assertEquals(16, j.getInt("domains"))
        assertEquals(48, j.getInt("tools"))
        assertEquals(25, j.getInt("on_device"))
        assertEquals(15, j.getInt("sandbox"))
        assertEquals(8, j.getInt("external"))
        assertEquals(13, j.getInt("authorized_only"))
        assertEquals(18, j.getInt("agent_tools"))
        assertEquals("board24-1", j.getString("policy_version"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    // ---- gateway: fail-closed ----------------------------------------------

    @Test fun `denied sample has no authorisation token`() {
        val d = G.deniedSample()
        assertEquals(Outcome.DENIED_MISSING_AUTHORIZATION, d.outcome)
        assertFalse(d.line.contains("example.com"))
    }

    @Test fun `allowed sample passes all three gates`() {
        val d = G.allowedSample()
        assertEquals(Outcome.ALLOWED, d.outcome)
        assertEquals(Backend.SANDBOX, d.backend)
        assertTrue(d.command.contains("minis-sandbox install offsec"))
    }

    @Test fun `external sample fails closed with NEEDS_BACKEND`() {
        val d = G.externalSample()
        assertEquals(Outcome.NEEDS_BACKEND, d.outcome)
        assertEquals(Backend.EXTERNAL, d.backend)
        assertTrue(d.reason.contains("provisioned"))
    }

    @Test fun `blank token is denied`() {
        assertEquals(Outcome.DENIED_MISSING_AUTHORIZATION,
            G.offensiveRun("nmap", "lab.internal", "scope", "",
                setOf("lab.internal")).outcome)
    }

    @Test fun `wrong token prefix is denied`() {
        assertEquals(Outcome.DENIED_BAD_AUTHORIZATION,
            G.offensiveRun("nmap", "lab.internal", "scope", "TOKEN-x",
                setOf("lab.internal")).outcome)
    }

    @Test fun `empty allowlist allows no target`() {
        assertEquals(Outcome.DENIED_TARGET_NOT_ALLOWED,
            G.offensiveRun("nmap", "lab.internal", "scope", "AUTH-x",
                emptySet()).outcome)
    }

    @Test fun `target outside the allowlist is denied`() {
        assertEquals(Outcome.DENIED_TARGET_NOT_ALLOWED,
            G.offensiveRun("nmap", "example.com", "scope", "AUTH-x",
                setOf("lab.internal")).outcome)
    }

    @Test fun `blank scope is denied`() {
        assertEquals(Outcome.DENIED_MISSING_SCOPE,
            G.offensiveRun("nmap", "lab.internal", "", "AUTH-x",
                setOf("lab.internal")).outcome)
    }

    @Test fun `unknown engine is denied`() {
        assertEquals(Outcome.DENIED_UNKNOWN_ENGINE,
            G.offensiveRun("not-a-tool", "lab.internal", "scope", "AUTH-x",
                setOf("lab.internal")).outcome)
    }

    @Test fun `every decision line is redacted NDJSON`() {
        val j = org.json.JSONObject(G.deniedSample().line)
        assertEquals("security-gateway", j.getString("event"))
        assertEquals("board24-1", j.getString("policy_version"))
        assertEquals("denied_missing_authorization", j.getString("outcome"))
        assertFalse(j.getBoolean("target_logged"))
        assertFalse(j.getBoolean("token_logged"))
        assertFalse(j.getBoolean("payload_logged"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("AUTH-"))
    }

    @Test fun `six deny reasons are declared`() {
        assertEquals(6, G.DENY_REASONS)
        assertEquals(9, Outcome.values().size)
    }

    // ---- dispatch -----------------------------------------------------------

    @Test fun `offline domain dispatch reaches the real engine`() {
        val s = G.dispatch("sec_vuln", "cvss31",
            "CVSS:3.1/AV:N/AC:L/PR:N/UI:N/S:U/C:H/I:H/A:H")
        assertTrue(s.contains("\"score\":98"))
        assertTrue(s.contains("\"agent_tool\":\"sec_vuln\""))
        assertTrue(s.contains("\"backend\":\"on_device\""))
    }

    @Test fun `offline dispatch never echoes the payload`() {
        val secret = "sk-ant-abcdefghijklmnop0123456789"
        val s = G.dispatch("sec_appsec", "secret_scan", secret)
        assertFalse(s.contains(secret))
        assertTrue(s.contains("\"value_logged\":false"))
    }

    @Test fun `catalog dispatch returns the inventory counts`() {
        val s = G.dispatch("sec_catalog", "", "")
        assertTrue(s.contains("\"tools\":48"))
        assertTrue(s.contains("\"on_device\":25"))
        assertTrue(s.contains("minis-sandbox install offsec"))
    }

    @Test fun `unknown agent tool fails closed`() {
        assertTrue(G.dispatch("sec_nope", "", "").contains("unknown-agent-tool"))
    }

    @Test fun `oversize payload is bounded`() {
        assertTrue(G.dispatch("sec_recon", "ioc_extract",
            "x".repeat(G.MAX_PAYLOAD_CHARS + 1)).contains("payload_too_large"))
    }

    @Test fun `offensive run is not reachable through plain dispatch`() {
        assertTrue(G.dispatch("sec_offensive_run", "", "")
            .contains("use-offensiveRun-instead-of-dispatch"))
    }

    @Test fun `engine sample is the real 9p8 vector`() {
        val r = G.engineSample()
        assertEquals(98, r.score)
        assertTrue(r.families.contains("critical"))
    }

    @Test fun `gateway audit pins the matrix`() {
        val j = org.json.JSONObject(G.audit())
        assertEquals(18, j.getInt("agent_tools"))
        assertEquals(48, j.getInt("inventory_tools"))
        assertEquals(13, j.getInt("authorized_only"))
        assertEquals(6, j.getInt("deny_reasons"))
        assertEquals("AUTH-", j.getString("auth_prefix"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    // ---- source wiring ------------------------------------------------------

    @Test fun `the four registration edits are on source`() {
        val tc = ProductionSources.read("tools/ToolCatalog.kt")
        val at = ProductionSources.read("tools/AgentTools.kt")
        val pol = ProductionSources.read("tools/ToolCallPolicy.kt")
        val vm = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(tc.contains("Category.SECURITY") || tc.contains("SECURITY,"))
        assertTrue(tc.contains("Entry(\"sec_catalog\""))
        assertTrue(at.contains("SecurityToolDefinitions.all()"))
        assertTrue(pol.contains("fun securityAudit()"))
        assertTrue(pol.contains("runtime-authorisation-gate"))
        assertTrue(vm.contains("SecurityToolCatalog.AGENT_TOOLS"))
        assertTrue(vm.contains("SecurityToolGateway"))
        assertTrue(vm.contains("SecuritySurfaceContract.line("))
    }

    @Test fun `sandbox catalogue still excludes offsec from standard`() {
        val s = java.io.File("app/src/main/assets/default_mount/usr/local/bin/minis-sandbox")
            .takeIf { it.isFile }
            ?: java.io.File("../app/src/main/assets/default_mount/usr/local/bin/minis-sandbox")
        if (!s.isFile()) return
        val t = s.readText()
        assertTrue(t.contains("apt|offsec|安全测试（授权靶场）"))
        assertTrue(t.contains("pip|offsec-py|"))
        assertTrue(t.contains("grep -v '^offsec'"))
        for (p in listOf("nmap", "sqlmap", "nikto", "hydra", "john", "hashcat",
            "gobuster", "ffuf", "whatweb", "proxychains4", "netcat-openbsd", "dnsutils")) {
            assertTrue(p, t.contains(p))
        }
    }

    @Test fun `all three security tools objects stay pure JVM`() {
        for (f in listOf("security/tools/SecurityToolCatalog.kt",
            "security/tools/SecurityToolGateway.kt",
            "security/tools/SecurityToolDefinitions.kt")) {
            val s = ProductionSources.read(f)
            assertFalse("$f android", s.contains("import android."))
            assertFalse("$f org.json", s.contains("import org.json"))
            assertTrue("$f version", s.contains("board24-1"))
        }
    }
}
