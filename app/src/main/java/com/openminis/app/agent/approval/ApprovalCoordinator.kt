package com.openminis.app.agent.approval

/**
 * Version of the approval-token contract. Bound into every pending request so a
 * token minted under an older policy cannot be resolved under the new one.
 */
const val APPROVAL_TOKEN_POLICY_VERSION = "board04-1"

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
    /** SHA-256 of the normalised command. The token is bound to this digest. */
    val argsHash: String = "",
    /** Policy version this request was assessed under. */
    val tokenVersion: String = APPROVAL_TOKEN_POLICY_VERSION,
)

sealed class Resolution {
    data class Approved(val command: String, val remembered: ApprovalMode) : Resolution()
    data class Denied(val reason: String) : Resolution()
}

/**
 * Single-use approval tokens for shell commands.
 *
 * Board 04 full rewalk fixed three real gaps here:
 *  1. `resolve` used to discard the object returned by `open.remove(id)` and
 *     approve/remember the *caller-supplied* `pending.command`. A stale or
 *     reconstructed Pending with a matching id but a different command could
 *     therefore be approved. The registered entry is now the only authority.
 *  2. submit / resolve / expire were unsynchronised while the loop can run up
 *     to ten tools concurrently: `nextId++` could collide and two resolvers
 *     could both see an open token. All three are now atomic claims.
 *  3. A token carried no `args_hash` and no `policy_version`, so it could not
 *     be audited against the decision that produced it. Every mismatch is
 *     counted, refused and reported as an `approval-claim` event.
 *
 * Pure JVM, deterministic, no Android and no org.json.
 */
class ApprovalCoordinator(
    private val policy: CommandApprovalPolicy = CommandApprovalPolicy(),
    private val timeoutMs: Long = 60_000,
) {

    private var nextId = 1L
    private val open = HashMap<Long, Pending>()
    private var conflicts = 0
    private var claims = 0

    @Synchronized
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
                val p = Pending(
                    id = nextId++,
                    command = command,
                    risk = risk,
                    askedAtMs = nowMs,
                    scope = scope,
                    argsHash = argsHash(command),
                    tokenVersion = APPROVAL_TOKEN_POLICY_VERSION,
                )
                open[p.id] = p
                Submission.NeedsUser(p)
            }
        }
    }

    /**
     * Atomically claim and close the token. Exactly one caller can win; a
     * second resolve, a late tap, or a Pending that does not byte-match the
     * registered entry is refused without executing anything.
     */
    @Synchronized
    fun resolve(pending: Pending, mode: ApprovalMode, nowMs: Long): Resolution {
        val registered = open.remove(pending.id)
            ?: return Resolution.Denied("request already closed")
        if (!matches(registered, pending)) {
            conflicts++
            return Resolution.Denied(
                "approval token mismatch: request does not match the registered command",
            )
        }
        claims++
        // The registered command is the only one that may be remembered or run.
        val command = registered.command
        return when (mode) {
            ApprovalMode.DENY -> {
                policy.remember(command, ApprovalMode.DENY, nowMs, registered.scope)
                Resolution.Denied("user denied: ${policy.fingerprint(command)}")
            }
            ApprovalMode.ASK -> Resolution.Denied("user dismissed the prompt")
            ApprovalMode.ALLOW_SESSION, ApprovalMode.ALLOW_ALWAYS -> {
                policy.remember(command, mode, nowMs, registered.scope)
                Resolution.Approved(command, mode)
            }
            ApprovalMode.ALLOW_ALL_SESSION -> {
                policy.rememberScopeWide(registered.scope, nowMs)
                policy.remember(command, ApprovalMode.ALLOW_ALL_SESSION, nowMs, registered.scope)
                Resolution.Approved(command, mode)
            }
        }
    }

    @Synchronized
    fun expireOutstanding(nowMs: Long): List<Pending> {
        val expired = open.values.filter { nowMs - it.askedAtMs > timeoutMs }
        for (p in expired) open.remove(p.id)
        return expired
    }

    @Synchronized
    fun openCount(): Int = open.size

    /** Cumulative token mismatches: a non-zero value is a security signal, never a retry hint. */
    @Synchronized
    fun claimConflicts(): Int = conflicts

    @Synchronized
    fun claimCount(): Int = claims

    /** 审计用：命令指纹（不含引号差异），不要拿它当授权凭据。 */
    fun fingerprint(command: String): String = policy.fingerprint(command)

    /** Stable digest of the normalised command; no raw command text leaves this class. */
    fun argsHash(command: String): String = sha256(policy.fingerprint(command))

    /** One bounded NDJSON line per run: no command, no answer, no token id. */
    @Synchronized
    fun line(): String = buildString(200) {
        append("{\"event\":\"approval-claim\"")
        append(",\"policy_version\":\"").append(APPROVAL_TOKEN_POLICY_VERSION).append('"')
        append(",\"open\":").append(open.size)
        append(",\"claims\":").append(claims)
        append(",\"conflicts\":").append(conflicts)
        append(",\"args_hash_bound\":true")
        append(",\"atomic_claim\":true")
        append('}')
    }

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

    private fun matches(registered: Pending, supplied: Pending): Boolean =
        registered.id == supplied.id &&
            registered.command == supplied.command &&
            registered.risk == supplied.risk &&
            registered.askedAtMs == supplied.askedAtMs &&
            registered.scope == supplied.scope &&
            registered.argsHash == supplied.argsHash &&
            registered.tokenVersion == supplied.tokenVersion &&
            supplied.argsHash == argsHash(supplied.command)

    private fun sha256(text: String): String {
        val bytes = java.security.MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
        val hex = "0123456789abcdef"
        return buildString(64) {
            for (b in bytes) {
                val v = b.toInt() and 0xff
                append(hex[v ushr 4]).append(hex[v and 0x0f])
            }
        }
    }
}
