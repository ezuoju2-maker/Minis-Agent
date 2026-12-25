package com.openminis.app.sandbox

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.nio.charset.Charset
import java.util.zip.GZIPInputStream

sealed class RootfsInstallState {
    object Idle : RootfsInstallState()
    object Preparing : RootfsInstallState()
    data class Extracting(val progress: Float) : RootfsInstallState()
    object Finalizing : RootfsInstallState()
    object Installed : RootfsInstallState()
    data class Failed(val error: String) : RootfsInstallState()
}

class RootfsManager private constructor(private val context: Context) {

    val rootfsDir: File = File(context.filesDir, "ubuntu-rootfs")
    val prootBinary: File = File(context.applicationInfo.nativeLibraryDir, "libproot.so")

    private val archFile: File get() = File(rootfsDir, ".arch")

    val isInstalled: Boolean
        get() = rootfsDir.exists() && archFile.exists() &&
                archFile.readText().trim() == ARCH

    private val _installState = MutableStateFlow<RootfsInstallState>(
        if (isInstalled) RootfsInstallState.Installed else RootfsInstallState.Idle
    )
    val installState: StateFlow<RootfsInstallState> = _installState.asStateFlow()

    suspend fun installIfNeeded() = withContext(Dispatchers.IO) {
        if (isInstalled) {
            Log.d(TAG, "Rootfs already installed at $rootfsDir")
            _installState.value = RootfsInstallState.Installed
            return@withContext
        }

        try {
            _installState.value = RootfsInstallState.Preparing
            Log.i(TAG, "Installing Ubuntu 24.04 rootfs...")

            if (rootfsDir.exists()) {
                rootfsDir.deleteRecursively()
            }
            rootfsDir.mkdirs()

            val assetName = try {
                context.assets.open(ROOTFS_ASSET).close()
                ROOTFS_ASSET
            } catch (_: java.io.FileNotFoundException) {
                ROOTFS_ASSET_TAR
            }

            val assetTotal: Long = try {
                context.assets.openFd(assetName).use { it.length }
            } catch (_: Exception) { 0L }

            _installState.value = RootfsInstallState.Extracting(0f)

            context.assets.open(assetName).use { rawAsset ->
                val progressStream = ProgressInputStream(rawAsset, assetTotal) { fraction ->
                    _installState.value = RootfsInstallState.Extracting(fraction)
                }
                if (assetName.endsWith(".gz")) {
                    GZIPInputStream(progressStream).use { gzipStream ->
                        extractTar(gzipStream, rootfsDir)
                    }
                } else {
                    extractTar(progressStream, rootfsDir)
                }
            }

            _installState.value = RootfsInstallState.Finalizing

            archFile.writeText(ARCH)

            val minisSubdirs = listOf("attachments", "offloads", "workspace", "skills", "memory", "shared", "mounts")
            for (subdir in minisSubdirs) {
                File(rootfsDir, "var/minis/$subdir").mkdirs()
            }

            File(rootfsDir, "opt/bin").mkdirs()

            refreshDns()

            context.getSharedPreferences("mirror_settings", Context.MODE_PRIVATE)
                .edit()
                .putBoolean("rootfs.freshInstall", true)
                .apply()

            Log.i(TAG, "Rootfs installation complete")
            _installState.value = RootfsInstallState.Installed
        } catch (t: Throwable) {
            Log.e(TAG, "Rootfs installation failed", t)
            _installState.value = RootfsInstallState.Failed(t.message ?: t.javaClass.simpleName)
            throw t
        }
    }

    val nativeLibDir: File = File(context.applicationInfo.nativeLibraryDir)

    suspend fun installProotIfNeeded() = withContext(Dispatchers.IO) {
        if (!prootBinary.exists() || !prootBinary.canExecute()) {
            throw IllegalStateException(
                "PRoot binary not found at $prootBinary. " +
                "It should be auto-extracted from jniLibs."
            )
        }


        Log.d(TAG, "PRoot binary available at $prootBinary")
    }

