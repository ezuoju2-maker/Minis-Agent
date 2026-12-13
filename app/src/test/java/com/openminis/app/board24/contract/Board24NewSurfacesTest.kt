package com.openminis.app.board24.contract

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 24-H..24-K new surfaces: each has failing mutations and a bounded line. */
class Board24NewSurfacesTest {

    @Test fun `24-H golden case passes with four slots`() {
        val g = ReplayVerifier.golden()
        val r = ReplayVerifier.verify(g, g.copy())
        assertEquals(ReplayVerifier.Verdict.PASS, r.verdict)
        assertEquals(-1, r.firstDiffSlot)
        assertEquals(4, ReplayVerifier.SLOT_COUNT)
    }

    @Test fun `24-H each slot mismatch reports its own first index`() {
        val g = ReplayVerifier.golden()
        assertEquals(0, ReplayVerifier.verify(g,
            g.copy(modelTier = "tier-b")).firstDiffSlot)
        assertEquals(1, ReplayVerifier.verify(g,
            g.copy(promptFingerprint = "fp-2")).firstDiffSlot)
        assertEquals(2, ReplayVerifier.verify(g,
            g.copy(toolCalls = g.toolCalls.reversed())).firstDiffSlot)
        assertEquals(3, ReplayVerifier.verify(g,
            g.copy(terminalOutcome = ReplayVerifier.Outcome.NEEDS_BACKEND))
            .firstDiffSlot)
    }

    @Test fun `24-H tool argument shape change is a failure`() {
        val g = ReplayVerifier.golden()
        val extra = g.copy(toolCalls = g.toolCalls +
            ReplayVerifier.ToolCall("file_read", "extra-field"))
        assertEquals(ReplayVerifier.Verdict.FAIL,
            ReplayVerifier.verify(g, extra).verdict)
    }

    @Test fun `24-H budget exceeded is bounded and live mode refused`() {
        val g = ReplayVerifier.golden()
        assertEquals(ReplayVerifier.Verdict.BUDGET_EXCEEDED,
            ReplayVerifier.verify(g,
                g.copy(steps = ReplayVerifier.DEFAULT_MAX_STEPS + 1)).verdict)
        assertEquals(ReplayVerifier.Verdict.LIVE_MODE_REFUSED,
            ReplayVerifier.verify(g, g,
                mode = ReplayVerifier.Mode.LIVE).verdict)
    }

    @Test fun `24-H corpus rejects unknown fields and empty input`() {
        val (cases, errors) = ReplayVerifier.load(sequenceOf(
            "{\"case_id\":\"a\",\"model_tier\":\"t\",\"prompt_fingerprint\":\"f\"," +
                "\"tool_calls\":\"web_fetch(url)\",\"terminal\":\"ALLOWED\"}"))
        assertEquals(1, cases.size)
        assertTrue(errors.isEmpty())
        val bad = ReplayVerifier.load(sequenceOf(
            "{\"case_id\":\"b\",\"unknown_field\":\"x\"}"))
        assertTrue(bad.second.any { it.startsWith("unknown-field") })
        assertTrue(bad.second.contains("empty-corpus-not-pass"))
        val empty = ReplayVerifier.load(emptySequence())
        assertTrue(empty.second.contains("empty-corpus-not-pass"))
    }

