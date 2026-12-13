package com.openminis.app.diagnostics.contract

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsDecisionsTest {

    private val F = EvidenceFieldGate
    private val C = RedactionMutationCorpus
    private val T = TraceReverseIndex
    private val R = AuditRotationLinker
    private val D = DiagnosticsDocsTruth
    private val M = MetricRegistryLite
    private val S = SloDenominatorModel

    @Test fun `four event types define their required fields`() {
        assertEquals(4, F.EVENT_TYPES)
        assertEquals(4, EvidenceFieldGate.EventType.ALL.size)
        assertEquals(4, F.samples().size)
        assertTrue(EvidenceFieldGate.EventType.ALL.all { it.required.contains("event") })
        assertTrue(EvidenceFieldGate.EventType.ALL.all { it.required.contains("security_boundary") })
        assertEquals(29, EvidenceFieldGate.EventType.ALL.sumOf { it.required.size })
    }

    @Test fun `every sample line passes the completeness gate`() {
        for ((i, line) in F.samples().withIndex()) {
            val r = F.verify(line)
            assertTrue("sample $i: ${r.verdict}", r.pass)
            assertTrue(r.missing.isEmpty())
            assertTrue(r.sensitiveFound.isEmpty())
        }
        assertEquals(1.0, F.line().let { JSONObject(it).getDouble("field_completeness") }, 0.0)
    }

    @Test fun `dropping chain_seq is reported as missing required`() {
        val line = F.sample(EvidenceFieldGate.EventType.REQUEST_FINISHED)
            .replace("\"chain_seq\":", "\"zz_chain_seq\":")
        val r = F.verify(line)
        assertEquals(EvidenceFieldGate.Verdict.MISSING_REQUIRED, r.verdict)
        assertTrue(r.missing.contains("chain_seq"))
        assertFalse(r.pass)
    }

    @Test fun `a sensitive key is a leak even when other fields are present`() {
        val line = F.sample(EvidenceFieldGate.EventType.SURFACE).removeSuffix("}") +
            ",\"password\":\"sample\"}"
        val r = F.verify(line)
        assertEquals(EvidenceFieldGate.Verdict.SENSITIVE_LEAK, r.verdict)
        assertTrue(r.sensitiveFound.contains("password"))
    }

    @Test fun `unknown events are not silently accepted`() {
        assertEquals(EvidenceFieldGate.Verdict.UNKNOWN_EVENT, F.verify("{\"event\":\"other\"}").verdict)
    }

    @Test fun `one thousand field fuzz cases have zero missed detections`() {
        val (checked, missed) = F.fuzz()
        assertEquals(1000, checked)
        assertEquals(0, missed)
        val j = JSONObject(F.line())
        assertEquals(1000, j.getInt("fuzz_cases"))
        assertEquals(0, j.getInt("fuzz_missed"))
        assertEquals(7, j.getInt("sensitive_keys"))
        assertFalse(j.getBoolean("line_in_audit"))
        assertTrue(j.getBoolean("no_uploader"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the corpus has thirty three cases over eleven rules`() {
        assertEquals(33, C.CASE_COUNT)
        assertEquals(33, C.CORPUS.size)
        assertEquals(11, C.RULE_COUNT)
        assertEquals(11, C.RULE_LABELS.size)
        assertEquals(4, C.ENTRY_POINTS)
        assertEquals(C.CORPUS.map { it.label }.toSet().size, C.CORPUS.size)
        assertEquals(setOf(0, 1, 2, 3), C.CORPUS.map { it.entry }.toSet())
        assertEquals((0..10).toSet(), C.CORPUS.map { it.rule }.toSet())
    }

    @Test fun `the corpus has zero leaks and a full mutation score`() {
        val r = C.evaluate()
        assertEquals(33, r.cases)
        assertEquals(46, r.assertions)
        assertEquals(0, r.leaks)
        assertEquals(0, r.whitelistKills)
        assertEquals(11, r.mutationKills)
        assertEquals(1.0, r.mutationScore, 0.0)
        assertTrue(r.clean)
    }

    @Test fun `removing a rule leaves its cases unredacted`() {
        val removed = (0 until C.RULE_COUNT).toSet() - 4
        val leaked = C.CORPUS.filter { it.rule == 4 }
            .count { C.redactModel(it.injected, removed).contains(it.injected) }
        assertEquals(3, leaked)
        assertFalse(C.evaluate(removed).clean)
    }

    @Test fun `the corpus line discloses that it is a model`() {
        val j = JSONObject(C.line())
        assertEquals("redaction-mutation-corpus", j.getString("event"))
        assertEquals(11, j.getInt("rule_count"))
        assertEquals(33, j.getInt("cases"))
        assertEquals(4, j.getInt("entry_points"))
        assertEquals(0, j.getInt("leaks"))
        assertEquals(1.0, j.getDouble("mutation_score"), 0.0)
        assertTrue(j.getBoolean("model_only"))
        assertFalse(j.getBoolean("production_redactor_modified"))
        assertFalse(j.getBoolean("sample_in_audit"))
        assertTrue(j.getBoolean("no_uploader"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the reverse index is bounded and keeps the join keys`() {
        val idx = T.build(1000)
        assertEquals(4096, idx.capacity)
        assertEquals(1000, idx.entries.size)
        assertEquals(0, idx.dropCount)
        assertEquals(2, T.JOIN_KEYS)
        assertTrue(idx.uniqueEventIds)
        assertEquals(1, idx.orphans().size)
    }

    @Test fun `overflow is counted instead of silently overwritten`() {
        val idx = T.build(5000)
        assertEquals(4096, idx.entries.size)
        assertEquals(904, idx.dropCount)
    }

    @Test fun `one thousand reverse lookups hit and deletion produces a gap`() {
        val ok = T.replay()
        assertEquals(1000, ok.rows)
        assertEquals(1000, ok.hits)
        assertEquals(0, ok.gaps)
        assertTrue(ok.clean)
        val mutated = T.replay(mutate = true)
        assertEquals(1, mutated.gaps)
        assertFalse(mutated.clean)
        val j = JSONObject(T.line())
        assertEquals(1000, j.getInt("replay_hits"))
        assertEquals(0, j.getInt("seq_gaps"))
        assertFalse(j.getBoolean("id_in_audit"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the rotation chain is continuous and a tamper turns red`() {
        val r = R.verify(R.build())
        assertEquals(AuditRotationLinker.Verdict.CONTINUOUS, r.verdict)
        assertEquals(800, r.rows)
        assertEquals(4, r.segments)
        assertEquals(0, r.gaps)
        assertEquals(0, r.breaks)
        assertTrue(r.continued)
        assertTrue(R.mutationRed())
        val bad = R.verify(R.build(mutate = true))
        assertTrue(bad.verdict != AuditRotationLinker.Verdict.CONTINUOUS)
        assertTrue(bad.gaps > 0 || bad.breaks > 0)
    }

    @Test fun `the rotation line is a bounded model with a mutation control`() {
        val j = JSONObject(R.line())
        assertEquals("audit-rotation-linker", j.getString("event"))
        assertEquals(2 * 1024 * 1024, j.getInt("rotate_bytes"))
        assertEquals(800, j.getInt("rows"))
        assertEquals("continuous", j.getString("verdict"))
        assertEquals(0, j.getInt("seq_gaps"))
        assertEquals(0, j.getInt("hash_breaks"))
        assertTrue(j.getBoolean("continued"))
        assertTrue(j.getBoolean("mutation_red"))
        assertTrue(j.getBoolean("model_only"))
        assertFalse(j.getBoolean("hash_in_audit"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the doc truth gate reports the three missing artifacts`() {
        val d = D.shipped()
        assertEquals(DiagnosticsDocsTruth.Verdict.MISSING_ARTIFACT, d.verdict)
        assertEquals(3, D.REQUIRED_ARTIFACTS)
        assertEquals(3, d.missing.size)
        assertEquals(181, d.docLinesAtHead)
        assertEquals(229, d.docLinesLocal)
        assertTrue(d.driftRecorded)
        assertFalse(d.contractRewritten)
        assertEquals(DiagnosticsDocsTruth.Verdict.DOC_LINE_DRIFT, D.readyModel().verdict)
    }

    @Test fun `the doc truth line never rewrites the shipped contract`() {
        val j = JSONObject(D.line())
        assertEquals("diagnostics-docs-truth", j.getString("event"))
        assertEquals("missing_artifact", j.getString("verdict"))
        assertEquals(3, j.getInt("required_artifacts"))
        assertEquals(0, j.getInt("present"))
        assertEquals(3, j.getInt("missing"))
        assertEquals(229, j.getInt("doc_lines_local"))
        assertTrue(j.getBoolean("line_drift_recorded"))
        assertFalse(j.getBoolean("contract_rewritten"))
        assertFalse(j.getBoolean("shipped_contract_rewritten"))
        assertFalse(j.getBoolean("path_in_audit"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `ten thousand distinct labels drop at the cardinality bound`() {
        val (labels, dropped) = M.cardinalityReplay()
        assertEquals(64, labels)
        assertEquals(9936, dropped)
        val j = JSONObject(M.line())
        assertEquals(64, j.getInt("label_limit"))
        assertEquals(64, j.getInt("buckets"))
        assertEquals(64, j.getInt("cardinality_replay_labels"))
        assertEquals(9936, j.getInt("cardinality_replay_dropped"))
        assertFalse(j.getBoolean("exporter_present"))
        assertFalse(j.getBoolean("otlp_receiver_present"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the histogram percentiles are reproducible`() {
        val r = M.registry()
        repeat(100) { r.record("label", 100L, true) }
        repeat(100) { r.record("label", 900L, it % 2 == 0) }
        val s = r.snapshot()
        assertEquals(200, s.samples)
        assertEquals(50, s.errors)
        assertTrue(s.hasSamples)
        assertEquals(250L, s.p50Ms)
        assertTrue(s.p95Ms >= s.p50Ms)
        assertTrue(s.p99Ms >= s.p95Ms)
    }

    @Test fun `an empty registry has no samples`() {
        assertFalse(M.registry().snapshot().hasSamples)
        assertEquals(0L, M.registry().snapshot().p50Ms)
    }

    @Test fun `the slo denominator pairs events and consumes the full budget`() {
        val r = S.fold(S.corpus())
        assertEquals(20000, r.emitted)
        assertEquals(10000, r.valid)
        assertEquals(9900, r.good)
        assertEquals(100, r.bad)
        assertEquals(0, r.duplicates)
        assertEquals(0, r.orphans)
        assertEquals(3, r.windows.size)
        assertEquals(0.01, r.errorBudget, 1e-9)
        assertEquals(1.0, r.budgetConsumed, 1e-9)
        assertTrue(r.denominatorNonEmpty)
    }

    @Test fun `duplicates and orphan finishes do not enter the denominator`() {
        val base = S.corpus(100, 5).toMutableList()
        base.add(base.first().copy())
        base.add(SloDenominatorModel.Event("orphan-000001", 10L, "request_finished", true))
        val r = S.fold(base)
        assertEquals(1, r.duplicates)
        assertEquals(1, r.orphans)
        assertEquals(100, r.valid)
        assertEquals(95, r.good)
    }

    @Test fun `the slo line states that no real window was measured`() {
        val j = JSONObject(S.line())
        assertEquals("slo-denominator-model", j.getString("event"))
        assertEquals(10000, j.getInt("valid"))
        assertEquals(100, j.getInt("bad"))
        assertEquals(3, j.getInt("windows"))
        assertEquals(1.0, j.getDouble("budget_consumed"), 1e-9)
        assertEquals(10000, j.getInt("board19_event_emitted"))
        assertTrue(j.getBoolean("denominator_non_empty"))
        assertFalse(j.getBoolean("window_measured"))
        assertTrue(j.getBoolean("model_only"))
        assertFalse(j.getBoolean("security_boundary"))
    }
}