    suspend fun reset(keepUserData: Boolean = false): File? = withContext(Dispatchers.IO) {
        var backupDir: File? = null

        if (keepUserData) {
            val rootHome = File(rootfsDir, "root")
            if (rootHome.exists()) {
                backupDir = File(context.cacheDir, "rootfs-backup-root")
                backupDir.deleteRecursively()
                rootHome.copyRecursively(backupDir, overwrite = true)
            }
        }

        rootfsDir.deleteRecursively()
        installIfNeeded()

        if (backupDir != null && backupDir.exists()) {
            val rootHome = File(rootfsDir, "root")
            backupDir.copyRecursively(rootHome, overwrite = true)
            backupDir.deleteRecursively()
        }

        backupDir
    }

    suspend fun getRootfsSize(): Long = withContext(Dispatchers.IO) {
        if (!rootfsDir.exists()) return@withContext 0L
        calculateDirSize(rootfsDir)
    }

    suspend fun restoreUserData(backupDir: File) = withContext(Dispatchers.IO) {
        if (!backupDir.exists()) return@withContext
        val rootHome = File(rootfsDir, "root")
        rootHome.mkdirs()
        backupDir.copyRecursively(rootHome, overwrite = true)
        backupDir.deleteRecursively()
        Log.i(TAG, "User data restored from $backupDir")
    }

    private fun calculateDirSize(dir: File): Long =
        com.openminis.app.data.session.SessionStorage.directorySize(dir)

    fun ensureSessionDirs(sessionId: String) {
        val sessionBase = File(context.filesDir, "minis-sessions/$sessionId")
        val subdirs = listOf("attachments", "offloads", "workspace", "browser")
        for (subdir in subdirs) {
            File(sessionBase, subdir).mkdirs()
        }
    }

    fun refreshDns() {
        if (!rootfsDir.exists()) return

        val plan = ContainerDns.plan(context)
        if (plan is ContainerDns.Plan.Custom) {
            Log.i(TAG, "[DNS] custom mode: ${plan.servers.joinToString(", ")}")
            writeResolvConf(ContainerDns.customResolvConf(plan.servers))
            return
        }

        val domains = StringBuilder()
        val servers = ArrayList<String>()

        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val network = cm?.activeNetwork
            val linkProps: LinkProperties? = if (network != null) cm.getLinkProperties(network) else null

            if (linkProps != null) {
                // DNS search domains are optional; a bogus one (some ROMs hand back the Wi-Fi
                // SSID) makes every single-label lookup try "<name>.<ssid>" first. Keep only
                // values that look like a domain suffix.
                val rawDomains = linkProps.domains.orEmpty()
                    .split(',', ' ')
                    .map { it.trim().trimEnd('.') }
                    .filter { it.isNotEmpty() && (it.contains('.') || it.all { c -> c.isLetterOrDigit() || c == '-' }) }
                    .distinct()
                if (rawDomains.isNotEmpty()) {
                    domains.append("search ").append(rawDomains.joinToString(" ")).append('\n')
                    Log.i(TAG, "[DNS] search domains: ${rawDomains.joinToString(" ")}")
                }

                for (server in linkProps.dnsServers) {
                    val addr = server.hostAddress ?: continue
                    if (ContainerDns.isValidServer(addr) && addr !in servers) servers += addr
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "[DNS] Failed to read system DNS: ${e.message}")
        }

        if (servers.isEmpty()) {
            Log.i(TAG, "[DNS] no system DNS — using fallback: 223.5.5.5, 8.8.8.8")
            servers += "223.5.5.5"
            servers += "8.8.8.8"
        }

        // A guest without an IPv6 route (the common PRoot case) must not list an IPv6 resolver
        // first: glibc waits out the timeout on every query before falling through to IPv4.
        val hasIpv6 = runCatching { File("/proc/net/if_inet6").let { it.exists() && it.length() > 0 } }
            .getOrDefault(false)
        val ordered = if (hasIpv6) servers else servers.filterNot { it.contains(':') }.ifEmpty { servers }

        val resolvConf = StringBuilder()
        if (domains.isNotEmpty()) resolvConf.append(domains)
        for (addr in ordered.take(ContainerDns.RESOLVER_MAX_SERVERS)) {
            resolvConf.append("nameserver ").append(addr).append('\n')
            Log.i(TAG, "[DNS] system server: $addr")
        }
        // single-request keeps A and AAAA in one packet; parallel questions are exactly what a
        // ptrace-based sandbox drops. timeout/attempts keep a dead resolver from stalling curl.
        resolvConf.append("options timeout:2 attempts:2 single-request rotate\n")

        writeResolvConf(resolvConf.toString())
    }

