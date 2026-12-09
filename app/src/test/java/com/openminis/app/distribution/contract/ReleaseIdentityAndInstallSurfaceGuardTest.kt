package com.openminis.app.distribution.contract

import com.openminis.app.ProductionSources
import com.openminis.app.distribution.contract.InstallSurfaceGuard.Channel
import com.openminis.app.distribution.contract.InstallSurfaceGuard.ForbiddenSurface
import com.openminis.app.distribution.contract.InstallSurfaceGuard.LegitimateSurface
import com.openminis.app.distribution.contract.InstallSurfaceGuard.Risk as IRisk
import com.openminis.app.distribution.contract.InstallSurfaceGuard.Verdict as IVerdict
import com.openminis.app.distribution.contract.ReleaseIdentityGuard.KeyClass
import com.openminis.app.distribution.contract.ReleaseIdentityGuard.Risk as RRisk
import com.openminis.app.distribution.contract.ReleaseIdentityGuard.SignatureScheme
import com.openminis.app.distribution.contract.ReleaseIdentityGuard.Verdict as RVerdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseIdentityAndInstallSurfaceGuardTest {

    private val R = ReleaseIdentityGuard
    private val I = InstallSurfaceGuard

    // ---- release identity constants ----------------------------------------

    @Test fun `compile target and min sdk are 36 36 26`() {
        assertEquals(36, R.COMPILE_SDK)
        assertEquals(36, R.TARGET_SDK)
        assertEquals(26, R.MIN_SDK)
    }

    @Test fun `version code 250 and the matching version name`() {
        assertEquals(250, R.VERSION_CODE)
        assertEquals("2.2.19-security-2026-12-07", R.VERSION_NAME)
    }

    @Test fun `play thresholds and the version code cap`() {
        assertEquals(36, R.PLAY_TARGET_SDK_2026)
        assertEquals(35, R.PLAY_TARGET_SDK_EXISTING)
        assertEquals(2_100_000_000, R.PLAY_MAX_VERSION_CODE)
    }

    @Test fun `sixteen kilobyte alignment and four signature schemes`() {
        assertEquals(16 * 1024, R.PAGE_ALIGNMENT_BYTES)
        assertEquals(4, R.SIGNATURE_SCHEME_COUNT)
        assertEquals(4, SignatureScheme.values().size)
        assertEquals(4, R.schemes().size)
        for (s in listOf(SignatureScheme.V1, SignatureScheme.V2,
            SignatureScheme.V3, SignatureScheme.V4)) {
            assertTrue(s.name, R.schemes().contains(s))
        }
    }

    @Test fun `signature scheme minimum api levels`() {
        assertEquals(24, R.V2_MIN_API)
        assertEquals(28, R.V3_MIN_API)
        assertEquals(30, R.V4_MIN_API)
        assertEquals(1, R.DISTRIBUTION_FLAVOURS)
    }

    @Test fun `six verdicts four risks three key classes`() {
        assertEquals(6, RVerdict.values().size)
        assertEquals(4, RRisk.values().size)
        assertEquals(3, KeyClass.values().size)
    }

    // ---- install gates ------------------------------------------------------

    @Test fun `canInstallOver requires a matching key and a monotonic code`() {
        assertTrue(R.canInstallOver(250, 249, true))
        assertFalse(R.canInstallOver(250, 249, false))
        assertFalse(R.canInstallOver(249, 250, true))
        assertTrue("an equal code with the same key is allowed",
            R.canInstallOver(250, 250, true))
    }

    // ---- release identity decisions ----------------------------------------

    @Test fun `the shipped release is ready and installable over the previous`() {
        val d = R.shipped()
        assertEquals(RVerdict.RELEASE_READY, d.verdict)
        assertEquals(RRisk.READY, d.risk)
        assertEquals(KeyClass.RELEASE_INJECTED, d.keyClass)
        assertEquals(250, d.versionCode)
        assertEquals(249, d.installedVersionCode)
        assertEquals(36, d.targetSdk)
        assertTrue(d.signingKeyMatches)
        assertTrue(d.releaseKeyInjected)
        assertTrue(d.pageAligned)
        assertTrue(d.installableOverCurrent)
        assertTrue(d.shippable)
        assertEquals("injected-release-key-monotonic-version-code-and-current-target-sdk",
            d.reason)
    }

    @Test fun `a public dev key build is degraded and dev only`() {
        val d = R.devBuild()
        assertEquals(RVerdict.DEV_ONLY, d.verdict)
        assertEquals(RRisk.DEGRADED, d.risk)
        assertEquals(KeyClass.DEV_PUBLIC, d.keyClass)
        assertFalse(d.releaseKeyInjected)
        assertTrue(d.shippable)
        assertEquals("public-dev-key-only-installable-over-another-dev-build", d.reason)
    }

    @Test fun `a signing mismatch is blocked`() {
        val d = R.mismatch()
        assertEquals(RVerdict.SIGNATURE_MISMATCH, d.verdict)
        assertEquals(RRisk.BLOCKED, d.risk)
        assertFalse(d.installableOverCurrent)
        assertFalse(d.shippable)
        assertEquals("signing-identity-mismatch-install-refused", d.reason)
    }

    @Test fun `a lower version code is blocked`() {
        val d = R.downgrade()
        assertEquals(RVerdict.DOWNGRADE_BLOCKED, d.verdict)
        assertEquals(RRisk.BLOCKED, d.risk)
        assertEquals(249, d.versionCode)
        assertEquals(250, d.installedVersionCode)
        assertFalse(d.installableOverCurrent)
        assertFalse(d.shippable)
        assertEquals("version-code-lower-than-installed-build", d.reason)
    }

    @Test fun `an old target sdk is blocked`() {
        val d = R.evaluate(targetSdk = 34)
        assertEquals(RVerdict.TARGET_SDK_TOO_LOW, d.verdict)
        assertEquals(RRisk.BLOCKED, d.risk)
        assertFalse(d.shippable)
    }

    @Test fun `a missing injected release key falls back to dev only`() {
        assertEquals(RVerdict.DEV_ONLY,
            R.evaluate(releaseKeyInjected = false).verdict)
    }

    @Test fun `the verdict line is parseable NDJSON`() {
        val j = org.json.JSONObject(R.line(R.shipped()))
        assertEquals("release-identity", j.getString("event"))
        assertEquals("board19-1", j.getString("policy_version"))
        assertEquals("release_ready", j.getString("verdict"))
        assertEquals("ready", j.getString("risk"))
        assertEquals("release_injected", j.getString("key_class"))
        assertEquals(250, j.getInt("version_code"))
        assertEquals(249, j.getInt("installed_version_code"))
        assertEquals(36, j.getInt("target_sdk"))
        assertTrue(j.getBoolean("signing_key_matches"))
        assertTrue(j.getBoolean("release_key_injected"))
        assertTrue(j.getBoolean("page_aligned"))
        assertTrue(j.getBoolean("installable_over_current"))
        assertTrue(j.getBoolean("shippable"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `identity audit pins every release constant`() {
        val j = org.json.JSONObject(R.audit())
        assertEquals(36, j.getInt("compile_sdk"))
        assertEquals(36, j.getInt("target_sdk"))
        assertEquals(26, j.getInt("min_sdk"))
        assertEquals(250, j.getInt("version_code"))
        assertEquals("2.2.19-security-2026-12-07", j.getString("version_name"))
        assertEquals(36, j.getInt("play_target_sdk_2026"))
        assertEquals(35, j.getInt("play_target_sdk_existing"))
        assertEquals(2_100_000_000, j.getInt("play_max_version_code"))
        assertEquals(16384, j.getInt("page_alignment_bytes"))
        assertEquals(4, j.getInt("signature_schemes"))
        assertEquals(24, j.getInt("v2_min_api"))
        assertEquals(28, j.getInt("v3_min_api"))
        assertEquals(30, j.getInt("v4_min_api"))
        assertEquals(1, j.getInt("distribution_flavours"))
        assertEquals(6, j.getInt("verdicts"))
        assertEquals(4, j.getInt("risks"))
        assertEquals(3, j.getInt("key_classes"))
        assertEquals("board19-1", j.getString("policy_version"))
    }

    // ---- install surface ----------------------------------------------------

    @Test fun `six forbidden and two legitimate surfaces`() {
        assertEquals(6, I.FORBIDDEN_SURFACE_COUNT)
        assertEquals(2, I.LEGITIMATE_SURFACE_COUNT)
        assertEquals(6, ForbiddenSurface.values().size)
        assertEquals(2, LegitimateSurface.values().size)
        assertEquals(6, I.forbidden().size)
        assertEquals(2, I.legitimate().size)
    }

    @Test fun `the apk mime and the rolling prerelease tag`() {
        assertEquals("application/vnd.android.package-archive", I.APK_MIME)
        assertEquals("latest-build", I.ROLLING_PRERELEASE_TAG)
        assertEquals(26, I.UNKNOWN_SOURCES_PERMISSION_API)
        assertEquals(16 * 1024, I.PAGE_ALIGNMENT_BYTES)
        assertEquals(1, I.DISTRIBUTION_FLAVOUR_COUNT)
    }

    @Test fun `five channels three verdicts three risks`() {
        assertEquals(5, Channel.values().size)
        assertEquals(3, IVerdict.values().size)
        assertEquals(3, IRisk.values().size)
    }

    @Test fun `the shipped install surface is sideload only and ready`() {
        val d = I.shipped()
        assertEquals(IVerdict.SIDELOAD_ONLY, d.verdict)
        assertEquals(IRisk.READY, d.risk)
        assertEquals(Channel.GITHUB_APK, d.channel)
        assertEquals(0, d.forbiddenPresent)
        assertEquals(2, d.legitimatePresent)
        assertEquals(1, d.flavours)
        assertTrue(d.pageAligned)
        assertTrue(d.sideloadOnly)
        assertTrue(d.shippable)
        assertEquals("single-github-flavour-sideload-only-no-install-permission",
            d.reason)
    }

    @Test fun `one forbidden identifier blocks the surface`() {
        val d = I.regressed()
        assertEquals(IVerdict.SURFACE_REGRESSION, d.verdict)
        assertEquals(IRisk.BLOCKED, d.risk)
        assertFalse(d.sideloadOnly)
        assertFalse(d.shippable)
        assertEquals("install-surface-or-second-channel-detected-in-main-sources",
            d.reason)
    }

    @Test fun `a second channel also blocks the surface`() {
        assertEquals(IVerdict.SURFACE_REGRESSION,
            I.evaluate(channel = Channel.STORE_LISTING).verdict)
        assertEquals(IVerdict.SIDELOAD_ONLY,
            I.evaluate(channel = Channel.GITHUB_APK).verdict)
    }

    @Test fun `the install surface line is parseable NDJSON`() {
        val j = org.json.JSONObject(I.line(I.shipped()))
        assertEquals("install-surface", j.getString("event"))
        assertEquals("board19-1", j.getString("policy_version"))
        assertEquals("sideload_only", j.getString("verdict"))
        assertEquals("ready", j.getString("risk"))
        assertEquals("github_apk", j.getString("channel"))
        assertEquals(0, j.getInt("forbidden_present"))
        assertEquals(2, j.getInt("legitimate_present"))
        assertEquals(1, j.getInt("flavours"))
        assertTrue(j.getBoolean("page_aligned"))
        assertTrue(j.getBoolean("sideload_only"))
        assertTrue(j.getBoolean("shippable"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `install surface audit pins the matrix`() {
        val j = org.json.JSONObject(I.audit())
        assertEquals(26, j.getInt("unknown_sources_permission_api"))
        assertEquals("application/vnd.android.package-archive", j.getString("apk_mime"))
        assertEquals(6, j.getInt("forbidden_surfaces"))
        assertEquals(2, j.getInt("legitimate_surfaces"))
        assertEquals(5, j.getInt("channels"))
        assertEquals(3, j.getInt("verdicts"))
        assertEquals(3, j.getInt("risks"))
        assertEquals(1, j.getInt("distribution_flavours"))
        assertEquals("latest-build", j.getString("rolling_prerelease_tag"))
        assertEquals(16384, j.getInt("page_alignment_bytes"))
        assertEquals("board19-1", j.getString("policy_version"))
    }

    // ---- pure JVM / source boundary -----------------------------------------

    @Test fun `both guards stay pure JVM`() {
        for (f in listOf("distribution/contract/ReleaseIdentityGuard.kt",
            "distribution/contract/InstallSurfaceGuard.kt")) {
            val s = ProductionSources.read(f)
            assertFalse("$f android", s.contains("import android."))
            assertFalse("$f androidx", s.contains("import androidx."))
            assertFalse("$f org.json", s.contains("import org.json"))
            assertTrue("$f audit", s.contains("security_boundary"))
        }
    }

    @Test fun `no buildList in the pure JVM objects`() {
        for (f in listOf("distribution/contract/DistributionResiduePolicy.kt",
            "distribution/contract/ReleaseIdentityGuard.kt",
            "distribution/contract/InstallSurfaceGuard.kt",
            "distribution/contract/DistributionSurfaceContract.kt")) {
            assertFalse(f, ProductionSources.read(f).contains("buildList"))
        }
    }

    @Test fun `the guards do not log key material`() {
        for (s in listOf(R.line(R.shipped()), R.audit(),
            I.line(I.shipped()), I.audit())) {
            assertFalse(s.contains("password"))
            assertFalse(s.contains("keystore"))
            assertFalse(s.contains("https://"))
        }
    }
}
