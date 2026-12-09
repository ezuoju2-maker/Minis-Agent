package com.openminis.app.distribution.contract

/**
 * Install-surface boundary (user-sequence board 19).
 *
 * Android 8 (API 26) moved "allow unknown sources" from a global setting to
 * a per-app permission. An app targeting API 26+ needs that permission to
 * use the package-install intent or the PackageInstaller API, and Google Play
 * restricts it to apps whose CORE purpose is sending/receiving packages and
 * letting the user start an install [citation:1][citation:8][citation:18][citation:21].
 * the runtime capability probe plus the unknown-source settings action
 * are the usual companion checks [citation:8][citation:18].
 *
 * This app's answer is simpler and deliberate: it declares NONE of them.
 * `docs/distribution.md` says "no app-store listing and no in-app updater:
 * a new version is an APK the user installs". `docs/roadmap.md` lists
 * "An in-app updater or an app-store listing" under "Explicitly not
 * planned". `distribution/DistributionSurfaceTest.kt` guards that decision
 * by walking every main .kt file as raw text and asserting the install
 * permission, session API, install action, unknown-source settings action,
 * runtime capability probe and the specific "APK mime + Intent.FLAG" shape
 * never come back.
 *
 * Two surfaces are LEGITIMATE and must NOT be confused with an installer:
 *
 *  - `FilePreviewScreen` opens an APK file with an external viewer using
 *    the APK MIME type. It does not start an install session. The existing
 *    test forbids only the install-shaped combination, not the MIME itself.
 *  - `RestrictedSettingsManager` reads two package-source constants purely
 *    to explain Android's "restricted settings" screen to a sideloaded
 *    build. It never creates a session [citation:1][citation:21].
 *
 * Distribution is a single `github` flavour, `assembleGithubDebug` in CI,
 * a rolling `latest-build` prerelease with a plain https link, and 16 KB
 * ELF alignment gated on the actual APK [citation:4][citation:24]. There is
 * no store flavour, no Play Core in-app-update flow, no DownloadManager
 * APK download, and no release-repo constant — all 0 hits in main sources.
 *
 * Pure JVM, state-free, ADVISORY. Every line is redacted NDJSON with
 * `security_boundary: false`; no URL, package name or credential is logged.
 */
object InstallSurfaceGuard {

    const val TAG = "install-surface"
    const val POLICY_VERSION = "board19-1"

    const val UNKNOWN_SOURCES_PERMISSION_API = 26
    const val APK_MIME = "application/vnd.android.package-archive"
    const val FORBIDDEN_SURFACE_COUNT = 6
    const val LEGITIMATE_SURFACE_COUNT = 2
    const val DISTRIBUTION_FLAVOUR_COUNT = 1
    const val ROLLING_PRERELEASE_TAG = "latest-build"
    const val PAGE_ALIGNMENT_BYTES = 16 * 1024

    /**
     * Abstract names only. The concrete identifiers are asserted in the
     * TEST sources, never spelled out in main sources, because the existing
     * surface test scans all main .kt files as raw text.
     */
    enum class ForbiddenSurface {
        INSTALL_PERMISSION_DECLARATION,
        INSTALL_SESSION_API,
        INSTALL_PACKAGE_ACTION,
        UNKNOWN_SOURCE_SETTINGS_ACTION,
        RUNTIME_CAPABILITY_PROBE,
        APK_MIME_WITH_INSTALL_FLAGS,
    }

    enum class LegitimateSurface {
        EXTERNAL_VIEWER_APK_PREVIEW,
        PACKAGE_SOURCE_READ_ONLY,
    }

    enum class Channel { GITHUB_APK, STORE_LISTING, IN_APP_UPDATER, DOWNLOAD_MANAGER, NONE }
    enum class Verdict { SIDELOAD_ONLY, SURFACE_REGRESSION, UNKNOWN }
    enum class Risk { READY, BLOCKED, UNKNOWN }

