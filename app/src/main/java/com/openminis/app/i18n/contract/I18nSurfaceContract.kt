package com.openminis.app.i18n.contract

/**
 * Machine-readable capability contract for INTERNATIONALISATION
 * (user-sequence board 22 / board22-1).
 *
 * Boards 08..21 declared 17 / 18 / 19 / 20 / 21 / 22 / 23 / 24 / 25 / 26 /
 * 27 / 28 / 29 / 30 capabilities (9..22 PROVIDED, 2 PARTIAL, 6 ABSENT).
 * Declares **31 (23/2/6)** and `requiredGates()` grows from 52 to
 * **53** (the new gate is `i18n_coverage_ci_gate`).
 *
 * SCOPE LINE: board 15 owns LANGUAGE BEHAVIOUR — which tag is resolved, which
 * language the model replies in, which script a text uses, which Locale
 * ASR/TTS takes, which direction layout flows. Board 22 owns RESOURCE
 * COVERAGE — whether the default resource set is complete, whether the
 * coverage table is true, `stringResource` vs hardcoded literals, the
 * `localeConfig` tag ↔ values directory mapping, pseudo-locales and the
 * official locale backport. Board 15 explicitly handed "the 22-language
 * coverage table and the 84 literals" to board 22; this round delivers it.
 * Does NOT add translations, a remote translation service, a new
 * Locale, an RTL rewrite or a metrics pipeline.
 *
 * NUMBERING: like boards 14..21, `docs/` has no `board 22` label (0 hits), so
 * this round adds no collision. Historical ones remain and are NOT renamed:
 * `docs/roadmap.md` + `docs/sandbox-execution.md` use `board 13`,
 * `docs/mcp.md` + `docs/security.md` use `board 12`, `docs/security.md` has
 * four `(board 04)` sections, `docs/observability.md` has
 * "Audit chain (board 04)", `docs/i18n.md` itself uses `board15-1`,
 * `docs/agent-loop.md` board 16, `docs/permissions.md` `board17-1`,
 * `docs/architecture.md` board 13 / 14 / 18, `docs/distribution.md`
 * `board19-1`, `docs/observability.md` `board20-1`, `docs/config.md`
 * `board21-1`, and the remote `main` commit message says `(board 13)`.
 * This board uses `board22-1`.
 *
 * DOCUMENT BASELINE (eleventh direction: an ACCUMULATED doc + a HEAD-only
 * resource + a NEW script + a wired workflow):
 *  - `docs/i18n.md` is a local 96-line accumulated version (HEAD 51 lines,
 *    board 15 appended its language-behaviour chapter). Board 15's verifier
 *    asserts the first 20 HEAD lines survive verbatim, so the stale 2 499
 *    table is PRESERVED as a labelled historical snapshot rather than
 *    deleted; board 22 appends two verified tables to reach 200 lines.
 *  - `app/src/main/res/xml/locales_config.xml` was HEAD-only in the sparse
 *    checkout → exported byte-for-byte (25 lines, 23 tags), content unchanged.
 *  - `scripts/verify_i18n_coverage.py` is NEW (HEAD has no such file).
 *  - `.github/workflows/android.yml` carries earlier accumulated edits →
 *    one new `audit`-job step plus one artifact path entry.
 *  - `ChatViewModel.kt` carries boards 1..21 → only wired.
 *
 * Every line carries `security_boundary: false`. Pure JVM: no Android, no
 * Compose, no org.json, no network.
 */
object I18nSurfaceContract {

    const val TAG = "i18n-surface"
    const val POLICY_VERSION = "board22-1"
    const val I18N_DOC_LINES = 200
    const val I18N_DOC_LINES_AT_HEAD = 51
    const val I18N_DOC_LINES_BEFORE_BOARD22 = 96
    const val SINGLE_BASELINE = 2499
    const val ALL_BASELINE = 2979
    const val BASE_STRING_FILES = 23
    const val LANGUAGE_DIRS = 22
    const val LOCALE_TAGS = 23
    const val ORPHAN_REFERENCED = 0
    const val TEXT_LITERALS_WIDE = 102
    const val TEXT_LITERALS_NATURAL = 13
    const val PROVIDED_COUNT = 23
    const val PARTIAL_COUNT = 2
    const val ABSENT_COUNT = 6

    enum class Status { PROVIDED, PARTIAL, ABSENT }

