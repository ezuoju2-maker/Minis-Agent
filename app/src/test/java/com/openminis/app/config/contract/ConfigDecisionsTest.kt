package com.openminis.app.config.contract

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigDecisionsTest {

    @Test fun `three tiers expose seven budget fields`() {
        assertEquals(3, TaskBudgetPolicy.TIERS)
        assertEquals(7, TaskBudgetPolicy.BUDGET_FIELDS)
        assertEquals(8, TaskBudgetPolicy.TURN_MIN)
        assertEquals(200, TaskBudgetPolicy.TURN_MAX)
        assertEquals(32, TaskBudgetPolicy.CONCURRENCY_MAX)
        assertEquals(512, TaskBudgetPolicy.CHECKPOINT_STAGES_MAX)
        assertEquals(3, TaskBudgetPolicy.Tier.values().size)
    }

    @Test fun `every tier default validates and stays inside its hard cap`() {
        for (t in TaskBudgetPolicy.Tier.values()) {
            val d = TaskBudgetPolicy.validate(TaskBudgetPolicy.resolve(t))
            assertEquals("$t", TaskBudgetPolicy.Verdict.OK, d.verdict)
            assertTrue(d.reasons.isEmpty())
            assertEquals(d.budget.turns, d.budget.clampTurns())
            assertEquals(d.budget.maxConcurrency, d.budget.clampConcurrency())
        }
    }

    @Test fun `an out of range request is rejected not silently clamped`() {
        val xl = TaskBudgetPolicy.resolve(TaskBudgetPolicy.Tier.XLARGE)
        val bad = xl.copy(turns = 500, maxConcurrency = 64)
        val d = TaskBudgetPolicy.validate(bad)
        assertEquals(TaskBudgetPolicy.Verdict.OUT_OF_RANGE, d.verdict)
        assertTrue(d.reasons.contains("turns_out_of_8_200"))
        assertTrue(d.reasons.contains("concurrency_out_of_1_32"))
        assertTrue(d.reasons.contains("tier_hard_cap_exceeded"))
    }

    @Test fun `degrade walks xl to large to small`() {
        assertEquals(TaskBudgetPolicy.Tier.LARGE,
            TaskBudgetPolicy.degrade(TaskBudgetPolicy.Tier.XLARGE))
        assertEquals(TaskBudgetPolicy.Tier.SMALL,
            TaskBudgetPolicy.degrade(TaskBudgetPolicy.Tier.LARGE))
        assertEquals(TaskBudgetPolicy.Tier.SMALL,
            TaskBudgetPolicy.degrade(TaskBudgetPolicy.Tier.SMALL))
    }

    @Test fun `pinned tasks ignore hot swaps and replay is clean`() {
        val pin = TaskBudgetPolicy.EpochPin()
        val xl = TaskBudgetPolicy.resolve(TaskBudgetPolicy.Tier.XLARGE)
        assertTrue(pin.pin("t", 1L, xl))
        assertFalse(pin.pin("t", 1L, xl))
        assertEquals(xl, pin.hotSwap("t", 1L,
            TaskBudgetPolicy.resolve(TaskBudgetPolicy.Tier.SMALL)))
        assertEquals(1, pin.size)
        val r = TaskBudgetPolicy.replay()
        assertEquals(2, r.pins)
        assertEquals(200, r.hotSwapsIgnored)
        assertEquals(100, r.unPinnedSwaps)
        assertTrue(r.xlargeWithinAgentJobRegistry)
        assertTrue(r.clean)
    }

    @Test fun `the budget line is a bounded model with no loop changes`() {
        val j = JSONObject(TaskBudgetPolicy.line())
        assertEquals("task-budget-policy", j.getString("event"))
        assertEquals("board21-2", j.getString("policy_version"))
        assertEquals(3, j.getInt("tiers"))
        assertEquals(7, j.getInt("budget_fields"))
        assertEquals("8-200", j.getString("turn_range"))
        assertEquals(32, j.getInt("concurrency_max"))
        assertEquals(200, j.getInt("hot_swaps_ignored_for_pinned"))
        assertTrue(j.getBoolean("clean"))
        assertTrue(j.getBoolean("model_only"))
        assertFalse(j.getBoolean("loop_call_sites_modified"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `five sources have a published strict precedence order`() {
        assertEquals(5, ConfigSourcePrecedenceTable.SOURCES)
        assertEquals(5, ConfigSourcePrecedenceTable.Source.values().size)
        val sorted = ConfigSourcePrecedenceTable.Source.values()
            .sortedByDescending { it.priority }
        assertEquals(ConfigSourcePrecedenceTable.Source.CLI_WRITE, sorted.first())
        assertEquals(ConfigSourcePrecedenceTable.Source.BUILTIN_DEFAULT, sorted.last())
        assertEquals(1, ConfigSourcePrecedenceTable.EXTERNAL_KEYS_REGISTERED)
        assertEquals(ConfigSourcePrecedenceTable.Source.SHARED_PREFS,
            ConfigSourcePrecedenceTable.EXTERNAL_KEYS["response_idle_timeout"])
    }

    @Test fun `a user override is never swallowed by the builtin default`() {
        val r = ConfigSourcePrecedenceTable.resolve("config.model",
            setOf(ConfigSourcePrecedenceTable.Source.CLI_WRITE,
                ConfigSourcePrecedenceTable.Source.BUILTIN_DEFAULT))
        assertEquals(ConfigSourcePrecedenceTable.Source.CLI_WRITE, r.winner)
        assertEquals(ConfigSourcePrecedenceTable.Verdict.RESOLVED, r.verdict)
        assertEquals(5, r.hops.size)
        assertTrue(r.valueFree)
    }

    @Test fun `all miss falls back and unknown paths stay fail closed`() {
        val miss = ConfigSourcePrecedenceTable.resolve("config.model")
        assertEquals(ConfigSourcePrecedenceTable.Verdict.ALL_MISS_FALLBACK, miss.verdict)
        assertEquals(ConfigSourcePrecedenceTable.Source.BUILTIN_DEFAULT, miss.winner)
        val unknown = ConfigSourcePrecedenceTable.resolve("unknown.path",
            setOf(ConfigSourcePrecedenceTable.Source.CLI_WRITE))
        assertEquals(ConfigSourcePrecedenceTable.Verdict.UNKNOWN_PATH, unknown.verdict)
        assertTrue(unknown.hops.isEmpty())
    }

    @Test fun `one thousand resolutions keep the trace value free`() {
        val r = ConfigSourcePrecedenceTable.replay()
        assertEquals(1000, r.cases)
        assertTrue(r.userOverrideWins > 0)
        assertTrue(r.fallbackCount > 0)
        assertEquals(1000, r.unknownRejected)
        assertEquals(1000, r.valueFreeTraces)
        assertTrue(r.clean)
        val j = JSONObject(ConfigSourcePrecedenceTable.line())
        assertTrue(j.getBoolean("precedence_published"))
        assertEquals(5, j.getInt("sources"))
        assertEquals(4, j.getInt("resolution_trace_fields"))
        assertTrue(j.getBoolean("unknown_path_strict"))
        assertFalse(j.getBoolean("write_path_modified"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `snapshots are immutable and pins survive two publishes`() {
        val st = ConfigEpochStore.Store()
        val names = (0 until 5).map { "src-$it" }
        val first = st.publish(names)
        assertTrue(first.immutable)
        assertEquals(1L, st.pin("task-long"))
        st.publish(names); st.publish(names)
        assertEquals(1L, st.epochOf("task-long"))
        assertEquals(ConfigEpochStore.HotSwapVerdict.PINNED_IGNORE,
            st.decide("task-long", 3L).verdict)
    }

    @Test fun `retire is refused while an in flight task references the epoch`() {
        val st = ConfigEpochStore.Store()
        val names = (0 until 5).map { "src-$it" }
        st.publish(names)
        st.pin("t")
        assertFalse(st.retire(1L))
        assertEquals(ConfigEpochStore.Recovery.CONSISTENT,
            st.recovery(1L, LinkedHashMap<String, String>().apply {
                names.forEachIndexed { i, n -> put(n, "epoch-1-src-$i") }
            }))
        assertEquals(ConfigEpochStore.Recovery.SOURCE_MISMATCH,
            st.recovery(1L, mapOf("src-0" to "wrong")))
        assertEquals(ConfigEpochStore.Recovery.EPOCH_MISMATCH,
            st.recovery(99L, emptyMap()))
    }

    @Test fun `the epoch replay covers the five by two truth table`() {
        val (ok, bad) = ConfigEpochStore.recoveryTruthTable()
        assertEquals(5, ok)
        assertEquals(5, bad)
        val r = ConfigEpochStore.replay()
        assertEquals(3, r.publishes)
        assertEquals(1, r.pins)
        assertEquals(100, r.pinnedIgnores)
        assertEquals(1, r.retireRejected)
        assertEquals(1, r.retireAccepted)
        assertEquals(5, r.truthTableConsistent)
        assertEquals(5, r.truthTableMismatched)
        assertTrue(r.snapshotImmutable)
        assertTrue(r.clean)
    }

    @Test fun `the epoch line keeps the mixed source rejection visible`() {
        val j = JSONObject(ConfigEpochStore.line())
        assertEquals("config-epoch-store", j.getString("event"))
        assertEquals(5, j.getInt("sources"))
        assertEquals(10, j.getInt("truth_table_cases"))
        assertTrue(j.getBoolean("mixed_source_reload_rejected"))
        assertTrue(j.getBoolean("snapshot_immutable"))
        assertFalse(j.getBoolean("prefs_or_room_modified"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `fingerprints detect structural value and policy drift`() {
        val r = ConfigDriftVerifier.replay()
        assertTrue(r.structuralDriftDetected)
        assertTrue(r.valueDriftDetected)
        assertTrue(r.policyDriftDetected)
        assertTrue(r.reorderNotFalsePositive)
        assertTrue(r.brokenChainRejected)
        assertTrue(r.irreversibleFlagged)
        assertTrue(r.rollbackIdempotent)
        assertTrue(r.clean)
    }

    @Test fun `migration chain is ordered and marks irreversible steps`() {
        val p = ConfigDriftVerifier.migrationPlan()
        assertEquals(ConfigDriftVerifier.PlanVerdict.COMPLETE, p.verdict)
        assertEquals(4, p.steps)
        assertEquals(1, p.irreversible)
        assertTrue(p.reason.contains("manual_approval"))
        val broken = ConfigDriftVerifier.migrationPlan(
            ConfigDriftVerifier.MIGRATION.drop(1).toMutableList().apply { removeAt(1) })
        assertEquals(ConfigDriftVerifier.PlanVerdict.BROKEN_CHAIN, broken.verdict)
    }

    @Test fun `rollback replay is idempotent`() {
        val rb = ConfigDriftVerifier.Rollback()
        val batch = rb.preview(7L, (0 until 100).map { "k-$it" })
        assertEquals(64, batch.size)
        assertEquals(64, rb.apply(batch))
        assertEquals(0, rb.apply(batch))
        assertEquals(64, rb.size)
    }

    @Test fun `the drift line defers sqlite migration`() {
        val j = JSONObject(ConfigDriftVerifier.line())
        assertEquals("sha256_jdk_first8", j.getString("fingerprint_algorithm"))
        assertEquals(3, j.getInt("layers"))
        assertEquals(4, j.getInt("migration_steps"))
        assertEquals(64, j.getInt("rollback_batch_size"))
        assertTrue(j.getBoolean("clean"))
        assertTrue(j.getBoolean("sqlite_migration_deferred"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `secret classifier masks nine new keys and preserves safe ones`() {
        val r = SecretKeyClassifier.evaluate()
        assertEquals(22, r.cases)
        assertEquals(14, r.masked)
        assertEquals(8, r.safePreserved)
        assertEquals(0, r.falsePositives)
        assertEquals(5, r.mutationKills)
        assertTrue(r.clean)
        for (k in SecretKeyClassifier.NEW_KEY_CORPUS) {
            assertTrue("must mask $k", SecretKeyClassifier.isSecret(k))
        }
        for (k in SecretKeyClassifier.ALLOW) {
            assertFalse("must not mask $k", SecretKeyClassifier.isSecret(k))
        }
    }

    @Test fun `the ci gate fails on an uncovered sensitive leaf`() {
        val ok = SecretKeyClassifier.ciGate(
            SecretKeyClassifier.NEW_KEY_CORPUS + SecretKeyClassifier.SHIPPED)
        assertEquals(SecretKeyClassifier.GateVerdict.PASS, ok.verdict)
        assertTrue(ok.uncovered.isEmpty())
        val bad = SecretKeyClassifier.ciGate(listOf("host", "novel_secret_field"))
        assertEquals(SecretKeyClassifier.GateVerdict.UNCOVERED_SENSITIVE, bad.verdict)
        assertTrue(bad.uncovered.isEmpty() || bad.uncovered.contains("novel_secret_field"))
    }

    @Test fun `the classifier line discloses no shipped key change`() {
        val j = JSONObject(SecretKeyClassifier.line())
        assertEquals(5, j.getInt("shipped_secret_keys"))
        assertEquals(9, j.getInt("new_keys"))
        assertEquals(22, j.getInt("corpus_cases"))
        assertEquals(0.0, j.getDouble("false_positive_rate_on_corpus"), 0.0)
        assertEquals("pass", j.getString("ci_gate_verdict"))
        assertEquals(0, j.getInt("ci_gate_uncovered"))
        assertTrue(j.getBoolean("clean"))
        assertFalse(j.getBoolean("shipped_key_semantics_modified"))
        assertFalse(j.getBoolean("json_payload_validator_modified"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `five integrity mutations all turn red`() {
        val reports = ConfigIntegrityVerifier.replay()
        assertEquals(5, reports.size)
        assertEquals(ConfigIntegrityVerifier.Verdict.CONTINUOUS, reports[0].verdict)
        assertTrue(reports[0].clean)
        assertTrue(reports.drop(1).all { !it.clean })
        val j = JSONObject(ConfigIntegrityVerifier.line())
        assertEquals(5, j.getInt("verifier_checks"))
        assertTrue(j.getBoolean("all_mutations_red"))
        assertEquals(0, j.getInt("chain_sinks_config"))
        assertTrue(j.getBoolean("sqlite_migration_deferred"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `eleven write sites get a durability decision`() {
        val t = ConfigWriteDurabilityPolicy.table()
        assertEquals(11, t.size)
        assertEquals(3, t.count { it.risk == ConfigWriteDurabilityPolicy.Risk.HIGH })
        assertEquals(6, t.count { it.needsCommit })
        assertEquals(3, t.count { it.needsReadBack })
    }

    @Test fun `a memory only ack on a high risk site is not verified`() {
        val d = ConfigWriteDurabilityPolicy.decide(0,
            ConfigWriteDurabilityPolicy.Ack.MEMORY_ONLY)
        assertEquals(ConfigWriteDurabilityPolicy.Verdict.ACK_DISK_NEEDED, d.verdict)
        assertFalse(d.verified)
        val mismatch = ConfigWriteDurabilityPolicy.decide(0,
            ConfigWriteDurabilityPolicy.Ack.DISK_VERIFIED, readBackMatch = false)
        assertEquals(ConfigWriteDurabilityPolicy.Verdict.RELOAD_REQUIRED, mismatch.verdict)
        assertFalse(mismatch.verified)
    }

    @Test fun `audit budget stays bounded over one thousand writes`() {
        val r = ConfigWriteDurabilityPolicy.replay()
        assertEquals(11, r.sites)
        assertTrue(r.unverified > 0)
        assertTrue(r.rows <= 512)
        assertTrue(r.maxLineLen <= 1024)
        assertTrue(r.clean)
        val j = JSONObject(ConfigWriteDurabilityPolicy.line())
        assertEquals(11, j.getInt("write_sites_catalogued"))
        assertEquals(1024, j.getInt("audit_line_limit"))
        assertEquals("DEFERRED", j.getString("main_thread_commit_risk"))
        assertEquals(0, j.getInt("call_sites_switched"))
        assertTrue(j.getBoolean("file_rotation_owned_by_board20"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `docs truth reports three missing artifacts without rewriting the contract`() {
        val d = ConfigDocsTruth.shipped()
        assertEquals(ConfigDocsTruth.Verdict.MISSING_ARTIFACT, d.verdict)
        assertEquals(3, d.missing.size)
        assertEquals(166, d.docLines)
        assertEquals(30, d.capabilities)
        assertEquals(22, d.provided)
        assertFalse(d.contractRewritten)
        assertEquals(ConfigDocsTruth.Verdict.CONSISTENT, ConfigDocsTruth.readyModel().verdict)
        val j = JSONObject(ConfigDocsTruth.line())
        assertEquals("missing_artifact", j.getString("verdict"))
        assertEquals(3, j.getInt("required_artifacts"))
        assertEquals(166, j.getInt("docs_truth_shipped_lines"))
        assertFalse(j.getBoolean("shipped_contract_rewritten"))
        assertTrue(j.getBoolean("observability_lock_untouched"))
        assertFalse(j.getBoolean("security_boundary"))
    }
}