    private fun writeResolvConf(content: String) {
        try {
            val file = File(rootfsDir, "etc/resolv.conf")
            file.parentFile?.mkdirs()
            file.writeText(content)
            // nsswitch/hosts/resolver options are what separates "getent works" from
            // "curl works". Keep them in lockstep with every resolv.conf rewrite.
            GuestNetworkBootstrap.ensure(rootfsDir)
            Log.i(TAG, "[DNS] resolv.conf updated:\n$content")
        } catch (e: Exception) {
            Log.e(TAG, "[DNS] Failed to write resolv.conf: ${e.message}")
        }
    }

    suspend fun applyDefaultMountOverlay() = withContext(Dispatchers.IO) {
        if (!rootfsDir.exists()) {
            Log.d(TAG, "[DefaultMount] rootfs missing, skipping overlay")
            return@withContext
        }

        migrateSystemGitConfig()
        ensureShellPrompt()
        silenceGroupLookups()
        ensureGuestRuntimeDirs()
        installSystemCaBundle()
        GuestNetworkBootstrap.ensure(rootfsDir)

        val rootEntries = try {
            context.assets.list(DEFAULT_MOUNT_ASSET)
        } catch (t: Throwable) {
            null
        }
        if (rootEntries.isNullOrEmpty()) {
            Log.d(TAG, "[DefaultMount] no default_mount assets found, skipping overlay")
            return@withContext
        }

        val startNs = System.nanoTime()
        var fileCount = 0
        try {
            fileCount = copyAssetDir(DEFAULT_MOUNT_ASSET, rootfsDir)
        } catch (t: Throwable) {
            Log.w(TAG, "[DefaultMount] overlay failed: ${t.message}", t)
            return@withContext
        }

        val markerRemoved = removeExternallyManagedMarker()

        val lockedCount = lockMcpCliLibReadOnly()

        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
        Log.i(TAG, "[DefaultMount] Done. $fileCount file(s) overlaid, $markerRemoved EXTERNALLY-MANAGED marker(s) removed, $lockedCount minis-mcp-cli lib path(s) locked read-only in %.1fms".format(elapsedMs))
    }

    /**
     * Directories the guest used to assume existed. /tmp was missing on a fresh slim image, which
     * made mktemp() fail for every script that did not pass -p, and /root/.minis was never created
     * so the event log had nowhere to go.
     */
    private fun ensureGuestRuntimeDirs(): Int {
        val wanted = listOf(
            "tmp" to true,
            "var/tmp" to true,
            "root" to false,
            "root/.minis" to false,
            "var/minis" to false,
            "var/cache/minis" to false,
        )
        var created = 0
        for ((rel, worldWritable) in wanted) {
            val dir = File(rootfsDir, rel)
            if (dir.isDirectory) continue
            if (dir.mkdirs()) {
                created++
                if (worldWritable) {
                    dir.setReadable(true, false)
                    dir.setWritable(true, false)
                    dir.setExecutable(true, false)
                }
            } else {
                Log.w(TAG, "[RuntimeDirs] could not create $rel")
            }
        }
        if (created > 0) Log.i(TAG, "[RuntimeDirs] created $created missing guest director(ies)")
        return created
    }

    /**
     * Root CA bootstrap. A slim Ubuntu image ships without ca-certificates, while the default apt
     * mirror is https — installing the certificate package needs the very bundle it would install,
     * so apt could never bootstrap. Copy Android's own system roots into the rootfs instead; the
     * packages can then be upgraded normally and `apt-get update` stops failing on TLS.
     */
    private fun installSystemCaBundle(): Int {
        val target = File(rootfsDir, "etc/ssl/certs/ca-certificates.crt")
        val sources = listOf(
            File("/system/etc/security/cacerts"),
            File("/apex/com.android.conscrypt/cacerts"),
            File("/system/etc/security/cacerts_google"),
        ).filter { it.isDirectory }
        if (sources.isEmpty()) {
            Log.w(TAG, "[CaBundle] no system CA directory readable, leaving rootfs bundle untouched")
            return 0
        }
        val pem = StringBuilder()
        var count = 0
        for (dir in sources) {
            val files = dir.listFiles() ?: continue
            for (f in files) {
                if (!f.isFile) continue
                val text = runCatching { f.readText() }.getOrNull() ?: continue
                if (!text.contains("BEGIN CERTIFICATE")) continue
                pem.append(text.trimEnd()).append('\n')
                count++
            }
            if (count > 0) break // one complete store is enough; the apex copy duplicates it
        }
        if (count == 0) {
            Log.w(TAG, "[CaBundle] could not read any PEM certificate from the system store")
            return 0
        }
        val body = pem.toString()
        val existing = runCatching { target.readText() }.getOrNull()
        if (existing == body) return 0
        return runCatching {
            target.parentFile?.mkdirs()
            target.writeText(body)
            target.setReadable(true, false)
            Log.i(TAG, "[CaBundle] wrote $count system root(s) to /etc/ssl/certs/ca-certificates.crt")
            count
        }.getOrElse { t ->
            Log.w(TAG, "[CaBundle] write failed: ${t.message}")
            0
        }
    }

