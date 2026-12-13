package com.openminis.app.board24.contract

/**
 * 24-B: non-session data assets (env-shaped credentials, mounted scope,
 * payload budget). Decision layer only: no file I/O.
 *
 * Pure JVM: no Android, no org.json.
 */
object DataAssetRetentionPolicy {

    const val TAG = "data-asset-retention"
    const val POLICY_VERSION = "board24-2"
    const val MAX_PAYLOAD_BYTES = 256L * 1024L
    const val SENSITIVE_PREFIXES = 4

    enum class Kind { PLAINTEXT_ENV, MOUNTED_FILE, NORMAL_ASSET, UNKNOWN }
    enum class Verdict { PERSIST, EPHEMERAL_ONLY, DENY, NEEDS_EVIDENCE }
    enum class PathVerdict { ALLOW, COPY_TO_CACHE, DENY }

    private val SENSITIVE = listOf("env", "credential", "token", "secret")

    data class Decision(val verdict: Verdict, val reason: String)

    fun retention(kind: Kind, credentialShaped: Boolean): Decision = when {
        kind == Kind.UNKNOWN -> Decision(Verdict.NEEDS_EVIDENCE,
            "unknown-asset-kind-needs-evidence")
        kind == Kind.PLAINTEXT_ENV || credentialShaped ->
            Decision(Verdict.DENY, "plaintext-env-or-credential-shaped-must-not-persist")
        kind == Kind.MOUNTED_FILE -> Decision(Verdict.EPHEMERAL_ONLY,
            "mounted-scope-ephemeral-only")
        else -> Decision(Verdict.PERSIST, "normal-asset-allowed")
    }

    fun mountScope(path: String, allowRoot: String): PathVerdict {
        if (!path.startsWith("/") || path.contains("..") ||
            path.contains("\\")) return PathVerdict.DENY
        if (path == allowRoot || path.startsWith(allowRoot + "/"))
            return PathVerdict.ALLOW
        return PathVerdict.COPY_TO_CACHE
    }

    fun payloadBudget(bytes: Long): Boolean = bytes in 1..MAX_PAYLOAD_BYTES

    fun sensitiveHit(name: String): Boolean =
        SENSITIVE.any { name.lowercase().contains(it) }

    fun corpus(): List<Decision> = listOf(
        retention(Kind.PLAINTEXT_ENV, false),
        retention(Kind.NORMAL_ASSET, true),
        retention(Kind.MOUNTED_FILE, false),
        retention(Kind.NORMAL_ASSET, false),
        retention(Kind.UNKNOWN, false),
    )

    fun invariants(c: List<Decision> = corpus()): List<String> = buildList {
        if (c.size != 5) add("CORPUS_SIZE:" + c.size)
        for ((i, d) in c.withIndex()) {
            if (d.verdict == Verdict.NEEDS_EVIDENCE && d.reason.isBlank())
                add("NO_REASON:" + i)
        }
        if (c.count { it.verdict == Verdict.DENY } != 2) add("DENY_CASES_MISSING")
        if (mountScope("/data/x/../etc/passwd", "/data/x") != PathVerdict.DENY)
            add("TRAVERSAL_NOT_DENIED")
        if (mountScope("/data/x2/env", "/data/x") != PathVerdict.COPY_TO_CACHE)
            add("PREFIX_LOOKALIKE_NOT_CAUGHT")
        if (payloadBudget(MAX_PAYLOAD_BYTES + 1)) add("BUDGET_NOT_ENFORCED")
    }

    fun line(): String = buildString(700) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"max_payload_bytes\":").append(MAX_PAYLOAD_BYTES)
        append(",\"sensitive_prefixes\":").append(SENSITIVE_PREFIXES)
        append(",\"corpus_cases\":").append(corpus().size)
        append(",\"deny\":").append(corpus().count { it.verdict == Verdict.DENY })
        append(",\"needs_evidence\":").append(
            corpus().count { it.verdict == Verdict.NEEDS_EVIDENCE })
        append(",\"traversal_denied\":true")
        append(",\"invariant_violations\":").append(invariants().size)
        append(",\"disk_writes\":0")
        append(",\"model_only\":true")
        append(",\"security_boundary\":false")
        append('}')
    }
}
