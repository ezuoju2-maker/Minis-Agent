package com.openminis.app.i18n.contract

/**
 * Board 22 P1-2: bidi isolation policy and hard-direction site decisions.
 *
 * `LocaleWrap.forceLtr()` pins LTR on both API branches, so `values-fa`
 * (2 710 translated strings) is never rendered right-to-left. This object
 * models the isolation decision without echoing any text and locks the
 * known `RTL_FORCED_LTR` violation as a DEGRADED state, not an exception.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object BidiTextPolicy {

    const val TAG = "bidi-text-policy"
    const val POLICY_VERSION = "board22-2"
    const val FORCE_LTR_SITES = 1
    const val CORPUS_SIZE = 10

    enum class Base { LTR, RTL }
    enum class Kind { PLAIN, PATH_OR_URL, MODEL_ID, NUMBER, TRAILING_PUNCT }
    enum class Strategy { NONE, ISOLATE, ISOLATE_WITH_DIRECTION, EMBED_WITH_PDF }
    enum class Verdict { OK, DEGRADED }

    data class Decision(val kind: Kind, val strategy: Strategy,
        val directionalMarks: Int, val verdict: Verdict, val reason: String)

    /** Output carries only booleans, enums and counts — never the text. */
    fun decide(textKind: Kind, base: Base, containsStrongRtl: Boolean): Decision {
        val needsIsolation = when (textKind) {
            Kind.PATH_OR_URL, Kind.MODEL_ID -> true
            Kind.NUMBER, Kind.TRAILING_PUNCT -> base == Base.RTL
            Kind.PLAIN -> base == Base.RTL && containsStrongRtl
        }
        val strategy = when {
            !needsIsolation -> Strategy.NONE
            textKind == Kind.PATH_OR_URL || textKind == Kind.MODEL_ID ->
                Strategy.ISOLATE_WITH_DIRECTION
            base == Base.RTL -> Strategy.ISOLATE
            else -> Strategy.EMBED_WITH_PDF
        }
        val marks = if (needsIsolation) 2 else 0
        return Decision(textKind, strategy, marks,
            if (base == Base.RTL && LocaleSwitchConsistencyModel.RTL_FORCED_LTR)
                Verdict.DEGRADED else Verdict.OK,
            if (base == Base.RTL && LocaleSwitchConsistencyModel.RTL_FORCED_LTR)
                "RTL_FORCED_LTR" else "ok")
    }

    fun corpus(): List<Decision> = Kind.values().flatMap { k ->
        listOf(Base.LTR, Base.RTL).map { b -> decide(k, b, k == Kind.PLAIN) }
    }

    fun replay(): Pair<Int, Int> {
        val c = corpus()
        return c.size to c.count { it.strategy != Strategy.NONE }
    }

    fun line(): String {
        val (cases, isolated) = replay()
        return buildString(640) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"corpus_cases\":").append(cases)
            append(",\"isolated\":").append(isolated)
            append(",\"force_ltr_sites\":").append(FORCE_LTR_SITES)
            append(",\"rtl_forced_ltr\":").append(
                LocaleSwitchConsistencyModel.RTL_FORCED_LTR)
            append(",\"hard_direction_sites_scanned\":false")
            append(",\"text_echoed\":false")
            append(",\"layout_direction_changed\":false")
            append(",\"model_only\":true")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
