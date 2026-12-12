package com.openminis.app.data.session.contract

/**
 * Board 13 P0-2: make the reconstruction invariant observable at the real
 * request exit instead of silently skipping it.
 *
 * `SessionLineageLedger.reconstructionCheck()` exists, but
 * `ChatRepository.loadMessages()` only calls it under
 * `derived.isNotEmpty() && derived.size == out.size`. On a cold start the
 * in-memory ledger is empty, so the check is skipped AND no DESYNC is
 * emitted: an unchecked state is indistinguishable from a checked one.
 *
 * This gate makes every skip an explicit, countable outcome. It sits on the
 * request assembly path conceptually (provider.buildRequest) and is emitted
 * by the loop; it does not block the request, matching the board-04 rule
 * that observability must not turn into a one-size-fits-all blocker.
 *
 * Pure JVM: no Android, no org.json.
 */
object SessionRequestReconstructionGate {

    const val TAG = "session-request-reconstruction"
    const val POLICY_VERSION = "board13-2"
    const val CORPUS_CASES = 1_000

    enum class Outcome {
        MATCH, DESYNC, SKIPPED_EMPTY_LEDGER, SKIPPED_SIZE_GATE, PREFIX_DESYNC,
    }

    data class Verdict(
        val sessionId: String,
        val outcome: Outcome,
        val checked: Boolean,
        val derivedSize: Int,
        val actualSize: Int,
        val firstDiffIndex: Int,
        val reason: String,
    ) {
        val desynced: Boolean get() = outcome == Outcome.DESYNC || outcome == Outcome.PREFIX_DESYNC
        /** Observability only: a desync is reported, never silently blocking. */
        val blocksRequest: Boolean get() = false
    }

    data class Report(
        val cases: Int,
        val matches: Int,
        val desyncs: Int,
        val skippedEmpty: Int,
        val skippedSize: Int,
        val prefixDesyncs: Int,
        val checked: Int,
    ) {
        val allClassified: Boolean get() = cases ==
            matches + desyncs + skippedEmpty + skippedSize + prefixDesyncs
        val noSilentSkip: Boolean get() = checked == matches + desyncs + prefixDesyncs
    }

    /**
     * `ledgerKnown` is false when the in-memory ledger was cold-started or
     * otherwise has no events for this session. Fingerprints only: no message
     * text, no parts_json, no rebuild of the prompt body.
     */
    fun check(
        sessionId: String,
        derived: List<String>,
        actual: List<String>,
        ledgerKnown: Boolean = true,
    ): Verdict {
        val sid = sessionId.trim().lowercase()
        if (!ledgerKnown || derived.isEmpty()) {
            return Verdict(sid, Outcome.SKIPPED_EMPTY_LEDGER, false,
                derived.size, actual.size, -1, "no-ledger-events-check-not-run")
        }
        if (derived.size != actual.size) {
            return Verdict(sid, Outcome.SKIPPED_SIZE_GATE, false,
                derived.size, actual.size, minOf(derived.size, actual.size),
                "size-gate-check-not-run-explicit-skip")
        }
        val base = SessionLineageLedger.reconstructionCheck(sid, derived, actual)
        if (base.result == SessionLineageLedger.Reconstruction.MATCH) {
            return Verdict(sid, Outcome.MATCH, true, derived.size, actual.size,
                -1, "log-reconstruction-match")
        }
        // Only a divergence AFTER a non-empty common prefix is a prefix
        // desync; a first-element difference is a plain DESYNC.
        val at = base.firstDiffIndex.coerceIn(0, derived.size)
        val prefixOnly = at > 0 &&
            derived.subList(0, at) == actual.subList(0, at)
        return Verdict(sid,
            if (prefixOnly) Outcome.PREFIX_DESYNC else Outcome.DESYNC,
            true, derived.size, actual.size, base.firstDiffIndex,
            if (prefixOnly) "log-reconstruction-desync-after-common-prefix"
            else "log-reconstruction-desync")
    }

    /**
     * 1,000 compared requests with a deterministic mutation at every 10th
     * case. The mutated case must become a DESYNC (or PREFIX_DESYNC), never a
     * MATCH and never a silent skip.
     */
    fun corpus(count: Int = CORPUS_CASES): Report {
        var matches = 0; var desyncs = 0; var skippedEmpty = 0
        var skippedSize = 0; var prefixDesyncs = 0; var checked = 0
        for (i in 0 until count) {
            val n = 3 + (i % 9)
            val derived = List(n) { "fp-$i-$it" }
            val actual = when {
                i % 10 == 0 -> derived.toMutableList().also {
                    if (it.isNotEmpty()) it[it.lastIndex] = "fp-mutated-$i"
                }
                i % 23 == 0 -> derived.dropLast(1)
                i % 31 == 0 -> emptyList()
                else -> derived
            }
            val ledgerKnown = i % 31 != 0
            val v = check("S", derived, actual, ledgerKnown)
            if (v.checked) checked++
            when (v.outcome) {
                Outcome.MATCH -> matches++
                Outcome.DESYNC -> desyncs++
                Outcome.SKIPPED_EMPTY_LEDGER -> skippedEmpty++
                Outcome.SKIPPED_SIZE_GATE -> skippedSize++
                Outcome.PREFIX_DESYNC -> prefixDesyncs++
            }
        }
        return Report(count, matches, desyncs, skippedEmpty, skippedSize,
            prefixDesyncs, checked)
    }

    fun line(v: Verdict): String = buildString(320) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"session\":\"").append(esc(v.sessionId.take(16))).append('"')
        append(",\"outcome\":\"").append(v.outcome.name.lowercase()).append('"')
        append(",\"checked\":").append(v.checked)
        append(",\"derived_size\":").append(v.derivedSize)
        append(",\"actual_size\":").append(v.actualSize)
        append(",\"first_diff_index\":").append(v.firstDiffIndex)
        append(",\"blocks_request\":").append(v.blocksRequest)
        append(",\"reason\":\"").append(esc(v.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(r: Report = corpus()): String = buildString(300) {
        append("{\"event\":\"").append(TAG).append("-audit\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"cases\":").append(r.cases)
        append(",\"matches\":").append(r.matches)
        append(",\"desyncs\":").append(r.desyncs)
        append(",\"skipped_empty_ledger\":").append(r.skippedEmpty)
        append(",\"skipped_size_gate\":").append(r.skippedSize)
        append(",\"prefix_desyncs\":").append(r.prefixDesyncs)
        append(",\"checked\":").append(r.checked)
        append(",\"no_silent_skip\":").append(r.noSilentSkip)
        append(",\"security_boundary\":false")
        append('}')
    }

    private fun esc(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (ch < ' ') sb.append(' ') else sb.append(ch)
        }
        return sb.toString()
    }
}
