package com.openminis.app.tools

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Board 03 corrections must be reachable from production, not just tests. */
class ToolSystemBoard03WiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }
    private val cache: String by lazy { ProductionSources.read("tools/ToolResultCache.kt") }
    private val lease: String by lazy { ProductionSources.read("tools/TargetWriteLease.kt") }
    private val router: String by lazy { ProductionSources.read("tools/ToolRoutePlanner.kt") }

    @Test
    fun `every run binds the read cache to its own session`() {
        assertTrue(vm.contains("ToolResultCache.setScope(activeSessionId)"))
        assertTrue(cache.contains("const val TOOL_SCHEMA_VERSION"))
        assertTrue(cache.contains("fun setScope(sessionId: String)"))
        assertTrue(cache.contains("session="))
        assertTrue(cache.contains("schema="))
    }

    @Test
    fun `the audit stream is replayed on normal and aborted exits`() {
        assertTrue(vm.contains("fun buildToolAuditLines()"))
        assertTrue(vm.contains("val auditLines = buildToolAuditLines()"))
        assertTrue(vm.contains(".replay(buildToolAuditLines())"))
        val aborted = vm.substringAfter("fun emitAbortedArtifacts(")
            .substringBefore("catch (cleanup: Throwable)")
        assertTrue(aborted.contains("ToolAuditReplay"))
        assertTrue(aborted.contains("buildToolAuditLines()"))
    }

    @Test
    fun `the dispatcher uses one predecessor map for the whole batch`() {
        assertTrue(vm.contains("predecessorMap(leaseCalls)"))
        assertTrue(vm.contains("leasePredecessors[slotIndex].orEmpty()"))
        assertTrue(lease.contains("fun predecessorMap(calls: List<Call>)"))
        assertFalse("per-slot re-planning must not return",
            vm.contains("TargetWriteLease.predecessors(leaseCalls, slotIndex)"))
    }

    @Test
    fun `the golden set size follows the domain table`() {
        assertTrue(router.contains("fun goldenSetSize()"))
        assertTrue(router.contains("TERMS.size * GOLDEN_PER_DOMAIN + CONFUSION_PAIRS"))
        assertFalse("the old 17-domain constant must be gone",
            router.contains("17 * GOLDEN_PER_DOMAIN"))
    }

    @Test
    fun `new pure-JVM helpers stay free of Android imports`() {
        for (src in listOf(lease, router)) {
            assertFalse("no Android import", src.contains("import android."))
            assertFalse("no org.json import", src.contains("import org.json"))
        }
    }

    @Test
    fun `the scoped cache key is still built at the old call site`() {
        // SecurityTopTierWiringTest pins the gate-before-cache ordering here.
        assertTrue(vm.contains("val cacheKey = ToolResultCache.keyFor(name, argsJson)"))
        assertTrue(vm.indexOf("ExecutionGate.Verdict.DENY") <
            vm.indexOf("val cacheKey = ToolResultCache.keyFor(name, argsJson)"))
    }
}