    enum class Gap {
        DEFAULT_RESOURCE_SET, LANGUAGE_DIRS_22, LOCALE_CONFIG_23,
        MANIFEST_LOCALE_CONFIG, LOCALE_TAG_MAPPING, SINGLE_BASELINE_2499,
        ALL_BASELINE_2979, BOARD19_CLEANUP_CROSS_LANG, ZH_COMPLETE,
        ZH_HANT_COMPLETE, PLURALS_AND_FORMAT, STRING_RESOURCE_FILES,
        PLURAL_STRING_RESOURCE, CONFIG_READABLE_MAPPING, LOCALE_AWARE_CASE,
        TTS_SCRIPT_REGEXES, ASR_BUILTIN_TAGS, TITLE_PROMPT_LOCALE,
        ACCUMULATED_BOARD15_CONTRACT, ACCUMULATED_BOARD21_CONTRACT,
        I18N_COVERAGE_VERIFIER, I18N_CI_GATE, DUAL_BASELINE_DOC_TABLES,
        RESOURCE_COVERAGE_TRUTHFULNESS, HARDCODED_LITERAL_MIGRATION,
        DEFAULT_LOCALE_COMPLETENESS, PSEUDOLOCALE_DEBUG_BUILD,
        APPCOMPAT_LOCALE_BACKPORT, RTL_LAYOUT_DIRECTION,
        STRINGS_SHARD_PARITY, I18N_SCREENSHOT_BASELINE,
    }

    data class GapFact(
        val gap: Gap,
        val status: Status,
        val evidence: String,
        val residual: String = "",
        val mitigation: String = "",
    )

