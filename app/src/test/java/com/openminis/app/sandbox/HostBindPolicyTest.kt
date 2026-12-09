package com.openminis.app.sandbox

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HostBindPolicyTest {

    @Before fun reset() = HostBindPolicy.reset()

    private fun allow(
        guest: String = "/var/minis/mounts/photos",
        host: String = "/tmp/minis-files/sd/photos",
        canonical: String? = null,
    ) = HostBindPolicy.evaluate(guest, host, canonical)

    @Test
    fun `a normal user folder is allowed`() {
        val v = allow()
        assertEquals(HostBindPolicy.Action.ALLOW, v.action)
        assertEquals("allow-external-mount", v.rule)
        assertTrue(v.allowed)
    }

    @Test
    fun `a guest path outside the mounts prefix is refused`() {
        for (g in listOf("/var/minis/workspace", "/root", "/tmp", "/proc", "/var/minis/shared/x")) {
            assertEquals(HostBindPolicy.Action.DENY, allow(guest = g).action)
            assertEquals("guest-path-outside-mounts", allow(guest = g).rule)
        }
    }

    @Test
    fun `the bare prefix without a name is refused`() {
        assertEquals(HostBindPolicy.Action.DENY, allow(guest = "/var/minis/mounts/").action)
    }

    @Test
    fun `guest traversal and control characters are refused`() {
        for (g in listOf("/var/minis/mounts/../etc", "/var/minis/mounts/a\\b", "/var/minis/mounts/a\u0000b")) {
            assertEquals("guest-path-traversal", allow(guest = g).rule)
        }
    }

    @Test
    fun `a non absolute or empty host path is refused`() {
        assertEquals("host-path-not-absolute", allow(host = "relative/photos").rule)
        assertEquals("host-path-not-absolute", allow(host = "").rule)
    }

    @Test
    fun `a host path with a parent segment is refused`() {
        assertEquals("host-path-traversal", allow(host = "/tmp/minis-files/../etc").rule)
        assertEquals("host-path-traversal", allow(host = "/tmp/a\u0000b").rule)
    }

    @Test
    fun `every denied host root is refused`() {
        for (root in listOf(
            "/proc", "/proc/self", "/sys/class", "/dev", "/dev/socket/zygote",
            "/data/data/com.x", "/data/user/0/com.x/files", "/etc/passwd",
            "/system/bin", "/vendor/lib", "/var/run/docker.sock", "/run/x",
            "/sdcard/Android/data/x", "/var/minis/workspace",
        )) {
            assertEquals("$root must be refused", HostBindPolicy.Action.DENY, allow(host = root).action)
            assertEquals("$root rule", "host-root-denied", allow(host = root).rule)
        }
    }

    @Test
    fun `a canonical target inside a denied root is refused even when the literal path is safe`() {
        // The symlink case: the string the user selected looks harmless, but
        // canonicalPath resolves it into a protected host root.
        val v = allow(host = "/tmp/minis-files/sd/photos", canonical = "/data/user/0/com.x/files")
        assertEquals("host-root-denied", v.rule)
        assertFalse(v.allowed)
    }

    @Test
    fun `credential markers are refused`() {
        for (h in listOf(
            "/tmp/u/.ssh", "/tmp/u/id_rsa", "/tmp/u/.gnupg", "/tmp/u/.aws",
            "/tmp/u/credentials.json", "/tmp/u/.minis", "/tmp/u/keystore.jks",
        )) {
            assertEquals("$h must be refused", "credential-dir-denied", allow(host = h).rule)
        }
    }

    @Test
    fun `the three system channels are acknowledged risks not silent allows`() {
        val list = HostBindPolicy.acknowledgeSystemChannels()
        assertEquals(3, list.size)
        assertEquals(setOf("/proc", "/sys", "/dev"), list.map { it.guestPath }.toSet())
        for (v in list) {
            assertEquals(HostBindPolicy.Action.ACKNOWLEDGED_RISK, v.action)
            assertEquals("acknowledged-system-channel", v.rule)
            assertTrue(v.allowed)
            assertTrue(v.reason.isNotBlank())
            assertTrue(v.channel != null)
        }
    }

    @Test
    fun `the dev channel names the AF_UNIX gap explicitly`() {
        val dev = HostBindPolicy.Channel.DEV
        assertTrue(dev.residual.contains("AF_UNIX"))
        assertTrue(dev.residual.contains("/dev/socket"))
        assertTrue(dev.mitigation.contains("WebUrlPolicy"))
    }

    @Test
    fun `the proc channel names the procfs escapes`() {
        val proc = HostBindPolicy.Channel.PROC
        assertTrue(proc.residual.contains("/proc/self/exe"))
        assertTrue(proc.residual.contains("/proc/*/fd"))
    }

    @Test
    fun `a decision line is parseable NDJSON and never contains a host path`() {
        HostBindPolicy.reset()
        val v = allow(host = "/data/user/0/com.x/files")
        val line = HostBindPolicy.line(v)
        val json = org.json.JSONObject(line)
        assertEquals("host-bind", json.getString("event"))
        assertEquals("deny", json.getString("action"))
        assertEquals("host-root-denied", json.getString("rule"))
        assertEquals(HostBindPolicy.POLICY_VERSION, json.getString("policy_version"))
        assertFalse("the line must not leak the host path", line.contains("/data/user"))
        assertFalse(line.contains("\n"))
    }

    @Test
    fun `the decision sequence increases`() {
        HostBindPolicy.reset()
        assertEquals(1L, org.json.JSONObject(HostBindPolicy.line(allow())).getLong("seq"))
        assertEquals(2L, org.json.JSONObject(HostBindPolicy.line(allow())).getLong("seq"))
    }

    @Test
    fun `the system channel summary is parseable and names the AF_UNIX gap`() {
        val json = org.json.JSONObject(HostBindPolicy.systemChannelsLine())
        assertEquals("host-bind", json.getString("event"))
        assertEquals(3, json.getInt("count"))
        assertEquals("/proc,/sys,/dev", json.getString("channels"))
        assertTrue(json.getString("af_unix_gap").contains("AF_UNIX"))
    }

    @Test
    fun `reset restarts the sequence`() {
        HostBindPolicy.line(allow())
        HostBindPolicy.reset()
        assertEquals(1L, org.json.JSONObject(HostBindPolicy.line(allow())).getLong("seq"))
    }

    @Test
    fun `the policy is wired into the host side of both bind builders`() {
        val mounts = ProductionSources.read("sandbox/SessionMounts.kt")
        assertTrue(mounts.contains("HostBindPolicy.evaluate("))
        assertTrue(mounts.contains("HostBindPolicy.line(verdict)"))
        assertTrue(mounts.contains("if (!verdict.allowed)"))
        val kernel = ProductionSources.read("sandbox/PRootKernel.kt")
        assertTrue(kernel.contains("HostBindPolicy.systemChannelsLine()"))
        assertTrue(kernel.contains("cmd.add(\"/proc\")"))
    }

    @Test
    fun `the policy stays a pure JVM object`() {
        val s = ProductionSources.read("sandbox/HostBindPolicy.kt")
        assertFalse(s.contains("import android"))
        assertTrue(s.contains("DENIED_ROOTS"))
        assertTrue(s.contains("DENIED_MARKERS"))
        assertTrue(s.contains("fun acknowledgeSystemChannels("))
    }
}
