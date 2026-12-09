package com.openminis.app.tools

/**
 * Retry policy is a property of the *tool*, not only of the *error*.
 *
 * `ToolErrorTaxonomy` correctly says a transient connection reset is retryable.
 * But the same error on `file_write` or on a tool that sends data outward is a
 * duplicate-side-effect risk: the write may already have landed. Production
 * guidance is unambiguous — reads may retry, writes need an idempotency key
 * and a confirmation step, timeouts on writes are `unknown_execution`, and a
 * tool that fails twice with the same error must stop. Registry metadata
 * ("read/write/irreversible") exists precisely so the executor can enforce
 * this instead of leaving it to the model's judgement.
 *
 * The repository had both halves but never crossed them: `ToolCatalog.Risk` is
 * registration metadata, `ToolCallPolicy.Decision.idempotent` is only populated
 * for MCP hints, and the error taxonomy never asks what the tool does. This
 * object joins them: `decide(tool, verdict)` returns the retry budget, the
 * state-check requirement and the hint the model actually sees. A write tool
 * with a "retryable" transient error now gets a corrected hint that says do
 * not re-issue the call — the hint is the recovery channel the loop listens to.
 *
 * Pure JVM, no Android, no org.json.
 */
object ToolExecutionContract {

    const val TAG = "tool-contract"
    const val MAX_READ_ATTEMPTS = 2

    enum class Effect { READ, REVERSIBLE_WRITE, IRREVERSIBLE_WRITE, EXTERNAL_SEND }

    data class Decision(
        val tool: String,
        val effect: Effect,
        val errorKind: ToolErrorTaxonomy.Kind,
        val allowRetry: Boolean,
        val maxAttempts: Int,
        val requiresStateCheck: Boolean,
        val requiresIdempotencyKey: Boolean,
        val requiresConfirmation: Boolean,
        val reason: String,
        /** Side-effect addendum, appended verbatim after the taxonomy hint. */
        val addendum: String,
        val hint: String,
    )

    /** Classification is name/category based so an unknown tool fails closed. */
    fun effectOf(name: String): Effect {
        if (name.startsWith("mcp__") || name == "mcp_call") return Effect.EXTERNAL_SEND
        val entry = ToolCatalog.entry(name) ?: return Effect.REVERSIBLE_WRITE
        val external = entry.category == ToolCatalog.Category.WEB ||
            entry.category == ToolCatalog.Category.BROWSER ||
            entry.category == ToolCatalog.Category.MCP ||
            entry.category == ToolCatalog.Category.DEVICE
        if (external) return Effect.EXTERNAL_SEND
        val lower = name.lowercase()
        if (IRREVERSIBLE.any { lower.contains(it) }) return Effect.IRREVERSIBLE_WRITE
        return when (entry.risk) {
            ToolCatalog.Risk.SAFE -> Effect.READ
            ToolCatalog.Risk.WARN -> Effect.REVERSIBLE_WRITE
            ToolCatalog.Risk.BLOCK -> Effect.IRREVERSIBLE_WRITE
        }
    }

    fun decide(name: String, verdict: ToolErrorTaxonomy.Verdict): Decision {
        val effect = effectOf(name)
        val errorWantsRetry = verdict.retryable &&
            (verdict.recovery == ToolErrorTaxonomy.Recovery.BACKOFF_RETRY ||
                verdict.kind == ToolErrorTaxonomy.Kind.TRANSIENT ||
                verdict.kind == ToolErrorTaxonomy.Kind.RATE_LIMITED)
        val unknownExecution = verdict.recovery == ToolErrorTaxonomy.Recovery.UNKNOWN_EXECUTION
        val allowRetry = effect == Effect.READ && errorWantsRetry && !unknownExecution
        val requiresStateCheck = unknownExecution || (effect != Effect.READ && verdict.kind == ToolErrorTaxonomy.Kind.TIMEOUT)
        val requiresConfirmation = effect == Effect.IRREVERSIBLE_WRITE || effect == Effect.EXTERNAL_SEND
        val requiresIdempotencyKey = effect != Effect.READ
        val reason = when {
            unknownExecution -> "write-timeout-unknown-execution"
            effect == Effect.READ && allowRetry -> "read-with-bounded-retry"
            effect == Effect.READ -> "read-no-retry-for-this-error"
            errorWantsRetry -> "write-side-effect-overrides-retryable"
            else -> "write-no-retry"
        }
        val addendum = buildString(200) {
            when {
                requiresStateCheck -> append(" This tool may have changed state already: inspect the target before doing anything; never re-issue the same call.")
                !allowRetry && errorWantsRetry -> append(" This tool has side effects, so do NOT retry it: a duplicate execution cannot be ruled out. Check state, then choose a different approach.")
                allowRetry -> append(" At most ").append(MAX_READ_ATTEMPTS).append(" attempts with backoff, then stop and report.")
            }
            if (requiresConfirmation) append(" This action needs explicit user confirmation before any retry.")
            if (requiresIdempotencyKey) append(" Any future retry must carry an idempotency key and be reconcilable.")
        }.toString()
        val hint = "[recovery: " + verdict.kind.name.lowercase() + "] " + verdict.modelHint + addendum
        return Decision(
            tool = name,
            effect = effect,
            errorKind = verdict.kind,
            allowRetry = allowRetry,
            maxAttempts = if (allowRetry) MAX_READ_ATTEMPTS else 0,
            requiresStateCheck = requiresStateCheck,
            requiresIdempotencyKey = requiresIdempotencyKey,
            requiresConfirmation = requiresConfirmation,
            reason = reason,
            addendum = addendum,
            hint = hint,
        )
    }

    fun line(turn: Int, d: Decision): String = buildString(220) {
        append("{\"turn\":").append(turn)
        append(",\"tool\":\"").append(esc(d.tool)).append('"')
        append(",\"effect\":\"").append(d.effect.name.lowercase()).append('"')
        append(",\"error\":\"").append(d.errorKind.name.lowercase()).append('"')
        append(",\"allow_retry\":").append(d.allowRetry)
        append(",\"max_attempts\":").append(d.maxAttempts)
        append(",\"state_check\":").append(d.requiresStateCheck)
        append(",\"idempotency_key\":").append(d.requiresIdempotencyKey)
        append(",\"confirmation\":").append(d.requiresConfirmation)
        append(",\"reason\":\"").append(esc(d.reason)).append('"')
        append('}')
    }

    private val IRREVERSIBLE = listOf(
        "delete", "remove", "drop", "purge", "reset", "uninstall", "format",
        "restore", "rollback", "revoke", "wipe", "force_push",
    )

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
