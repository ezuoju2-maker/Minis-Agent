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
}