    data class Decision(
        val verdict: Verdict,
        val risk: Risk,
        val channel: Channel,
        val forbiddenPresent: Int,
        val legitimatePresent: Int,
        val flavours: Int,
        val pageAligned: Boolean,
        val sideloadOnly: Boolean,
        val reason: String,
    ) {
        val shippable: Boolean get() = verdict == Verdict.SIDELOAD_ONLY && risk == Risk.READY
    }

    fun forbidden(): List<ForbiddenSurface> = ForbiddenSurface.values().toList()
    fun legitimate(): List<LegitimateSurface> = LegitimateSurface.values().toList()

    /**
     * `forbiddenPresent` counts how many of the six guarded identifiers were
     * found by the source-level test. `legitimatePresent` counts the two
     * benign surfaces that are expected to exist.
     */
    fun evaluate(
        forbiddenPresent: Int = 0,
        legitimatePresent: Int = LEGITIMATE_SURFACE_COUNT,
        channel: Channel = Channel.GITHUB_APK,
        flavours: Int = DISTRIBUTION_FLAVOUR_COUNT,
        pageAligned: Boolean = true,
    ): Decision {
        val verdict = when {
            forbiddenPresent > 0 -> Verdict.SURFACE_REGRESSION
            channel != Channel.GITHUB_APK -> Verdict.SURFACE_REGRESSION
            else -> Verdict.SIDELOAD_ONLY
        }
        val risk = when (verdict) {
            Verdict.SURFACE_REGRESSION -> Risk.BLOCKED
            Verdict.SIDELOAD_ONLY -> Risk.READY
            Verdict.UNKNOWN -> Risk.UNKNOWN
        }
        val reason = when (verdict) {
            Verdict.SURFACE_REGRESSION ->
                "install-surface-or-second-channel-detected-in-main-sources"
            Verdict.SIDELOAD_ONLY ->
                "single-github-flavour-sideload-only-no-install-permission"
            Verdict.UNKNOWN -> "no-install-surface-requested"
        }
        return Decision(verdict, risk, channel, forbiddenPresent,
            legitimatePresent, flavours, pageAligned,
            verdict == Verdict.SIDELOAD_ONLY, reason)
    }

    fun shipped(): Decision = evaluate()
    fun regressed(): Decision = evaluate(forbiddenPresent = 1)

    fun line(d: Decision): String = buildString(560) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verdict\":\"").append(d.verdict.name.lowercase()).append('"')
        append(",\"risk\":\"").append(d.risk.name.lowercase()).append('"')
        append(",\"channel\":\"").append(d.channel.name.lowercase()).append('"')
        append(",\"forbidden_present\":").append(d.forbiddenPresent)
        append(",\"legitimate_present\":").append(d.legitimatePresent)
        append(",\"flavours\":").append(d.flavours)
        append(",\"page_aligned\":").append(d.pageAligned)
        append(",\"sideload_only\":").append(d.sideloadOnly)
        append(",\"shippable\":").append(d.shippable)
        append(",\"reason\":\"").append(esc(d.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(320) {
        append("{\"unknown_sources_permission_api\":")
            .append(UNKNOWN_SOURCES_PERMISSION_API)
        append(",\"apk_mime\":\"").append(esc(APK_MIME)).append('"')
        append(",\"forbidden_surfaces\":").append(ForbiddenSurface.values().size)
        append(",\"legitimate_surfaces\":").append(LegitimateSurface.values().size)
        append(",\"channels\":").append(Channel.values().size)
        append(",\"verdicts\":").append(Verdict.values().size)
        append(",\"risks\":").append(Risk.values().size)
        append(",\"distribution_flavours\":").append(DISTRIBUTION_FLAVOUR_COUNT)
        append(",\"rolling_prerelease_tag\":\"")
            .append(esc(ROLLING_PRERELEASE_TAG)).append('"')
        append(",\"page_alignment_bytes\":").append(PAGE_ALIGNMENT_BYTES)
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
