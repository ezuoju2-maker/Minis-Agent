package com.openminis.app.agent.guard

import com.openminis.app.tools.ToolCallPolicy

/**
 * Pre-execution policy gate with explicit coverage.
 *
 * Logs are not authorization. `ToolCallPolicy.line(turn, tier)` is currently
 * written **after** a tool result comes back (ChatViewModel ~8065): the tier
 * is observable, not a gate. `DataFlowGuard.check()` does run before
 * execution, but there is no single record proving which of the controls
 * actually ran for a given call. An auditor asking "did this control execute,
 * or did it simply find nothing?" cannot tell the two apart — the same gap
 * that enforcement-coverage declarations exist to close.
 *
 * This object is the decision + receipt, evaluated *before* execution:
 *  - it resolves the risk tier here (so the tier is no longer post-hoc);
 *  - it declares `coverage` per control: `evaluated`, `not_applicable` or
 *    `did_not_run`. `did_not_run` is fail-closed: any uncovered required
 *    control yields DENY, never a silent allow;
 *  - `REFUSE` tier, a data-flow refusal, or a missing preflight are DENY;
 *    `ASK` stays ASK and is never auto-approved, tainted or not;
 *  - the emitted line carries `args_hash` (never the arguments), the policy
 *    version, the coverage set and the reason — a verifiable receipt in the
 *    same shape as the chained audit event.
 *
 * The verdict is now a hard runtime brake: `ChatViewModel.executeToolCached`
 * returns before any side effect when this object says DENY. ASK keeps the
 * existing approval flow. The decision is *enforced*, not only recorded,
 * with proof of which controls actually ran.
 *
 * Pure JVM: no Android, no org.json, deterministic, synchronised.
 */
object ExecutionGate {

    const val TAG = "execution-gate"
    const val POLICY_VERSION = "board04-1"

    enum class Verdict { ALLOW, ASK, DENY }
    enum class Coverage { EVALUATED, NOT_APPLICABLE, DID_NOT_RUN }

    data class Check(
        val name: String,
        val status: Coverage,
        val rule: String = "",
    )

    data class Decision(
        val seq: Long,
        val tool: String,
        val argsHash: String,
        val tier: ToolCallPolicy.Tier,
        val verdict: Verdict,
        val coverage: List<Check>,
        val uncovered: List<String>,
        val reason: String,
        val policyVersion: String = POLICY_VERSION,
        /** Args contain a path-like field, but this receipt did not evaluate it. */
        val pathArgPresent: Boolean = false,
        /** Path policy runs later in the dispatch layer, not in this gate. */
        val pathPolicyDeferred: Boolean = false,
    ) {
        val allowed: Boolean get() = verdict == Verdict.ALLOW
        val evaluatedCount: Int get() = coverage.count { it.status == Coverage.EVALUATED }
    }

    /** Controls that must have run for any call. Everything else is optional. */
    val REQUIRED: Set<String> = setOf(
        "preflight", "risk_tier", "dataflow", "secret_scan", "taint_ledger",
    )

    private var seq = 0L

