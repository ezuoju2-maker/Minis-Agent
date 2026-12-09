package com.openminis.app.share.contract

/**
 * Precision clipboard-sensitivity policy
 * (user-sequence board 23 / board23-1).
 *
 * `ui/chat/MarkdownClipboard.kt` copies chat content three ways —
 * `copyPlain`, `copyMarkdown`, `copyRichText` — all straight into
 * `ClipboardManager.setPrimaryClip(ClipData.newPlainText(...))`. Before board
 * 23 the production tree had **0 hits** for `EXTRA_IS_SENSITIVE`; the only two
 * occurrences were text inside board 07's `DeviceCapabilityContract`, which
 * explicitly logged the flag as one of its eight ABSENT capabilities.
 *
 * Android 13+ and OWASP MASWE-0030 require marking sensitive clipboard data
 * so the keyboard GUI masks its preview and clipboard history does not show
 * it in cleartext [citation:3][citation:5][citation:15]. Chat content in an
 * agent app often carries API keys, OAuth tokens, OTPs, private keys and
 * private conversation text.
 *
 * Board 23 deliberately does NOT mark every copy as sensitive. Masking the
 * keyboard preview for an ordinary "copy this paragraph" action would degrade
 * the normal UX and is exactly the kind of blanket rule board 04 rejected.
 * Instead it classifies the text with five credential-shaped families and
 * sets the flag ONLY on a hit. Clean text keeps today's behaviour bit-for-bit.
 *
 * Pure JVM, state-free, ADVISORY for the decision; `MarkdownClipboard` applies
 * the real Android `ClipDescription` extra. No content is ever logged.
 */
object ShareClipboardPolicy {

    const val TAG = "share-clipboard"
    const val POLICY_VERSION = "board23-1"

    /** `ClipDescription.EXTRA_IS_SENSITIVE` on API 33+ SDKs. */
    const val EXTRA_NAME_API_33 = "android.content.extra.IS_SENSITIVE"
    /** Literal used when compiled against API 32 or lower. */
    const val EXTRA_NAME_LEGACY = "android.content.extra.IS_SENSITIVE"
    const val API_33 = 33
    const val COPY_METHODS = 3
    const val CLIPDATA_NEWPLAINTEXT_HITS = 20
    const val CLIPDATA_NEWPLAINTEXT_FILES = 16
    const val SENSITIVE_FLAG_HITS_BEFORE_FIX = 0
    const val CREDENTIAL_FAMILIES = 5
    const val MAX_CLASSIFIED_CHARS = 200_000

    enum class Family { API_KEY, OAUTH_TOKEN, PRIVATE_KEY, OTP_CODE, CREDENTIAL_ASSIGNMENT }
    enum class Verdict { PLAIN, SENSITIVE, UNCLASSIFIED }
    enum class ApiBranch { API_33_PLUS, LEGACY }

    data class Decision(
        val verdict: Verdict,
        val apiBranch: ApiBranch,
        val families: List<Family>,
        val extraName: String,
        val maskPreview: Boolean,
        val reason: String,
    )

    private val RULES: List<Pair<Regex, Family>> = listOf(
        Regex("""\b(?:sk-ant-[A-Za-z0-9_-]{12,}|sk-[A-Za-z0-9_-]{16,}|AIza[0-9A-Za-z_-]{20,})\b""")
            to Family.API_KEY,
        Regex("""\b(?:gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|xox[abprs]-[A-Za-z0-9-]{8,}|(?:AKIA|ASIA)[0-9A-Z]{16})\b""")
            to Family.OAUTH_TOKEN,
        Regex("""-----BEGIN [A-Z ]*PRIVATE KEY-----""") to Family.PRIVATE_KEY,
        Regex("""(?i)\b(?:otp|verification code|one[- ]time (?:code|password)|验证码|动态口令)\b\s*[:：]?\s*\d{4,8}\b""")
            to Family.OTP_CODE,
        Regex("""(?i)\b(?:api[_-]?key|token|secret|password|passwd|access[_-]?token)\b\s*["']?\s*[=:]\s*["']?[^\s"',;]{6,}""")
            to Family.CREDENTIAL_ASSIGNMENT,
    )

    fun rules(): List<Pair<Regex, Family>> = RULES

    fun decide(content: String, sdkInt: Int = API_33): Decision {
        val branch = if (sdkInt >= API_33) ApiBranch.API_33_PLUS else ApiBranch.LEGACY
        if (content.length > MAX_CLASSIFIED_CHARS) {
            return Decision(Verdict.UNCLASSIFIED, branch, emptyList(),
                if (branch == ApiBranch.API_33_PLUS) EXTRA_NAME_API_33 else EXTRA_NAME_LEGACY,
                false, "content-exceeds-the-classification-window")
        }
        val families = LinkedHashSet<Family>()
        for ((rule, family) in RULES) {
            if (rule.containsMatchIn(content)) families.add(family)
        }
        val sensitive = families.isNotEmpty()
        val verdict = if (sensitive) Verdict.SENSITIVE else Verdict.PLAIN
        return Decision(
            verdict, branch, families.toList(),
            if (branch == ApiBranch.API_33_PLUS) EXTRA_NAME_API_33 else EXTRA_NAME_LEGACY,
            sensitive,
            if (sensitive) "credential-shaped-content-detected-mask-keyboard-preview"
            else "no-credential-shape-keep-plain-clipboard",
        )
    }

    /** Bounded, redacted NDJSON. Never contains the copied content. */
    fun line(d: Decision): String = buildString(420) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verdict\":\"").append(d.verdict.name.lowercase()).append('"')
        append(",\"api_branch\":\"").append(d.apiBranch.name.lowercase()).append('"')
        append(",\"family_count\":").append(d.families.size)
        append(",\"families\":\"")
            .append(d.families.joinToString(",") { it.name.lowercase() }).append('"')
        append(",\"mask_preview\":").append(d.maskPreview)
        append(",\"content_logged\":false")
        append(",\"security_boundary\":false")
        append('}')
    }

    fun plainSample(): Decision = decide("Here is a short summary of the meeting notes.")
    fun sensitiveSample(): Decision =
        decide("Use api_key=sk-ant-abcdefghijklmnop0123456789 for the request.")
    fun legacySample(): Decision = decide("otp: 482913", sdkInt = 32)
    fun unclassifiedSample(): Decision = decide("x".repeat(MAX_CLASSIFIED_CHARS + 1))

    fun audit(): String = buildString(420) {
        append("{\"copy_methods\":").append(COPY_METHODS)
        append(",\"clipdata_newplaintext_hits\":").append(CLIPDATA_NEWPLAINTEXT_HITS)
        append(",\"clipdata_newplaintext_files\":").append(CLIPDATA_NEWPLAINTEXT_FILES)
        append(",\"sensitive_flag_hits_before_fix\":").append(SENSITIVE_FLAG_HITS_BEFORE_FIX)
        append(",\"credential_families\":").append(CREDENTIAL_FAMILIES)
        append(",\"api_33\":").append(API_33)
        append(",\"max_classified_chars\":").append(MAX_CLASSIFIED_CHARS)
        append(",\"families\":").append(Family.values().size)
        append(",\"verdicts\":").append(Verdict.values().size)
        append(",\"api_branches\":").append(ApiBranch.values().size)
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append('}')
    }
}
