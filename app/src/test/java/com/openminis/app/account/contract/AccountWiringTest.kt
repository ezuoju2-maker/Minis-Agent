package com.openminis.app.account.contract

import com.openminis.app.ProductionSources
import com.openminis.app.account.contract.AccountSurfaceContract.Gap
import com.openminis.app.account.contract.AccountSurfaceContract.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AccountWiringTest {

    private val M = AccountSurfaceContract

    // ---- capability contract ------------------------------------------------

    @Test fun `there are 21 capabilities with 13 provided 2 partial and 6 absent`() {
        val (p, part, a) = M.counts()
        assertEquals(21, M.GAPS.size)
        assertEquals(13, p)
        assertEquals(2, part)
        assertEquals(6, a)
        assertEquals(21, p + part + a)
    }

    @Test fun `every gap has exactly one fact with evidence`() {
        val all = Gap.values().toList()
        assertEquals(all.size, M.GAPS.size)
        assertEquals(all.size, M.BY_GAP.size)
        assertEquals(all.toSet(), M.GAPS.map { it.gap }.toSet())
        for (f in M.GAPS) assertTrue("${f.gap}", f.evidence.isNotBlank())
    }

    @Test fun `every non provided capability names a residual and a mitigation`() {
        for (f in M.GAPS) {
            if (f.status != Status.PROVIDED) {
                assertTrue("${f.gap} residual", f.residual.isNotBlank())
                assertTrue("${f.gap} mitigation", f.mitigation.isNotBlank())
            }
        }
    }

    @Test fun `the thirteen pre existing capabilities are provided`() {
        for (g in listOf(
            Gap.MULTI_PROVIDER_OAUTH, Gap.PKCE_S256, Gap.STATE_ONE_TIME_STRICT,
            Gap.DEVICE_FLOW, Gap.LOOPBACK_CALLBACK_FOREGROUND, Gap.MCP_OAUTH_DISCOVERY,
            Gap.ENCRYPTED_CREDENTIAL_STORAGE, Gap.OAUTH_LOG_REDACTION,
            Gap.BACKUP_CREDENTIAL_RESTORE, Gap.REFRESH_REJECTION_REAUTH,
            Gap.QUOTA_MODEL_VENDOR_ADAPTERS, Gap.QUOTA_REFRESH_GATE, Gap.QUOTA_DISPLAY_UI,
        )) {
            assertEquals("$g", Status.PROVIDED, M.status(g))
        }
    }

    @Test fun `the two improved but unfinished capabilities are partial`() {
        assertEquals(Status.PARTIAL, M.status(Gap.TOKEN_REFRESH_COORDINATION))
        assertEquals(Status.PARTIAL, M.status(Gap.RATE_LIMIT_SCOPE_QUOTA_PREFLIGHT))
    }

    @Test fun `the six structural gaps stay absent`() {
        for (g in listOf(
            Gap.CREDENTIAL_LEAK_INCIDENT, Gap.RFC9207_ISS_MIXUP,
            Gap.PER_REQUEST_COST_ATTRIBUTION, Gap.PER_KEY_HARD_BUDGET_GATE,
            Gap.MULTI_ACCOUNT_ISOLATION_MATRIX, Gap.TOKEN_REVOCATION_BROADCAST,
        )) {
            assertEquals("$g", Status.ABSENT, M.status(g))
        }
        assertEquals(6, M.absent().size)
    }

    @Test fun `refresh evidence admits four managers bypass the wiring`() {
        val f = M.BY_GAP.getValue(Gap.TOKEN_REFRESH_COORDINATION)
        assertTrue(f.evidence.contains("TokenRefreshCoordinator"))
        assertTrue(f.evidence.contains("one LEAD per generation"))
        assertTrue(f.evidence.contains("generation"))
        assertTrue(f.residual.contains("every manager"))
        assertTrue(f.residual.contains("no cross-process"))
        assertTrue(f.mitigation.contains("stale generation"))
    }

    @Test fun `rate limit evidence admits the parsers are not rewired`() {
        val f = M.BY_GAP.getValue(Gap.RATE_LIMIT_SCOPE_QUOTA_PREFLIGHT)
        assertTrue(f.evidence.contains("five 429 families"))
        assertTrue(f.evidence.contains("X-RateLimit-Scope"))
        assertTrue(f.evidence.contains("92%"))
        assertTrue(f.residual.contains("does not rewire"))
        assertTrue(f.residual.contains("stale"))
        assertTrue(f.mitigation.contains("BLOCK"))
    }

    @Test fun `three ABSENT rows are repo wide zero hits`() {
        assertTrue(M.BY_GAP.getValue(Gap.CREDENTIAL_LEAK_INCIDENT).evidence.contains("0 hits"))
        assertTrue(M.BY_GAP.getValue(Gap.RFC9207_ISS_MIXUP).evidence.contains("0 hits"))
        assertTrue(M.BY_GAP.getValue(Gap.PER_REQUEST_COST_ATTRIBUTION).evidence.contains("0 hits"))
        assertTrue(M.BY_GAP.getValue(Gap.PER_KEY_HARD_BUDGET_GATE).evidence.contains("0 hits"))
    }

    @Test fun `the leak incident gap names the full 2026 checklist`() {
        val f = M.BY_GAP.getValue(Gap.CREDENTIAL_LEAK_INCIDENT)
        assertTrue(f.residual.contains("revoke"))
        assertTrue(f.residual.contains("CI logs"))
        assertTrue(f.residual.contains("root cause"))
    }

    @Test fun `the iss gap explains why PKCE does not help mix up`() {
        val f = M.BY_GAP.getValue(Gap.RFC9207_ISS_MIXUP)
        assertTrue(f.residual.contains("RFC 9207"))
        assertTrue(f.residual.contains("PKCE does not help"))
    }

    @Test fun `the hard budget gap acknowledges alert lag`() {
        val f = M.BY_GAP.getValue(Gap.PER_KEY_HARD_BUDGET_GATE)
        assertTrue(f.residual.contains("lag"))
        assertTrue(f.residual.contains("four-layer"))
    }

    @Test fun `required gates are derived from the missing capabilities`() {
        val gates = M.requiredGates()
        for (g in listOf(
            "multi_provider_oauth", "pkce_s256", "state_one_time_strict",
            "device_flow", "loopback_callback_foreground", "mcp_oauth_discovery",
            "encrypted_credential_storage", "oauth_log_redaction", "backup_credential_restore",
            "refresh_rejection_reauth", "quota_model_vendor_adapters", "quota_refresh_gate",
            "quota_display_ui", "accumulated_board11_contract",
            "refresh_single_flight", "refresh_generation", "rotation_conflict",
            "clock_skew_window", "refresh_recursion_cap", "refresh_cooldown_retry_after",
            "reauth_required_state", "refresh_audit_line", "unified_coverage_gap",
            "429_five_families", "ratelimit_scope_header", "retry_after_reset",
            "quota_preflight", "route_at_92_percent", "spend_cap_not_hard_stop",
            "quota_staleness_gap", "classifier_not_wired_to_parser",
            "credential_incident_gap", "revoke_rotation_playbook_gap",
            "rfc9207_iss_gap", "idp_mixup_gap",
            "per_request_identity_gap", "per_feature_cost_gap",
            "per_key_hard_budget_gap", "budget_alert_delay_gap",
            "multi_account_isolation_gap", "credential_scope_gap",
            "token_revocation_broadcast_gap", "revocation_blacklist_gap",
        )) {
            assertTrue("missing derived gate $g", gates.contains(g))
        }
        assertEquals(gates.size, gates.toSet().size)
        assertEquals(43, gates.size)
    }

    @Test fun `the contract line is parseable NDJSON and never claims a boundary`() {
        val j = org.json.JSONObject(M.line("gpt-5.5"))
        assertEquals("account-surface", j.getString("event"))
        assertEquals("board12-1", j.getString("policy_version"))
        assertEquals("gpt-5.5", j.getString("model"))
        assertEquals(8, j.getInt("oauth_managers"))
        assertEquals(19, j.getInt("quota_vendors"))
        assertEquals(4, j.getInt("managers_without_lock"))
        assertEquals(5, j.getInt("rate_families"))
        assertEquals(92, j.getInt("route_percent"))
        assertEquals(21, j.getInt("capabilities"))
        assertEquals(13, j.getInt("provided"))
        assertEquals(2, j.getInt("partial"))
        assertEquals(6, j.getInt("absent"))
        assertEquals(43, j.getInt("required_gates"))
        assertFalse(j.getBoolean("security_boundary"))
        assertTrue(j.getString("absent_names").contains("rfc9207_iss_mixup"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the line carries no key url or token`() {
        val s = M.line()
        assertFalse(s.contains("sk-"))
        assertFalse(s.contains("Bearer"))
        assertFalse(s.contains("https://"))
        assertFalse(s.contains("refresh_token"))
    }

    @Test fun `status and absent agree with the table`() {
        for (f in M.GAPS) assertEquals(f.gap.name, f.status, M.status(f.gap))
        assertEquals(M.GAPS.filter { it.status == Status.ABSENT }.size, M.absent().size)
    }

    @Test fun `the contract object stays pure JVM`() {
        val s = ProductionSources.read("account/contract/AccountSurfaceContract.kt")
        assertFalse(s.contains("import android."))
        assertFalse(s.contains("import org.json"))
        assertTrue(s.contains("enum class Status"))
        assertTrue(s.contains("fun requiredGates("))
        assertTrue(s.contains("security_boundary"))
        assertTrue(s.contains("MCP cross-server isolation (board 12)"))
    }

    // ---- accumulated contracts ---------------------------------------------

    @Test fun `boards 08 09 10 11 contracts keep their own version strings`() {
        assertTrue(ProductionSources.read("mcp/McpSurfaceContract.kt")
            .contains("POLICY_VERSION = \"board08-1\""))
        assertTrue(ProductionSources.read("skills/guard/SkillSurfaceContract.kt")
            .contains("POLICY_VERSION = \"board09-1\""))
        assertTrue(ProductionSources.read("memory/guard/MemorySurfaceContract.kt")
            .contains("POLICY_VERSION = \"board10-1\""))
        assertTrue(ProductionSources.read("provider/contract/ModelAccessSurfaceContract.kt")
            .contains("POLICY_VERSION = \"board11-1\""))
        assertEquals("board12-1", M.POLICY_VERSION)
    }

    @Test fun `pre existing auth contracts are still on source`() {
        val oauth = ProductionSources.read("auth/OAuthManager.kt")
        assertTrue(oauth.contains("code_challenge_method=S256"))
        assertTrue(oauth.contains("DEFAULT_FATAL_REFRESH_CODES"))
        assertTrue(oauth.contains("isRefreshRejected"))
        assertTrue(oauth.contains("Stale refresh rejection ignored"))
        assertTrue(oauth.contains("sanitizeBody"))
        val redaction = ProductionSources.read("auth/OAuthLogRedaction.kt")
        assertTrue(redaction.contains("SECRET_PARAMS"))
        assertTrue(redaction.contains("fun jsonBody("))
        val encrypted = ProductionSources.read("util/EncryptedPrefsFactory.kt")
        assertTrue(encrypted.contains("fun safeCreate("))
        val restore = ProductionSources.read("backup/BackupCredentialRestore.kt")
        assertTrue(restore.isNotBlank())
    }

    @Test fun `pre existing quota contracts are still on source`() {
        val models = ProductionSources.read("quota/QuotaModels.kt")
        assertTrue(models.contains("enum class QuotaVendor"))
        assertTrue(models.contains("spendCap"))
        assertTrue(models.contains("rateLimit"))
        assertTrue(models.contains("data class QuotaThresholds"))
        val rules = ProductionSources.read("quota/QuotaRules.kt")
        assertTrue(rules.contains("object QuotaRefreshGate"))
        assertTrue(rules.contains("ServerCooldown"))
        assertTrue(rules.contains("ForcedDebounce"))
        assertTrue(rules.contains("CredentialRejected"))
        val store = ProductionSources.read("quota/QuotaStore.kt")
        assertTrue(store.contains("fun modelView("))
        assertTrue(store.contains("fun headline("))
        val retry = ProductionSources.read("provider/RetryPolicy.kt")
        assertTrue(retry.contains("MAX_RETRIES = 3"))
        assertTrue(retry.contains("insufficient_quota"))
    }

    @Test fun `the board 11 model access wiring is untouched`() {
        val vm = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(vm.contains("ProviderWireContract.RequestShape(needsTools = true)"))
        assertTrue(vm.contains("if (!admission.admitted) continue"))
        assertTrue(vm.contains("ModelAccessSurfaceContract.line("))
        assertTrue(vm.contains("ProviderResilience.observe("))
        assertTrue(vm.contains("breaker.mustFallback"))
        assertTrue(vm.contains("classifyStreamError(chunk.stopReason, null)"))
    }

    @Test fun `the board 12 send path wiring is present`() {
        val vm = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(vm.contains("AccountSurfaceContract.line("))
        assertTrue(vm.contains("accountGuard.admissionLine(primaryQuota)"))
        assertTrue(vm.contains("accountGuard.preflight("))
        assertTrue(vm.contains("if (!quotaAdmission.admitted) continue"))
        assertTrue(vm.contains("accountGuard.classify429("))
        assertTrue(vm.contains("accountGuard.line(it)"))
        assertTrue(vm.contains("Family.SPEND_CAP"))
        assertTrue(vm.contains("Outcome.QUOTA"))
        assertTrue(vm.contains("Action.FALLBACK_MODEL"))
        assertTrue(vm.contains("Action.SWITCH_ACCOUNT"))
    }

    @Test fun `the base OAuth refresh wiring is present`() {
        val s = ProductionSources.read("auth/OAuthManager.kt")
        assertTrue(s.contains("TokenRefreshCoordinator"))
        assertTrue(s.contains("fun tokenVersionOf("))
        assertTrue(s.contains("coordinator.begin("))
        assertTrue(s.contains("coordinator.recordSuccess("))
        assertTrue(s.contains("coordinator.recordFailure("))
        assertTrue(s.contains("beginVerdict.mayProceed"))
        assertTrue(s.contains("FailureKind.INVALID_GRANT"))
        assertTrue(s.contains("FailureKind.NETWORK"))
    }

    @Test fun `the provider docs still carry the board 11 contract`() {
        val doc = listOf(File("../docs/providers.md"),
            File("docs/providers.md")).firstOrNull { it.isFile } ?: return
        val s = doc.readText()
        assertTrue(s.contains("## Model access contract (board 11)"))
        assertTrue(s.contains("20 capabilities: 15 PROVIDED / 4 PARTIAL"))
    }

    @Test fun `the security docs keep every original section and add board 12`() {
        val doc = listOf(File("../docs/security.md"),
            File("docs/security.md")).firstOrNull { it.isFile } ?: return
        val s = doc.readText()
        for (marker in listOf(
            "# 安全与审计边界", "## 一、四道边界", "## 二、命令风险分级",
            "## 三·五、数据流边界（致命三要素）", "## 五、密钥与隐私",
            "## 六、已知薄弱点", "## 九、网页抓取出口（板块 10）",
            "## MCP cross-server isolation (board 12)",
            "## 七、审计完整性（board 04）",
            "## 八、执行前策略门与覆盖声明（board 04）",
            "## 十、规则噪声报表（board 04）",
            "## 十一、测试与验证（board 04）",
            "## 十二、账号授权与配额（用户序列板块 12 / board12-1）",
            "21 项能力：13 PROVIDED / 2 PARTIAL / 6 ABSENT",
            "`requiredGates()` 从 42 增至 **43**",
            "board12-1", "4 个 manager 没有并发保护",
            "92% 发车前预路由", "security_boundary: false",
            "无真机构建", "无凭据泄露事件编排", "RFC 9207",
        )) {
            assertTrue("docs/security.md missing $marker", s.contains(marker))
        }
    }
}
