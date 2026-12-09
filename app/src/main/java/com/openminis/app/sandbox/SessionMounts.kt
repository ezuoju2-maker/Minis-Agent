package com.openminis.app.sandbox

import android.content.Context
import android.util.Log
import java.io.File

object SessionMounts {
    private const val TAG = "SessionMounts"

    val SESSION_SUBDIRS = listOf("attachments", "offloads", "workspace", "browser")

    /**
     * 每个会话独占的宿主目录（不在 /var/minis 下，但同样按会话隔离）：
     * /root 是 shell 的默认工作目录，/tmp 是各种工具落临时文件的地方。
     * 不隔离它们，A 会话写在 /root 的脚本、B 会话 /tmp 里的中间产物就会互相看见。
     */
    val ISOLATED_HOME_SUBDIR = "home"
    val ISOLATED_TMP_SUBDIR = "tmp"

    val GLOBAL_SUBDIRS = listOf("memory", "skills", "shared", "mcp-servers")

    const val ARGV_WARN_BYTES = 64 * 1024

    data class Built(
        val mounts: Map<String, String>,
        val skipped: List<String>,
    )

    fun sessionDir(filesDir: File, sessionId: String, subdir: String): File =
        File(filesDir, "minis-sessions/$sessionId/$subdir")

    fun build(
        filesDir: File,
        sessionId: String?,
        externalMounts: List<Pair<String, String>> = emptyList(),
    ): Built {
        val candidates = linkedMapOf<String, File>()
        if (sessionId != null) {
            for (sub in SESSION_SUBDIRS) candidates["/var/minis/$sub"] = sessionDir(filesDir, sessionId, sub)
            candidates["/root"] = sessionDir(filesDir, sessionId, ISOLATED_HOME_SUBDIR)
            candidates["/tmp"] = sessionDir(filesDir, sessionId, ISOLATED_TMP_SUBDIR)
        }
        val globalBase = File(filesDir, "minis-global")
        for (sub in GLOBAL_SUBDIRS) candidates["/var/minis/$sub"] = File(globalBase, sub)

        val mounts = linkedMapOf<String, String>()
        val skipped = mutableListOf<String>()
        for ((linux, dir) in candidates) {
            if (ensureDir(dir)) mounts[linux] = dir.absolutePath else skipped += linux
        }
        for ((linux, host) in externalMounts) {
            // The host side of a bind is the only place PRoot's
            // missing mount namespace can be governed. Refuse a dangerous
            // mount before it ever becomes a `-b` argument.
            val verdict = HostBindPolicy.evaluate(
                guestPath = linux,
                hostPath = host,
                canonicalHost = runCatching { File(host).canonicalPath }.getOrNull(),
            )
            Log.i(TAG, HostBindPolicy.line(verdict))
            if (!verdict.allowed) {
                skipped += linux
                Log.w(TAG, "refused host bind $linux: ${verdict.rule} — ${verdict.reason}")
                continue
            }
            mounts[linux] = host
            if (!File(host).isDirectory) Log.w(TAG, "external mount $linux -> $host is not visible as a directory")
        }
        if (skipped.isNotEmpty()) {
            Log.e(
                TAG,
                "session=${sessionId ?: "<global>"} skipped ${skipped.size} bind mount(s) whose host dir " +
                    "is missing or cannot be created: $skipped — the guest will see the rootfs placeholder there",
            )
        }
        return Built(mounts, skipped)
    }

    fun forContext(context: Context, sessionId: String?): Built {
        val built = build(context.filesDir, sessionId, externalMountsSnapshot())
        if (sessionId != null) {
            built.mounts["/root"]?.let { seedSessionHome(context, File(it)) }
        }
        return built
    }

    /**
     * 新会话的 home 先用 rootfs 里的 /root 点文件做种子（.bashrc / .profile /
     * .npmrc / .gitconfig …），保证隔离之后别名、镜像、git 默认都还在。
     * 只拷贝点文件，不拷贝缓存目录，几 KB 的事。
     */
    private fun seedSessionHome(context: Context, home: File) {
        val marker = File(home, ".minis-seeded")
        if (marker.exists()) return
        // /root is its own bind mount per session, so anything the boot step creates under
        // <rootfs>/root is invisible here. Recreate the directories the guest expects.
        runCatching { File(home, ".minis").mkdirs() }
        runCatching {
            val rootfs = RootfsManager.getInstance(context).rootfsDir
            val template = File(rootfs, "root")
            if (template.isDirectory) {
                template.listFiles()?.forEach { file ->
                    if (!file.isFile || !file.name.startsWith(".")) return@forEach
                    if (file.name == ".bash_history") return@forEach
                    runCatching { file.copyTo(File(home, file.name), overwrite = false) }
                }
            }
        }.onFailure { Log.w(TAG, "seedSessionHome failed: ${it.message}") }
        runCatching { marker.writeText("v1\n") }
    }

    fun toProotArgs(mounts: Map<String, String>): List<String> {
        val args = ArrayList<String>(mounts.size * 2)
        var bytes = 0
        for ((linux, host) in mounts) {
            val spec = "$host:$linux"
            args += "-b"
            args += spec
            bytes += spec.length + 4
        }
        if (bytes > ARGV_WARN_BYTES) {
            Log.w(TAG, "bind-mount argv is $bytes bytes (> $ARGV_WARN_BYTES) across ${mounts.size} mounts")
        }
        return args
    }

    internal fun ensureDir(dir: File): Boolean {
        if (dir.isDirectory) return true
        dir.mkdirs()
        return dir.isDirectory
    }

    private fun externalMountsSnapshot(): List<Pair<String, String>> =
        PRootKernel.mountedFoldersStore?.entries?.value.orEmpty().mapNotNull { entry ->
            val host = entry.resolvedHostPath ?: return@mapNotNull null
            "/var/minis/mounts/${entry.name}" to host
        }
}
