package com.openminis.app.data.session.contract

import com.openminis.app.data.session.contract.SessionLineageLedger.ForkResult
import com.openminis.app.data.session.contract.SessionLineageLedger.SessionEvent

/**
 * Board 13 P1-4: turn the shipped fork verdict into a durable lineage row.
 *
 * `SessionLineageLedger.fork()` already validates a prefix boundary (outside
 * an open turn) and emits `Lineage(parentSessionId, childSessionId,
 * boundarySeq, seedLength)`. `SessionForkManager.duplicateSession()` logs
 * that verdict and then still performs a full row copy, never writing
 * `parent_session_id` or `seed_length`. The ancestry therefore exists only
 * in an NDJSON line.
 *
 * This object decides the exact column values a v15 migration would store,
 * and verifies that a replay of the prefix reproduces the seed length. It
 * does not execute SQL and does not change SessionForkManager.
 *
 * Pure JVM: no Android, no org.json.
 */
object SessionForkLineage {

    const val TAG = "session-fork-lineage"
    const val POLICY_VERSION = "board13-2"
    const val CORPUS_CASES = 1_000

    enum class Result {
        OK, INVALID_BOUNDARY, OPEN_TURN, EMPTY_SOURCE, CAP_EXCEEDED,
        SEED_LENGTH_MISMATCH, PARENT_MISSING,
    }

    data class LineageRow(
        val parentSessionId: String,
        val childSessionId: String,
        val boundarySeq: Long,
        val seedLength: Int,
        val modelVisibleSeedLength: Int,
    )

    data class Verdict(
        val sessionId: String,
        val result: Result,
        val row: LineageRow?,
        val reason: String,
    ) {
        val accepted: Boolean get() = result == Result.OK && row != null
    }

    data class Report(
        val cases: Int,
        val accepted: Int,
        val boundaryRejected: Int,
        val openTurnRejected: Int,
        val seedMismatches: Int,
        val parentMissing: Int,
        val replayClean: Int,
    ) {
        val allClassified: Boolean get() = cases ==
            accepted + boundaryRejected + openTurnRejected + seedMismatches + parentMissing
    }

    fun decide(
        parentSessionId: String,
        childSessionId: String,
        boundarySeq: Long,
        events: List<SessionEvent>,
        turnOpenAtBoundary: Boolean = false,
    ): Verdict {
        val p = parentSessionId.trim().lowercase()
        val c = childSessionId.trim().lowercase()
        if (p.isEmpty() || c.isEmpty() || p == c) {
            return Verdict(p, Result.PARENT_MISSING, null, "parent-or-child-missing-or-identical")
        }
        val fork = SessionLineageLedger.fork(p, c, boundarySeq, events, turnOpenAtBoundary)
        val mapped = when (fork.result) {
            ForkResult.OK -> Result.OK
            ForkResult.INVALID_BOUNDARY -> Result.INVALID_BOUNDARY
            ForkResult.OPEN_TURN -> Result.OPEN_TURN
            ForkResult.EMPTY_SOURCE -> Result.EMPTY_SOURCE
            ForkResult.CAP_EXCEEDED -> Result.CAP_EXCEEDED
        }
        if (mapped != Result.OK || fork.lineage == null) {
            return Verdict(p, mapped, null, fork.reason)
        }
        val prefix = events.filter { it.seq <= boundarySeq }.sortedBy { it.seq }
        val replay = SessionLineageLedger.replay(c, prefix)
        if (!replay.clean) {
            return Verdict(p, Result.SEED_LENGTH_MISMATCH, null,
                "prefix-replay-not-clean-gaps-or-duplicates")
        }
        // seedLength is the prefix event count (including log-only events);
        // the replay projection is the model-visible subset of that prefix.
        if (replay.size > prefix.size || prefix.size != fork.lineage.seedLength) {
            return Verdict(p, Result.SEED_LENGTH_MISMATCH, null,
                "projection-exceeds-prefix-or-seed-length-mismatch")
        }
        return Verdict(p, Result.OK,
            LineageRow(p, c, fork.lineage.boundarySeq, prefix.size, replay.size),
            "prefix-fork-with-durable-lineage-columns")
    }

