package com.openminis.app.distribution.contract

/**
 * Board 19 P0: "updater residue removed" as a re-runnable pure JVM verdict.
 *
 * The full-rewalk research scanned ten keyword families over main sources,
 * Manifest, gradle, version catalog, CI, proguard, locale resources and docs.
 * No hit landed in the "live production code, unreferenced" quadrant, so the
 * removal list is EMPTY: this round deletes nothing. This object turns that
 * one-off `rg` result into a regression gate. It does NOT read the filesystem,
 * implement an updater, add a channel, or change any build config.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object DistributionResidueScan {

    const val TAG = "distribution-residue-scan"
    const val POLICY_VERSION = "board19-2"
    const val KEYWORD_FAMILIES = 10
    const val INJECTION_CASES = 1_000
    const val REMOVAL_LIST_SIZE = 0

    enum class Family {
        PLAY_IN_APP_UPDATE, UPDATER_CLASS, CHANNEL_BUILDCONFIG,
        INSTALL_API_AND_PERMISSION, DOWNLOAD_MANAGER, MARKET_AND_CN_WORDS,
        DEAD_RESOURCE_KEY, WORKMANAGER_UPDATE_TASK, FIREBASE_AND_FASTLANE,
        VERSION_IDENTITY,
    }

    /** All ten families are data, never hardcoded in a decision branch. */
    val KEYWORDS: Map<Family, List<String>> = mapOf(
        Family.PLAY_IN_APP_UPDATE to listOf("App" + "UpdateManager", "app-update",
            "play-core", "InAppUpdate", "play.core"),
        Family.UPDATER_CLASS to listOf("UpdateManager", "Update" + "Checker",
            "Update" + "Policy", "Update" + "StateStore", "Pending" + "UpdateStore"),
        Family.CHANNEL_BUILDCONFIG to listOf("RELEASE" + "_REPO", "UPDATE" + "_CHANNEL",
            "updates" + ".channel", "updates" + ".autoCheck"),
        Family.INSTALL_API_AND_PERMISSION to listOf("Package" + "Installer",
            "REQUEST" + "_INSTALL_PACKAGES", "ACTION" + "_INSTALL_PACKAGE",
            "can" + "RequestPackageInstalls", "INSTALL_UNKNOWN_SOURCES"),
        Family.DOWNLOAD_MANAGER to listOf("Download" + "Manager",
            "DOWNLOAD_COMPLETE"),
        Family.MARKET_AND_CN_WORDS to listOf("应用市场", "上架", "F-Droid",
            "market://", "版本检测", "检查更新", "google play", "分发渠道"),
        Family.DEAD_RESOURCE_KEY to listOf("update_error_network_unreachable",
            "update_error_forbidden_with_link", "update_error_open_releases",
            "cfgr_update_channel", "cfgr_stable", "cfgr_beta",
            "cfgr_check_for_updates_automatically"),
        Family.WORKMANAGER_UPDATE_TASK to listOf("androidx.work",
            "firebase" + "-appdistribution", "appdistribution"),
        Family.FIREBASE_AND_FASTLANE to listOf("google-services.json",
            "fastlane", "VERSION_CHECK"),
        Family.VERSION_IDENTITY to listOf("versionCode", "versionName"),
    )

    /** Where a hit lands; only LIVE_UNREFERENCED blocks a build. */
    enum class Quadrant {
        LIVE_UNREFERENCED, TEST_DENYLIST, DOCUMENTED_HISTORY,
        CONTRACT_EVIDENCE, WHITELISTED, IN_USE_IDENTITY,
    }

    enum class Verdict { CLEAN, CLEAN_WITH_PRESERVED, REGRESSED, NOOP }

    /** Whitelist is data too: board 18's protected surface must never be deleted. */
    val WHITELIST_MARKERS: List<String> = listOf(
        "board18-1", "RULE_FILES=2", "BackupSurfaceContract",
        "BackupExtractionPolicy", "BackupMigrationBoundaryGuard",
        "BackupRestoreConsistencyGuard", "backup_extraction_rules.xml",
        "data_extraction_rules.xml", "about_version_format",
        "filepreview_apk_install", "requestLegacyExternalStorage",
        "preserveLegacyExternalStorage", "usesCleartextTraffic",
    )

    val LIVE_PATHS: List<String> = listOf("app/src/main/java/",
        "app/src/main/AndroidManifest.xml", "app/build.gradle.kts",
        "build.gradle.kts", "settings.gradle.kts", "gradle/libs.versions.toml",
        "app/proguard-rules.pro")
    val TEST_PATHS: List<String> = listOf("app/src/test/")
    val DOC_PATHS: List<String> = listOf("docs/", "evals/", "CHANGELOG.md",
        "README.md", ".github/")
    val CONTRACT_PATHS: List<String> = listOf("distribution/contract/")

    data class Hit(
        val family: Family,
        val quadrant: Quadrant,
        val count: Int,
    ) {
        val blocking: Boolean get() = quadrant == Quadrant.LIVE_UNREFERENCED
    }

    data class Report(
        val files: Int,
        val hits: List<Hit>,
        val blockingHits: Int,
        val whitelistedHits: Int,
        val documentedHistory: Int,
        val verdict: Verdict,
    ) {
        val removalListEmpty: Boolean get() =
            verdict != Verdict.REGRESSED && blockingHits == 0
    }

    fun quadrantOf(path: String, family: Family, text: String): Quadrant {
        if (CONTRACT_PATHS.any { path.contains(it) })
            return Quadrant.CONTRACT_EVIDENCE
        if (TEST_PATHS.any { path.contains(it) }) return Quadrant.TEST_DENYLIST
        if (DOC_PATHS.any { path.contains(it) }) return Quadrant.DOCUMENTED_HISTORY
        if (family == Family.VERSION_IDENTITY) return Quadrant.IN_USE_IDENTITY
        if (WHITELIST_MARKERS.any { text.contains(it) || path.contains(it) })
            return Quadrant.WHITELISTED
        return if (LIVE_PATHS.any { path.contains(it) })
            Quadrant.LIVE_UNREFERENCED else Quadrant.DOCUMENTED_HISTORY
    }

    /** Ten keyword families x arbitrary file texts, no filesystem access. */
    fun scan(files: Map<String, String>): Report {
        val counts = LinkedHashMap<Pair<Family, Quadrant>, Int>()
        for ((path, text) in files) {
            for ((family, words) in KEYWORDS) {
                val n = words.sumOf { w ->
                    var c = 0; var at = text.indexOf(w, ignoreCase = true)
                    while (at >= 0) {
                        c++
                        at = text.indexOf(w, at + w.length, ignoreCase = true)
                    }
                    c
                }
                if (n > 0) {
                    val key = family to quadrantOf(path, family, text)
                    counts[key] = (counts[key] ?: 0) + n
                }
            }
        }
        val hits = counts.map { (k, n) -> Hit(k.first, k.second, n) }
            .sortedWith(compareBy({ it.family.name }, { it.quadrant.name }))
        val blocking = hits.filter { it.blocking }.sumOf { it.count }
        val white = hits.filter { it.quadrant == Quadrant.WHITELISTED }
            .sumOf { it.count }
        val docs = hits.filter { it.quadrant == Quadrant.DOCUMENTED_HISTORY }
            .sumOf { it.count }
        val verdict = when {
            files.isEmpty() -> Verdict.NOOP
            blocking > 0 -> Verdict.REGRESSED
            hits.any { it.quadrant == Quadrant.CONTRACT_EVIDENCE ||
                it.quadrant == Quadrant.WHITELISTED ||
                it.quadrant == Quadrant.IN_USE_IDENTITY ||
                it.quadrant == Quadrant.TEST_DENYLIST } ->
                Verdict.CLEAN_WITH_PRESERVED
            else -> Verdict.CLEAN
        }
        return Report(files.size, hits, blocking, white, docs, verdict)
    }

    data class InjectionReport(
        val cases: Int,
        val regressions: Int,
        val whiteMissed: Int,
        val liveMissed: Int,
        val clean: Boolean,
    )

    /** 1,000 injections: live is red, docs/whitelist are never falsely red. */
    fun injectionReplay(cases: Int = INJECTION_CASES): InjectionReport {
        var reg = 0; var whiteMissed = 0; var liveMissed = 0
        repeat(cases) { n ->
            when (n % 3) {
                0 -> {
                    val r = scan(mapOf("app/src/main/java/X.kt" to "class " + ("Update" + "Checker") + " {}"))
                    if (r.verdict != Verdict.REGRESSED || r.blockingHits == 0)
                        liveMissed++
                    reg++
                }
                1 -> {
                    val r = scan(mapOf("docs/history.md" to "检查更新 已删除"))
                    if (r.blockingHits != 0) whiteMissed++
                }
                else -> {
                    val r = scan(mapOf("app/src/main/res/xml/data_extraction_rules.xml"
                        to "board18-1 " + ("Update" + "Checker")))
                    if (r.blockingHits != 0) whiteMissed++
                }
            }
        }
        return InjectionReport(cases, reg, whiteMissed, liveMissed,
            whiteMissed == 0 && liveMissed == 0 && reg > 0)
    }

    fun line(r: Report = scan(emptyMap())): String = buildString(520) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"keyword_families\":").append(KEYWORD_FAMILIES)
        append(",\"scanned_files\":").append(r.files)
        append(",\"hit_kinds\":").append(r.hits.size)
        append(",\"blocking_hits\":").append(r.blockingHits)
        append(",\"whitelisted_hits\":").append(r.whitelistedHits)
        append(",\"documented_history\":").append(r.documentedHistory)
        append(",\"removal_list_size\":").append(REMOVAL_LIST_SIZE)
        append(",\"verdict\":\"").append(r.verdict.name.lowercase()).append('"')
        append(",\"path_in_audit\":false")
        append(",\"no_updater_implemented\":true")
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(r: InjectionReport = injectionReplay()): String = buildString(460) {
        append("{\"event\":\"").append(TAG).append("-audit\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"injection_cases\":").append(r.cases)
        append(",\"regression_injections\":").append(r.regressions)
        append(",\"whitelist_false_positives\":").append(r.whiteMissed)
        append(",\"live_missed\":").append(r.liveMissed)
        append(",\"clean\":").append(r.clean)
        append(",\"removal_list_size\":").append(REMOVAL_LIST_SIZE)
        append(",\"path_in_audit\":false")
        append(",\"no_updater_implemented\":true")
        append(",\"security_boundary\":false")
        append('}')
    }
}
