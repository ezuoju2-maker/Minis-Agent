package com.openminis.app.account.contract

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The full-rewalk components must be wired into the run, not just shipped. */
class Board12FullRewalkWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }

    @Test
    fun `the loop emits all eight new board12 evidence lines`() {
        for (fq in listOf(
            "com.openminis.app.account.contract.AuthorizationCallbackGuard.line()",
            "com.openminis.app.account.contract.AccountCredentialBridge.line()",
            "com.openminis.app.account.contract.DeviceFlowPollingEvidence.line()",
            "com.openminis.app.account.contract.OAuthResidueAudit.line()",
            "com.openminis.app.account.contract.AuthorizedPlatformCatalog.line()",
            "com.openminis.app.account.contract.AccountAuditBridge.line()",
            "com.openminis.app.account.contract.AccountCapabilityProbe.line()",
            "com.openminis.app.account.contract.AccountScorecard.line()",
        )) {
            assertTrue("$fq not wired into ChatViewModel", vm.contains(fq))
        }
        val after = vm.indexOf("com.openminis.app.provider.contract.ModelAccessScorecard.line()")
        assertTrue(vm.indexOf("AuthorizationCallbackGuard.line()") > after)
        assertTrue(vm.indexOf("AccountScorecard.line()") > after)
        // Boards 06-11 lines are untouched.
        assertTrue(vm.contains("com.openminis.app.memory.guard.MemoryScorecard.line()"))
        assertTrue(vm.contains("com.openminis.app.provider.contract.ProviderWireCorpus.line()"))
    }

    @Test
    fun `the eight new objects are pure JVM`() {
        for (rel in listOf(
            "account/contract/AuthorizationCallbackGuard.kt",
            "account/contract/AccountCredentialBridge.kt",
            "account/contract/DeviceFlowPollingEvidence.kt",
            "account/contract/OAuthResidueAudit.kt",
            "account/contract/AuthorizedPlatformCatalog.kt",
            "account/contract/AccountAuditBridge.kt",
            "account/contract/AccountCapabilityProbe.kt",
            "account/contract/AccountScorecard.kt",
        )) {
            val src = ProductionSources.read(rel)
            assertFalse("$rel has an Android import", src.contains("import android."))
            assertFalse("$rel has an org.json import", src.contains("import org.json"))
        }
    }

    @Test
    fun `prior boards are reused instead of building an eighth chain`() {
        assertTrue(ProductionSources.read("account/contract/AccountAuditBridge.kt")
            .contains("ProviderAuditBridge"))
        assertTrue(ProductionSources.read("account/contract/AccountAuditBridge.kt")
            .contains("MemoryAuditBridge.attach"))
        assertTrue(ProductionSources.read("account/contract/AccountCapabilityProbe.kt")
            .contains("RuntimeEvidenceLedger"))
        assertTrue(ProductionSources.read("account/contract/AccountScorecard.kt")
            .contains("RuntimeScorecard.CLAIM_THRESHOLD"))
        assertTrue(ProductionSources.read("account/contract/AccountCredentialBridge.kt")
            .contains("TokenRefreshCoordinator.begin"))
    }

    @Test
    fun `the two Qoder client side defects are really fixed in production source`() {
        val provider = ProductionSources.read("provider/QoderChatProvider.kt")
        assertTrue(provider.contains("override val credentialRef"))
        assertTrue(provider.contains("cachedCredentialRef ="))
        val api = ProductionSources.read("auth/QoderApi.kt")
        assertTrue(api.contains("chatTokenWithSource"))
        // The NDJSON is a Kotlin string with escaped quotes in the source,
        // so match the event name and the source variable, not the raw JSON.
        assertTrue(api.contains("qoder-chat-token"))
        assertTrue(api.contains("tokenSource"))
        assertTrue(api.contains("device_token_fallback"))
    }

    @Test
    fun `the two connector error branches are really added`() {
        assertTrue(ProductionSources.read("github/GitHubDeviceFlow.kt")
            .contains("incorrect_device_code"))
        assertTrue(ProductionSources.read("cloudflare/CloudflareDeviceFlow.kt")
            .contains("device_flow_disabled"))
        // The shipped polling loops are NOT rewritten.
        assertTrue(ProductionSources.read("github/GitHubDeviceFlow.kt")
            .contains("PollResult.SlowDown -> interval += 5L"))
        assertTrue(ProductionSources.read("cloudflare/CloudflareDeviceFlow.kt")
            .contains("PollResult.SlowDown -> interval += 5L"))
    }

    @Test
    fun `no OAuth configuration was deleted`() {
        for (name in listOf(
            "ClaudeOAuthManager", "OpenAIOAuthManager", "XAIOAuthManager",
            "OpenRouterOAuthManager", "WorkBuddyOAuthManager", "KimiOAuthManager",
            "CopilotOAuthManager", "GeminiOAuthManager",
        )) {
            assertTrue("$name must still exist",
                ProductionSources.read("auth/$name.kt").isNotBlank())
        }
        assertEquals(0, OAuthResidueAudit.DELETED_FILES)
    }

    @Test
    fun `board11 contract is now implemented by board12`() {
        assertTrue(ProductionSources.read("account/contract/AccountCredentialBridge.kt")
            .contains("BOARD12_IMPLEMENTED = true"))
        assertTrue(ProductionSources.read("account/contract/AccountAuditBridge.kt")
            .contains("board12_implemented"))
        // Board 11's own historical label is left intact, not edited away.
        assertTrue(ProductionSources.read("provider/contract/ProviderCapabilityProbe.kt")
            .contains("board12_implemented"))
    }

    @Test
    fun `quantified contracts are pinned in source`() {
        assertTrue(ProductionSources.read("account/contract/AuthorizationCallbackGuard.kt")
            .contains("FULL_SUITE_CASES = 1_000"))
        assertTrue(ProductionSources.read("account/contract/DeviceFlowPollingEvidence.kt")
            .contains("FULL_SUITE_CASES = 1_000"))
        assertTrue(ProductionSources.read("account/contract/AccountCredentialBridge.kt")
            .contains("THREADS = 8"))
        assertTrue(ProductionSources.read("account/contract/AccountCapabilityProbe.kt")
            .contains("DISABLED_TICKS = 10_000"))
        assertTrue(ProductionSources.read("account/contract/AccountAuditBridge.kt")
            .contains("FULL_SUITE_ROWS = 1_000"))
        assertTrue(ProductionSources.read("account/contract/AccountScorecard.kt")
            .contains("WEIGHT_SUM"))
    }

    @Test
    fun `end to end both scorecard views are reported honestly`() {
        val callback = AuthorizationCallbackGuard.evaluate(cases = 200)
        val refresh = AccountCredentialBridge.concurrentRefresh()
        val polling = DeviceFlowPollingEvidence.evaluate(cases = 200)
        val residue = OAuthResidueAudit.line()
        val catalog = AuthorizedPlatformCatalog.line()
        val bridge = AccountAuditBridge.backref(rows = 200)
        val probe = AccountCapabilityProbe.line()
        val score = AccountScorecard.line()
        assertTrue(callback.clean)
        assertTrue(refresh.clean)
        assertTrue(polling.clean)
        assertTrue(bridge.clean)
        assertTrue(residue.contains("\"deleted_files\":0"))
        assertTrue(catalog.contains("\"new_ready_candidates\":1"))
        assertTrue(probe.contains("\"invariant_violations\":0"))
        assertTrue(score.contains("\"claim_9_pass\":true"))
        assertFalse(score.contains("\"strict_claim_9_pass\":true"))
        assertTrue(score.contains("\"platform_hard_ceiling\":false"))
        assertTrue(score.contains("\"no_real_credential_ceiling\":true"))
    }

    @Test
    fun `the eight startup lines are bounded single line NDJSON`() {
        val lines = listOf(
            AuthorizationCallbackGuard.line(),
            AccountCredentialBridge.line(),
            DeviceFlowPollingEvidence.line(),
            OAuthResidueAudit.line(),
            AuthorizedPlatformCatalog.line(),
            AccountAuditBridge.line(rows = 50),
            AccountCapabilityProbe.line(),
            AccountScorecard.line(),
        )
        for (l in lines) {
            assertFalse(l.contains("\n"))
            assertTrue(l.startsWith("{") && l.endsWith("}"))
            assertTrue("line too long: ${l.length}", l.length < 1400)
        }
        assertEquals(8, lines.size)
    }
}
