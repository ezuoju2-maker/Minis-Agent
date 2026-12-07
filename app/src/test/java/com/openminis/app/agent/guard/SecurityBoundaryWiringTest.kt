package com.openminis.app.agent.guard

import com.openminis.app.ProductionSources
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityBoundaryWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }

    @Test
    fun `every tool call passes the data-flow check before execution`() {
        assertTrue(vm.contains("DataFlowGuard.check(name, argsJson)"))
        assertTrue(vm.contains("if (!boundary.allowed)"))
        assertTrue(vm.contains("return ToolExecutionResult(refusal, false)"))
    }

    @Test
    fun `tool results feed provenance where they enter context`() {
        assertTrue(vm.contains("DataFlowGuard.observe(name, content)"))
        assertTrue(vm.contains("TaintLedger.observe(name, content)"))
    }

    @Test
    fun `a new user turn resets the window and trusts only the user text`() {
        assertTrue(vm.contains("DataFlowGuard.beginUserTurn("))
        assertTrue(vm.contains("TaintLedger.reset()"))
        assertTrue(vm.contains("LLMMessage.Role.USER"))
    }

    @Test
    fun `the refusal is logged as a guard event and a health failure`() {
        assertTrue(vm.contains("kind = \"guard\", name = name, durationMs = 0L, ok = boundary.allowed"))
        assertTrue(vm.contains("ToolHealth.shared.record(name, false, 0L)"))
        assertTrue(vm.contains("DataFlowGuard.TAG"))
    }

    @Test
    fun `the capability table is explicit and auditable`() {
        val g = ProductionSources.read("agent/guard/DataFlowGuard.kt")
        assertTrue(g.contains("val EXPLICIT: Map<String, Caps>"))
        assertTrue(g.contains("fun unmapped(): List<String>"))
        assertTrue(g.contains("SecretScan.first(argsJson)"))
        assertTrue(g.contains("UntrustedContent.looksLikeInjection(content)"))
    }
}
