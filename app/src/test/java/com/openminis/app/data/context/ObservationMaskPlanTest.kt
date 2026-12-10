package com.openminis.app.data.context

import com.openminis.app.data.model.AgentContentPart
import com.openminis.app.data.model.LLMMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ObservationMaskPlanTest {

    private fun result(tag: String) = AgentContentPart.ToolResult(
        id = "id-$tag",
        name = "file_read",
        content = "$tag " + "x".repeat(2400),
    )

    private fun history(n: Int): List<LLMMessage> = (1..n).map { i ->
        LLMMessage(
            role = LLMMessage.Role.USER,
            content = "",
            contentParts = listOf(result("r$i")),
        )
    }

    private fun stubCount(messages: List<LLMMessage>): Int = messages.sumOf { m ->
        m.contentParts.count { p ->
            p is AgentContentPart.ToolResult && ObservationMasker.isPlaceholder(p.content)
        }
    }

    private fun plan(batch: Int = 10_000) = ObservationMaskPlan(batchChars = batch)

    @Test
    fun `small histories never rewrite the cached prefix`() {
        val p = plan()
        for (n in 4..6) {
            val v = p.update(history(n))
            assertEquals("n=$n must not add stubs", 0, v.addedStubs)
            assertEquals(0, stubCount(v.messages))
        }
    }

    @Test
    fun `new stubs are adopted in one batch not one per turn`() {
        val p = plan()
        assertEquals(0, p.update(history(6)).addedStubs)
        val v = p.update(history(7))
        assertEquals(5, v.addedStubs)
        assertEquals(5, v.activeStubs)
        assertEquals(5, stubCount(v.messages))
        assertTrue(v.changed)
    }

    @Test
    fun `update is idempotent for the same history`() {
        val p = plan()
        val first = p.update(history(9))
        val second = p.update(history(9))
        assertTrue("the first pass must adopt the batch", first.addedStubs > 0)
        assertEquals("the second pass must add nothing", 0, second.addedStubs)
        assertEquals(first.messages, second.messages)
    }

    @Test
    fun `frozen stubs survive a reordered history`() {
        val p = plan()
        p.update(history(9))
        val shuffled = history(9).asReversed() + LLMMessage(
            role = LLMMessage.Role.USER,
            content = "",
            contentParts = listOf(result("new")),
        )
        val v = p.update(shuffled)
        assertEquals(7, stubCount(v.messages))
        assertFalse(v.changed)
    }

    @Test
    fun `reset drops the frozen decision`() {
        val p = plan()
        assertTrue(p.update(history(9)).addedStubs > 0)
        p.reset()
        val v = p.update(history(4))
        assertEquals(0, v.addedStubs)
        assertEquals(0, v.activeStubs)
        assertEquals(0, stubCount(v.messages))
    }

    @Test
    fun `the plan line is parseable NDJSON`() {
        val p = plan()
        val o = org.json.JSONObject(p.line(3, p.update(history(7))))
        assertEquals("ctx-mask-plan", o.getString("event"))
        assertEquals(3, o.getInt("seq"))
        assertEquals(10_000, o.getInt("batch_chars"))
        assertTrue(o.getInt("freed_chars") >= 10_000)
    }
}