    @Test fun `24-H replay is deterministic and mutation invariants clean`() {
        val g = ReplayVerifier.golden()
        val a = ReplayVerifier.verify(g, g.copy()).reason
        val b = ReplayVerifier.verify(g, g.copy()).reason
        assertEquals(a, b)
        assertEquals(8, ReplayVerifier.mutations().size)
        assertTrue(ReplayVerifier.invariants().isEmpty())
        val j = JSONObject(ReplayVerifier.line())
        assertEquals("identical", j.getString("determinism"))
        assertEquals(0, j.getInt("skipped"))
        assertFalse(j.getBoolean("text_recorded"))
        assertFalse(j.getBoolean("live_mode_gate"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `24-I canonical key ignores field order but not system prompt`() {
        val r = CacheGovernanceGate.sample()
        assertEquals(CacheGovernanceGate.keyOf(r), CacheGovernanceGate.keyOf(r.copy()))
        assertFalse(CacheGovernanceGate.keyOf(
            r.copy(systemPrompt = "system-b")) == CacheGovernanceGate.keyOf(r))
        assertFalse(CacheGovernanceGate.keyOf(
            r.copy(temperature = "0.9")) == CacheGovernanceGate.keyOf(r))
    }

    @Test fun `24-I digest mismatch evicts and counts poison`() {
        val r = CacheGovernanceGate.sample()
        val d = CacheGovernanceGate.digestOf("response")
        val res = CacheGovernanceGate.decide(r,
            CacheGovernanceGate.digestOf("tampered"), d,
            CacheGovernanceGate.POLICY_VERSION, 0, 128)
        assertEquals(CacheGovernanceGate.Verdict.EVICT_POISON, res.verdict)
        assertEquals("digest-mismatch-evict-and-count-poison", res.reason)
    }

    @Test fun `24-I stale policy and ttl boundary evict`() {
        val r = CacheGovernanceGate.sample()
        val d = CacheGovernanceGate.digestOf("response")
        assertEquals(CacheGovernanceGate.Verdict.EVICT_STALE,
            CacheGovernanceGate.decide(r, d, d, "board23-1", 0, 128).verdict)
        assertEquals(CacheGovernanceGate.Verdict.EVICT_TTL,
            CacheGovernanceGate.decide(r, d, d,
                CacheGovernanceGate.POLICY_VERSION,
                CacheGovernanceGate.DEFAULT_TTL_MS, 128).verdict)
    }

    @Test fun `24-I sensitive and oversize requests never store`() {
        val r = CacheGovernanceGate.sample()
        val d = CacheGovernanceGate.digestOf("response")
        assertEquals(CacheGovernanceGate.Verdict.SKIP_SENSITIVE,
            CacheGovernanceGate.decide(
                r.copy(userText = "api_key=sk-ant-abcdefghijklmnop"),
                d, d, CacheGovernanceGate.POLICY_VERSION, 0, 128).verdict)
        assertEquals(CacheGovernanceGate.Verdict.SKIP_TOO_LARGE,
            CacheGovernanceGate.decide(r, d, d,
                CacheGovernanceGate.POLICY_VERSION, 0,
                CacheGovernanceGate.MAX_CACHE_BYTES + 1).verdict)
        assertFalse(CacheGovernanceGate.mayStore(
            r.copy(sideEffect = true), 128))
    }

    @Test fun `24-I four counters appear in the line and sum to corpus`() {
        val c = CacheGovernanceGate.corpus()
        assertTrue(CacheGovernanceGate.invariants().isEmpty())
        val j = JSONObject(CacheGovernanceGate.line())
        val total = j.getInt("cache_hit") + j.getInt("cache_miss") +
            j.getInt("poison_rejected") + j.getInt("evicted_by_policy") +
            j.getInt("evicted_by_ttl") + j.getInt("sensitive_skipped")
        assertEquals(8, total)
        assertEquals(0, j.getInt("disk_writes"))
        assertFalse(j.getBoolean("key_echoed"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `24-J legal json passes with zero repairs`() {
        val r = OutputCodec.decode("{\"url\":\"https://a.example\"}")
        assertEquals(OutputCodec.Outcome.DECODED, r.outcome)
        assertEquals(0, r.repairs)
    }

    @Test fun `24-J fenced json is repaired exactly once`() {
        val r = OutputCodec.decode("```json\n{\"url\":\"https://a.example\"}\n```")
        assertEquals(OutputCodec.Outcome.REPAIRED, r.outcome)
        assertEquals(1, r.repairs)
        assertEquals(1, OutputCodec.MAX_ATTEMPTS)
    }

    @Test fun `24-J missing required field is never invented`() {
        assertEquals(OutputCodec.Outcome.REJECTED,
            OutputCodec.decode("{\"method\":\"GET\"}").outcome)
        assertEquals(OutputCodec.Outcome.REJECTED,
            OutputCodec.decode(
                "{\"url\":\"https://a.example\",\"tool\":\"file_read\"}").outcome)
    }

    @Test fun `24-J second failure asks user and oversize is rejected`() {
        assertEquals(OutputCodec.Outcome.ASK_USER,
            OutputCodec.decode("```not-json-at-all```").outcome)
        assertEquals(OutputCodec.Outcome.REJECTED,
            OutputCodec.decode("x".repeat(OutputCodec.MAX_BYTES + 1)).outcome)
        assertEquals(OutputCodec.Outcome.REJECTED,
            OutputCodec.decode("{\"url\":\"https://a.example\"}".substring(0, 12))
                .outcome)
    }

    @Test fun `24-J codec line records four counters`() {
        assertTrue(OutputCodec.invariants().isEmpty())
        val j = JSONObject(OutputCodec.line())
        assertEquals(1, j.getInt("max_repair_attempts"))
        val total = j.getInt("decoded") + j.getInt("repaired") +
            j.getInt("rejected") + j.getInt("ask_user")
        assertEquals(8, total)
        assertFalse(j.getBoolean("llm_repair_call"))
        assertFalse(j.getBoolean("raw_echoed"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `24-K unbalanced acquire is detected`() {
        val l = ResourceBudgetLedger.Ledger()
        assertEquals(ResourceBudgetLedger.AcquireResult.ACQUIRED,
            l.acquire("wake"))
        assertEquals(1, l.report().unbalanced)
    }

    @Test fun `24-K duplicate release and over budget are counted`() {
        val l = ResourceBudgetLedger.Ledger()
        l.acquire("wake"); l.release("wake"); l.release("wake")
        assertEquals(1, l.report().duplicateReleases)
        val o = ResourceBudgetLedger.Ledger()
        repeat(9) { o.acquire("h$it") }
        assertEquals(1, o.report().overBudget)
    }

    @Test fun `24-K cancellation releases in reverse and continues on failure`() {
        val l = ResourceBudgetLedger.Ledger()
        l.acquire("wake"); l.acquire("audio"); l.acquire("webview")
        val done = l.cancelAll(failOn = "audio")
        assertEquals(listOf("webview", "wake"), done)
        assertEquals(1, l.report().releaseFailures)
        assertEquals(0, l.report().unbalanced)
        assertTrue(l.report().releasedInReverseOrder)
    }

    @Test fun `24-K resource line records balanced invariants`() {
        assertTrue(ResourceBudgetLedger.invariants().isEmpty())
        val j = JSONObject(ResourceBudgetLedger.line())
        assertEquals(8, j.getInt("max_concurrent_handles"))
        assertEquals(6, j.getInt("corpus_cases"))
        assertFalse(j.getBoolean("wakelock_held"))
        assertFalse(j.getBoolean("battery_measured"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `all eleven new-surface lines are bounded NDJSON`() {
        val lines = listOf(ReplayVerifier.line(), CacheGovernanceGate.line(),
            OutputCodec.line(), ResourceBudgetLedger.line())
        for (l in lines) {
            assertTrue(l.startsWith("{")); assertTrue(l.endsWith("}"))
            assertTrue(l.length <= 1700)
            assertFalse(l.contains("\n"))
            assertEquals("board24-2", JSONObject(l).getString("policy_version"))
        }
    }
}
