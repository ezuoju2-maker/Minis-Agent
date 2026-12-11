package com.openminis.app.data.context

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rewalk additions must be on the real production path, not only in tests. */
class Board02RewalkWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }
    private val offload: String by lazy { ProductionSources.read("data/ContextOffload.kt") }
    private val policy: String by lazy { ProductionSources.read("data/context/ContextArtifactPolicy.kt") }
    private val plan: String by lazy { ProductionSources.read("data/context/ObservationMaskPlan.kt") }
    private val ab: String by lazy { ProductionSources.read("data/context/TokenSavingAB.kt") }

    @Test
    fun `offload writes content-addressed artifacts with a sidecar`() {
        assertTrue(offload.contains("ContextArtifactPolicy.decide("))
        assertTrue(offload.contains("ContextArtifactPolicy.line("))
        assertTrue(offload.contains("dedupHit"))
        assertTrue(offload.contains("decision.sidecarJson"))
        assertTrue(offload.contains("private fun persist("))
        assertFalse("the old call-id-only name must be gone", offload.contains("shortToolId("))
        assertFalse("content must never be capped away", offload.contains("take(1_048_576)"))
    }

    @Test
    fun `the mask state is loaded and persisted per session`() {
        assertTrue(vm.contains("maskStateFile()"))
        assertTrue(vm.contains("persistMaskPlan(plan)"))
        assertTrue(vm.contains("plan.restore("))
        assertTrue(vm.contains("plan.exportLines()"))
        assertTrue(vm.contains("minis-sessions/"))
        assertTrue(vm.contains("[ctx-mask] restored"))
    }

    @Test
    fun `restored decisions are versioned and only grow`() {
        assertTrue(plan.contains("STATE_VERSION"))
        assertTrue(plan.contains("board02-3"))
        assertTrue(plan.contains("fun restore("))
        assertTrue(plan.contains("fun exportLines("))
        assertTrue(plan.contains("frozen.containsKey(id)"))
    }

    @Test
    fun `the content addressed policy is a shipped pure JVM component`() {
        assertTrue(policy.contains("object ContextArtifactPolicy"))
        assertTrue(policy.contains("fun digest("))
        assertTrue(policy.contains("POLICY_VERSION"))
        assertTrue(policy.contains("MessageDigest"))
    }

    @Test
    fun `the frozen preview diagnosis uses the real spill path`() {
        assertTrue(vm.contains("FrozenPreview.freeze("))
        assertTrue(vm.contains("spillPath.isNotEmpty()"))
        assertFalse("a guessed offload path must not come back", vm.contains("id.take(12)"))
    }

    @Test
    fun `the synthetic A B stays off the production path`() {
        assertTrue(ab.contains("syntheticLoad"))
        assertTrue(ab.contains("This is NOT a live-model task-set evaluation"))
        assertFalse("synthetic token saving must not be reported as live", vm.contains("TokenSavingAB"))
    }

    @Test
    fun `the two new components stay pure JVM`() {
        for (src in listOf(policy, plan)) {
            assertFalse("no Android import", src.contains("import android."))
            assertFalse("no org.json import", src.contains("import org.json"))
        }
    }
}
