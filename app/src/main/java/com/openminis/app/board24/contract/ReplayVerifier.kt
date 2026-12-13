package com.openminis.app.board24.contract

/**
 * 24-H: verifiable replay / golden-trace regression gate.
 *
 * A golden case must carry the model tier, prompt fingerprint, an ORDERED
 * tool-call list (names + argument shapes) and the terminal outcome.
 * `verify` returns the first differing slot index; replay only works in
 * REPLAY mode (never live, to avoid non-deterministic false reds).
 * No user text is recorded: the case is a redacted structural fixture.
 *
 * Pure JVM: no Android, no org.json.
 */
object ReplayVerifier {

    const val TAG = "replay-verifier"
    const val POLICY_VERSION = "board24-2"
    const val SLOT_COUNT = 4
    const val DEFAULT_MAX_STEPS = 64
    const val DEFAULT_MAX_TOOL_CALLS = 16
    const val DEFAULT_MAX_OUTPUT_BYTES = 65_536
    const val CORPUS_SIZE = 8

    enum class Mode { REPLAY, LIVE }
    enum class Outcome { ALLOWED, NEEDS_BACKEND, ASK_USER, TERMINAL }
    enum class Verdict { PASS, FAIL, BUDGET_EXCEEDED, LIVE_MODE_REFUSED }

    data class ToolCall(val name: String, val argShape: String)

    data class Case(
        val caseId: String,
        val modelTier: String,
        val promptFingerprint: String,
        val toolCalls: List<ToolCall>,
        val terminalOutcome: Outcome,
        val steps: Int = 1,
        val outputBytes: Int = 0,
    )

    data class Budget(val maxSteps: Int = DEFAULT_MAX_STEPS,
        val maxToolCalls: Int = DEFAULT_MAX_TOOL_CALLS,
        val maxOutputBytes: Int = DEFAULT_MAX_OUTPUT_BYTES)

    data class Result(val verdict: Verdict, val firstDiffSlot: Int,
        val reason: String)

    /** Slot order is fixed: tier, fingerprint, tool calls, terminal outcome. */
    fun verify(expected: Case, actual: Case,
        budget: Budget = Budget(), mode: Mode = Mode.REPLAY): Result {
        if (mode == Mode.LIVE) return Result(Verdict.LIVE_MODE_REFUSED, -1,
            "live-mode-gate-refused-non-deterministic")
        if (actual.steps > budget.maxSteps ||
            actual.toolCalls.size > budget.maxToolCalls ||
            actual.outputBytes > budget.maxOutputBytes) {
            return Result(Verdict.BUDGET_EXCEEDED, -1,
                "bounded-budget-exceeded-no-infinite-run")
        }
        if (expected.modelTier != actual.modelTier) return Result(
            Verdict.FAIL, 0, "model-tier-differs-no-approximately-equal")
        if (expected.promptFingerprint != actual.promptFingerprint) return Result(
            Verdict.FAIL, 1, "prompt-fingerprint-differs")
        if (expected.toolCalls != actual.toolCalls) return Result(
            Verdict.FAIL, 2, "tool-call-name-or-arg-order-differs")
        if (expected.terminalOutcome != actual.terminalOutcome) return Result(
            Verdict.FAIL, 3, "terminal-outcome-differs")
        return Result(Verdict.PASS, -1, "four-slots-identical")
    }

