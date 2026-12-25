package com.openminis.app.sandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * On-device report of 2026-12-05 showed `minis-sandbox status` listing **four** groups on a
 * device running the release that ships nineteen. The cause was not the catalogue: `ensure_conf`
 * wrote the default only when the file was *missing*, so every existing install kept the first
 * catalogue it ever saw, and `ToolchainBootstrap`'s one-shot marker then refused to install the
 * new groups forever. These tests pin the upgrade path and keep its two version numbers in sync.
 */
class ToolchainCatalogueTest {

    private fun asset(rel: String): String {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            for (candidate in listOf(
                File(dir, "src/main/assets/$rel"),
                File(dir, "app/src/main/assets/$rel"),
            )) {
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        error("asset not found: $rel")
    }

    private val script: String get() = asset("default_mount/usr/local/bin/minis-sandbox")

    @Test
    fun aStaleCatalogueIsReplacedAndBackedUp() {
        assertTrue(
            "an existing conf without the current marker must be rewritten",
            script.contains("grep -q \"^# catalogue: \$CONF_VERSION$\""),
        )
        assertTrue(
            "the previous file must be kept, users may have edited it",
            script.contains("\$CONF.bak."),
        )
        assertTrue(
            "the rewritten file must carry the marker",
            script.contains("printf '# catalogue: %s\\n' \"\$CONF_VERSION\" >> \"\$CONF\""),
        )
    }

    @Test
    fun theKotlinMarkerFollowsTheCatalogueVersion() {
        val shellVersion = Regex("CONF_VERSION=(\\d+)").find(script)?.groupValues?.get(1)
            ?: error("minis-sandbox must declare CONF_VERSION")
        val kotlin = File("src/main/java/com/openminis/app/sandbox/ToolchainBootstrap.kt").readText()
        val kotlinVersion = Regex("CATALOGUE_VERSION = (\\d+)").find(kotlin)?.groupValues?.get(1)
            ?: error("ToolchainBootstrap must declare CATALOGUE_VERSION")
        assertEquals(
            "bumping the catalogue must also re-run the bootstrap on existing devices",
            shellVersion,
            kotlinVersion,
        )
        assertTrue(
            "the marker must record which catalogue it installed",
            kotlin.contains("catalogue=\$CATALOGUE_VERSION"),
        )
    }

    @Test
    fun theCatalogueStillPinsNoVersions() {
        val lines = script.lines().filter { it.contains('|') && !it.startsWith("#") }
        assertTrue("expected a catalogue", lines.size >= 15)
        for (line in lines) {
            val packages = line.split('|').getOrNull(3).orEmpty()
            for (pkg in packages.split(' ').filter { it.isNotBlank() }) {
                // npm scope 的 `@scope/name` 是包名的一部分，不是版本；版本后缀才是要拦的。
                val body = pkg.removePrefix("@")
                assertFalse("no pinned version in $pkg", body.contains("="))
                assertFalse("no pinned version in $pkg", body.contains("@"))
                assertFalse("no pinned version in $pkg", Regex("@\\d").containsMatchIn(pkg))
            }
        }
    }

    @Test
    fun pipFallsBackWhenPypiIsUnreachable() {
        // The phone report showed pypi.org timing out while npm and apt worked: every pip
        // group would fail and the toolchain would stay incomplete with no explanation.
        assertTrue(script.contains("ensure_pip_index"))
        assertTrue(script.contains("curl -sI -m 5 https://pypi.org/simple/"))
        assertTrue(script.contains("pypi.tuna.tsinghua.edu.cn"))
    }

    @Test
    fun statusReportsHowMuchIsMissing() {
        assertTrue("a bare list hides the gap", script.contains("组已就绪"))
        assertTrue("the summary must say how to finish", script.contains("minis-sandbox bootstrap"))
    }

    @Test
    fun aLongInstallCanRunInTheBackground() {
        // The phone report ended with `bootstrap` exiting 124: the caller's shell timed out while
        // pip was still downloading. A background mode plus a status command is the fix.
        assertTrue(script.contains("bootstrap-status)"))
        assertTrue(script.contains("--background|-b"))
        assertTrue(script.contains("nohup sh -c"))
        assertTrue(script.contains("BOOTSTRAP_MARKER"))
    }

    @Test
    fun pipInstallsAreBoundedAndRetriedOnTheMirror() {
        assertTrue("a hung pypi must not hang the whole group", script.contains("--timeout 20 --retries 1"))
        assertTrue("second attempt must force the mirror", script.contains("ensure_pip_index force"))
    }
}
