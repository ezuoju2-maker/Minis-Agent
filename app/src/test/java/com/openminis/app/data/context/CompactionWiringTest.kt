package com.openminis.app.data.context

import com.openminis.app.ProductionSources
import org.junit.Assert.assertTrue
import org.junit.Test

/** The compaction boundary receipt must stay on the real loop, not only in tests. */
class CompactionWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }
    private val guard: String by lazy { ProductionSources.read("data/context/CompactionGuard.kt") }
    private val ledger: String by lazy { ProductionSources.read("data/context/CompactionLedger.kt") }

    @Test
    fun `the compaction decision path writes a receipt`() {
        assertTrue(vm.contains("CompactionGuard"))
        assertTrue(vm.contains("rejectionReason(summaryTokens, replacedTokens)"))
        assertTrue(guard.contains("CompactionReceipts"))
        assertTrue(guard.contains("recordDecision"))
    }

    @Test
    fun `the shipped boundary ledger exposes recovery and replay`() {
        assertTrue(ledger.contains("fun recover()"))
        assertTrue(ledger.contains("fun reopenSummary()"))
        assertTrue(ledger.contains("fun toJsonl()"))
        assertTrue(ledger.contains("fun loadJsonl("))
        assertTrue(ledger.contains("CompactionAnchorKind.ARTIFACT") || ledger.contains("ARTIFACT("))
    }
}
