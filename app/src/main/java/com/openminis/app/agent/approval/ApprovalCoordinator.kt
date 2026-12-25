package com.openminis.app.agent.approval

sealed class Submission {
    data class Run(val command: String) : Submission()
    data class Refused(val reason: String) : Submission()
    data class NeedsUser(val pending: Pending) : Submission()
}

data class Pending(
    val id: Long,
    val command: String,
    val risk: CommandRisk,
    val askedAtMs: Long,
    /** The scope the request was submitted under; the resolution must be remembered there. */
    val scope: String = "session",
)

sealed class Resolution {
    data class Approved(val command: String, val remembered: ApprovalMode) : Resolution()
    data class Denied(val reason: String) : Resolution()
}

class ApprovalCoordinator(
    private val policy: CommandApprovalPolicy = CommandApprovalPolicy(),
    private val timeoutMs: Long = 60_000,
) {

    private var nextId = 1L
    private val open = HashMap<Long, Pending>()

    fun submit(
        command: String,
        risk: CommandRisk,
        nowMs: Long,
        scope: String = "session",
        tainted: Boolean = false,
    ): Submission {
        expireOutstanding(nowMs)
        return when (val d = policy.decide(command, risk, nowMs, scope, tainted)) {
            is ApprovalDecision.Execute -> Submission.Run(command)
            is ApprovalDecision.Refuse -> Submission.Refused(d.reason)
            ApprovalDecision.Ask -> {
                val p = Pending(nextId++, command, risk, nowMs, scope)
                open[p.id] = p
                Submission.NeedsUser(p)
            }
        }
    }

    fun resolve(pending: Pending, mode: ApprovalMode, nowMs: Long): Resolution {
        if (open.remove(pending.id) == null) {
            return Resolution.Denied("request already closed")
        }
        return when (mode) {
            ApprovalMode.DENY -> {
                policy.remember(pending.command, ApprovalMode.DENY, nowMs, pending.scope)
                Resolution.Denied("user denied: ${policy.fingerprint(pending.command)}")
            }
            ApprovalMode.ASK -> Resolution.Denied("user dismissed the prompt")
            ApprovalMode.ALLOW_SESSION, ApprovalMode.ALLOW_ALWAYS -> {
                policy.remember(pending.command, mode, nowMs, pending.scope)
                Resolution.Approved(pending.command, mode)
            }
            ApprovalMode.ALLOW_ALL_SESSION -> {
                policy.rememberScopeWide(pending.scope, nowMs)
                policy.remember(pending.command, ApprovalMode.ALLOW_ALL_SESSION, nowMs, pending.scope)
                Resolution.Approved(pending.command, mode)
            }
        }
    }

    fun expireOutstanding(nowMs: Long): List<Pending> {
        val expired = open.values.filter { nowMs - it.askedAtMs > timeoutMs }
        for (p in expired) open.remove(p.id)
        return expired
    }

    fun openCount(): Int = open.size

    /** 审计用：命令指纹（不含引号差异），不要拿它当授权凭据。 */
    fun fingerprint(command: String): String = policy.fingerprint(command)

    fun feedback(resolution: Resolution, risk: CommandRisk): String = when (resolution) {
        is Resolution.Approved -> "User approved the command. It ran once and the choice was remembered as ${
            when (resolution.remembered) {
                ApprovalMode.ALLOW_ALWAYS -> "always allow"
                ApprovalMode.ALLOW_SESSION -> "allow for this session"
                ApprovalMode.ALLOW_ALL_SESSION -> "allow every confirmation for the rest of this session"
                else -> "ask again"
            }
        }."
        is Resolution.Denied -> "Blocked by the user: ${resolution.reason}. Do not retry this command. Choose a safer alternative (narrow the path, dry-run first, or inspect before deleting) and explain what you will do instead."
    }
}
