package com.openminis.app.board24.contract

/**
 * 24-E: unified origin/URI trust decision for webapp, deeplink and
 * local preview. Decision layer only: no WebView instance is created.
 *
 * Pure JVM: no Android, no org.json.
 */
object TrustOriginPolicy {

    const val TAG = "trust-origin-policy"
    const val POLICY_VERSION = "board24-2"
    const val CORPUS_SIZE = 8
    const val ALLOWED_SCHEMES = 2

    enum class OriginKind { HTTPS, ASSET, FILE, CUSTOM_SCHEME, UNKNOWN }
    enum class Verdict { TRUSTED, LOCAL_ONLY, BLOCK, NEEDS_EVIDENCE }

    data class Decision(val verdict: Verdict, val reason: String)

    fun origin(kind: OriginKind, sameHost: Boolean): Decision = when (kind) {
        OriginKind.HTTPS -> if (sameHost) Decision(Verdict.TRUSTED,
            "https-same-host") else Decision(Verdict.LOCAL_ONLY,
            "https-cross-host-local-only")
        OriginKind.ASSET -> Decision(Verdict.TRUSTED, "bundled-asset-origin")
        OriginKind.FILE -> Decision(Verdict.LOCAL_ONLY, "file-origin-local-only")
        OriginKind.CUSTOM_SCHEME -> Decision(Verdict.BLOCK,
            "non-https-non-asset-scheme-blocked")
        OriginKind.UNKNOWN -> Decision(Verdict.NEEDS_EVIDENCE,
            "unknown-origin-needs-evidence")
    }

    /** Shortcut target must be an app-owned component, never a raw URL. */
    fun shortcutTarget(target: String): Boolean =
        target.startsWith("com.openminis.app/") && !target.contains("://")

    fun corpus(): List<Decision> = listOf(
        origin(OriginKind.HTTPS, true), origin(OriginKind.HTTPS, false),
        origin(OriginKind.ASSET, true), origin(OriginKind.FILE, true),
        origin(OriginKind.CUSTOM_SCHEME, true),
        origin(OriginKind.CUSTOM_SCHEME, false),
        origin(OriginKind.UNKNOWN, true), origin(OriginKind.ASSET, false),
    )

    fun invariants(c: List<Decision> = corpus()): List<String> = buildList {
        if (c.size != CORPUS_SIZE) add("CORPUS_SIZE:" + c.size)
        if (c.count { it.verdict == Verdict.BLOCK } != 2) add("BLOCK_CASES_MISSING")
        if (c.count { it.verdict == Verdict.NEEDS_EVIDENCE } != 1)
            add("UNKNOWN_CASES_MISSING")
        if (shortcutTarget("https://evil.example")) add("RAW_URL_SHORTCUT_ALLOWED")
        if (!shortcutTarget("com.openminis.app/.MainActivity"))
            add("APP_COMPONENT_SHORTCUT_DENIED")
        for ((i, d) in c.withIndex()) {
            if (d.verdict == Verdict.BLOCK && !d.reason.contains("blocked"))
                add("BLOCK_WITHOUT_REASON:" + i)
        }
    }

    fun line(): String = buildString(680) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"corpus_cases\":").append(CORPUS_SIZE)
        append(",\"allowed_schemes\":").append(ALLOWED_SCHEMES)
        append(",\"trusted\":").append(
            corpus().count { it.verdict == Verdict.TRUSTED })
        append(",\"block\":").append(
            corpus().count { it.verdict == Verdict.BLOCK })
        append(",\"needs_evidence\":").append(
            corpus().count { it.verdict == Verdict.NEEDS_EVIDENCE })
        append(",\"uri_echoed\":false")
        append(",\"invariant_violations\":").append(invariants().size)
        append(",\"webview_created\":false")
        append(",\"model_only\":true")
        append(",\"security_boundary\":false")
        append('}')
    }
}
