package com.openminis.app.distribution.contract

/**
 * Release-identity boundary (user-sequence board 19).
 *
 * What the repo ALREADY ships, verified in `app/build.gradle.kts`,
 * `docs/distribution.md` and `.github/workflows/android.yml`:
 *
 *  - `compileSdk = 36`, `targetSdk = 36`, `minSdk = 26`,
 *    `versionCode = 250`, `versionName = "2.2.19-security-2026-12-07"`.
 *    Targeting API 36 matches the 2026-08-31 Google Play requirement
 *    [citation:5][citation:15][citation:25]; minSdk 26 keeps Android 8
 *    installable.
 *  - A single `github` product flavour, `isDefault = true`. No store
 *    flavour, no store listing, no in-app updater.
 *  - **Fail-closed release signing**: `MINIS_STORE_FILE` /
 *    `MINIS_STORE_PASSWORD` / `MINIS_KEY_ALIAS` / `MINIS_KEY_PASSWORD` must
 *    be injected or any `assemble*Release` throws a GradleException. The
 *    checked-in `app/signing/minis-signing.b64` is a PUBLIC development key
 *    used only by `debug` / `perf`, so a dev build can never upgrade an
 *    official install and vice versa — Android reports the mismatch as
 *    `INSTALL_FAILED_UPDATE_INCOMPATIBLE` [citation:2][citation:12].
 *  - `versionCode` is the platform's downgrade guard: Android refuses an
 *    APK with a lower code than the installed one
 *    (`INSTALL_FAILED_VERSION_DOWNGRADE`), and Google Play caps it at
 *    2 100 000 000 [citation:3][citation:13][citation:23].
 *  - CI gates the real APK, not CMake flags: `verify_16kb_elf.py` unpacks
 *    every 64-bit `.so` and checks 16 KB-aligned PT_LOAD segments
 *    [citation:24]. The rolling `latest-build` prerelease gives every push a
 *    plain https link [citation:4].
 *  - APK signature schemes v1 (JAR), v2 (full APK, API 24), v3 (key
 *    rotation, API 28), v4 (incremental, API 30). Android 11+ requires v2
 *    or better for a targetSdk-30 app; v2 verification must NOT fall back
 *    to v1 when its block is present [citation:2][citation:12][citation:19][citation:22].
 *
 * What is NOT modelled anywhere is the BOUNDARY itself: there is no single
 * machine-readable statement of what makes an APK installable over the
 * previous one, why the dev key and the release key are mutually exclusive,
 * or what a lower versionCode does. This object makes that decision table
 * assertable and emits it as an audit line. It does NOT change any build
 * configuration.
 *
 * Pure JVM, state-free. Every line is redacted NDJSON with
 * `security_boundary: false`; no keystore path, password, alias or key
 * material is logged.
 */
object ReleaseIdentityGuard {

    const val TAG = "release-identity"
    const val POLICY_VERSION = "board19-1"

    const val COMPILE_SDK = 36
    const val TARGET_SDK = 36
    const val MIN_SDK = 26
    const val VERSION_CODE = 250
    const val VERSION_NAME = "2.2.19-security-2026-12-07"
    const val PLAY_TARGET_SDK_2026 = 36
    const val PLAY_TARGET_SDK_EXISTING = 35
    const val PLAY_MAX_VERSION_CODE = 2_100_000_000
    const val PAGE_ALIGNMENT_BYTES = 16 * 1024
    const val SIGNATURE_SCHEME_COUNT = 4
    const val V2_MIN_API = 24
    const val V3_MIN_API = 28
    const val V4_MIN_API = 30
    const val DISTRIBUTION_FLAVOURS = 1

    enum class KeyClass { DEV_PUBLIC, RELEASE_INJECTED, UNKNOWN }
    enum class SignatureScheme { V1, V2, V3, V4 }
    enum class Verdict {
        RELEASE_READY, DEV_ONLY, DOWNGRADE_BLOCKED, SIGNATURE_MISMATCH,
        TARGET_SDK_TOO_LOW, NOOP,
    }
    enum class Risk { READY, DEGRADED, BLOCKED, UNKNOWN }

    data class Decision(
        val verdict: Verdict,
        val risk: Risk,
        val keyClass: KeyClass,
        val versionCode: Int,
        val installedVersionCode: Int,
        val targetSdk: Int,
        val signingKeyMatches: Boolean,
        val releaseKeyInjected: Boolean,
        val pageAligned: Boolean,
        val installableOverCurrent: Boolean,
        val reason: String,
    ) {
        val shippable: Boolean get() = risk != Risk.BLOCKED
    }

    fun schemes(): List<SignatureScheme> = SignatureScheme.values().toList()

    /** The platform's two hard install gates, expressed as one predicate. */
    fun canInstallOver(
        candidateCode: Int,
        installedCode: Int,
        keyMatches: Boolean,
    ): Boolean = keyMatches && candidateCode >= installedCode