    private fun lockMcpCliLibReadOnly(): Int {
        val libDir = File(rootfsDir, "usr/local/lib/minis-mcp-cli")
        if (!libDir.isDirectory) return 0
        var count = 0
        for (f in libDir.walkBottomUp()) {
            f.setWritable(false, false)
            f.setReadable(true, false)
            if (f.isDirectory) f.setExecutable(true, false)
            count++
        }
        return count
    }

    private fun migrateSystemGitConfig(): Int = migrateGitConfigFile(File(rootfsDir, "etc/gitconfig"))

    /**
     * Ubuntu's /etc/bash.bashrc probes `groups` and /etc/profile probes `id -u`.
     * Both resolve the supplementary groups inherited from Android, whose GIDs have
     * no name inside the rootfs, so every shell opens with
     * "groups: cannot find name for group ID …". Silence the stderr instead of
     * inventing entries in /etc/group (the GIDs differ per device).
     */
    private fun silenceGroupLookups(): Int {
        var patched = 0
        patched += patchFile(File(rootfsDir, "etc/bash.bashrc"), "$(groups)", "$(groups 2>/dev/null)")
        patched += patchFile(File(rootfsDir, "etc/profile"), "$(id -u)", "$(id -u 2>/dev/null)")
        if (patched > 0) Log.i(TAG, "[Shell] silenced group lookups in $patched file(s)")
        return patched
    }

    private fun patchFile(file: File, from: String, to: String): Int {
        if (!file.exists()) return 0
        val text = runCatching { file.readText() }.getOrNull() ?: return 0
        if (!text.contains(from) || text.contains(to)) return 0
        return runCatching {
            file.writeText(text.replace(from, to))
            1
        }.getOrDefault(0)
    }

    /**
     * Ubuntu's stock .bashrc builds PS1 with \h, which inside PRoot resolves to the
     * Android host name ("localhost"). Append a literal prompt so every shell opens
     * with root@minis and no host lookup.
     */
    private fun ensureShellPrompt(): Boolean {
        val bashrc = File(rootfsDir, "root/.bashrc")
        if (!bashrc.exists()) return false
        val marker = "# minis: stable prompt"
        val existing = runCatching { bashrc.readText() }.getOrNull() ?: return false
        if (existing.contains(marker)) return false
        return runCatching {
            bashrc.appendText("\n$marker\nPS1='\\u@minis:\\w\\${'$'} '\n")
            Log.i(TAG, "[Prompt] pinned root@minis prompt in /root/.bashrc")
            true
        }.getOrDefault(false)
    }

    private fun removeExternallyManagedMarker(): Int {
        val usrLib = File(rootfsDir, "usr/lib")
        val children = usrLib.listFiles() ?: return 0
        var removed = 0
        for (entry in children) {
            if (!entry.name.startsWith("python3")) continue
            val marker = File(entry, "EXTERNALLY-MANAGED")
            if (marker.exists() && marker.delete()) {
                Log.i(TAG, "[DefaultMount] Removed EXTERNALLY-MANAGED from ${entry.name}")
                removed++
            }
        }
        return removed
    }

    private fun copyAssetDir(assetPath: String, targetBase: File, prefix: String = ""): Int {
        val entries = context.assets.list(assetPath) ?: return 0
        if (entries.isEmpty()) {
            val dest = File(targetBase, prefix)
            dest.parentFile?.mkdirs()
            dest.parentFile?.setWritable(true, true)
            if (dest.exists()) dest.setWritable(true, true)
            context.assets.open(assetPath).use { input ->
                dest.outputStream().use { out -> input.copyTo(out) }
            }
            if (isUnderBinDir(prefix)) {
                dest.setExecutable(true, false)
            }
            return 1
        }
        var count = 0
        for (name in entries) {
            val childAsset = "$assetPath/$name"
            val childPrefix = if (prefix.isEmpty()) name else "$prefix/$name"
            count += copyAssetDir(childAsset, targetBase, childPrefix)
        }
        return count
    }