    /**
     * 1,000 fork decisions over a deterministic 12-event stream with
     * TURN_START / TURN_END pairs, log-only TITLE / CHECKPOINT events and a
     * mutation that lands the boundary inside an open turn.
     */
    fun corpus(count: Int = CORPUS_CASES): Report {
        var accepted = 0; var boundary = 0; var openTurn = 0
        var seedMismatch = 0; var parentMissing = 0; var replayClean = 0
        val kinds = listOf(
            SessionLineageLedger.EventKind.TURN_START,
            SessionLineageLedger.EventKind.USER_MESSAGE,
            SessionLineageLedger.EventKind.TITLE,
            SessionLineageLedger.EventKind.ASSISTANT_MESSAGE,
            SessionLineageLedger.EventKind.TURN_END,
            SessionLineageLedger.EventKind.TURN_START,
            SessionLineageLedger.EventKind.TOOL_CALL,
            SessionLineageLedger.EventKind.TOOL_RESULT,
            SessionLineageLedger.EventKind.CHECKPOINT,
            SessionLineageLedger.EventKind.TURN_END,
            SessionLineageLedger.EventKind.USER_MESSAGE,
            SessionLineageLedger.EventKind.ASSISTANT_MESSAGE,
        )
        val events = kinds.mapIndexed { i, k ->
            SessionEvent(i + 1L, k, "ref-$i", "fp-$i", if (i % 3 == 0) "t-$i" else null)
        }
        for (i in 0 until count) {
            val b = 1L + (i % 14).toLong()
            val turnOpen = i % 37 == 0
            val v = when {
                i % 101 == 0 -> decide("", "c-$i", b, events, turnOpen)
                else -> decide("p-$i", "c-$i", b, events, turnOpen)
            }
            when (v.result) {
                Result.OK -> { accepted++; if (v.row != null) replayClean++ }
                Result.INVALID_BOUNDARY, Result.EMPTY_SOURCE, Result.CAP_EXCEEDED -> boundary++
                Result.OPEN_TURN -> openTurn++
                Result.SEED_LENGTH_MISMATCH -> seedMismatch++
                Result.PARENT_MISSING -> parentMissing++
            }
        }
        return Report(count, accepted, boundary, openTurn, seedMismatch,
            parentMissing, replayClean)
    }

    fun line(v: Verdict): String = buildString(320) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"session\":\"").append(v.sessionId.take(16)).append('"')
        append(",\"result\":\"").append(v.result.name.lowercase()).append('"')
        append(",\"child\":\"").append((v.row?.childSessionId ?: "").take(16)).append('"')
        append(",\"boundary_seq\":").append(v.row?.boundarySeq ?: -1L)
        append(",\"seed_length\":").append(v.row?.seedLength ?: -1)
        append(",\"model_visible_seed_length\":").append(v.row?.modelVisibleSeedLength ?: -1)
        append(",\"reason\":\"").append(v.reason).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(r: Report = corpus()): String = buildString(300) {
        append("{\"event\":\"").append(TAG).append("-audit\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"cases\":").append(r.cases)
        append(",\"accepted\":").append(r.accepted)
        append(",\"boundary_rejected\":").append(r.boundaryRejected)
        append(",\"open_turn_rejected\":").append(r.openTurnRejected)
        append(",\"seed_mismatches\":").append(r.seedMismatches)
        append(",\"parent_missing\":").append(r.parentMissing)
        append(",\"replay_clean\":").append(r.replayClean)
        append(",\"all_classified\":").append(r.allClassified)
        append(",\"security_boundary\":false")
        append('}')
    }
}
