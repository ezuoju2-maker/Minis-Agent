package com.openminis.app.i18n.contract

/**
 * Board 15 P0-3: turn "keep forceLtr globally" into a per-tag decision.
 *
 * `LocaleWrap.forceLtr()` is deliberately NOT removed: its density /
 * fontScale compatibility fix is load-bearing. But `fa` (and `ar`, `he`, ...)
 * are declared RTL locales that always render LTR. The shipped
 * `BidiLanguageGuard.inspect()` already enumerates the five conflicts; this
 * object wraps it into an executable decision over all 23 UI tags, with an
 * explicit `degraded_forced_ltr` flag instead of a silent wrong direction.
 *
 * No Compose `LocalLayoutDirection`, `BidiFormatter` or icon mirroring is
 * installed: `rtl_installed_in_production=false`.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object BidiDirectionPolicy {

    const val TAG = "bidi-direction-policy"
    const val POLICY_VERSION = "board15-2"
    const val EXPECTED_RTL_UI_TAGS = 1

    data class Decision(
        val tag: String,
        val primaryLanguage: String,
        val localeIsRtl: Boolean,
        val allowRtl: Boolean,
        val isolateSpans: Boolean,
        val mirrorIcons: Boolean,
        val policy: BidiLanguageGuard.DirectionPolicy,
        val conflicts: List<BidiLanguageGuard.Conflict>,
        val degradedForcedLtr: Boolean,
        val reason: String,
    )

    data class Report(
        val tags: Int,
        val rtlTags: Int,
        val allowedRtl: Int,
        val degraded: Int,
        val isolated: Int,
        val violations: Int,
    ) {
        val rtlCoverageExact: Boolean get() =
            rtlTags == EXPECTED_RTL_UI_TAGS && violations == 0
    }

    fun decide(
        tag: String,
        forceLtrApplied: Boolean = true,
        hasLocalLayoutDirection: Boolean = false,
        hasBidiFormatter: Boolean = false,
        hasMirrorIconPolicy: Boolean = false,
        hasPseudolocale: Boolean = false,
    ): Decision {
        val v = BidiLanguageGuard.inspect(tag, forceLtrApplied,
            hasLocalLayoutDirection, hasBidiFormatter, hasMirrorIconPolicy,
            hasPseudolocale, hasMixedBidiText = true)
        val allowRtl = v.localeIsRtl && hasLocalLayoutDirection && !forceLtrApplied
        val isolate = hasBidiFormatter
        val mirror = allowRtl && hasMirrorIconPolicy
        return Decision(tag, v.primaryLanguage, v.localeIsRtl, allowRtl,
            isolate, mirror, v.policy, v.conflicts,
            v.localeIsRtl && forceLtrApplied,
            if (v.forcedLtrConflict) "degraded-forced-ltr-declared-not-silent"
            else v.reason)
    }

    /** All 23 UI tags; the shipped guard's RTL set is the only authority. */
    fun corpus(tags: Collection<String> = ReplyLanguageGuard.UI_TAGS): Report {
        var rtl = 0; var allowed = 0; var degraded = 0; var isolated = 0
        var violations = 0
        for (t in tags) {
            val d = decide(t)
            if (d.localeIsRtl) rtl++
            if (d.allowRtl) allowed++
            if (d.degradedForcedLtr) degraded++
            if (d.isolateSpans) isolated++
            if (!d.localeIsRtl && d.allowRtl) violations++
            if (d.localeIsRtl && !d.degradedForcedLtr) violations++
            if (d.policy == BidiLanguageGuard.DirectionPolicy.UNDECIDED) violations++
        }
        return Report(tags.size, rtl, allowed, degraded, isolated, violations)
    }

    /** Decision table must not drift from `locales_config.xml`'s tag set. */
    fun tagSetDifference(uiTags: Collection<String>): Set<String> =
        ((uiTags - ReplyLanguageGuard.UI_TAGS) +
            (ReplyLanguageGuard.UI_TAGS - uiTags)).toSet()

    fun line(d: Decision): String = buildString(360) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"tag\":\"").append(d.tag.take(16)).append('"')
        append(",\"primary\":\"").append(d.primaryLanguage.take(8)).append('"')
        append(",\"locale_is_rtl\":").append(d.localeIsRtl)
        append(",\"allow_rtl\":").append(d.allowRtl)
        append(",\"isolate_spans\":").append(d.isolateSpans)
        append(",\"mirror_icons\":").append(d.mirrorIcons)
        append(",\"policy\":\"").append(d.policy.name.lowercase()).append('"')
        append(",\"conflicts\":").append(d.conflicts.size)
        append(",\"degraded_forced_ltr\":").append(d.degradedForcedLtr)
        append(",\"rtl_installed_in_production\":false")
        append(",\"reason\":\"").append(d.reason).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(r: Report = corpus()): String = buildString(340) {
        append("{\"event\":\"").append(TAG).append("-audit\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"tags\":").append(r.tags)
        append(",\"rtl_tags\":").append(r.rtlTags)
        append(",\"allowed_rtl\":").append(r.allowedRtl)
        append(",\"degraded\":").append(r.degraded)
        append(",\"isolated\":").append(r.isolated)
        append(",\"violations\":").append(r.violations)
        append(",\"rtl_coverage_exact\":").append(r.rtlCoverageExact)
        append(",\"rtl_installed_in_production\":false")
        append(",\"security_boundary\":false")
        append('}')
    }
}
