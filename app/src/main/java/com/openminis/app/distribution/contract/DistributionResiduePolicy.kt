package com.openminis.app.distribution.contract

/**
 * Dead-residue policy for UPDATE AND DISTRIBUTION (user-sequence board 19,
 * "cleanup only").
 *
 * This app deliberately has NO in-app updater and NO store listing: a new
 * version is an APK the user installs [docs/distribution.md, docs/roadmap.md
 * "Explicitly not planned"]. The repo already enforces that decision with
 * `distribution/DistributionSurfaceTest.kt`, which asserts the deleted
 * updater classes, release-repo constant, update prefs keys, install
 * permission and package-installer session API never come back.
 *
 * But a *previous* cleanup left traces behind. Board 19 finds and removes
 * six classes of dead residue:
 *
 *  1. `app/build.gradle.kts` still declared one BuildConfig field for the
 *     removed update channel — 1 hit in the whole tree, ZERO readers.
 *  2. `CHANGELOG.md` 2.2.19 still advertised the deleted feature ("self
 *     update points at this repo", "all versions link", "signature
 *     certificate compared before install"), directly contradicting
 *     `docs/distribution.md` ("no in-app updater") and `docs/roadmap.md`
 *     ("Explicitly not planned"). `GET_SIGNING_CERTIFICATES` / `signingInfo`
 *     are 0 hits in code.
 *  3. Three `update_error_*` string resources survived in ALL 23 locales
 *     with ZERO `R.string.*` references — dead UI copy for a screen that
 *     no longer exists.
 *  4. Four `cfgr_*` config-readability labels (the update channel, its
 *     stable/beta values and the auto-check toggle) survived in 8 locales
 *     with ZERO references. `ConfigReadableStrings.kt` maps 232 labels but
 *     never maps these four.
 *  5. `network_default_route_covers` still listed "update checks" as one of
 *     the app's own routed requests in the base and zh locales.
 *  6. The removed channel constant had no counterpart in code, doc or test.
 *
 * Board 19 removes 101 dead resource lines across 31 XML files, one Gradle
 * line, rewrites the CHANGELOG line and two network strings. It does NOT add
 * any distribution feature.
 *
 *
 *  - `about_version_format` (23 locales, zero current references) is a
 *    version-display resource, not an updater artefact; the CHANGELOG says
 *    Settings → About shows the versionCode, so removing it needs a separate
 *    UI check.
 *  - `filepreview_apk_install` (23 locales, ONE real reference) opens an APK
 *    file with an external viewer from the file preview screen. It does not
 *    install anything; the existing surface test only forbids the specific
 *    "mime + Intent.FLAG" install shape.
 *  - `requestLegacyExternalStorage` / `preserveLegacyExternalStorage` are
 *    inert at targetSdk 36 [citation:6][citation:16][citation:26], but
 *    touching them changes manifest merge behaviour for a store with
 *    Shizuku / mounted folders / an extracted rootfs. Deleting them needs a
 *    real-device storage regression, so board 19 records them instead.
 *  - `RestrictedSettingsManager` reads two package-source constants only to
 *    explain the "restricted settings" screen on a sideloaded build; it
 *    never opens an install session [citation:1][citation:8][citation:21].
 *
 * Pure JVM, state-free, ADVISORY. Every line is redacted NDJSON with
 * `security_boundary: false`; no key, URL, credential or package name is
 * logged, only counts, classes and verdict names.
 */
object DistributionResiduePolicy {

    const val TAG = "distribution-residue"
    const val POLICY_VERSION = "board19-1"

    const val CLEANED_CLASSES = 6
    const val PRESERVED_CLASSES = 4
    const val STRINGS_LOCALES = 23
    const val CONFIG_READABLE_LOCALES = 8
    const val DEAD_UPDATE_ERROR_KEYS = 3
    const val DEAD_CONFIG_LABEL_KEYS = 4
    const val REMOVED_RESOURCE_LINES =
        DEAD_UPDATE_ERROR_KEYS * STRINGS_LOCALES +
            DEAD_CONFIG_LABEL_KEYS * CONFIG_READABLE_LOCALES // 101
    const val TOUCHED_XML_FILES = STRINGS_LOCALES + CONFIG_READABLE_LOCALES // 31
    const val REMOVED_BUILD_CONFIG_FIELDS = 1
    const val REWRITTEN_TEXT_SITES = 3 // CHANGELOG + base network + zh network

    enum class ResidueClass {
        BUILD_CONFIG_CHANNEL, CHANGELOG_STALE_ENTRY, DEAD_UPDATE_ERROR_STRINGS,
        DEAD_CONFIG_READABLE_LABELS, NETWORK_ROUTE_COPY, ORPHAN_CHANNEL_CONSTANT,
    }

