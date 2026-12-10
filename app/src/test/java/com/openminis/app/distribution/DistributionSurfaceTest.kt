package com.openminis.app.distribution

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Guards the decision that this build has no updater and no store channel: a new
 * version is an APK the user installs. If any of these come back, the installer
 * surface grows without a review, so the test fails instead of shipping quietly.
 */
class DistributionSurfaceTest {

    private val root = ProductionSources.mainRoot() ?: error("source root not found")

    private fun sources(): String =
        root.walkTopDown().filter { it.isFile && it.extension == "kt" }
            .joinToString("\n") { it.readText() }

    @Test
    fun `no package install surface is left in the app`() {
        val manifest = File(root, "../../../../AndroidManifest.xml").canonicalFile.readText()
        assertFalse(
            "REQUEST_INSTALL_PACKAGES would let the app hand APKs to the installer",
            manifest.contains("REQUEST_INSTALL_PACKAGES"),
        )
        val code = sources()
        // PackageInstaller.PACKAGE_SOURCE_* is only read to explain the "restricted
        // settings" screen to a sideloaded build; it never installs anything.
        assertFalse(code.contains("PackageInstaller.Session"))
        assertFalse(code.contains("ACTION_INSTALL_PACKAGE"))
        assertFalse(code.contains("ACTION_MANAGE_UNKNOWN_APP_SOURCES"))
        assertFalse(code.contains("canRequestPackageInstalls"))
        assertFalse(code.contains("application/vnd.android.package-archive\", Intent.FLAG"))
    }

    @Test
    fun `no update source or channel is wired into the app`() {
        val code = sources()
        for (gone in listOf("UpdateChecker", "UpdatePolicy", "UpdateStateStore", "UpdateAutoChecker", "PendingUpdateStore")) {
            assertFalse("$gone must stay deleted", code.contains(gone))
        }
        assertFalse("RELEASE_REPO had exactly one reader", code.contains("RELEASE_REPO"))
        assertFalse(code.contains("updates.channel"))
        assertFalse(code.contains("updates.autoCheck"))
    }

    @Test
    fun `no store flavour is declared`() {
        val gradle = File(root, "../../../../../../build.gradle.kts").canonicalFile.readText()
        assertFalse("only the github flavour ships", gradle.contains("create(\"store\")"))
        assertTrue(gradle.contains("create(\"github\")"))
    }

    @Test
    fun `the distribution doc describes the build that exists`() {
        val doc = File(root, "../../../../../../../docs/distribution.md").canonicalFile.readText()
        assertTrue(doc.contains("assembleGithubDebug"))
        assertFalse("no updater to document", doc.contains("UpdateChecker"))
        assertFalse("no store flavour to document", doc.contains("`store`"))
    }

    // ---- board 19: residue guard (cleanup only) ---------------------------

    @Test
    fun `the orphan update channel build config field is gone`() {
        val gradle = File(root, "../../../../../../build.gradle.kts").canonicalFile.readText()
        assertFalse(
            "a channel constant with zero readers must stay deleted",
            gradle.contains("UPDATE_CHANNEL"),
        )
        assertTrue("the single github flavour is still declared",
            gradle.contains("create(\"github\")"))
        assertTrue("fail-closed release signing is still declared",
            gradle.contains("MINIS_STORE_FILE"))
    }

    @Test
    fun `the dead updater resources are gone from every locale`() {
        val resDir = File(root, "../../../../res").canonicalFile
        val dead = listOf(
            "update_error_network_unreachable", "update_error_forbidden_with_link",
            "update_error_open_releases", "cfgr_update_channel", "cfgr_stable",
            "cfgr_beta", "cfgr_check_for_updates_automatically",
        )
        val checked = resDir.walkTopDown()
            .filter { it.isFile && (it.name == "strings.xml" || it.name == "strings_config_readable.xml") }
            .toList()
        assertTrue("23 locale strings.xml must be present",
            checked.count { it.name == "strings.xml" } >= 23)
        assertTrue("8 locale strings_config_readable.xml must be present",
            checked.count { it.name == "strings_config_readable.xml" } >= 8)
        for (f in checked) {
            val text = f.readText()
            for (key in dead) {
                assertFalse("${f.parentFile.name}/${f.name} still declares $key",
                    text.contains("name=\"$key\""))
            }
        }
        // Base + zh route copy must no longer list a routed update check.
        for (lang in listOf("values", "values-zh")) {
            val f = File(resDir, "$lang/strings_network.xml")
            if (!f.isFile) continue
            val text = f.readText()
            assertFalse("$lang still says update checks",
                text.contains("update checks, ") || text.contains("检查更新、"))
        }
    }

    @Test
    fun `the changelog no longer advertises the deleted feature`() {
        val changelog = File(root, "../../../../../../../CHANGELOG.md").canonicalFile.readText()
        assertFalse("the stale self-update claim must stay gone",
            changelog.contains("自更新指向本项目仓库"))
        assertFalse("the stale signature-certificate claim must stay gone",
            changelog.contains("安装前比对签名证书"))
        assertTrue("the rewritten entry explains the manual-install decision",
            changelog.contains("统一为 GitHub APK 手动安装"))
        assertTrue("version 250 is still recorded",
            changelog.contains("versionCode 250"))
    }

    @Test
    fun `the four intentionally preserved classes are still present`() {
        val base = File(root, "../../../../res/values/strings.xml").canonicalFile.readText()
        assertTrue("version-display resource is intentionally preserved",
            base.contains("name=\"about_version_format\""))
        assertTrue("APK file-preview label is intentionally preserved",
            base.contains("name=\"filepreview_apk_install\""))
        val manifest = File(root, "../../../../AndroidManifest.xml").canonicalFile.readText()
        assertTrue("legacy storage flags are recorded, not flipped",
            manifest.contains("android:requestLegacyExternalStorage=\"true\"") &&
                manifest.contains("android:preserveLegacyExternalStorage=\"true\""))
        val doc = File(root, "../../../../../../../docs/distribution.md").canonicalFile.readText()
        assertTrue("board 19 section is appended",
            doc.contains("## Update and distribution cleanup (user-sequence board 19 / board19-1)"))
        assertTrue("the four preserved classes are documented",
            doc.contains("Four things INTENTIONALLY preserved"))
    }

}
