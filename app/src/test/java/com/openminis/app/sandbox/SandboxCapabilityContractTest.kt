package com.openminis.app.sandbox

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SandboxCapabilityContractTest {

    @Test
    fun `every declared capability has exactly one fact`() {
        val all = SandboxCapabilityContract.Capability.values().toList()
        assertEquals(all.size, SandboxCapabilityContract.FACTS.size)
        assertEquals(all.toSet(), SandboxCapabilityContract.FACTS.map { it.capability }.toSet())
        assertEquals(all.size, SandboxCapabilityContract.BY_CAPABILITY.size)
    }

    @Test
    fun `every fact carries evidence`() {
        for (f in SandboxCapabilityContract.FACTS) {
            assertTrue("${f.capability} needs evidence", f.evidence.isNotBlank())
        }
    }

    @Test
    fun `every absent and partial fact names its residual risk`() {
        for (f in SandboxCapabilityContract.FACTS) {
            if (f.status != SandboxCapabilityContract.Status.PROVIDED) {
                assertTrue("${f.capability} must name a residual", f.residual.isNotBlank())
            }
        }
    }

    @Test
    fun `the counts compose to the whole table`() {
        val (p, part, a) = SandboxCapabilityContract.counts()
        assertEquals(SandboxCapabilityContract.FACTS.size, p + part + a)
        assertTrue(a > 0)
        assertTrue(p > 0)
    }

    @Test
    fun `no kernel isolation primitive is claimed as provided`() {
        for (c in listOf(
            SandboxCapabilityContract.Capability.READONLY_ROOTFS,
            SandboxCapabilityContract.Capability.NET_NAMESPACE,
            SandboxCapabilityContract.Capability.PID_NAMESPACE,
            SandboxCapabilityContract.Capability.DETACHED_CONTAINMENT,
            SandboxCapabilityContract.Capability.RLIMIT_CGROUP,
            SandboxCapabilityContract.Capability.HOST_BIND_SECRECY,
            SandboxCapabilityContract.Capability.AF_UNIX_EGRESS_CONTROL,
        )) {
            assertEquals("$c must be ABSENT", SandboxCapabilityContract.Status.ABSENT,
                SandboxCapabilityContract.status(c))
        }
    }

    @Test
    fun `supervisor enforced guarantees are provided`() {
        for (c in listOf(
            SandboxCapabilityContract.Capability.PATH_TRANSLATION,
            SandboxCapabilityContract.Capability.DEADLINE,
            SandboxCapabilityContract.Capability.AUDIT_LINE,
            SandboxCapabilityContract.Capability.HOST_BIND_GOVERNANCE,
        )) {
            assertEquals("$c", SandboxCapabilityContract.Status.PROVIDED,
                SandboxCapabilityContract.status(c))
        }
    }

    @Test
    fun `bounded guarantees are honestly partial`() {
        for (c in listOf(
            SandboxCapabilityContract.Capability.OUTPUT_BOUND,
            SandboxCapabilityContract.Capability.PROCESS_GROUP_KILL,
            SandboxCapabilityContract.Capability.SECCOMP_FILTER,
        )) {
            assertEquals("$c", SandboxCapabilityContract.Status.PARTIAL,
                SandboxCapabilityContract.status(c))
        }
    }

    @Test
    fun `the absent set is the honest answer to is this a security boundary`() {
        val absent = SandboxCapabilityContract.absent()
        assertTrue(absent.contains(SandboxCapabilityContract.Capability.NET_NAMESPACE))
        assertTrue(absent.contains(SandboxCapabilityContract.Capability.PID_NAMESPACE))
        assertTrue(absent.contains(SandboxCapabilityContract.Capability.RLIMIT_CGROUP))
        assertEquals(7, absent.size)
    }

    @Test
    fun `required gates are derived from the missing capabilities`() {
        val gates = SandboxCapabilityContract.requiredGates()
        for (g in listOf(
            "path_access_policy", "command_risk_policy", "web_url_policy", "data_flow_guard",
            "process_group_deadline", "global_shell_throttle", "bounded_output_accumulator",
            "host_bind_policy", "af_unix_documented_gap",
        )) {
            assertTrue("missing derived gate $g", gates.contains(g))
        }
        assertEquals(gates.size, gates.toSet().size)
    }

    @Test
    fun `a seccomp fallback adds its own declared gate`() {
        val clean = SandboxCapabilityContract.requiredGates(false)
        val fallback = SandboxCapabilityContract.requiredGates(true)
        assertFalse(clean.contains("seccomp_fallback_declared"))
        assertTrue(fallback.contains("seccomp_fallback_declared"))
        assertEquals(clean.size + 1, fallback.size)
    }

    @Test
    fun `the line is parseable NDJSON and never claims a security boundary`() {
        val line = SandboxCapabilityContract.line("fresh_process", false, "abc123")
        val json = org.json.JSONObject(line)
        assertEquals("sandbox-capability", json.getString("event"))
        assertEquals(SandboxCapabilityContract.POLICY_VERSION, json.getString("policy_version"))
        assertEquals("proot-ptrace", json.getString("backend"))
        assertEquals("fresh_process", json.getString("strategy"))
        assertEquals("abc123", json.getString("trace_id"))
        assertFalse(json.getBoolean("security_boundary"))
        assertTrue(json.getInt("absent") > 0)
        assertTrue(json.getInt("required_gates") > 0)
        assertTrue(json.getString("absent_names").contains("net_namespace"))
        assertFalse(line.contains("\n"))
    }

    @Test
    fun `the line carries no command text or host path`() {
        val line = SandboxCapabilityContract.line()
        assertFalse(line.contains("/data/user"))
        assertFalse(line.contains("rm -rf"))
        assertFalse(line.contains("sk-"))
    }

    @Test
    fun `seccomp fallback is visible in the line`() {
        val json = org.json.JSONObject(SandboxCapabilityContract.line(seccompFallback = true))
        assertTrue(json.getBoolean("seccomp_fallback"))
        assertTrue(json.getString("gates").contains("seccomp_fallback_declared"))
    }

    @Test
    fun `a null trace id stays an empty correlation pointer`() {
        val json = org.json.JSONObject(SandboxCapabilityContract.line(traceId = null))
        assertEquals("", json.getString("trace_id"))
    }

    @Test
    fun `the capability record is emitted on every execution path`() {
        val s = ProductionSources.read("sandbox/ExecutionCoordinator.kt")
        assertTrue(s.contains("SandboxCapabilityContract.line("))
        assertTrue(s.contains("SandboxCapabilityContract.TAG"))
        assertTrue(s.contains("seccompFallback = seccompFallback"))
        assertTrue(s.contains("SandboxRunAudit.TAG"))
        assertTrue("board 13 wiring contract survives",
            s.contains("SandboxBudgetClock.forTimeout("))
    }

    @Test
    fun `the contract stays a pure JVM object`() {
        val s = ProductionSources.read("sandbox/SandboxCapabilityContract.kt")
        assertFalse(s.contains("import android"))
        assertTrue(s.contains("enum class Status"))
        assertTrue(s.contains("fun requiredGates("))
        assertTrue(s.contains("security_boundary"))
        assertTrue(s.contains("false"))
    }
}
