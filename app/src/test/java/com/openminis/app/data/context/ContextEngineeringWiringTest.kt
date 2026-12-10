package com.openminis.app.data.context

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The monotonic mask plan must stay on the real request path, not only in tests. */
class ContextEngineeringWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }
    private val plan: String by lazy { ProductionSources.read("data/context/ObservationMaskPlan.kt") }

    @Test
    fun `the request builder uses the frozen plan`() {
        assertTrue(vm.contains("maskPlanForSession()"))
        assertTrue(vm.contains("plan.update(trimmed)"))
        assertTrue(vm.contains("ObservationMaskPlan.TAG"))
        assertFalse("the per-turn sliding mask must not come back",
            vm.contains("ObservationMasker.mask(trimmed)"))
    }

    @Test
    fun `the plan is scoped to one session`() {
        assertTrue(vm.contains("observationMaskSid != activeSessionId"))
        assertTrue(vm.contains("fun reset()") || plan.contains("fun reset()"))
    }

    @Test
    fun `the plan only grows in batches`() {
        assertTrue(plan.contains("freed >= batchChars"))
        assertTrue(plan.contains("it.id !in frozen"))
        assertTrue(plan.contains("DEFAULT_BATCH_CHARS"))
    }
}
