package com.openminis.app.sandbox

/**
 * What the agent loop is allowed to conclude from one shell run.
 *
 * A timeout is not "the command did not run": PRoot may have been killed
 * while the command was halfway through a write. A 126/127 is not "the
 * command is wrong": on Android 13 / PRoot it usually means a capability
 * is unavailable (W^X, missing applet, hardlink). Both used to come back as
 * an ordinary non-zero result, so the model either replayed an effectful
 * command or rewrote the same missing tool ten times.
 *
 * This object is the single pure-JVM decision + observable disposition:
 *  - `fromExit` maps an exit code to an Outcome, a replay rule and a short
 *    actionable message (never a deny, never a modal confirmation);
 *  - `render` adds a byte-exact DROP_MARK when output was dropped and the
 *    outcome guidance when the result is UNKNOWN / capability-unavailable;
 *  - `line` emits one bounded NDJSON record per call so the decision is
 *    replayable without logging the command or its output;
 *  - `invariants` makes the six "no silent spin" rules executable in JVM
 *    tests: every call has a terminal state, every terminal state has an
 *    audit record, UNKNOWN never replays, capability failures degrade,
 *    dropped bytes always produce a mark, the decision is a pure function.
 *
 * Pure JVM: no Android, no org.json, no clock, no file IO, no UI.
 */
object RuntimeOutcomePolicy {

    const val TAG = "runtime-outcome"
    const val POLICY_VERSION = "board05-3"

    enum class Outcome {
        EXECUTED,
        UNKNOWN,
        NOT_RUN,
        CAPABILITY_UNAVAILABLE,
    }

    data class Verdict(
        val outcome: Outcome,
        val replayAllowed: Boolean,
        val reasonCode: String,
        val guidance: String,
        val degradation: Boolean = false,
    )

    private const val UNKNOWN_GUIDANCE =
        "[outcome=unknown] Result unknown: this command may already have taken effect. " +
            "Do NOT replay it blindly. Verify current state with a read-only command first " +
            "(ls, git status, cat); if you must redo it, choose an idempotent alternative " +
            "with an explicit target path."

    private const val CAPABILITY_GUIDANCE =
        "[capability-unavailable] The tool is not executable or not installed in this " +
            "sandbox (exit 126/127 or a seccomp-only crash). Do not rewrite and retry the " +
            "same command repeatedly: check available tools with command -v / which, use an " +
            "installed equivalent, or report the missing capability."

    private val CAPABILITY_CODES: Set<Int> =
        (setOf(126, 127) + ShellTermination.SECCOMP_FATAL_SIGNALS.keys).toSet()

    /**
     * `notStarted` means the supervisor rejected the call before any side
     * effect (stop-before-start, queue timeout). That is NOT_RUN and may be
     * replayed; a cancellation *after* start is UNKNOWN instead.
     */
    fun fromExit(
        exitCode: Int?,
        timedOut: Boolean = false,
        cancelled: Boolean = false,
        startRejected: Boolean = false,
        outputLimitHit: Boolean = false,
        notStarted: Boolean = false,
        seccompFallback: Boolean = false,
    ): Verdict {
        if (notStarted || startRejected) {
            return Verdict(Outcome.NOT_RUN, true, "not_started", "Nothing was executed; safe to run once.")
        }
        if (timedOut || exitCode == ShellTermination.TIMEOUT_EXIT) {
            return Verdict(Outcome.UNKNOWN, false, "timeout", UNKNOWN_GUIDANCE)
        }
        if (outputLimitHit || exitCode == ShellTermination.OUTPUT_LIMIT_EXIT) {
            return Verdict(Outcome.UNKNOWN, false, "output_limit", UNKNOWN_GUIDANCE)
        }
        if (cancelled && exitCode == ShellTermination.CANCELLED_EXIT) {
            return Verdict(Outcome.UNKNOWN, false, "cancelled_after_start", UNKNOWN_GUIDANCE)
        }
        if (exitCode == null || exitCode < 0) {
            return Verdict(Outcome.UNKNOWN, false, "exit_unobservable", UNKNOWN_GUIDANCE)
        }
        if (exitCode in CAPABILITY_CODES || seccompFallback) {
            return Verdict(Outcome.CAPABILITY_UNAVAILABLE, false, "capability_unavailable",
                CAPABILITY_GUIDANCE, degradation = true)
        }
        return Verdict(
            Outcome.EXECUTED,
            true,
            if (exitCode == 0) "success" else "exit_nonzero",
            "",
        )
    }

    /** Byte-exact DROP_MARK + outcome guidance. A normal run is returned unchanged. */
    fun render(base: String, verdict: Verdict, droppedBytes: Long): String {
        if (droppedBytes <= 0L && verdict.guidance.isEmpty()) return base
        val sb = StringBuilder(base.length + 420)
        sb.append(base)
        if (droppedBytes > 0L) {
            sb.append("\n[output-truncated dropped_bytes=").append(droppedBytes)
                .append(" retained=tail_window]")
        }
        if (verdict.guidance.isNotEmpty()) {
            sb.append('\n').append(verdict.guidance)
        }
        return sb.toString()
    }

    /** One bounded NDJSON line. Never contains the command, argv or output. */
    fun line(verdict: Verdict, droppedBytes: Long, exitCode: Int?): String = buildString(280) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"outcome\":\"").append(verdict.outcome.name.lowercase()).append('"')
        append(",\"reason_code\":\"").append(esc(verdict.reasonCode)).append('"')
        append(",\"replay_allowed\":").append(verdict.replayAllowed)
        append(",\"degradation\":").append(verdict.degradation)
        append(",\"dropped_bytes\":").append(droppedBytes)
        append(",\"exit_code\":").append(exitCode ?: -1)
        append('}')
    }

    /** One call record for the invariants check. */
    data class Record(
        val callId: String,
        val terminal: Boolean,
        val auditPresent: Boolean,
        val verdict: Verdict,
        val droppedBytes: Long,
        val dropMarkPresent: Boolean,
    )

    /** The six public no-silent-spin rules; returns the violated rule ids. */
    fun invariants(records: List<Record>): List<String> {
        val out = ArrayList<String>()
        for (r in records) {
            if (!r.terminal) out += "missing_terminal:" + r.callId
            if (r.terminal && !r.auditPresent) out += "missing_audit:" + r.callId
            if (r.verdict.outcome == Outcome.UNKNOWN && r.verdict.replayAllowed) {
                out += "unknown_replayable:" + r.callId
            }
            if (r.verdict.outcome == Outcome.CAPABILITY_UNAVAILABLE && !r.verdict.degradation) {
                out += "capability_without_degradation:" + r.callId
            }
            if (r.droppedBytes > 0L && !r.dropMarkPresent) out += "missing_drop_mark:" + r.callId
        }
        return out
    }

    private fun esc(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\t' -> sb.append("\\t")
            else -> if (ch < ' ') sb.append(' ') else sb.append(ch)
        }
        return sb.toString()
    }
}