    fun evaluate(
        keyClass: KeyClass = KeyClass.RELEASE_INJECTED,
        versionCode: Int = VERSION_CODE,
        installedVersionCode: Int = VERSION_CODE - 1,
        targetSdk: Int = TARGET_SDK,
        signingKeyMatches: Boolean = true,
        releaseKeyInjected: Boolean = true,
        pageAligned: Boolean = true,
    ): Decision {
        val verdict = when {
            !signingKeyMatches -> Verdict.SIGNATURE_MISMATCH
            versionCode < installedVersionCode -> Verdict.DOWNGRADE_BLOCKED
            targetSdk < PLAY_TARGET_SDK_2026 -> Verdict.TARGET_SDK_TOO_LOW
            keyClass == KeyClass.DEV_PUBLIC || !releaseKeyInjected -> Verdict.DEV_ONLY
            else -> Verdict.RELEASE_READY
        }
        val risk = when (verdict) {
            Verdict.SIGNATURE_MISMATCH, Verdict.DOWNGRADE_BLOCKED,
            Verdict.TARGET_SDK_TOO_LOW -> Risk.BLOCKED
            Verdict.DEV_ONLY -> Risk.DEGRADED
            Verdict.RELEASE_READY -> Risk.READY
            Verdict.NOOP -> Risk.UNKNOWN
        }
        val reason = when (verdict) {
            Verdict.SIGNATURE_MISMATCH -> "signing-identity-mismatch-install-refused"
            Verdict.DOWNGRADE_BLOCKED -> "version-code-lower-than-installed-build"
            Verdict.TARGET_SDK_TOO_LOW -> "target-sdk-below-current-platform-requirement"
            Verdict.DEV_ONLY -> "public-dev-key-only-installable-over-another-dev-build"
            Verdict.RELEASE_READY -> "injected-release-key-monotonic-version-code-and-current-target-sdk"
            Verdict.NOOP -> "no-release-requested"
        }
        return Decision(verdict, risk, keyClass, versionCode,
            installedVersionCode, targetSdk, signingKeyMatches,
            releaseKeyInjected, pageAligned,
            canInstallOver(versionCode, installedVersionCode, signingKeyMatches),
            reason)
    }

    fun shipped(): Decision = evaluate()
    fun devBuild(): Decision = evaluate(
        keyClass = KeyClass.DEV_PUBLIC, releaseKeyInjected = false)
    fun mismatch(): Decision = evaluate(signingKeyMatches = false)
    fun downgrade(): Decision = evaluate(
        versionCode = VERSION_CODE - 1, installedVersionCode = VERSION_CODE)

    fun line(d: Decision): String = buildString(620) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verdict\":\"").append(d.verdict.name.lowercase()).append('"')
        append(",\"risk\":\"").append(d.risk.name.lowercase()).append('"')
        append(",\"key_class\":\"").append(d.keyClass.name.lowercase()).append('"')
        append(",\"version_code\":").append(d.versionCode)
        append(",\"installed_version_code\":").append(d.installedVersionCode)
        append(",\"target_sdk\":").append(d.targetSdk)
        append(",\"signing_key_matches\":").append(d.signingKeyMatches)
        append(",\"release_key_injected\":").append(d.releaseKeyInjected)
        append(",\"page_aligned\":").append(d.pageAligned)
        append(",\"installable_over_current\":").append(d.installableOverCurrent)
        append(",\"shippable\":").append(d.shippable)
        append(",\"reason\":\"").append(esc(d.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(400) {
        append("{\"compile_sdk\":").append(COMPILE_SDK)
        append(",\"target_sdk\":").append(TARGET_SDK)
        append(",\"min_sdk\":").append(MIN_SDK)
        append(",\"version_code\":").append(VERSION_CODE)
        append(",\"version_name\":\"").append(esc(VERSION_NAME)).append('"')
        append(",\"play_target_sdk_2026\":").append(PLAY_TARGET_SDK_2026)
        append(",\"play_target_sdk_existing\":").append(PLAY_TARGET_SDK_EXISTING)
        append(",\"play_max_version_code\":").append(PLAY_MAX_VERSION_CODE)
        append(",\"page_alignment_bytes\":").append(PAGE_ALIGNMENT_BYTES)
        append(",\"signature_schemes\":").append(SIGNATURE_SCHEME_COUNT)
        append(",\"v2_min_api\":").append(V2_MIN_API)
        append(",\"v3_min_api\":").append(V3_MIN_API)
        append(",\"v4_min_api\":").append(V4_MIN_API)
        append(",\"distribution_flavours\":").append(DISTRIBUTION_FLAVOURS)
        append(",\"verdicts\":").append(Verdict.values().size)
        append(",\"risks\":").append(Risk.values().size)
        append(",\"key_classes\":").append(KeyClass.values().size)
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
