package com.openminis.app.sandbox

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SandboxAuditLineTest {

    private fun line(
        termination: Termination = ShellTermination.classify(0),
        stdout: StreamStats? = null,
        stderr: StreamStats? = null,
    ): String = SandboxAuditLine.build(
        executable = "/usr/bin/python3",
        strategy = "fresh_process",
        termination = termination,
        durationMs = 42L,
        traceId = "4bf92f3577b34da6a3ce929d0e0e4736",
        spanId = "00f067aa0ba902b7",
        sessionId = "s1",
        queuedMs = 7L,
        stdout = stdout,
        stderr = stderr,
        seccompFallback = false,
    )

    @Test
    fun `one parseable single line NDJSON record`() {
        val s = line()
        assertFalse(s.contains("\n"))
        assertTrue(s.startsWith("{") && s.endsWith("}"))
        val o = JSONObject(s)
        assertEquals("sandbox_exec", o.getString("event"))
        assertEquals("/usr/bin/python3", o.getString("executable"))
        assertEquals("fresh_process", o.getString("strategy"))
        assertEquals("proot", o.getString("backend"))
        assertEquals(42L, o.getLong("duration_ms"))
        assertEquals(7L, o.getLong("queued_ms"))
    }

    @Test
    fun `termination fields carry the supervisor distinction`() {
        val o = JSONObject(line(ShellTermination.classify(124)))
        assertEquals("timeout", o.getString("termination"))
        assertTrue(o.getBoolean("supervisor_initiated"))
        assertEquals(124, o.getInt("exit_code"))
        val ok = JSONObject(line())
        assertEquals("success", ok.getString("termination"))
        assertFalse(ok.getBoolean("supervisor_initiated"))
    }

    @Test
    fun `stream stats are nested with explicit truncation`() {
        val stats = StreamStats(totalBytes = 900L, keptBytes = 512, truncated = true, capBytes = 512)
        val o = JSONObject(line(stdout = stats))
        val s = o.getJSONObject("stdout")
        assertEquals(900L, s.getLong("total_bytes"))
        assertEquals(512L, s.getLong("kept_bytes"))
        assertEquals(388L, s.getLong("dropped_bytes"))
        assertTrue(s.getBoolean("truncated"))
        assertTrue(o.isNull("stderr"))
    }

    @Test
    fun `optional correlation fields can be null`() {
        val s = SandboxAuditLine.build(
            executable = "sh",
            strategy = "warm_shell",
            termination = ShellTermination.classify(null),
            durationMs = 0L,
        )
        val o = JSONObject(s)
        assertTrue(o.isNull("trace_id"))
        assertTrue(o.isNull("span_id"))
        assertTrue(o.isNull("session_id"))
        assertTrue(o.isNull("exit_code"))
        assertTrue(o.isNull("signal"))
        assertEquals("unknown", o.getString("termination"))
    }

    @Test
    fun `free text fields cannot break the line or leak a token`() {
        val s = SandboxAuditLine.build(
            executable = "run --token sk-abcdefghijklmnopqrstuvwxyz\nsecond line \"quoted\"",
            strategy = "fresh\"process",
            termination = ShellTermination.classify(1),
            durationMs = 1L,
        )
        assertFalse(s.contains("\n"))
        val o = JSONObject(s) // must still parse
        assertFalse(o.getString("executable").contains("sk-abcdefghijklmnopqrstuvwxyz"))
        assertEquals("fresh\"process", o.getString("strategy"))
    }

    @Test
    fun `no command text argument exists in the builder`() {
        // The API deliberately has no parameter for the command string, argv,
        // environment values or output content. This test pins the shape.
        val src = com.openminis.app.ProductionSources.read("sandbox/SandboxAuditLine.kt")
        assertTrue(src.contains("fun build("))
        assertTrue(src.contains("executable: String"))
        assertTrue(src.contains("TraceRedaction.safeText"))
        assertFalse(src.contains("command: String"))
        assertFalse(src.contains("arguments:"))
    }

    @Test
    fun `seccomp fallback and signal are recorded`() {
        val s = SandboxAuditLine.build(
            executable = "apk",
            strategy = "fresh_process",
            termination = ShellTermination.classify(139),
            durationMs = 40L,
            seccompFallback = true,
        )
        val o = JSONObject(s)
        assertEquals("seccomp_crash", o.getString("termination"))
        assertEquals("SIGSEGV", o.getString("signal"))
        assertTrue(o.getBoolean("seccomp_fallback"))
    }
}
