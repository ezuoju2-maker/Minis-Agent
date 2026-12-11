package com.openminis.app.data.context

import com.openminis.app.data.model.AgentContentPart
import com.openminis.app.data.model.LLMMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ObservationMaskPlanPersistenceTest {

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

    private fun filled(): ObservationMaskPlan {
        val p = ObservationMaskPlan(batchChars = 10_000)
        assertTrue(p.update(history(9)).addedStubs > 0)
        return p
    }

    @Test
    fun `an empty plan exports only a versioned header`() {
        val lines = ObservationMaskPlan().exportLines()
        assertEquals(1, lines.size)
        assertTrue(lines[0].contains("ctx-mask-state"))
        assertTrue(lines[0].contains("board02-3"))
        assertTrue(lines[0].contains("\"stubs\":0"))
    }

    @Test
    fun `a filled plan round trips into a fresh instance`() {
        val lines = filled().exportLines()
        assertTrue("the plan must have frozen stubs", lines.size > 1)
        val fresh = ObservationMaskPlan(batchChars = 10_000)
        assertEquals(lines.size - 1, fresh.restore(lines.asSequence()))
        assertEquals(lines, fresh.exportLines())
    }

    @Test
    fun `restore only grows the frozen set`() {
        val source = filled().exportLines()
        val target = filled()
        val before = target.exportLines()
        assertEquals(0, target.restore(source.asSequence()))
        assertEquals(before, target.exportLines())
    }

    @Test
    fun `restored decisions survive a new run without a re-decision`() {
        val source = filled()
        val lines = source.exportLines()
        val fresh = ObservationMaskPlan(batchChars = 10_000)
        fresh.restore(lines.asSequence())
        val verdict = fresh.update(history(9))
        assertEquals(0, verdict.addedStubs)
        assertEquals(lines.size - 1, verdict.activeStubs)
        assertFalse(verdict.changed)
        assertEquals(lines, fresh.exportLines())
    }

    @Test
    fun `a mismatched version is rejected wholesale`() {
        val lines = filled().exportLines().toMutableList()
        lines[0] = lines[0].replace("board02-3", "board00-0")
        assertEquals(0, ObservationMaskPlan().restore(lines.asSequence()))
    }

    @Test
    fun `a missing header is rejected`() {
        assertEquals(
            0,
            ObservationMaskPlan().restore(
                sequenceOf("{\"id\":\"a\",\"text\":\"b\"}"),
            ),
        )
    }

    @Test
    fun `empty input is rejected`() {
        assertEquals(0, ObservationMaskPlan().restore(emptySequence()))
    }

    @Test
    fun `corrupted rows are skipped without dropping valid ones`() {
        val header = ObservationMaskPlan().exportLines()[0]
        val rows = sequenceOf(
            header,
            "not json at all",
            "{\"id\":\"only-id\"}",
            "{\"id\":\"a\",\"text\":\"b\"}",
            "{\"id\":\"\",\"text\":\"blank\"}",
            "{\"id\":\"c\",\"text\":\"d\"}",
        )
        val p = ObservationMaskPlan()
        assertEquals(2, p.restore(rows))
        assertEquals(3, p.exportLines().size)
    }

    @Test
    fun `escaped ids and stub text round trip exactly`() {
        val header = "{\"event\":\"ctx-mask-state\",\"policy_version\":\"board02-3\",\"stubs\":1}"
        val row = "{\"id\":\"a\\\"b\",\"text\":\"line1\\nline2\\t\\\\ \\\"q\\\"\"}"
        val p = ObservationMaskPlan()
        assertEquals(1, p.restore(sequenceOf(header, row)))
        val exported = p.exportLines()
        assertEquals(row, exported[1])
        assertFalse(exported[1].contains("\n"))
    }

    @Test
    fun `reset clears the exported decisions`() {
        val p = filled()
        assertTrue(p.exportLines().size > 1)
        p.reset()
        assertEquals(1, p.exportLines().size)
        assertEquals(0, p.exportLines()[0].let { line ->
            line.substringAfter("\"stubs\":").substringBefore('}').toInt()
        })
    }

    @Test
    fun `repeated restore does not duplicate rows`() {
        val lines = filled().exportLines()
        val p = ObservationMaskPlan()
        assertEquals(lines.size - 1, p.restore(lines.asSequence()))
        assertEquals(0, p.restore(lines.asSequence()))
        assertEquals(lines, p.exportLines())
    }
}
