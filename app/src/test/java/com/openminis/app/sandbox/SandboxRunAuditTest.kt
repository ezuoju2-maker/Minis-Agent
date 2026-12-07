package com.openminis.app.sandbox

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SandboxRunAuditTest {

    private fun facts(
        exit: Int = 0,
        stdout: StreamStats? = null,
        stderr: StreamStats? = null,
    ) = SandboxRunAudit.Facts(
        sessionId = "s1",
        strategy = SandboxRunAudit.FRESH,
        executable = SandboxRunAudit.executableOf("/usr/bin/python3 script.py"),
        exitCode = exit,
        durationMs = 42L,
        queuedMs = 7L,
        stdout = stdout,
        stderr = stderr,
        traceId = "4bf92f3577b34da6a3ce929d0e0e4736",
        spanId = "00f067aa0ba902b7",
    )

    @Test
    fun `executableOf keeps argv zero only`() {
        assertEquals("python3", SandboxRunAudit.executableOf("/usr/bin/python3 script.py --flag x"))
        assertEquals("git", SandboxRunAudit.executableOf("GIT_DIR=/x git status"))
        assertEquals("curl", SandboxRunAudit.executableOf("'curl' -s https://example.com"))
        assertEquals("sh", SandboxRunAudit.executableOf("   "))
        assertEquals("sh", SandboxRunAudit.executableOf("FOO=bar"))
        assertTrue(SandboxRunAudit.executableOf("a".repeat(300)).length <= 96)
    }

    @Test
    fun `the line is one parseable NDJSON record`() {
        val line = SandboxRunAudit.build(facts())
        assertFalse(line.contains("\n"))
        val o = JSONObject(line)
        assertEquals("sandbox_exec", o.getString("event"))
        assertEquals("python3", o.getString("executable"))
        assertEquals("fresh_process", o.getString("strategy"))
        assertEquals("success", o.getString("termination"))
        assertEquals(42L, o.getLong("duration_ms"))
        assertEquals(7L, o.getLong("queued_ms"))
        assertEquals("4bf92f3577b34da6a3ce929d0e0e4736", o.getString("trace_id"))
        assertEquals("s1", o.getString("session_id"))
        assertTrue(o.isNull("stdout"))
    }

    @Test
    fun `termination comes from the shared vocabulary`() {
        assertEquals("timeout", JSONObject(SandboxRunAudit.build(facts(exit = 124))).getString("termination"))
        val cancelled = facts(exit = 130).copy(cancelled = true)
        assertTrue(JSONObject(SandboxRunAudit.build(cancelled)).getBoolean("supervisor_initiated"))
        val rejected = facts(exit = 124).copy(startRejected = true)
        assertEquals("start_rejected", JSONObject(SandboxRunAudit.build(rejected)).getString("termination"))
        val limited = facts(exit = 125).copy(outputLimitHit = true)
        assertEquals("output_limit", JSONObject(SandboxRunAudit.build(limited)).getString("termination"))
    }

    @Test
    fun `stream stats are nested and truncation is visible`() {
        val stats = StreamStats(totalBytes = 900L, keptBytes = 512, truncated = true, capBytes = 512)
        val o = JSONObject(SandboxRunAudit.build(facts(stdout = stats, stderr = stats)))
        assertEquals(388L, o.getJSONObject("stdout").getLong("dropped_bytes"))
        assertTrue(o.getJSONObject("stderr").getBoolean("truncated"))
        val flagged = facts(stdout = stats).copy(outputLimitHit = true)
        assertEquals("output_limit", JSONObject(SandboxRunAudit.build(flagged)).getString("termination"))
    }

    @Test
    fun `secrets in argv zero never reach the line`() {
        val dirty = facts().copy(executable = "sk-abcdefghijklmnopqrstuvwxyz\n\"quoted\"")
        val line = SandboxRunAudit.build(dirty)
        assertFalse(line.contains("sk-abcdefghijklmnopqrstuvwxyz"))
        assertFalse(line.contains("\n"))
        JSONObject(line) // still parses
    }

    @Test
    fun `ok is only a clean exit`() {
        assertTrue(facts().ok)
        assertFalse(facts(exit = 1).ok)
        assertFalse(facts(exit = 0).copy(timedOut = true).ok)
        assertFalse(facts(exit = 0).copy(cancelled = true).ok)
        assertFalse(facts(exit = 0).copy(startRejected = true).ok)
    }

    @Test
    fun `emit records a SANDBOX event and returns the full line`() {
        val before = com.openminis.app.observability.TraceLog.shared.size
        val line = SandboxRunAudit.emit(facts())
        assertEquals("sandbox_exec", JSONObject(line).getString("event"))
        assertEquals(before + 1, com.openminis.app.observability.TraceLog.shared.size)
        val last = com.openminis.app.observability.TraceLog.shared.since(
            com.openminis.app.observability.TraceLog.shared.lastSeq - 1,
        ).lastOrNull()
        assertEquals("sandbox", last?.kind)
        assertEquals("success", last?.summary)
        assertTrue(last?.ok == true)
    }
}