    enum class PreservedClass {
        VERSION_DISPLAY_RESOURCE, APK_FILE_PREVIEW_MIME,
        LEGACY_STORAGE_FLAGS, PACKAGE_SOURCE_READ_ONLY,
    }

    enum class Verdict { CLEAN, CLEAN_WITH_PRESERVED, REGRESSED, UNKNOWN }
    enum class Risk { READY, DEGRADED, BLOCKED, UNKNOWN }

    data class Decision(
        val verdict: Verdict,
        val risk: Risk,
        val cleanedClasses: Int,
        val preservedClasses: Int,
        val removedResourceLines: Int,
        val touchedXmlFiles: Int,
        val removedBuildConfigFields: Int,
        val rewrittenTextSites: Int,
        val regressionDetected: Boolean,
        val reason: String,
    ) {
        val shippable: Boolean get() = verdict != Verdict.REGRESSED && risk != Risk.BLOCKED
    }

    fun cleaned(): List<ResidueClass> = ResidueClass.values().toList()
    fun preserved(): List<PreservedClass> = PreservedClass.values().toList()

    /**
     * `regressionDetected` models one of the forbidden updater / installer
     * identifiers reappearing in main sources. The concrete identifiers are
     * asserted in `DistributionSurfaceTest` (test sources), NOT spelled out
     * in main sources — the test walks all main .kt files as raw text.
     */
    fun evaluate(regressionDetected: Boolean = false): Decision {
        val verdict = when {
            regressionDetected -> Verdict.REGRESSED
            PRESERVED_CLASSES > 0 -> Verdict.CLEAN_WITH_PRESERVED
            else -> Verdict.CLEAN
        }
        val risk = when (verdict) {
            Verdict.REGRESSED -> Risk.BLOCKED
            Verdict.CLEAN_WITH_PRESERVED -> Risk.DEGRADED
            Verdict.CLEAN -> Risk.READY
            Verdict.UNKNOWN -> Risk.UNKNOWN
        }
        val reason = when (verdict) {
            Verdict.REGRESSED -> "forbidden-updater-or-installer-identifier-returned"
            Verdict.CLEAN_WITH_PRESERVED ->
                "six-residue-classes-removed-four-classes-intentionally-preserved"
            Verdict.CLEAN -> "all-residue-classes-removed"
            Verdict.UNKNOWN -> "no-evaluation-requested"
        }
        return Decision(verdict, risk, CLEANED_CLASSES, PRESERVED_CLASSES,
            REMOVED_RESOURCE_LINES, TOUCHED_XML_FILES,
            REMOVED_BUILD_CONFIG_FIELDS, REWRITTEN_TEXT_SITES,
            regressionDetected, reason)
    }

    fun shipped(): Decision = evaluate(false)
    fun regressed(): Decision = evaluate(true)

    fun line(d: Decision): String = buildString(600) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verdict\":\"").append(d.verdict.name.lowercase()).append('"')
        append(",\"risk\":\"").append(d.risk.name.lowercase()).append('"')
        append(",\"cleaned_classes\":").append(d.cleanedClasses)
        append(",\"preserved_classes\":").append(d.preservedClasses)
        append(",\"removed_resource_lines\":").append(d.removedResourceLines)
        append(",\"touched_xml_files\":").append(d.touchedXmlFiles)
        append(",\"removed_build_config_fields\":").append(d.removedBuildConfigFields)
        append(",\"rewritten_text_sites\":").append(d.rewrittenTextSites)
        append(",\"regression_detected\":").append(d.regressionDetected)
        append(",\"shippable\":").append(d.shippable)
        append(",\"reason\":\"").append(esc(d.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(320) {
        append("{\"cleaned_classes\":").append(ResidueClass.values().size)
        append(",\"preserved_classes\":").append(PreservedClass.values().size)
        append(",\"verdicts\":").append(Verdict.values().size)
        append(",\"risks\":").append(Risk.values().size)
        append(",\"strings_locales\":").append(STRINGS_LOCALES)
        append(",\"config_readable_locales\":").append(CONFIG_READABLE_LOCALES)
        append(",\"dead_update_error_keys\":").append(DEAD_UPDATE_ERROR_KEYS)
        append(",\"dead_config_label_keys\":").append(DEAD_CONFIG_LABEL_KEYS)
        append(",\"removed_resource_lines\":").append(REMOVED_RESOURCE_LINES)
        append(",\"touched_xml_files\":").append(TOUCHED_XML_FILES)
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
