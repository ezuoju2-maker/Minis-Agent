package com.openminis.app.data.context

import com.openminis.app.data.model.AgentToolDefinition
import com.openminis.app.data.model.AgentToolParam
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrefixStabilityTest {

    private fun tool(name: String, vararg params: Pair<String, String>) = AgentToolDefinition(
        name = name,
        description = "does $name",
        parameters = params.associate { (k, t) -> k to AgentToolParam(t, "field $k") },
        required = params.map { it.first },
    )

    private val trio = listOf(
        tool("shell_execute", "command" to "string"),
        tool("file_read", "path" to "string"),
        tool("browser_use", "action" to "string"),
    )

    @Test
    fun `tools are ordered by name`() {
        val order = PrefixStability.stableOrder(trio)
        assertEquals(listOf("browser_use", "file_read", "shell_execute"), order.tools.map { it.name })
        assertTrue(order.reordered)
    }

    @Test
    fun `an already sorted list is returned untouched`() {
        val sorted = trio.sortedBy { it.name }
        val order = PrefixStability.stableOrder(sorted)
        assertFalse(order.reordered)
        assertTrue(order.tools === sorted)
    }

    @Test
    fun `a single tool is never copied`() {
        val one = listOf(trio.first())
        val order = PrefixStability.stableOrder(one)
        assertFalse(order.reordered)
        assertTrue(order.tools === one)
    }

    @Test
    fun `canonical form ignores tool order`() {
        assertEquals(PrefixStability.canonical(trio), PrefixStability.canonical(trio.asReversed()))
    }

    @Test
    fun `canonical form ignores parameter map iteration order`() {
        val a = tool("m", "x" to "string", "y" to "integer")
        val b = tool("m", "y" to "integer", "x" to "string")
        assertEquals(PrefixStability.canonical(listOf(a)), PrefixStability.canonical(listOf(b)))
    }

    @Test
    fun `canonical form still reacts to a real tool change`() {
        val changed = trio.map { if (it.name == "file_read") it.copy(description = "reads a file (v2)") else it }
        assertTrue(PrefixStability.canonical(trio) != PrefixStability.canonical(changed))
    }

    @Test
    fun `fingerprint is stable for the same prompt and tools`() {
        assertEquals(
            PrefixStability.fingerprint("system", trio),
            PrefixStability.fingerprint("system", trio.asReversed()),
        )
    }

    @Test
    fun `fingerprint changes when the prompt changes`() {
        assertTrue(PrefixStability.fingerprint("system", trio) != PrefixStability.fingerprint("system v2", trio))
    }

    @Test
    fun `fnv is fixed width and process independent`() {
        assertEquals(16, PrefixStability.fnv("").length)
        assertEquals(PrefixStability.fnv("abc"), PrefixStability.fnv("abc"))
        assertTrue(PrefixStability.fnv("abc") != PrefixStability.fnv("abd"))
    }

    @Test
    fun `volatile spans detect dates clocks uuids and long ids`() {
        val s = "start 2026-12-07T09:23:03Z at 09:23:03 id 8f14e45f-ceea-467a-95e3-1c1f3a2b4c5d seq 1234567890123"
        val kinds = PrefixStability.volatileSpans(s).map { it.kind }.toSet()
        assertTrue(kinds.contains("iso-datetime"))
        assertTrue(kinds.contains("clock"))
        assertTrue(kinds.contains("uuid"))
        assertTrue(kinds.contains("long-id"))
    }

    @Test
    fun `a plain prompt has no volatile spans`() {
        assertEquals(emptyList<PrefixStability.VolatileSpan>(), PrefixStability.volatileSpans("You are a careful agent."))
        assertEquals(emptyList<PrefixStability.VolatileSpan>(), PrefixStability.volatileSpans(null))
    }

    @Test
    fun `compare reports the first differing character`() {
        val a = PrefixStability.fingerprint("system", trio)
        val b = PrefixStability.fingerprint("system!", trio)
        assertTrue(PrefixStability.compare(a, b).firstDiffAt >= 0)
        assertFalse(PrefixStability.compare(a, b).stable)
        assertTrue(PrefixStability.compare(null, a).stable)
        assertEquals("first-turn", PrefixStability.compare(null, a).reason)
        assertTrue(PrefixStability.compare(a, a).stable)
        assertEquals(-1, PrefixStability.compare(a, a).firstDiffAt)
    }

    @Test
    fun `the trace line is one parseable object`() {
        val line = PrefixStability.line(3, 3, "abc\"def", 42, 2, true, -1)
        assertTrue(line.startsWith("{"))
        assertTrue(line.endsWith("}"))
        assertTrue(line.contains("\"prefix\":\"abc\\\"def\""))
        assertTrue(line.contains("\"tools\":42"))
        assertTrue(line.contains("\"stable\":true"))
        assertTrue(line.contains("\"first_diff_at\":-1"))
        assertNotNull(line)
    }

    @Test
    fun `the tag is fixed for log export`() {
        assertEquals("ctx-prefix", PrefixStability.TAG)
    }
}
