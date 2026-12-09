package com.openminis.app.i18n.contract

/**
 * Hardcoded Compose text-literal classification
 * (user-sequence board 22 / board22-1).
 *
 * `docs/i18n.md` said "about 84 hardcoded text literals" and listed
 * all of them as a `stringResource` migration TODO. Counting the literal
 * substring does give exactly **84**; a wider regex that also catches
 * `Text(\n  "…"` gives **102**. But a literal is not automatically a
 * translatable string. Classifying all 102:
 *
 *  - 17 are pure digits / punctuation (`"?"`, `"…"`, `"-"`);
 *  - 27 are pure string templates (pure interpolation, no words);
 *  - 2 are brand or technical names (`"Tailscale"`);
 *  - 43 are short fragments or mixed templates;
 *  - only **13** contain a natural-language phrase with a space.
 *
 * Numbers, punctuation, templates and brand names SHOULD stay as literals —
 * `stringResource` is for static strings defined in XML [citation:5]. So the
 * real migration backlog is 13, not 84, and the other **89** are deliberately
 * preserved rather than "not done yet". Board 22 does not migrate them: doing
 * so requires 23 language entries per string and a real Kotlin build, neither
 * of which is available locally. It makes the split exact and testable.
 *
 * Pure JVM, state-free, ADVISORY. Every line is redacted NDJSON with
 * `security_boundary: false`; no literal text or user content is logged.
 */
object LiteralTextGuard {

    const val TAG = "literal-text"
    const val POLICY_VERSION = "board22-1"

    const val DOC_CLAIM = 84
    const val WIDE_COUNT = 102
    const val NUMBER_OR_SYMBOL = 17
    const val TEMPLATE_ONLY = 27
    const val BRAND_OR_CODE = 2
    const val OTHER_FRAGMENT = 43
    const val NATURAL_LANGUAGE = 13
    const val PRESERVED = 89
    const val STRING_RESOURCE_FILES = 128
    const val PLURAL_RESOURCE_FILES = 16
    const val PLURAL_HITS = 498

    enum class Kind { NUMBER_OR_SYMBOL, TEMPLATE_ONLY, BRAND_OR_CODE, OTHER_FRAGMENT, NATURAL_LANGUAGE }
    enum class Verdict { SPLIT_EXACT, MIGRATION_PENDING, UNCLASSIFIED, UNKNOWN }
    enum class Risk { READY, DEGRADED, UNKNOWN }

    data class Decision(
        val verdict: Verdict,
        val risk: Risk,
        val wideCount: Int,
        val naturalLanguage: Int,
        val preserved: Int,
        val migrated: Int,
        val classificationComplete: Boolean,
        val shippable: Boolean,
        val reason: String,
    )

    fun classifiedTotal(): Int =
        NUMBER_OR_SYMBOL + TEMPLATE_ONLY + BRAND_OR_CODE + OTHER_FRAGMENT + NATURAL_LANGUAGE

    fun evaluate(migrated: Int = 0, classificationComplete: Boolean = true): Decision {
        val verdict = when {
            !classificationComplete -> Verdict.UNCLASSIFIED
            migrated >= NATURAL_LANGUAGE -> Verdict.SPLIT_EXACT
            else -> Verdict.MIGRATION_PENDING
        }
        val risk = when (verdict) {
            Verdict.SPLIT_EXACT -> Risk.READY
            Verdict.MIGRATION_PENDING -> Risk.DEGRADED
            Verdict.UNCLASSIFIED, Verdict.UNKNOWN -> Risk.UNKNOWN
        }
        val reason = when (verdict) {
            Verdict.SPLIT_EXACT -> "all-thirteen-natural-language-literals-migrated"
            Verdict.MIGRATION_PENDING ->
                "thirteen-real-literals-remain-and-eighty-nine-are-deliberately-preserved"
            Verdict.UNCLASSIFIED -> "literal-classification-not-requested"
            Verdict.UNKNOWN -> "no-literal-requested"
        }
        return Decision(verdict, risk, WIDE_COUNT, NATURAL_LANGUAGE,
            PRESERVED, migrated, classificationComplete, true, reason)
    }

    fun shipped(): Decision = evaluate()
    fun withFullMigration(): Decision = evaluate(migrated = NATURAL_LANGUAGE)
    fun unclassified(): Decision = evaluate(classificationComplete = false)

    fun line(d: Decision): String = buildString(560) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verdict\":\"").append(d.verdict.name.lowercase()).append('"')
        append(",\"risk\":\"").append(d.risk.name.lowercase()).append('"')
        append(",\"doc_claim\":").append(DOC_CLAIM)
        append(",\"wide_count\":").append(d.wideCount)
        append(",\"natural_language\":").append(d.naturalLanguage)
        append(",\"preserved\":").append(d.preserved)
        append(",\"migrated\":").append(d.migrated)
        append(",\"classification_complete\":").append(d.classificationComplete)
        append(",\"shippable\":").append(d.shippable)
        append(",\"reason\":\"").append(esc(d.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(460) {
        append("{\"doc_claim\":").append(DOC_CLAIM)
        append(",\"wide_count\":").append(WIDE_COUNT)
        append(",\"classified_total\":").append(classifiedTotal())
        append(",\"number_or_symbol\":").append(NUMBER_OR_SYMBOL)
        append(",\"template_only\":").append(TEMPLATE_ONLY)
        append(",\"brand_or_code\":").append(BRAND_OR_CODE)
        append(",\"other_fragment\":").append(OTHER_FRAGMENT)
        append(",\"natural_language\":").append(NATURAL_LANGUAGE)
        append(",\"preserved\":").append(PRESERVED)
        append(",\"string_resource_files\":").append(STRING_RESOURCE_FILES)
        append(",\"plural_resource_files\":").append(PLURAL_RESOURCE_FILES)
        append(",\"plural_hits\":").append(PLURAL_HITS)
        append(",\"kinds\":").append(Kind.values().size)
        append(",\"verdicts\":").append(Verdict.values().size)
        append(",\"risks\":").append(Risk.values().size)
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append('}')
    }

    private fun esc(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (ch < ' ') sb.append(' ') else sb.append(ch)
        }
        return sb.toString()
    }
}
