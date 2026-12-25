package com.openminis.app.sandbox

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Contract for the sandbox runtime report of 2026-12-05.
 *
 * The reported symptoms were all downstream of three boot-time omissions: the guest inherited
 * Android's `TMPDIR` (a host path that does not exist inside PRoot), a slim image shipped without
 * CA certificates while apt pointed at an https mirror, and `apt-get update` reports success even
 * when every index failed — so wrappers silently "installed" nothing. These assertions pin the
 * fixes so a future cleanup cannot quietly reintroduce them.
 */
class SandboxRuntimeContractTest {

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

    private fun assetFiles(relDir: String): List<File> {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            for (candidate in listOf(
                File(dir, "src/main/assets/$relDir"),
                File(dir, "app/src/main/assets/$relDir"),
            )) {
                if (candidate.isDirectory) return candidate.listFiles()?.toList() ?: emptyList()
            }
            dir = dir.parentFile
        }
        return emptyList()
    }

    @Test
    fun guestTmpDirIsPinnedInsideTheRootfs() {
        val kernel = ProductionSources.read("sandbox/PRootKernel.kt")
        assertTrue("TMPDIR must be /tmp inside the guest",
            kernel.contains("customEnvironment[\"TMPDIR\"] = \"/tmp\""))
        assertFalse("TMPDIR must not stay inherited from the Android process",
            kernel.contains("\"TMPDIR\", context.cacheDir"))
        assertTrue("the guest tmp directory must be created at boot",
            ProductionSources.read("sandbox/RootfsManager.kt").contains("\"tmp\" to true"))
    }

    @Test
    fun systemCaBundleIsBootstrappedAndClientsArePointedAtIt() {
        val rootfs = ProductionSources.read("sandbox/RootfsManager.kt")
        assertTrue("a CA bundle must be written into the rootfs",
            rootfs.contains("etc/ssl/certs/ca-certificates.crt"))
        assertTrue("it must come from Android's own trust store",
            rootfs.contains("/system/etc/security/cacerts"))
        val kernel = ProductionSources.read("sandbox/PRootKernel.kt")
        for (variable in listOf("SSL_CERT_FILE", "CURL_CA_BUNDLE", "REQUESTS_CA_BUNDLE")) {
            assertTrue("$variable must point at the bootstrapped bundle", kernel.contains(variable))
        }
    }

    @Test
    fun aptMirrorsStayOnPlainHttp() {
        val mirrors = ProductionSources.read("ui/sandbox/MirrorSettingsScreen.kt")
        val ubuntuBlock = mirrors.substringAfter("val ubuntuMirrors = listOf(")
            .substringBefore(")\n    val pipMirrors")
        assertFalse("apt must not need TLS before ca-certificates exists",
            ubuntuBlock.contains("https://"))
        assertTrue(ubuntuBlock.contains("http://ports.ubuntu.com/ubuntu-ports/"))
    }

    @Test
    fun aptUpdateChecksWhatActuallyLanded() {
        val script = asset("default_mount/usr/local/bin/minis-sandbox")
        assertTrue("a failed fetch must be treated as failure", script.contains("Failed to fetch"))
        assertTrue("a certificate failure must be named", script.contains("No system certificates"))
        assertTrue("an empty lists directory must not be called fresh",
            script.contains("没有 Packages"))
        assertFalse("the old exit-code-only shortcut must be gone",
            script.contains("if apt-get update -qq; then touch \"\$APT_STAMP\""))
    }

    @Test
    fun dpkgLockWarningOnlyFiresWithALiveHolder() {
        val script = asset("default_mount/usr/local/bin/minis-sandbox")
        assertTrue(script.contains("/proc/*/fd/*"))
        assertTrue(script.contains("锁文件残留"))
        assertFalse(script.contains("有 dpkg 锁文件，可能是上次安装中断"))
    }

    @Test
    fun pythonWrappersReportWhyTheyCannotRun() {
        val wrappers = assetFiles("default_mount/usr/local/bin")
            .filter { it.isFile && runCatching { it.readText() }.getOrNull()?.contains("exec python3") == true }
        assertTrue("there should still be python-backed wrappers to check", wrappers.size >= 10)
        for (file in wrappers) {
            val text = file.readText()
            assertTrue("${file.name} must explain a failed python3 install instead of exec not-found",
                text.contains("缺少 python3") || text.contains("python3 is still missing"))
        }
    }

    @Test
    fun offloadRepliesLandInTheDirectoryMountedAtGuestTmp() {
        val offload = ProductionSources.read("sandbox/NativeOffload.kt")
        assertTrue("the server needs a session-aware reply directory",
            offload.contains("var replyDirProvider"))
        assertTrue("reply directory resolution must be a single place",
            offload.contains("private fun replyDirFor(sessionId: String?)"))
        val kernel = ProductionSources.read("sandbox/PRootKernel.kt")
        assertTrue("boot must map a session to the host dir mounted at /tmp",
            kernel.contains("NativeOffloadServer.replyDirProvider = { sid ->"))
        assertTrue(kernel.contains("SessionMounts.sessionDir(context.filesDir, sid, SessionMounts.ISOLATED_TMP_SUBDIR)"))
    }

    @Test
    fun eventLogIsWrittenWhereTheSessionCanSeeIt() {
        val chat = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue("the event log must go to the session home that is mounted at /root",
            chat.contains("minis-sessions/\$sid/home/.minis"))
        assertFalse("writing only under <rootfs>/root is invisible from a session shell",
            chat.contains("val dir = java.io.File(\n                com.openminis.app.sandbox.RootfsManager"))
        assertTrue("every session home must carry .minis",
            ProductionSources.read("sandbox/SessionMounts.kt").contains("File(home, \".minis\").mkdirs()"))
    }

    private fun defaultCatalogue(): List<List<String>> {
        val script = asset("default_mount/usr/local/bin/minis-sandbox")
        // The heredoc is followed by the catalogue marker line, so take the body between the
        // opening tag and the terminator line instead of assuming `DEFAULT` is followed by `}`.
        val block = script.substringAfter("<<'DEFAULT'\n").substringBefore("\nDEFAULT")
        return block.lines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { it.split("|") }
    }

    @Test
    fun toolchainCatalogueNeverPinsVersions() {
        val groups = defaultCatalogue()
        assertTrue("catalogue should describe a real toolchain", groups.size >= 15)
        for (row in groups) {
            val pkgs = row[3].trim()
            assertFalse("${row[1]} pins a version in: $pkgs",
                Regex("[A-Za-z0-9_.+-]+(=|==|@[0-9])").containsMatchIn(pkgs))
            assertFalse("${row[1]} names a distro-versioned binary", Regex("\\b(python3\\.[0-9]|nodejs?[0-9]{2})\\b").containsMatchIn(pkgs))
        }
    }

    @Test
    fun toolchainCatalogueCoversTheStandardSet() {
        val byGroup = defaultCatalogue().associateBy({ it[1] }, { it[3] })
        val expected = mapOf(
            "core" to listOf("curl", "wget", "git", "jq", "tar", "rsync"),
            "search" to listOf("ripgrep", "fd-find"),
            "python" to listOf("python3", "python3-pip", "python3-venv"),
            "docs" to listOf("pandoc", "tesseract-ocr", "poppler-utils"),
            "media" to listOf("ffmpeg", "imagemagick"),
            "node" to listOf("nodejs", "npm"),
            "net" to listOf("dnsutils", "socat"),
            "build" to listOf("build-essential", "cmake"),
            "db" to listOf("sqlite3"),
            "crypto" to listOf("openssl", "gnupg"),
        )
        for ((group, pkgs) in expected) {
            val line = byGroup[group] ?: error("missing group $group")
            for (pkg in pkgs) {
                assertTrue("$group must ship $pkg, has: $line", line.split(" ").contains(pkg))
            }
        }
        assertTrue("authorised-target-only groups must stay separate",
            byGroup.containsKey("offsec") && byGroup.containsKey("offsec-py"))
    }

    @Test
    fun agentCanPickAndSwitchToolVersions() {
        val script = asset("default_mount/usr/local/bin/minis-sandbox")
        for (sub in listOf("bootstrap)", "add)", "switch)", "versions|version)")) {
            assertTrue("missing subcommand: $sub", script.contains(sub))
        }
        assertTrue("apt switching must allow downgrades", script.contains("--allow-downgrades"))
        assertTrue("pip switching must reinstall the requested version", script.contains("--force-reinstall"))
        assertTrue("standard set must exclude the offsec groups", script.contains("grep -v '^offsec'"))
    }

    @Test
    fun firstBootBootstrapIsWiredAndDataFriendly() {
        val bootstrap = ProductionSources.read("sandbox/ToolchainBootstrap.kt")
        assertTrue(bootstrap.contains("isActiveNetworkMetered"))
        assertTrue("must not run a 45-minute install through the shared executor",
            bootstrap.contains("PRootKernel.buildProotCommand"))
        assertTrue(bootstrap.contains("minis-sandbox bootstrap"))
        assertTrue(ProductionSources.read("sandbox/PRootKernel.kt").contains("ToolchainBootstrap.maybeStart(context)"))
    }
}
