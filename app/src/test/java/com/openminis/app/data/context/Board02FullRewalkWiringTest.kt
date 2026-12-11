package com.openminis.app.data.context

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The full-rewalk hardening must be on the real production path. */
class Board02FullRewalkWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }
    private val offload: String by lazy { ProductionSources.read("data/ContextOffload.kt") }
    private val policy: String by lazy { ProductionSources.read("data/context/ContextArtifactPolicy.kt") }
    private val plan: String by lazy { ProductionSources.read("data/context/ObservationMaskPlan.kt") }

    @Test
    fun `a reused artifact is verified against its digest`() {
        assertTrue(offload.contains("ContextArtifactPolicy.verify("))
        assertTrue(offload.contains("file.readBytes()"))
        assertTrue(policy.contains("fun verify(bytes: ByteArray"))
        assertTrue(offload.contains("reuseVerified"))
        assertTrue(policy.contains("reuse_verified"))
    }

    @Test
    fun `artifacts and sidecars are written atomically`() {
        assertTrue(offload.contains("private fun atomicWrite("))
        assertTrue(offload.contains("renameTo(target)"))
        assertTrue(offload.contains("atomicWrite(file, bytes)"))
        assertTrue(offload.contains("atomicWrite(meta,"))
        assertTrue(offload.contains("replaced corrupt artifact"))
    }

    @Test
    fun `a corrupt reuse rewrites the file instead of reporting a hit`() {
        val block = offload.substringAfter("private fun persist(")
            .substringBefore("private fun atomicWrite(")
        assertTrue(block.contains("corruptReuse = true"))
        assertTrue(block.contains("reuseVerified = false"))
        assertTrue(block.contains("if (!dedupHit) atomicWrite(file, bytes)"))
    }

    @Test
    fun `the mask state carries a schema and a checksum`() {
        assertTrue(plan.contains("STATE_SCHEMA = 2"))
        assertTrue(plan.contains("fun checksum(rows: List<String>)"))
        // The header is written as an escaped Kotlin literal; assert the field
        // name rather than a bare JSON fragment.
        assertTrue(plan.contains("checksum"))
        assertTrue(plan.contains("body.size != declared || checksum(body) != expected"))
        assertTrue(plan.contains("fieldInt(header, \"schema\")"))
    }

    @Test
    fun `the mask state is persisted and restored by the loop body`() {
        assertTrue(vm.contains("maskStateFile()"))
        assertTrue(vm.contains("persistMaskPlan(plan)"))
        assertTrue(vm.contains("plan.restore("))
        assertTrue(vm.contains("plan.exportLines()"))
        assertTrue(vm.contains("[ctx-mask] restored"))
    }

    @Test
    fun `offloaded content stays the raw tool output`() {
        // The model-facing wrappers (loop warning, recovery hints, title
        // reminders) must never be written into the artifact file_read reads.
        val block = vm.substringAfter("val spillPath = if (trimmedForModel.wasTrimmed")
            .substringBefore("val outputForLLM =")
        assertTrue(block.contains("ContextOffload.offloadContent("))
        assertTrue(block.contains("result.output, id, name"))
        assertTrue(block.contains("FrozenPreview.freeze("))
        assertTrue(block.contains("spillPath"))
        assertFalse(block.contains("outputForLlmWithRecovery"))
    }

    @Test
    fun `the hardened components stay pure JVM`() {
        for (src in listOf(policy, plan)) {
            assertFalse("no Android import", src.contains("import android."))
            assertFalse("no org.json import", src.contains("import org.json"))
        }
    }
}
