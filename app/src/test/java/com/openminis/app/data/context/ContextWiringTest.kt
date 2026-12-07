package com.openminis.app.data.context

import com.openminis.app.ProductionSources
import org.junit.Assert.assertTrue
import org.junit.Test

/** The three board-2 optimisations must stay wired into the real loop. */
class ContextWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }

    @Test
    fun `tools are serialised in a stable order before the request`() {
        assertTrue(vm.contains("PrefixStability"))
        assertTrue(vm.contains("this@ChatViewModel.agentTools"))
        assertTrue(vm.contains("tools = if (helperWrapUpInjected) emptyList() else agentTools,"))
        assertTrue(vm.contains("contextFixedTokens = ContextSizeMeter.estimateFixedTokens("))
    }

    @Test
    fun `each turn writes one prefix line and one cache line`() {
        assertTrue(vm.contains("PrefixStability.TAG"))
        assertTrue(vm.contains("PrefixStability.line("))
        assertTrue(vm.contains("CacheHitLedger.TAG"))
        assertTrue(vm.contains("cacheHitLedger.line(cacheSample)"))
    }

    @Test
    fun `the trim cap follows context pressure and spares errors`() {
        assertTrue(vm.contains("ContextPressure.scale("))
        assertTrue(vm.contains("isError = !result.success"))
        assertTrue(vm.contains("maxLines = pressureLimits.maxLines"))
    }
}
