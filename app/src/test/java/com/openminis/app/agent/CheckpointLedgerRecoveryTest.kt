package com.openminis.app.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckpointLedgerRecoveryTest {

    @Test
    fun `export declares schema version and cap`() {
        val json = CheckpointLedger(maxStages = 3).toJson()
        assertTrue(json.contains("\"schema_version\":1"))
        assertTrue(json.contains("\"max_stages\":3"))
    }

    @Test
    fun `legacy export without a header still loads`() {
        val legacy = """{"stages":[{"key":"a","title":"A","status":"done","note":"","updatedAt":7}]}"""
        val l = CheckpointLedger()
        assertTrue(l.load(legacy))
        assertEquals("done", l.get("a")?.status)
        assertEquals(7L, l.get("a")?.updatedAt)
    }

    @Test
    fun `unknown schema version leaves the ledger untouched`() {
        val l = CheckpointLedger()
        l.record("keep", "Keep", "done")
        assertFalse(l.load("""{"schema_version":99,"stages":[]}"""))
        assertEquals(1, l.all().size)
        assertEquals("done", l.get("keep")?.status)
    }

    @Test
    fun `jsonl round trip restores order status and timestamps`() {
        val l = CheckpointLedger()
        l.record("a", "A", "done", "n1", 100L)
        l.record("b", "B", "in_progress", "n2", 200L)
        val lines = l.toJsonl()

        val restored = CheckpointLedger()
        assertEquals(2, restored.loadJsonl(lines))
        assertEquals(listOf("a", "b"), restored.all().map { it.key })
        assertEquals("done", restored.get("a")?.status)
        assertEquals(200L, restored.get("b")?.updatedAt)
    }

    @Test
    fun `jsonl import skips blank and broken lines`() {
        val good = """{"key":"a","title":"A","status":"done","note":"","updatedAt":1}"""
        val bad = "{ broken"
        val second = """{"key":"b","title":"B","status":"blocked","note":"","updatedAt":2}"""
        val mixed = listOf(good, bad, "", second).joinToString("\n")

        val l = CheckpointLedger()
        assertEquals(2, l.loadJsonl(mixed))
        assertEquals(listOf("a", "b"), l.all().map { it.key })
        assertEquals("blocked", l.get("b")?.status)
    }

    @Test
    fun `empty jsonl keeps the existing ledger`() {
        val l = CheckpointLedger()
        l.record("a", "A", "done")
        assertEquals(0, l.loadJsonl("\n \n"))
        assertEquals(1, l.all().size)
    }

    @Test
    fun `import is capped to maxStages keeping the newest entries`() {
        val stages = (1..5).joinToString(",") { i ->
            """{"key":"s$i","title":"S$i","status":"pending"}"""
        }
        val json = """{"schema_version":1,"stages":[$stages]}"""
        val l = CheckpointLedger(maxStages = 3)
        assertTrue(l.load(json))
        assertEquals(listOf("s3", "s4", "s5"), l.all().map { it.key })
    }
}
