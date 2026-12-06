package com.openminis.app.agent.approval

enum class CommandRisk { SAFE, WARN, BLOCK }

enum class ApprovalMode {
    ASK,
    ALLOW_SESSION,
    /**
     * Every WARN command of this session runs without asking. Long autonomous runs
     * (a black-box engagement, a build-fix loop) otherwise stop on every multi-line
     * shell step, which is interruption, not safety: BLOCK is still refused here.
     */
    ALLOW_ALL_SESSION,
    ALLOW_ALWAYS,
    DENY,
}

sealed class ApprovalDecision {
    object Execute : ApprovalDecision()
    object Ask : ApprovalDecision()
    data class Refuse(val reason: String) : ApprovalDecision()
}

class CommandApprovalPolicy(
    private val sessionTtlMs: Long = 6L * 60 * 60 * 1000,
) {

    private data class Remembered(val mode: ApprovalMode, val atMs: Long, val scope: String)

    private val remembered = HashMap<String, Remembered>()

    private companion object {
        const val ALWAYS_SCOPE = "*always*"
        const val SCOPE_WIDE = "*every*"
    }

    fun fingerprint(command: String): String {
        val sb = StringBuilder(command.length)
        var quote: Char? = null
        for (i in command.indices) {
            val c = command[i]
            when {
                quote != null && c == quote -> quote = null
                quote != null -> sb.append(c)
                c == '\'' || c == '"' -> quote = c
                else -> sb.append(c)
            }
        }
        // Numbers stay in the fingerprint: collapsing "sleep 1" and "sleep 999" onto
        // one key widened a user's approval far beyond what they agreed to.
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    fun decide(
        command: String,
        risk: CommandRisk,
        nowMs: Long,
        scope: String = "session",
        tainted: Boolean = false,
    ): ApprovalDecision {
        val key = scopedKey(scope, command)
        expire(nowMs)
        // "always allow" is the one mode the user chose without a session in mind.
        val mem = remembered[key]
            ?: remembered[scopedKey(ALWAYS_SCOPE, command)]
            ?: remembered[scopedKey(scope, SCOPE_WIDE)]
        when (risk) {
            CommandRisk.BLOCK -> return ApprovalDecision.Refuse("blocked by safety policy: $key")
            CommandRisk.SAFE -> return ApprovalDecision.Execute
            CommandRisk.WARN -> {
                if (mem == null) return ApprovalDecision.Ask
                // 用户给的是"这个会话别再问"，不是"让网页替我决定"。读到疑似指令注入后，
                // 作用域级放行必须降级回逐条确认；逐条批准过的同一条命令不受影响。
                if (tainted && mem.mode == ApprovalMode.ALLOW_ALL_SESSION) return ApprovalDecision.Ask
                return when (mem.mode) {
                    ApprovalMode.ALLOW_SESSION,
                    ApprovalMode.ALLOW_ALL_SESSION,
                    ApprovalMode.ALLOW_ALWAYS -> ApprovalDecision.Execute
                    ApprovalMode.DENY -> ApprovalDecision.Refuse("denied by user: $key")
                    ApprovalMode.ASK -> ApprovalDecision.Ask
                }
            }
        }
    }

    /** Approve every WARN command of this session; BLOCK ignores this. */
    fun rememberScopeWide(scope: String, nowMs: Long = System.currentTimeMillis()) {
        remembered[scopedKey(scope, SCOPE_WIDE)] = Remembered(ApprovalMode.ALLOW_ALL_SESSION, nowMs, scope)
    }

    fun scopeWideAllowed(nowMs: Long, scope: String = "session"): Boolean {
        expire(nowMs)
        return remembered[scopedKey(scope, SCOPE_WIDE)]?.mode == ApprovalMode.ALLOW_ALL_SESSION
    }

    fun remember(command: String, mode: ApprovalMode, nowMs: Long, scope: String = "session"): String {
        val stored = if (mode == ApprovalMode.ALLOW_ALWAYS) ALWAYS_SCOPE else scope
        val key = scopedKey(stored, command)
        remembered[key] = Remembered(mode, nowMs, stored)
        return key
    }

    /** A session approval must never leak into another session. */
    private fun scopedKey(scope: String, command: String): String = scope + "\u0000" + fingerprint(command)

    fun modeOf(command: String, nowMs: Long, scope: String = "session"): ApprovalMode {
        expire(nowMs)
        return remembered[scopedKey(scope, command)]?.mode
            ?: remembered[scopedKey(ALWAYS_SCOPE, command)]?.mode
            ?: if (scopeWideAllowed(nowMs, scope)) ApprovalMode.ALLOW_ALL_SESSION else ApprovalMode.ASK
    }

    fun revoke(command: String): Boolean {
        val fp = fingerprint(command)
        val before = remembered.size
        remembered.entries.removeAll { it.key.endsWith("\u0000" + fp) }
        return remembered.size != before
    }

    fun clearScope(scope: String) {
        remembered.entries.removeAll { it.value.scope == scope }
    }

    fun clear() = remembered.clear()

    val size: Int get() = remembered.size

    private fun expire(nowMs: Long) {
        val it = remembered.entries.iterator()
        while (it.hasNext()) {
            val e = it.next().value
            if (e.mode != ApprovalMode.ALLOW_ALWAYS && nowMs - e.atMs > sessionTtlMs) it.remove()
        }
    }
}