    private fun isUnderBinDir(relativePath: String): Boolean {
        val normalized = "/$relativePath"
        return BIN_DIR_PREFIXES.any { normalized.startsWith(it) }
    }


    internal fun extractTar(input: InputStream, targetDir: File) {
        val header = ByteArray(512)
        val limits = TarSafety.Limits()

        while (true) {
            val bytesRead = readFully(input, header)
            if (bytesRead < 512) break

            if (header.all { it == 0.toByte() }) break

            val name = extractString(header, 0, 100)
            val modeOctal = extractString(header, 100, 8)
            val sizeOctal = extractString(header, 124, 12)
            val typeFlag = header[156].toInt().toChar()
            val linkName = extractString(header, 157, 100)
            val mode = modeOctal.trim().toIntOrNull(8) ?: 0

            val prefix = extractString(header, 345, 155)
            val fullName = if (prefix.isNotEmpty()) "$prefix/$name" else name

            if (fullName.isEmpty()) break

            val size = sizeOctal.trim().toLongOrNull(8) ?: 0L
            // Fail closed on any entry that escapes the rootfs, on oversized entries and on
            // archives with too many entries. A half-extracted tree is deleted by the caller.
            limits.record(size)
            val outFile = TarSafety.safeTarget(targetDir, fullName)
                ?: throw java.io.IOException("tar entry escapes rootfs: $fullName")

            when (typeFlag) {
                '5', 'D' -> {
                    if (!outFile.mkdirs() && !outFile.isDirectory) {
                        throw java.io.IOException("cannot create directory entry: $fullName")
                    }
                }
                '2' -> {
                    if (!TarSafety.safeLinkTarget(targetDir, fullName, linkName)) {
                        throw java.io.IOException("tar symlink escapes rootfs: $fullName -> $linkName")
                    }
                    outFile.parentFile?.mkdirs()
                    java.nio.file.Files.createSymbolicLink(
                        outFile.toPath(),
                        java.nio.file.Paths.get(linkName)
                    )
                }
                '0', '\u0000' -> {
                    outFile.parentFile?.mkdirs()
                    outFile.outputStream().use { output ->
                        var remaining = size
                        val buf = ByteArray(8192)
                        while (remaining > 0) {
                            val toRead = minOf(buf.size.toLong(), remaining).toInt()
                            val n = input.read(buf, 0, toRead)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            remaining -= n
                        }
                    }
                    if (mode and 0b001_001_001 != 0) {
                        outFile.setExecutable(true, false)
                    }
                    val remainder = (size % 512).toInt()
                    if (remainder != 0) {
                        skipFully(input, (512 - remainder).toLong())
                    }
                    continue
                }
                '1' -> {
                    if (!TarSafety.safeLinkTarget(targetDir, fullName, linkName)) {
                        throw java.io.IOException("tar hardlink escapes rootfs: $fullName -> $linkName")
                    }
                    outFile.parentFile?.mkdirs()
                    val linkTarget = TarSafety.safeTarget(targetDir, linkName)
                    if (linkTarget != null && linkTarget.exists()) {
                        linkTarget.copyTo(outFile, overwrite = true)
                    }
                }
                else -> {
                }
            }

            if (typeFlag != '0' && typeFlag != '\u0000' && size > 0) {
                val blocks = (size + 511) / 512 * 512
                skipFully(input, blocks)
            }
        }
    }

    internal fun extractString(header: ByteArray, offset: Int, length: Int): String {
        val end = minOf(offset + length, header.size)
        var actualEnd = offset
        for (i in offset until end) {
            if (header[i] == 0.toByte()) break
            actualEnd = i + 1
        }
        return String(header, offset, actualEnd - offset, Charset.forName("UTF-8"))
    }

    internal fun readFully(input: InputStream, buf: ByteArray): Int {
        var offset = 0
        while (offset < buf.size) {
            val n = input.read(buf, offset, buf.size - offset)
            if (n < 0) return offset
            offset += n
        }
        return offset
    }

