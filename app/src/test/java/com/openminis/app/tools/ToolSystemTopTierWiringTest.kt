package com.openminis.app.tools

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The new tool-system primitives must be called by the runtime, not only by tests. */
class ToolSystemTopTierWiringTest {

    private val search: String by lazy { ProductionSources.read("tools/ToolSearchTool.kt") }
    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }
    private val manifest: String by lazy { ProductionSources.read("tools/CliAssetManifest.kt") }
    private val router: String by lazy { ProductionSources.read("tools/ToolRoutePlanner.kt") }
    private val lease: String by lazy { ProductionSources.read("tools/TargetWriteLease.kt") }
    private val audit: String by lazy { ProductionSources.read("tools/ToolAuditReplay.kt") }

    @Test
    fun `the manifest ships the offline capability CLI`() {
        for (marker in listOf(
            "enum class Tier", "enum class Scope", "enum class Domain",
            "fun audit(", "fun toJsonl(", "fun line(", "POLICY_VERSION = \"board03-1\"",
        )) assertTrue("CliAssetManifest missing $marker", manifest.contains(marker))
        assertTrue(CliAssetManifest.byName("minis-cap")?.tier == CliAssetManifest.Tier.A_READY)
        assertTrue(CliAssetManifest.ALL.any { it.name == "ffuf" })
        assertTrue(CliAssetManifest.ALL.any { it.name == "masscan" && it.tier == CliAssetManifest.Tier.C_UNAVAILABLE })
    }

    @Test
    fun `the route planner exposes a golden set and a fallback`() {
        for (marker in listOf(
            "fun rankDomains(", "fun route(", "fun recommendation(", "fun goldenSet(",
            "fun recallAtK(", "fun deterministic(", "tool_search <what you want to do>",
        )) assertTrue("ToolRoutePlanner missing $marker", router.contains(marker))
        assertTrue(ToolRoutePlanner.goldenSet().size >= 300)
    }

    @Test
    fun `the lease exposes a runtime predecessor hook`() {
        for (marker in listOf(
            "fun plan(", "fun predecessors(", "fun predecessorMap(", "fun line(",
            "val clean: Boolean",
        )) assertTrue("TargetWriteLease missing $marker", lease.contains(marker))
        assertTrue(lease.contains("conflicts(calls[j], calls[i])"))
    }

    @Test
    fun `the audit replay recomputes its own digest`() {
        for (marker in listOf(
            "fun digest(", "fun line(", "fun replay(", "digestMismatches",
            "fun parse(",
        )) assertTrue("ToolAuditReplay missing $marker", audit.contains(marker))
        assertFalse(audit.contains("import org.json"))
    }

    @Test
    fun `tool_search hands the model a concrete route`() {
        val hits = search.split("ToolRoutePlanner.recommendation(").size - 1
        assertTrue("both hit and miss paths need a route, got $hits", hits >= 2)
        assertTrue(search.contains("DomainToolIndex.hintFor(query)"))
    }

    @Test
    fun `the loop emits the inventory, lease and audit lines`() {
        assertTrue(vm.contains("com.openminis.app.tools.CliAssetManifest.line()"))
        assertTrue(vm.contains("com.openminis.app.tools.TargetWriteLease.plan("))
        assertTrue(vm.contains("com.openminis.app.tools.TargetWriteLease.line("))
        assertTrue(vm.contains("com.openminis.app.tools.ToolAuditReplay.line("))
        assertTrue(vm.contains("com.openminis.app.tools.ToolAuditReplay.replay("))
    }

    @Test
    fun `the per-target lease really gates the dispatcher`() {
        assertTrue("the dispatcher must add per-target predecessors",
            vm.contains("predecessorMap(leaseCalls)") &&
                vm.contains("leasePredecessors[slotIndex].orEmpty()"))
        assertTrue("name-based ordering must be kept alongside the lease",
            vm.contains("BatchToolOrder.writersBefore(slotIndex, batchNames) +"))
        assertTrue("the merged predecessor list must be deduplicated",
            vm.contains(").distinct()"))
        assertTrue("the lease plan must be built from the real tool inputs",
            vm.contains("TargetWriteLease.targetFromArgs(toolInputMap[id].orEmpty())"))
    }

    @Test
    fun `the new objects stay pure JVM`() {
        for (src in listOf(manifest, router, lease, audit)) {
            assertFalse("no Android import", src.contains("import android."))
            assertFalse("no org.json import", src.contains("import org.json"))
        }
    }
}