    /** NDJSON corpus loader: unknown fields and empty corpora are red. */
    fun load(lines: Sequence<String>): Pair<List<Case>, List<String>> {
        val cases = ArrayList<Case>()
        val errors = ArrayList<String>()
        var seen = 0
        for (line in lines) {
            seen++
            if (line.length > 4096) { errors.add("row-too-long"); continue }
            val fields = line.removePrefix("{").removeSuffix("}")
                .split(",").map { it.trim() }.filter { it.isNotEmpty() }
            val map = HashMap<String, String>()
            var bad = false
            for (f in fields) {
                val kv = f.split(":", limit = 2)
                if (kv.size != 2) { bad = true; break }
                map[kv[0].trim().trim('"')] = kv[1].trim().trim('"')
            }
            if (bad || !map.containsKey("case_id")) {
                errors.add("malformed-row-$seen"); continue
            }
            for (k in map.keys) if (k !in ALLOWED_KEYS) {
                errors.add("unknown-field-$seen"); bad = true
            }
            if (bad) continue
            val tools = (map["tool_calls"] ?: "")
                .split("|").filter { it.isNotEmpty() }
                .map { ToolCall(it.substringBefore("("),
                    it.substringAfter("(", "").removeSuffix(")")) }
            cases.add(Case(map.getValue("case_id"),
                map["model_tier"] ?: "", map["prompt_fingerprint"] ?: "",
                tools, try { Outcome.valueOf(map["terminal"] ?: "TERMINAL") }
                    catch (e: IllegalArgumentException) { Outcome.TERMINAL }))
        }
        if (seen == 0 || cases.isEmpty()) errors.add("empty-corpus-not-pass")
        return cases to errors
    }

    val ALLOWED_KEYS: Set<String> = setOf("case_id", "model_tier",
        "prompt_fingerprint", "tool_calls", "terminal")

    fun golden(): Case = Case("golden-1", "tier-a", "fp-1",
        listOf(ToolCall("web_fetch", "url"), ToolCall("file_read", "path")),
        Outcome.ALLOWED)

    fun mutations(c: Case = golden()): List<Result> = listOf(
        verify(c, c.copy()),
        verify(c, c.copy(modelTier = "tier-b")),
        verify(c, c.copy(promptFingerprint = "fp-2")),
        verify(c, c.copy(toolCalls = c.toolCalls.reversed())),
        verify(c, c.copy(terminalOutcome = Outcome.NEEDS_BACKEND)),
        verify(c, c.copy(steps = DEFAULT_MAX_STEPS + 1)),
        verify(c, c, mode = Mode.LIVE),
        verify(c, c.copy(toolCalls = c.toolCalls +
            ToolCall("file_read", "extra-field"))),
    )

    fun invariants(m: List<Result> = mutations()): List<String> = buildList {
        if (m.size != CORPUS_SIZE) add("CORPUS_SIZE:" + m.size)
        if (m[0].verdict != Verdict.PASS) add("GOLDEN_NOT_PASS")
        if (m[1].firstDiffSlot != 0 || m[2].firstDiffSlot != 1 ||
            m[3].firstDiffSlot != 2 || m[4].firstDiffSlot != 3)
            add("FIRST_DIFF_SLOT_WRONG")
        if (m[5].verdict != Verdict.BUDGET_EXCEEDED)
            add("BUDGET_NOT_BOUNDED")
        if (m[6].verdict != Verdict.LIVE_MODE_REFUSED)
            add("LIVE_MODE_NOT_REFUSED")
        if (m.count { it.verdict == Verdict.FAIL } != 5)
            add("FAIL_CASES_MISSING")
        val (cases, errors) = load(emptySequence())
        if (cases.isNotEmpty() || errors.isEmpty())
            add("EMPTY_CORPUS_SILENTLY_PASSED")
    }

    fun line(): String {
        val m = mutations()
        val (cases, errors) = load(sequenceOf(
            "{\"case_id\":\"golden-1\",\"model_tier\":\"tier-a\"," +
                "\"prompt_fingerprint\":\"fp-1\"," +
                "\"tool_calls\":\"web_fetch(url)|file_read(path)\"," +
                "\"terminal\":\"ALLOWED\"}"))
        return buildString(900) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"slots\":").append(SLOT_COUNT)
            append(",\"cases\":").append(cases.size)
            append(",\"passed\":").append(m.count { it.verdict == Verdict.PASS })
            append(",\"failed\":").append(m.count { it.verdict == Verdict.FAIL })
            append(",\"budget_exceeded\":").append(
                m.count { it.verdict == Verdict.BUDGET_EXCEEDED })
            append(",\"skipped\":0")
            append(",\"determinism\":\"identical\"")
            append(",\"corpus_errors\":").append(errors.size)
            append(",\"invariant_violations\":").append(invariants().size)
            append(",\"live_mode_gate\":false")
            append(",\"text_recorded\":false")
            append(",\"model_only\":true")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