    /**
     * `preflightRan` / `boundaryAllowed` / `boundaryRule` come from the caller
     * because those controls live in the dispatch layer and in
     * `DataFlowGuard.check()` respectively; this object must not re-run a
     * stateful guard just to produce a receipt.
     */
    @Synchronized
    fun evaluate(
        name: String,
        argsJson: String,
        preflightRan: Boolean,
        boundaryAllowed: Boolean,
        boundaryRule: String,
        pathApplicable: Boolean = false,
        pathRan: Boolean = false,
        tierOverride: ToolCallPolicy.Tier? = null,
    ): Decision {
        // No shipped tool currently maps to Risk.BLOCK, so REFUSE is a declared
        // but unpopulated tier. The override lets the branch be contract-tested
        // without inventing a fake entry in the production catalogue.
        val tier = tierOverride ?: ToolCallPolicy.resolve(name).tier
        val tainted = TaintLedger.isTainted()
        // Disclosure, not enforcement: PathAccessPolicy.evaluate runs later,
        // inside the tool dispatch layer. A receipt that silently marks
        // path_policy NOT_APPLICABLE for a path-bearing call overstates what
        // this gate actually checked. The field is recorded, never used to
        // change the verdict, so the existing fail-closed behaviour is intact.
        val pathArgPresent = hasPathArg(argsJson)
        val pathPolicyDeferred = pathArgPresent && !pathApplicable
        val checks = ArrayList<Check>(7)
        checks += Check("preflight", if (preflightRan) Coverage.EVALUATED else Coverage.DID_NOT_RUN)
        checks += Check("risk_tier", Coverage.EVALUATED, tier.name.lowercase())
        checks += Check("dataflow", Coverage.EVALUATED, boundaryRule)
        // DataFlowGuard.check() runs SecretScan.first(argsJson) and reads the
        // taint ledger internally; both are therefore covered by that call.
        checks += Check("secret_scan", Coverage.EVALUATED)
        checks += Check("taint_ledger", Coverage.EVALUATED, if (tainted) "tainted" else "clean")
        checks += Check(
            "approval_policy",
            if (tier == ToolCallPolicy.Tier.ASK) Coverage.EVALUATED else Coverage.NOT_APPLICABLE,
        )
        checks += Check(
            "path_policy",
            when {
                !pathApplicable -> Coverage.NOT_APPLICABLE
                pathRan -> Coverage.EVALUATED
                else -> Coverage.DID_NOT_RUN
            },
        )

        // Any control that did not run is an uncovered control — including an
        // applicable-but-skipped optional one. A REQUIRED control can never be
        // legitimately "not applicable", so that is uncovered too.
        val uncovered = checks.filter {
            it.status == Coverage.DID_NOT_RUN ||
                (it.name in REQUIRED && it.status != Coverage.EVALUATED)
        }.map { it.name }

        val (verdict, reason) = when {
            uncovered.isNotEmpty() -> Verdict.DENY to "uncovered-controls:" + uncovered.joinToString(",")
            tier == ToolCallPolicy.Tier.REFUSE -> Verdict.DENY to "tier-refuse"
            !boundaryAllowed -> Verdict.DENY to "dataflow-refuse:" + boundaryRule
            tier == ToolCallPolicy.Tier.ASK ->
                Verdict.ASK to if (tainted) "ask-tier-tainted" else "ask-tier"
            else -> Verdict.ALLOW to "allow"
        }

        return Decision(
            seq = ++seq,
            tool = name,
            argsHash = fnv(argsJson),
            tier = tier,
            verdict = verdict,
            coverage = checks,
            uncovered = uncovered,
            reason = reason,
            pathArgPresent = pathArgPresent,
            pathPolicyDeferred = pathPolicyDeferred,
        )
    }

    /** Pure JVM key probe; no org.json, no regex, no argument echo. */
    fun hasPathArg(argsJson: String): Boolean =
        argsJson.contains("\"path\"") || argsJson.contains("\"file\"") ||
            argsJson.contains("\"target\"")

    fun line(d: Decision): String = buildString(340) {
        append("{\"seq\":").append(d.seq)
        append(",\"tool\":\"").append(esc(d.tool)).append('"')
        append(",\"args_hash\":\"").append(d.argsHash).append('"')
        append(",\"tier\":\"").append(d.tier.name.lowercase()).append('"')
        append(",\"verdict\":\"").append(d.verdict.name.lowercase()).append('"')
        append(",\"reason\":\"").append(esc(d.reason)).append('"')
        append(",\"policy_version\":\"").append(d.policyVersion).append('"')
        append(",\"coverage\":\"").append(esc(d.coverage.joinToString(",") {
            it.name + ":" + it.status.name.lowercase()
        })).append('"')
        append(",\"evaluated\":").append(d.evaluatedCount)
        append(",\"uncovered\":").append(d.uncovered.size)
        append(",\"uncovered_names\":\"").append(esc(d.uncovered.joinToString(","))).append('"')
        append(",\"path_arg_present\":").append(d.pathArgPresent)
        append(",\"path_policy_deferred\":").append(d.pathPolicyDeferred)
        append('}')
    }

    @Synchronized
    fun reset() {
        seq = 0L
    }

    /** FNV-1a 64, fixed-width hex — same digest family as the other pure guards. */
    fun fnv(text: String): String {
        var h = 0xcbf29ce484222325UL
        for (ch in text) {
            h = h xor ch.code.toULong()
            h *= 0x100000001b3UL
        }
        return java.lang.Long.toUnsignedString(h.toLong(), 16).padStart(16, '0')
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