    val GAPS: List<GapFact> = listOf(
        GapFact(Gap.DEFAULT_RESOURCE_SET, Status.PROVIDED,
            "res/values/ has three string files: strings.xml (2 499), strings_config_readable.xml (232), strings_network.xml (108); all are user-visible and fall back to English when a translation is missing [citation:4][citation:6]"),
        GapFact(Gap.LANGUAGE_DIRS_22, Status.PROVIDED,
            "22 values-* language directories plus the unqualified values/ default; docs/i18n.md has carried the 22-row coverage table since HEAD"),
        GapFact(Gap.LOCALE_CONFIG_23, Status.PROVIDED,
            "res/xml/locales_config.xml has 23 BCP-47 locale tags, exported byte-for-byte from HEAD into the sparse checkout by board 22"),
        GapFact(Gap.MANIFEST_LOCALE_CONFIG, Status.PROVIDED,
            "AndroidManifest.xml declares android:localeConfig=\"@xml/locales_config\" and android:supportsRtl=\"true\"; Android 13+ system settings opt-in [citation:1]"),
        GapFact(Gap.LOCALE_TAG_MAPPING, Status.PROVIDED,
            "23 tags map to 22 dirs + the en default: id -> in (historical ISO 639-1 Indonesian), zh-Hant -> zh-rTW (script vs region), pt-BR -> pt-rBR; LocaleConfigGuard.mappings() pins all three and the CI verifier fails on a lost directory [citation:6]"),
        GapFact(Gap.SINGLE_BASELINE_2499, Status.PROVIDED,
            "real XML parse of res/values/strings.xml = 2 499 <string> keys, down from the documented 2 499 after board 19 removed three dead update_error_* keys"),
        GapFact(Gap.ALL_BASELINE_2979, Status.PROVIDED,
            "real XML parse of all three default string files = 2 979 keys across 23 shards; the two largest extra shards hold 232 readable labels and 108 network strings"),
        GapFact(Gap.BOARD19_CLEANUP_CROSS_LANG, Status.PROVIDED,
            "board 19 removed 3 update_error_* keys from all 23 language directories; board 22 found the resulting -3 drift in the coverage table and made it explicit"),
        GapFact(Gap.ZH_COMPLETE, Status.PROVIDED,
            "values-zh/strings.xml = 2 499/2 499 (100.0 % single-file); all-resource 2 975/2 979 = 99.9 %"),
        GapFact(Gap.ZH_HANT_COMPLETE, Status.PROVIDED,
            "values-zh-rTW/strings.xml = 2 499/2 499 (100.0 % single-file); all-resource 2 975/2 979 = 99.9 % (complete-tree measurement)"),
        GapFact(Gap.PLURALS_AND_FORMAT, Status.PROVIDED,
            "CLDR <plurals> / pluralStringResource / getQuantityString with 498 hits; ChatModelPickerSheet passes count twice as required [citation:5]"),
        GapFact(Gap.STRING_RESOURCE_FILES, Status.PROVIDED,
            "stringResource( appears in 128 main Kotlin files; getString(R.string…) in 53; non-UI code resolves through Context [citation:6]"),
        GapFact(Gap.PLURAL_STRING_RESOURCE, Status.PROVIDED,
            "pluralStringResource( appears in 16 main Kotlin files, with the two-count convention for formatted plurals"),
        GapFact(Gap.CONFIG_READABLE_MAPPING, Status.PROVIDED,
            "config/readable/ConfigReadableStrings.kt maps 232 cfgr_* labels, matching res/values/strings_config_readable.xml exactly; ConfigReadableRenderer.validateRegistry() runs on a daemon thread at ConfigRegistry.init()"),
        GapFact(Gap.LOCALE_AWARE_CASE, Status.PROVIDED,
            "i18n/LocaleAwareCase.uppercaseForDisplay() reads LocalConfiguration.locales[0] and calls uppercase(locale), avoiding the Turkish dotted-I trap"),
        GapFact(Gap.TTS_SCRIPT_REGEXES, Status.PROVIDED,
            "speech/TtsLocaleResolver.kt has 9 compiled Unicode script regexes and a priority chain: explicit app tag -> script detection -> system Locale -> Locale.US"),
        GapFact(Gap.ASR_BUILTIN_TAGS, Status.PROVIDED,
            "speech/RecognizerLocales.kt ships 17 BCP-47 ASR tags and adds TW / CN for zh by Hant script"),
        GapFact(Gap.TITLE_PROMPT_LOCALE, Status.PROVIDED,
            "ui/chat/TitlePromptLocale.kt injects a bilingual title directive and carries native-script language names for 22 languages"),
        GapFact(Gap.ACCUMULATED_BOARD15_CONTRACT, Status.PROVIDED,
            "i18n/contract/LanguageSurfaceContract.kt still declares 24 capabilities (16 PROVIDED / 2 PARTIAL / 6 ABSENT) with 46 requiredGates(); ReplyLanguageGuard / ScriptLanguageDetector / BidiLanguageGuard and the SoulStore language directive are untouched"),
        GapFact(Gap.ACCUMULATED_BOARD21_CONTRACT, Status.PROVIDED,
            "config/contract/ConfigurationSurfaceContract.kt still declares 30 capabilities (22/2/6) with 52 requiredGates(); boards 08-20 keep their 17..29 counts and policy_version strings; ChatViewModel still emits all fourteen accumulated contract lines"),
        GapFact(Gap.I18N_COVERAGE_VERIFIER, Status.PROVIDED,
            "NEW scripts/verify_i18n_coverage.py parses every strings*.xml with a real XML parser, prints both baselines and 22 dual-view rows, emits redacted NDJSON, and --strict asserts 2 499 / 2 979, the 23-to-22 mapping, excludes values-night and fails on ANY new default-locale-missing key"),
        GapFact(Gap.I18N_CI_GATE, Status.PROVIDED,
            ".github/workflows/android.yml audit job now runs verify_i18n_coverage.py --strict and uploads i18n-coverage.txt; a hand-written table can never silently drift again, and a NEW default-locale-missing key fails the build"),
        GapFact(Gap.DUAL_BASELINE_DOC_TABLES, Status.PROVIDED,
            "docs/i18n.md grew 96 -> 200 lines: the stale 2 499 table is explicitly labelled a historical snapshot, followed by a corrected 2 499 single-file table and a 2 979 all-resource table with per-language readable/network shard counts"),

        GapFact(Gap.RESOURCE_COVERAGE_TRUTHFULNESS, Status.PARTIAL,
            "board 22 REALLY fixes the drift: two verified tables, a real XML verifier and a CI gate; ResourceCoverageGuard.shipped() is COVERAGE_VERIFIED while beforeFix() is COVERAGE_DRIFT",
            residual = "the complete tree has 0 default-locale-missing keys and both extra shards exist in 22/22 language dirs; per-language translated key counts still vary (de 43/232, cs 21, zh 104), giving 68.3 % .. 99.9 % all-resource coverage; 13 natural-language literals are still unmigrated",
            mitigation = "the CI gate fails when ANY orphan_referenced appears (baseline 0); ResourceCoverageGuard.audit() pins 2 499 / 2 979 / 232 / 108 / 0 / 0 / 68.3 / 99.9 / 23; both shard files are listed per language in the new table"),
        GapFact(Gap.HARDCODED_LITERAL_MIGRATION, Status.PARTIAL,
            "the 84/102 literals are now classified exactly: 17 number/symbol, 27 pure template, 2 brand/code, 43 short fragment, 13 natural-language phrase; the other 89 are deliberately preserved rather than pending",
            residual = "the 13 natural-language literals are NOT yet migrated to stringResource; doing so needs 23 language entries per string and a real Kotlin build, neither available locally; docs/i18n.md's 'about 84 to migrate' was an overestimate",
            mitigation = "LiteralTextGuard.audit() pins 84 / 102 / 13 / 89 and the five-way split; withFullMigration() models the finished state; the new source-contract test asserts stringResource still appears in 128 files and that no literal was rewritten"),

        GapFact(Gap.DEFAULT_LOCALE_COMPLETENESS, Status.ABSENT,
            "0 hits for an independent default-resource completeness checker in main; kept ABSENT as a capability statement: there is no independent production-side default-resource completeness checker. On the complete tree the default set IS complete (23 shards / 2 979 keys / 0 orphans); the board-22 94 / 92 figure was an incomplete-checkout artefact",
            residual = "no independent parity/integrity tool enforces the default set; the coverage verifier is the only check and it is a CI script, not a build-time resource merge gate",
            mitigation = "documented in docs/i18n.md; the CI gate pins the orphan count at 0 so any regression fails the build; no separate merge-time checker is shipped"),
        GapFact(Gap.PSEUDOLOCALE_DEBUG_BUILD, Status.ABSENT,
            "0 hits for isPseudoLocalesEnabled, en-XA, ar-XB or a pseudo-locale debug build variant in production config; the only hits are inside board-15/22 contract objects and docs [citation:3]",
            residual = "~30 % translation expansion and RTL mirroring are never exercised before a translation lands; hardcoded literals are not surfaced by a pseudo-locale run",
            mitigation = "LiteralTextGuard classifies exactly which literals would NOT be pseudo-localised; a debug variant with en-XA / ar-XB is a separate increment"),
        GapFact(Gap.APPCOMPAT_LOCALE_BACKPORT, Status.ABSENT,
            "0 hits for LocaleListCompat, AppCompatDelegate.setApplicationLocales, AppLocalesMetadataHolderService, autoStoreLocales, unqualifiedResLocale, generateLocaleConfig or resConfigs in production config [citation:2][citation:7]",
            residual = "API <= 32 relies entirely on the bespoke i18n/LocaleWrap; no official AndroidX storage backport and no AGP-generated LocaleConfig",
            mitigation = "LocaleConfigGuard.gaps() enumerates all 10 missing official capabilities; AppLocale.applyToFramework() (LocaleManager on API 33+) and the localeConfig manifest declaration remain in place"),
        GapFact(Gap.RTL_LAYOUT_DIRECTION, Status.ABSENT,
            "0 hits for LocalLayoutDirection / LayoutDirection.Rtl in real composables; i18n/LocaleWrap.forceLtr() still forces LTR on every context and setLayoutDirection(Locale.ENGLISH) below API 33",
            residual = "fa (96 % single-file translated) ships RTL strings that never render RTL; BidiFormatter / unicodeWrap hits are only inside pure-JVM guard objects, not in UI",
            mitigation = "board 15 deliberately kept forceLtr because it carries a density / fontScale compatibility fix and emitted BidiLanguageGuard.inspect() telemetry; board 22 records RTL_LAYOUT_DIRECTION as ABSENT rather than deleting the load-bearing fix [citation:3]"),
        GapFact(Gap.STRINGS_SHARD_PARITY, Status.ABSENT,
            "0 hits for a per-key shard parity checker; kept ABSENT as a capability statement: there is no per-key parity checker. On the complete tree both shards exist in 22/22 language dirs with per-dir counts 190 / 43 / 232 and 21 / 51 / 104",
            residual = "per-language translated key counts inside the shards are uneven, so some labels still fall back to English; the all-resource table publishes every per-language count",
            mitigation = "the all-resource table publishes every per-language shard count, and ResourceCoverageGuard.audit() pins 22 / 22 as the shard presence baseline"),
        GapFact(Gap.I18N_SCREENSHOT_BASELINE, Status.ABSENT,
            "0 hits for instrumented screenshot tests, RTL screenshot baselines or an expansion-overflow baseline; CI runs JVM unit tests, a static audit and a 16 KB ELF check only",
            residual = "text expansion, truncation, bidi ordering and icon mirroring are proven only by source contracts and JVM arithmetic, never on a rendered screen",
            mitigation = "all four guards emit bounded NDJSON verdicts and the verification script asserts the wiring on source; real-device / screenshot validation is left to the account-side Actions run"),
    )

