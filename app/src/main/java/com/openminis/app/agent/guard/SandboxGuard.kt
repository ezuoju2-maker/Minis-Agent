package com.openminis.app.agent.guard

object SandboxGuard {

    data class Verdict(val blocked: Boolean, val reason: String = "") {
        val allowed: Boolean get() = !blocked
    }

    private val SYSTEM_ROOTS = listOf(
        "/etc", "/usr", "/bin", "/sbin", "/lib", "/lib64", "/opt", "/boot",
        "/system", "/vendor", "/data", "/proc", "/sys", "/dev", "/var/lib", "/var/log", "/var/run",
    )

    private val ABSOLUTE_PATH = Regex("""(?:^|\s|=|"|')(/(?:[^\s"'`;|&<>()]+))""")

    /**
     * Read-only mode used to refuse `grep -rn "rm" ./src`, `cat mv.txt`,
     * `which rm` and `cat a.txt 2>/dev/null` because a whole-command regex
     * matched a write verb as data. Classify the real execution surface
     * instead; see [com.openminis.app.tools.CommandIntent].
     */
    fun isWriteCommand(command: String): Boolean =
        com.openminis.app.tools.CommandIntent.isWriteCommand(command)

    fun assess(mode: SandboxMode, command: String): Verdict {
        val cmd = command.trim()
        if (cmd.isEmpty()) return Verdict(false)
        if (mode == SandboxMode.FULL) return Verdict(false)
        if (mode == SandboxMode.READ_ONLY && isWriteCommand(cmd)) {
            return Verdict(
                true,
                "Refused: the session sandbox mode is read-only, so commands that write (redirection, cp/mv/rm, " +
                    "package or git writes) are not run. Read the files and report back, or ask the user to switch " +
                    "the mode to workspace-write.",
            )
        }
        if (mode == SandboxMode.WORKSPACE_WRITE && isWriteCommand(cmd)) {
            for (match in ABSOLUTE_PATH.findAll(cmd)) {
                val path = "/" + match.groupValues[1]
                if (!isWorkspacePath(path) && isSystemPath(path)) {
                    return Verdict(
                        true,
                        "Refused: the session sandbox mode is workspace-write, and this command writes to the " +
                            "protected path $path. Write under /var/minis/workspace (or /tmp, /root) instead; " +
                            "system directories need full access, which the user can enable deliberately.",
                    )
                }
            }
        }
        return Verdict(false)
    }

    fun isWorkspacePath(path: String): Boolean {
        val p = PathAccessPolicy.normalize(path)
        return p == "/tmp" || p.startsWith("/tmp/") ||
            p == "/root" || p.startsWith("/root/") ||
            p == "/var/minis" || p.startsWith("/var/minis/")
    }

    fun isSystemPath(path: String): Boolean {
        val p = PathAccessPolicy.normalize(path).lowercase()
        return SYSTEM_ROOTS.any { p == it || p.startsWith("$it/") }
    }
}
