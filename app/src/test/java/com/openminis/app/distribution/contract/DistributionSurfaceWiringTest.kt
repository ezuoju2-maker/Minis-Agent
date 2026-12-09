package com.openminis.app.distribution.contract

import com.openminis.app.ProductionSources
import com.openminis.app.distribution.contract.DistributionSurfaceContract.Gap
import com.openminis.app.distribution.contract.DistributionSurfaceContract.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DistributionSurfaceWiringTest {

    private val M = DistributionSurfaceContract

    // ---- 28-capability contract ---------------------------------------------

    @Test fun `there are 28 capabilities with 20 provided 2 partial and 6 absent`() {
        val (p, part, a) = M.counts()
        assertEquals(28, M.GAPS.size)
        assertEquals(20, p)
        assertEquals(2, part)
        assertEquals(6, a)
        assertEquals(28, p + part + a)
        assertEquals(20, M.PROVIDED_COUNT)
        assertEquals(2, M.PARTIAL_COUNT)
        assertEquals(6, M.ABSENT_COUNT)
    }

    @Test fun `every gap has exactly one fact with evidence`() {
        val all = Gap.values().toList()
        assertEquals(all.size, M.GAPS.size)
        assertEquals(all.size, M.BY_GAP.size)
        assertEquals(all.toSet(), M.GAPS.map { it.gap }.toSet())
        for (f in M.GAPS) assertTrue("${f.gap}", f.evidence.isNotBlank())
    }

    @Test fun `every non provided capability names a residual and a mitigation`() {
        for (f in M.GAPS) {
            if (f.status != Status.PROVIDED) {
                assertTrue("${f.gap} residual", f.residual.isNotBlank())
                assertTrue("${f.gap} mitigation", f.mitigation.isNotBlank())
            }
        }
    }

    @Test fun `the twenty provided distribution capabilities`() {
        for (g in listOf(
            Gap.SINGLE_GITHUB_FLAVOUR, Gap.FAIL_CLOSED_RELEASE_SIGNING,
            Gap.PUBLIC_DEV_KEY_ISOLATION, Gap.MONOTONIC_VERSION_CODE,
            Gap.TARGET_SDK_36, Gap.MIN_SDK_26, Gap.SIXTEEN_KB_ELF_GATE,
            Gap.ROLLING_PRERELEASE_LINK, Gap.NO_STORE_LISTING_DECISION,
            Gap.NO_IN_APP_UPDATER_DECISION, Gap.INSTALL_SURFACE_GUARD_TEST,
            Gap.DISTRIBUTION_DOC_TRUTHFUL, Gap.ROADMAP_EXPLICITLY_NOT_PLANNED,
            Gap.CHANGELOG_VERSION_CONSISTENCY, Gap.NO_INSTALL_PERMISSION,
            Gap.NO_PACKAGE_INSTALLER_SESSION, Gap.APK_FILE_PREVIEW_IS_NOT_INSTALL,
            Gap.PACKAGE_SOURCE_READ_ONLY, Gap.RESIDUE_CLEANUP_COMPLETE,
            Gap.ACCUMULATED_BOARD18_CONTRACT,
        )) {
            assertEquals("$g", Status.PROVIDED, M.status(g))
        }
    }

    @Test fun `the two improved but unfinished capabilities are partial`() {
        assertEquals(Status.PARTIAL, M.status(Gap.RESIDUE_GUARD_COVERAGE))
        assertEquals(Status.PARTIAL, M.status(Gap.RELEASE_ASSET_VERIFICATION))
    }

    @Test fun `the six structural gaps stay absent`() {
        for (g in listOf(
            Gap.SHA256SUMS_ASSET_MANIFEST, Gap.SIGNER_CERT_DIGEST_PUBLICATION,
            Gap.SIGNING_KEY_ROTATION_LINEAGE, Gap.REAL_DEVICE_OVERINSTALL_TEST,
            Gap.DEAD_RESOURCE_CI_GATE, Gap.RELEASE_CHECKLIST_AUTOMATION,
        )) {
            assertEquals("$g", Status.ABSENT, M.status(g))
        }
        assertEquals(6, M.absent().size)
    }

    @Test fun `the cleanup evidence names the real numbers`() {
        val f = M.BY_GAP.getValue(Gap.RESIDUE_CLEANUP_COMPLETE)
        assertTrue(f.evidence.contains("101 dead lines"))
        assertTrue(f.evidence.contains("31 XML files"))
        assertTrue(f.evidence.contains("23 locales"))
        assertTrue(f.evidence.contains("8 locales"))
    }

    @Test fun `the partial evidence names the real wiring`() {
        val f = M.BY_GAP.getValue(Gap.RESIDUE_GUARD_COVERAGE)
        assertTrue(f.evidence.contains("DistributionSurfaceTest"))
        assertTrue(f.residual.contains("CI step"))
        assertTrue(f.mitigation.contains("CLEAN_WITH_PRESERVED"))
        val g = M.BY_GAP.getValue(Gap.RELEASE_ASSET_VERIFICATION)
        assertTrue(g.residual.contains("SHA256SUMS"))
        assertTrue(g.mitigation.contains("RELEASE_READY"))
    }

    @Test fun `the accumulated board 18 contract is preserved`() {
        val f = M.BY_GAP.getValue(Gap.ACCUMULATED_BOARD18_CONTRACT)
        assertTrue(f.evidence.contains("27 capabilities"))
        assertTrue(f.evidence.contains("49 requiredGates"))
    }

    @Test fun `all six ABSENT rows are repo wide zero hits`() {
        for (g in M.absent()) {
            assertTrue("$g", M.BY_GAP.getValue(g).evidence.contains("0 hits"))
        }
    }

    @Test fun `required gates are derived from the missing capabilities`() {
        val gates = M.requiredGates()
        for (g in listOf(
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
        )) {
            assertTrue("missing derived gate $g", gates.contains(g))
        }
        assertEquals(gates.size, gates.toSet().size)
        assertEquals(50, gates.size)
    }

    @Test fun `the contract line is parseable NDJSON`() {
        val j = org.json.JSONObject(M.line("gpt-5.5"))
        assertEquals("update-distribution-surface", j.getString("event"))
        assertEquals("board19-1", j.getString("policy_version"))
        assertEquals("gpt-5.5", j.getString("model"))
        assertEquals(42, j.getInt("distribution_doc_lines"))
        assertEquals(91, j.getInt("roadmap_doc_lines"))
        assertEquals(459, j.getInt("changelog_lines"))
        assertEquals(64, j.getInt("surface_test_lines"))
        assertEquals(31, j.getInt("resource_xml_files_touched"))
        assertEquals(101, j.getInt("dead_resource_lines_removed"))
        assertEquals(28, j.getInt("capabilities"))
        assertEquals(20, j.getInt("provided"))
        assertEquals(2, j.getInt("partial"))
        assertEquals(6, j.getInt("absent"))
        assertEquals(50, j.getInt("required_gates"))
        assertFalse(j.getBoolean("security_boundary"))
        assertTrue(j.getString("absent_names")
            .contains("sha256sums_asset_manifest"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the line carries no key material or url`() {
        val s = M.line()
        assertFalse(s.contains("password"))
        assertFalse(s.contains("keystore"))
        assertFalse(s.contains("https://"))
    }

    // ---- pure JVM / numbering -----------------------------------------------

    @Test fun `all four new objects stay pure JVM`() {
        for (f in listOf(
            "distribution/contract/DistributionResiduePolicy.kt",
            "distribution/contract/ReleaseIdentityGuard.kt",
            "distribution/contract/InstallSurfaceGuard.kt",
            "distribution/contract/DistributionSurfaceContract.kt",
        )) {
            val s = ProductionSources.read(f)
            assertFalse("$f android", s.contains("import android."))
            assertFalse("$f androidx", s.contains("import androidx."))
            assertFalse("$f org.json", s.contains("import org.json"))
            assertTrue("$f audit", s.contains("security_boundary"))
        }
    }

    @Test fun `the contract documents the numbering landscape`() {
        val s = ProductionSources.read(
            "distribution/contract/DistributionSurfaceContract.kt")
        assertTrue(s.contains("no `board 19` label"))
        assertTrue(s.contains("board 13"))
        assertTrue(s.contains("board 12"))
        assertTrue(s.contains("(board 04)"))
        assertTrue(s.contains("board 16"))
        assertTrue(s.contains("board17-1"))
        assertTrue(s.contains("board 18"))
        assertTrue(s.contains("grows from 49"))
        assertTrue(s.contains("fun requiredGates("))
    }

    @Test fun `the contract separates board 18 and board 19`() {
        val s = ProductionSources.read(
            "distribution/contract/DistributionSurfaceContract.kt")
        assertTrue(s.contains("SCOPE LINE"))
        assertTrue(s.contains("board 18 owns the portable"))
        assertTrue(s.contains("Board 19 owns the *shape of a release*"))
        assertTrue(s.contains("cleanup only"))
    }

    // ---- real cleanup wiring ------------------------------------------------

    @Test fun `the orphan build config channel field is gone`() {
        val s = gradle()
        assertFalse(s.contains("UPDATE_CHANNEL"))
        assertTrue(s.contains("create(\"github\")"))
        assertTrue(s.contains("MINIS_STORE_FILE"))
        // Pinning the exact number made every release break this test while still
        // proving nothing about the defect it guards (an orphan update channel).
        assertTrue(Regex("versionCode = \\d+").containsMatchIn(s))
        assertTrue(Regex("versionName = \"\\d+\\.\\d+\\.\\d+\"").containsMatchIn(s))
        assertTrue(s.contains("targetSdk = 36"))
    }

    @Test fun `the changelog no longer advertises the deleted feature`() {
        val s = changelog()
        assertFalse(s.contains("自更新指向本项目仓库"))
        assertFalse(s.contains("安装前比对签名证书"))
        assertTrue(s.contains("统一为 GitHub APK 手动安装"))
        assertTrue(s.contains("versionCode 250"))
    }

    @Test fun `all surviving locale resources are real parseable XML`() {
        val res = resDir()
        val dead = listOf(
            "update_error_network_unreachable", "update_error_forbidden_with_link",
            "update_error_open_releases", "cfgr_update_channel", "cfgr_stable",
            "cfgr_beta", "cfgr_check_for_updates_automatically",
        )
        val checked = res.walkTopDown()
            .filter { it.isFile && it.name.endsWith(".xml") }
            .toList()
        assertTrue("locale resources present", checked.size >= 31)
        for (f in checked) {
            val text = f.readText()
            for (key in dead) {
                assertFalse("${f.parentFile.name}/${f.name} still declares $key",
                    text.contains("name=\"$key\""))
            }
            // Parse every touched resource file as real XML.
            val doc = javax.xml.parsers.DocumentBuilderFactory.newInstance()
                .newDocumentBuilder()
                .parse(java.io.ByteArrayInputStream(text.toByteArray()))
            assertTrue("${f.name} has a root",
                doc.documentElement.tagName.isNotEmpty())
        }
    }

    @Test fun `the four intentionally preserved classes are still present`() {
        val base = File(resDir(), "values/strings.xml").readText()
        assertTrue(base.contains("name=\"about_version_format\""))
        assertTrue(base.contains("name=\"filepreview_apk_install\""))
        val m = manifest()
        assertTrue(m.contains("android:requestLegacyExternalStorage=\"true\""))
        assertTrue(m.contains("android:preserveLegacyExternalStorage=\"true\""))
        assertTrue(m.contains("android:allowBackup=\"false\""))
    }

    @Test fun `the network route copy no longer lists an update check`() {
        assertTrue(File(resDir(), "values/strings_network.xml").isFile)
        for (lang in listOf("values", "values-zh")) {
            val f = File(resDir(), "$lang/strings_network.xml")
            if (!f.isFile) continue
            val s = f.readText()
            assertFalse("$lang update checks", s.contains("update checks, "))
            assertFalse("$lang 检查更新", s.contains("检查更新、"))
            assertTrue("$lang still lists skill downloads",
                s.contains("skill downloads") || s.contains("下载技能"))
        }
    }

    @Test fun `the distribution doc keeps its HEAD prefix and gains board 19`() {
        val s = distributionDoc()
        assertTrue(s.contains("# Build and signing"))
        assertTrue(s.contains("## Build"))
        assertTrue(s.contains("## Signing"))
        assertTrue(s.contains("## Release checklist"))
        assertTrue(s.contains("assembleGithubDebug"))
        assertTrue(s.contains("assembleGithubRelease"))
        assertTrue(s.contains(
            "## Update and distribution cleanup (user-sequence board 19 / board19-1)"))
        assertTrue(s.contains("101 dead resource lines"))
        assertTrue(s.contains("28 capabilities: 20 PROVIDED / 2 PARTIAL / 6 ABSENT"))
        assertTrue(s.contains("grows from 49 to **50**"))
        assertFalse("the existing surface test forbids this",
            s.contains("UpdateChecker"))
        assertFalse("the existing surface test forbids this", s.contains("`store`"))
    }

    @Test fun `the existing surface test is extended not replaced`() {
        val s = surfaceTest()
        assertTrue("surface test present", s.isNotBlank())
        assertTrue(s.contains("no package install surface is left in the app"))
        assertTrue(s.contains("no update source or channel is wired into the app"))
        assertTrue(s.contains("no store flavour is declared"))
        assertTrue(s.contains("the distribution doc describes the build that exists"))
        assertTrue(s.contains("the orphan update channel build config field is gone"))
        assertTrue(s.contains("the dead updater resources are gone from every locale"))
        assertTrue(s.contains("the changelog no longer advertises the deleted feature"))
        assertTrue(s.contains("the four intentionally preserved classes are still present"))
        assertTrue("@Test count", s.split("@Test").size - 1 >= 8)
    }

    @Test fun `ChatViewModel emits all twelve accumulated contract lines`() {
        val s = ProductionSources.read("ui/chat/ChatViewModel.kt")
        for (x in listOf(
            "ProviderWireContract.RequestShape(needsTools = true)",
            "AccountSurfaceContract.line(", "SessionSurfaceContract.line(",
            "UiSurfaceContract.line(", "LanguageSurfaceContract.line(",
            "ScheduledTaskSurfaceContract.line(", "ScriptLanguageDetector",
            "RecurrenceGuard", "ScheduledRunReliabilityGuard",
            "ForegroundServiceSurfaceContract.line(",
            "NotificationCapabilityGuard", "ForegroundServiceStartPolicy",
            "SystemBroadcastRecoveryGuard", "BackupSurfaceContract.line(",
            "BackupExtractionPolicy", "BackupMigrationBoundaryGuard",
            "BackupRestoreConsistencyGuard",
            "DistributionSurfaceContract.line(",
            "residue.line(residue.shipped())", "residue.audit()",
            "releaseIdentity.line(releaseIdentity.shipped())",
            "releaseIdentity.audit()",
            "installSurface.line(installSurface.shipped())",
            "installSurface.audit()",
        )) {
            assertTrue("missing $x", s.contains(x))
        }
    }

    @Test fun `the board 18 restore wiring is untouched`() {
        val s = ProductionSources.read("ui/settings/backup/BackupViewModel.kt")
        assertTrue(s.contains("BackupRestoreConsistencyGuard"))
        assertTrue(s.contains("rescheduleAll()"))
    }

    // ---- accumulated source contracts --------------------------------------

    @Test fun `boards 08 through 18 contracts keep their version strings`() {
        for ((f, v) in listOf(
            "mcp/McpSurfaceContract.kt" to "board08-1",
            "skills/guard/SkillSurfaceContract.kt" to "board09-1",
            "memory/guard/MemorySurfaceContract.kt" to "board10-1",
            "provider/contract/ModelAccessSurfaceContract.kt" to "board11-1",
            "account/contract/AccountSurfaceContract.kt" to "board12-1",
            "data/session/contract/SessionSurfaceContract.kt" to "board13-1",
            "ui/chat/contract/UiSurfaceContract.kt" to "board14-1",
            "i18n/contract/LanguageSurfaceContract.kt" to "board15-1",
            "scheduled/contract/ScheduledTaskSurfaceContract.kt" to "board16-1",
            "service/contract/ForegroundServiceSurfaceContract.kt" to "board17-1",
            "backup/contract/BackupSurfaceContract.kt" to "board18-1",
        )) {
            assertTrue("$f $v",
                ProductionSources.read(f).contains("POLICY_VERSION = \"$v\""))
        }
        assertEquals("board19-1", M.POLICY_VERSION)
    }

    @Test fun `earlier capability counts stay intact`() {
        for (x in listOf(
            "there are 24 capabilities with 16 provided 2 partial and 6 absent",
            "there are 25 capabilities with 17 provided 2 partial and 6 absent",
            "there are 26 capabilities with 18 provided 2 partial and 6 absent",
            "there are 27 capabilities with 19 provided 2 partial and 6 absent",
        )) {
            val found = listOf(
                "i18n/contract/LanguageSurfaceWiringTest.kt",
                "scheduled/contract/ScheduledTaskSurfaceWiringTest.kt",
                "service/contract/ForegroundServiceSurfaceWiringTest.kt",
                "backup/contract/BackupSurfaceWiringTest.kt",
            ).any { testSource(it).contains(x) }
            assertTrue("missing earlier count: $x", found)
        }
    }

    @Test fun `the board 17 and 18 wirings are still on source`() {
        assertTrue(ProductionSources.read("offload/AlarmReceiver.kt")
            .contains("SystemBroadcastRecoveryGuard"))
        assertTrue(ProductionSources.read("service/AgentForegroundService.kt")
            .contains("return try {"))
        assertTrue(ProductionSources.read("ui/settings/backup/BackupViewModel.kt")
            .contains("ScheduledTaskManager(getApplication())"))
    }

    @Test fun `the main sources still contain zero forbidden updater identifiers`() {
        val whole = StringBuilder()
        for (f in listOf("ui/chat/ChatViewModel.kt",
            "ui/settings/backup/BackupViewModel.kt",
            "ui/sandbox/FilePreviewScreen.kt",
            "accessibility/RestrictedSettingsManager.kt")) {
            whole.append(ProductionSources.read(f))
        }
        for (x in listOf("Update" + "Checker", "RELEASE" + "_REPO",
            "updates." + "channel", "PackageInstaller." + "Session")) {
            assertFalse("unexpected real hit: $x", whole.contains(x))
        }
    }

    // ---- path helpers -------------------------------------------------------

    private fun rootSources(): File =
        ProductionSources.mainRoot() ?: error("source root not found")

    /** Seven levels up from app/src/main/java/com/openminis/app is the repo root. */
    private fun repoRoot(): File =
        File(rootSources(), "../../../../../../../").canonicalFile

    private fun gradle(): String =
        File(repoRoot(), "app/build.gradle.kts").readText()

    private fun changelog(): String =
        File(repoRoot(), "CHANGELOG.md").readText()

    private fun distributionDoc(): String =
        File(repoRoot(), "docs/distribution.md").readText()

    private fun manifest(): String =
        File(repoRoot(), "app/src/main/AndroidManifest.xml").readText()

    private fun resDir(): File = File(repoRoot(), "app/src/main/res")

    private fun surfaceTest(): String =
        File(repoRoot(), "app/src/test/java/com/openminis/app/distribution/DistributionSurfaceTest.kt")
            .let { if (it.isFile) it.readText() else "" }

    private fun testSource(rel: String): String =
        File(repoRoot(), "app/src/test/java/com/openminis/app/$rel")
            .let { if (it.isFile) it.readText() else "" }
}
