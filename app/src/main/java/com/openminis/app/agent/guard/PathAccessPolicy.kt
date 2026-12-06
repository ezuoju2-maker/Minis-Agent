package com.openminis.app.agent.guard

object PathAccessPolicy {

    enum class Zone(val label: String) {
        WORKSPACE("workspace"),
        SHARED("shared"),
        SKILLS("skills"),
        MEMORY("memory"),
        TEMP("temp"),
        HOME("home"),
        SYSTEM("system"),
        OTHER("other"),
    }

    data class Verdict(val zone: Zone, val blocked: Boolean, val reason: String = "") {
        val allowed: Boolean get() = !blocked
    }

    private val workspaceRoots = listOf("/var/minis/workspace", "/var/minis/uploads", "/var/minis/outputs")
    private val sharedRoots = listOf("/var/minis/shared")
    private val skillRoots = listOf("/var/minis/skills")
    private val memoryRoots = listOf("/var/minis/memory")

    private val systemRoots = listOf(
        "/proc", "/sys", "/dev", "/boot",
        "/system", "/vendor", "/data", "/odm", "/product",
        "/etc", "/bin", "/sbin", "/lib", "/lib64", "/usr/lib", "/usr/bin", "/usr/sbin",
        "/var/lib", "/var/run", "/var/log",
    )

    fun normalize(rawPath: String, rootfsHost: String? = null): String {
        var path = rawPath.trim()
        if (path.isEmpty()) return ""
        if (path.startsWith("file://")) path = path.removePrefix("file://")
        if (!rootfsHost.isNullOrEmpty() && path.startsWith(rootfsHost)) {
            path = path.removePrefix(rootfsHost)
        }
        if (path.startsWith("~")) path = "/root" + path.removePrefix("~")
        while (path.contains("//")) path = path.replace("//", "/")
        if (!path.startsWith("/")) path = "/$path"
        return resolveDotSegments(path)
    }

    /**
     * 纯词法消解 `.` 与 `..`：`/var/minis/workspace/../../etc/passwd` 必须归一成 `/etc/passwd`，
     * 否则按前缀判定的区域会把系统路径误认成 workspace。
     */
    private fun resolveDotSegments(path: String): String {
        if (!path.contains("/.")) return path
        val out = ArrayList<String>()
        for (seg in path.split('/')) {
            when (seg) {
                "", "." -> Unit
                ".." -> if (out.isNotEmpty()) out.removeAt(out.size - 1)
                else -> out.add(seg)
            }
        }
        return "/" + out.joinToString("/")
    }

    fun classify(guestPath: String): Zone {
        val p = normalize(guestPath)
        val lowered = p.lowercase()
        return when {
            matchesRoot(lowered, workspaceRoots) -> Zone.WORKSPACE
            matchesRoot(lowered, sharedRoots) -> Zone.SHARED
            matchesRoot(lowered, skillRoots) -> Zone.SKILLS
            matchesRoot(lowered, memoryRoots) -> Zone.MEMORY
            lowered == "/tmp" || lowered.startsWith("/tmp/") -> Zone.TEMP
            lowered == "/root" || lowered.startsWith("/root/") -> Zone.HOME
            matchesRoot(lowered, systemRoots) -> Zone.SYSTEM
            else -> Zone.OTHER
        }
    }

    /**
     * Sandbox mode -> writable zones. READ_ONLY refuses everything; WORKSPACE_WRITE only lets the
     * documented set through (/var/minis/..., /tmp, /root); FULL keeps the system-root protection.
     * The mode used to be enforced only for READ_ONLY, so workspace-write promised a boundary it
     * did not actually apply.
     */
    fun evaluate(
        rawPath: String,
        rootfsHost: String? = null,
        mode: SandboxMode = SandboxMode.FULL,
    ): Verdict {
        val guest = normalize(rawPath, rootfsHost)
        if (guest.isEmpty()) {
            return if (mode == SandboxMode.READ_ONLY) {
                Verdict(Zone.OTHER, blocked = true, reason = "Refused: the session sandbox mode is read-only.")
            } else {
                Verdict(Zone.OTHER, blocked = false)
            }
        }
        val zone = classify(guest)
        if (mode == SandboxMode.READ_ONLY) {
            return Verdict(
                zone = zone,
                blocked = true,
                reason = "Refused: the session sandbox mode is read-only, so no file can be created or edited. " +
                    "Report what you found; the user can switch to workspace-write to allow edits.",
            )
        }
        if (zone == Zone.SYSTEM) {
            return Verdict(
                zone = zone,
                blocked = true,
                reason = "Blocked by the file access guard: $guest is a protected system path inside the " +
                    "sandbox. Write into /var/minis/workspace, /var/minis/shared, /tmp or /root instead; " +
                    "system directories are changed through package managers, not by editing files.",
            )
        }
        if (mode == SandboxMode.WORKSPACE_WRITE && zone !in workspaceWriteZones) {
            return Verdict(
                zone = zone,
                blocked = true,
                reason = "Blocked by workspace-write mode: $guest is outside the writable roots " +
                    "(${writableRoots()}). Copy it into /var/minis/workspace and edit there, " +
                    "or ask the user to switch to full access.",
            )
        }
        return Verdict(zone, blocked = false)
    }

    private val workspaceWriteZones = setOf(
        Zone.WORKSPACE, Zone.SHARED, Zone.SKILLS, Zone.MEMORY, Zone.TEMP, Zone.HOME,
    )

    /**
     * Second line of defence: the guest path is normalised lexically, but a symlink inside an
     * allowed directory can still point outside it. Compare the *canonical* host path against
     * canonical allowed host roots; unknown/unresolvable targets fail closed.
     */
    fun escapesAllowedHostRoots(hostPath: String, allowedHostRoots: List<String>): Boolean {
        if (allowedHostRoots.isEmpty()) return true
        val canonical = runCatching { java.io.File(hostPath).canonicalPath }.getOrNull() ?: return true
        return allowedHostRoots.none { root ->
            val rootPath = runCatching { java.io.File(root).canonicalPath }.getOrNull() ?: return@none false
            canonical == rootPath || canonical.startsWith(rootPath.trimEnd('/') + "/")
        }
    }

    fun writableRoots(): String = (workspaceRoots + sharedRoots + skillRoots + memoryRoots + listOf("/tmp", "/root"))
        .joinToString(", ")

    private fun matchesRoot(lowered: String, roots: List<String>): Boolean =
        roots.any { lowered == it || lowered.startsWith("$it/") }
}