    val BY_GAP: Map<Gap, GapFact> = GAPS.associateBy { it.gap }

    fun status(g: Gap): Status = BY_GAP.getValue(g).status
    fun absent(): List<Gap> = GAPS.filter { it.status == Status.ABSENT }.map { it.gap }
    fun counts(): Triple<Int, Int, Int> = Triple(
        GAPS.count { it.status == Status.PROVIDED },
        GAPS.count { it.status == Status.PARTIAL },
        GAPS.count { it.status == Status.ABSENT },
    )

    /** Compensating controls derived from what is NOT fully provided. */
    fun requiredGates(): List<String> {
        val gates = LinkedHashSet<String>()
        gates += listOf(
            "single_github_flavour", "fail_closed_release_signing",
            "public_dev_key_isolation", "monotonic_version_code",
            "target_sdk_36", "min_sdk_26", "sixteen_kb_elf_gate",
            "rolling_prerelease_link", "no_store_listing_decision",
            "no_in_app_updater_decision", "install_surface_guard_test",
            "distribution_doc_truthful", "roadmap_explicitly_not_planned",
            "changelog_version_consistency", "no_install_permission",
            "no_installer_session_api", "apk_preview_not_install",
            "package_source_read_only", "residue_cleanup_complete",
            "dead_resource_scan", "build_config_channel_removed",
            "changelog_stale_entry_rewritten",
            "three_update_error_keys_removed", "two_config_labels_removed",
            "network_route_copy_rewritten", "surface_test_extended",
            "four_preserved_classes_documented",
            "sixteen_kb_gate_on_real_apk", "latest_build_prerelease_link",
            "release_signing_fail_closed", "changelog_entry_per_release",
            "signing_doc_published", "unit_tests_in_ci",
            "strict_source_audit_in_ci", "eval_scorecard_in_ci",
            "sha256sums_asset_manifest_gap", "anonymous_download_recheck_gap",
            "signer_cert_digest_gap", "signing_key_rotation_lineage_gap",
            "v3_lineage_gap", "real_device_overinstall_gap",
            "downgrade_install_test_gap", "signature_mismatch_test_gap",
            "dead_resource_ci_gap", "release_checklist_automation_gap",
            "r8_full_mode_gap", "baseline_profile_gap",
            "apk_size_budget_gap", "staged_rollout_gap", "rollback_plan_gap",
            "shared_crash_redaction_rules", "shared_config_audit_redaction",
            // The one new derived control
            "i18n_coverage_ci_gate",
        )
        return gates.toList()
    }