    internal fun skipFully(input: InputStream, count: Long) {
        var remaining = count
        val buf = ByteArray(8192)
        while (remaining > 0) {
            val toRead = minOf(buf.size.toLong(), remaining).toInt()
            val n = input.read(buf, 0, toRead)
            if (n < 0) break
            remaining -= n
        }
    }

    private class ProgressInputStream(
        inner: InputStream,
        private val total: Long,
        private val onProgress: (Float) -> Unit,
    ) : FilterInputStream(inner) {
        private var read: Long = 0
        private var lastReportedPercent: Int = -1

        override fun read(): Int {
            val b = super.read()
            if (b >= 0) { read += 1; publish() }
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0) { read += n; publish() }
            return n
        }

        override fun skip(n: Long): Long {
            val skipped = super.skip(n)
            if (skipped > 0) { read += skipped; publish() }
            return skipped
        }

        private fun publish() {
            if (total <= 0) return
            val pct = ((read * 100) / total).toInt().coerceIn(0, 99)
            if (pct != lastReportedPercent) {
                lastReportedPercent = pct
                onProgress(pct / 100f)
            }
        }
    }

    companion object {
        private const val TAG = "RootfsManager"

        internal fun migrateGitConfigFile(file: File): Int {
            if (!file.isFile) return 0
            return try {
                val (migrated, removed) = migrateGitConfigText(file.readText())
                if (removed > 0) {
                    val tmp = File(file.parentFile, "${file.name}.minis-tmp")
                    tmp.writeText(migrated)
                    if (!tmp.renameTo(file)) {
                        file.writeText(migrated)
                        tmp.delete()
                    }
                    Log.i(TAG, "[GitConfigMigration] removed $removed invalid core.createObject line(s) from /etc/gitconfig")
                }
                removed
            } catch (t: Throwable) {
                Log.w(TAG, "[GitConfigMigration] failed: ${t.message}")
                0
            }
        }

        internal fun migrateGitConfigText(text: String): Pair<String, Int> {
            val lines = text.split("\n")
            val out = ArrayList<String>(lines.size)
            var inCore = false
            var removed = 0
            val header = Regex("""^\s*\[\s*([A-Za-z0-9.-]+)(\s+"[^"]*")?\s*]\s*([#;].*)?$""")
            val entry = Regex("""^\s*createobject\s*(=(.*))?$""", RegexOption.IGNORE_CASE)
            for (line in lines) {
                val bare = line.removeSuffix("\r")
                val h = header.find(bare)
                if (h != null) {
                    inCore = h.groupValues[1].equals("core", ignoreCase = true) && h.groupValues[2].isEmpty()
                    out += line
                    continue
                }
                if (inCore) {
                    val e = entry.find(bare)
                    if (e != null && gitConfigValue(e.groupValues[2], e.groupValues[1].isNotEmpty()) !in VALID_CREATE_OBJECT) {
                        removed++
                        continue
                    }
                }
                out += line
            }
            return (if (removed == 0) text else out.joinToString("\n")) to removed
        }

        private val VALID_CREATE_OBJECT = setOf("link", "rename")

        private fun gitConfigValue(raw: String, hasEquals: Boolean): String? {
            if (!hasEquals) return null
            val sb = StringBuilder()
            var quoted = false
            for (c in raw) {
                when {
                    c == '"' -> quoted = !quoted
                    !quoted && (c == '#' || c == ';') -> break
                    else -> sb.append(c)
                }
            }
            return sb.toString().trim()
        }
        private const val ARCH = "aarch64"
        private const val ROOTFS_ASSET = "ubuntu-24.04-rootfs.tar.gz"
        private const val ROOTFS_ASSET_TAR = "ubuntu-24.04-rootfs.tar"
        private const val PROOT_ASSET = "proot-aarch64"
        private const val DEFAULT_MOUNT_ASSET = "default_mount"

        private val BIN_DIR_PREFIXES = listOf(
            "/bin/",
            "/sbin/",
            "/usr/bin/",
            "/usr/sbin/",
            "/usr/local/bin/",
            "/usr/local/sbin/",
        )

        @Volatile
        private var instance: RootfsManager? = null

        fun getInstance(context: Context): RootfsManager {
            return instance ?: synchronized(this) {
                instance ?: RootfsManager(context.applicationContext).also {
                    instance = it
                }
            }
        }
    }
}
