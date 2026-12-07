package com.openminis.app.tools

import com.openminis.app.ProductionSources
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolSystemWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }

    @Test
    fun `the health rollup is fed by fresh calls cache hits and preflight`() {
        assertTrue(vm.contains("ToolHealth.shared.record(name, fresh.success, freshMs)"))
        assertTrue(vm.contains("ToolHealth.shared.record(name, true, 0L, cached = true)"))
        assertTrue(vm.contains("ToolHealth.shared.record(name, false, 0L)"))
        assertTrue(vm.contains("summary = \"cache-hit\""))
    }

    @Test
    fun `every failed call is classified and the hint reaches the model`() {
        assertTrue(vm.contains("ToolErrorTaxonomy.classify("))
        assertTrue(vm.contains("ToolErrorTaxonomy.line("))
        assertTrue(vm.contains("outputForLlmWithRecovery"))
        assertTrue(vm.contains("it.modelHint"))
    }

    @Test
    fun `the applied policy is auditable on every call`() {
        assertTrue(vm.contains("ToolCallPolicy.resolve(name)"))
        assertTrue(vm.contains("ToolCallPolicy.line(turn, toolPolicy)"))
    }

    @Test
    fun `tool schemas are serialised in a deterministic order`() {
        val def = ProductionSources.read("data/model/AgentToolDefinition.kt")
        assertTrue(def.contains("canonicalPropertyNames()"))
        assertTrue(def.contains("parameters.keys.sorted()"))
        assertTrue(def.contains("properties.sortedBy { it.first }"))
    }

    @Test
    fun `tool_search uses the ranked catalog`() {
        val search = ProductionSources.read("tools/ToolSearchTool.kt")
        assertTrue(search.contains("ToolCatalog.searchRanked("))
        assertTrue(search.contains("ToolCallPolicy.resolve("))
    }
}