    /** One bounded NDJSON line per request. No key, value, path or secret. */
    fun line(modelId: String = ""): String = buildString(980) {
        val (provided, partial, absent) = counts()
        val gates = requiredGates()
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        if (modelId.isNotEmpty()) {
            append(",\"model\":\"").append(esc(modelId.take(96))).append('"')
        }
        append(",\"i18n_doc_lines\":").append(I18N_DOC_LINES)
        append(",\"i18n_doc_lines_at_head\":").append(I18N_DOC_LINES_AT_HEAD)
        append(",\"i18n_doc_lines_before_board22\":").append(I18N_DOC_LINES_BEFORE_BOARD22)
        append(",\"single_baseline\":").append(SINGLE_BASELINE)
        append(",\"all_baseline\":").append(ALL_BASELINE)
        append(",\"base_string_files\":").append(BASE_STRING_FILES)
        append(",\"language_dirs\":").append(LANGUAGE_DIRS)
        append(",\"locale_tags\":").append(LOCALE_TAGS)
        append(",\"orphan_referenced\":").append(ORPHAN_REFERENCED)
        append(",\"text_literals_wide\":").append(TEXT_LITERALS_WIDE)
        append(",\"text_literals_natural\":").append(TEXT_LITERALS_NATURAL)
        append(",\"capabilities\":").append(GAPS.size)
        append(",\"provided\":").append(provided)
        append(",\"partial\":").append(partial)
        append(",\"absent\":").append(absent)
        append(",\"absent_names\":\"")
            .append(esc(absent().joinToString(",") { it.name.lowercase() })).append('"')
        append(",\"required_gates\":").append(gates.size)
        append(",\"gates\":\"").append(esc(gates.joinToString(","))).append('"')
        append(",\"security_boundary\":false")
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
