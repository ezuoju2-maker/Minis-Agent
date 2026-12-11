package com.openminis.app.tools

object CommandRiskPolicy {

    enum class Level { SAFE, WARN, BLOCK }

    data class Assessment(
        val level: Level,
        val reasons: List<String>,
        val guidance: String? = null,
        /**
         * Stable id of the rule that fired: `fork_bomb`, `protected_redirect`,
         * `warn:git_reset_hard`, … Logs and tests match on it instead of on prose, so a
         * wording change never hides a behaviour change.
         */
        val rule: String = "none",
    ) {
        val blocked: Boolean get() = level == Level.BLOCK
    }

    private val PROTECTED_ROOTS = setOf(
        "/", "/*", "~", "~/", "/*/", "/var", "/var/minis", "/var/minis/",
        "/var/minis/workspace", "/var/minis/workspace/", "/var/minis/shared",
        "/var/minis/attachments", "/var/minis/memory", "/var/minis/mounts",
        "/root", "/root/", "/home", "/home/", "/etc", "/etc/", "/usr", "/usr/",
        "/lib", "/lib/", "/lib64", "/bin", "/bin/", "/sbin", "/sbin/",
        "/opt", "/opt/", "/system", "/system/", "/data", "/data/", "/sdcard", "/storage",
    )

    /**
     * System trees are protected recursively: `rm -rf /usr/bin` is exactly as fatal as
     * `rm -rf /usr`. Exact-root matching alone left every subdirectory of the environment
     * unguarded. Working areas (/root/…, /var/minis/workspace/…, /tmp/…) stay deletable.
     */
    private val SYSTEM_TREE_PREFIXES = listOf(
        "/usr/", "/etc/", "/bin/", "/sbin/", "/lib/", "/lib64/", "/opt/",
        "/system/", "/vendor/", "/data/", "/sdcard/", "/storage/",
        "/proc/", "/sys/", "/dev/", "/boot/", "/home/",
        "/var/lib/", "/var/log/", "/var/run/",
    )

    /** App state under /var/minis that a recursive delete must never reach, subpaths included. */
    private val STATE_TREE_ROOTS = listOf(
        "/var/minis/memory", "/var/minis/attachments", "/var/minis/mounts",
        "/var/minis/shared", "/var/minis/skills",
    )

    private fun isProtectedTree(path: String): Boolean {
        val p = path.removeSuffix("/").ifEmpty { "/" }
        if (p in PROTECTED_ROOTS) return true
        if (SYSTEM_TREE_PREFIXES.any { p.startsWith(it) || p == it.removeSuffix("/") }) return true
        return STATE_TREE_ROOTS.any { p == it || p.startsWith("$it/") }
    }

    private const val FORK_BOMB = ":(){ :|:& };:"
    private val CHAIN_TO_SHELL = Regex("""(curl|wget)\s[^|;&]*\|\s*(sudo\s+)?(sh|bash|zsh|dash)\b""")
    // The same "download and run" move dressed up: pipe into an interpreter instead of a shell.
    private val CHAIN_TO_INTERPRETER = Regex("""(curl|wget)\s[^|;&]*\|\s*(sudo\s+)?(python3?|perl|ruby|node|php)\b""")
    private val BASE64_TO_SHELL = Regex("""base64\s+(?:-d|--decode|-D)[^|;&]*\|\s*(sudo\s+)?(sh|bash|zsh|dash|python3?)\b""")
    private val PROCESS_SUBST_EXEC = Regex("""(?:^|[\s;&|])(?:sh|bash|zsh|dash)\s+<\(\s*(?:curl|wget)""")
    private val DECODE_PIPE_TO_SHELL = Regex("""(?:xxd|openssl\s+enc\s+-d)[^|;&]*\|\s*(sudo\s+)?(sh|bash|zsh|dash)\b""")
    private val RESET_HARD = Regex("""\bgit\s+(?:-[-\w]+\s+)*reset\s+--hard\b""")
    private val GIT_CLEAN = Regex("""\bgit\s+clean\s+-[a-zA-Z]*[fx][a-zA-Z]*\b""")
    private val DRY_RUN_FLAG = Regex("""(?:^|\s)(?:-[a-zA-Z]*n[a-zA-Z]*|--dry-run)\b""")
    private val CHMOD_777 = Regex("""\bchmod\s+(?:-R\s+)?(?:0?777|a\+rwx)\s+/""")
    private val BROAD_KILL = Regex("""\b(?:kill|pkill)\s+-9\s+(?:-1|1|all)\b""")
    private val DD_DEVICE_TARGET = Regex("""\bdd\b[^\n]*\bof=(\S+)""")

    /** `/dev/null` is a sink, not a device: `dd ... of=/dev/null` is the usual speed test. */
    private val HARMLESS_DEVICE_SINKS = setOf(
        "/dev/null", "/dev/zero", "/dev/full", "/dev/stdout", "/dev/stderr", "/dev/tty",
    )
    private val MKFS = Regex("""\bmkfs(\.\w+)?\b""")
    private val FIND_DELETE_ROOT = Regex("""\bfind\s+/\s[^\n]*-delete\b""")
    // `find /etc -type f -delete` never touched the root-specific rules above. Match any find
    // whose search path is a protected tree and whose action destroys files.
    private val FIND_DESTRUCTIVE = Regex("""\bfind\s+(\S+)[^\n]*(?:-delete\b|-exec\s+(?:rm|shred|truncate|dd)\b|-ok\s+rm\b|\|\s*xargs\s+(?:sudo\s+)?rm\b)""")
    // Inline interpreter code that writes. Text regexes cannot see through python/node, so at
    // least surface it as a confirmation instead of silently treating it as a read.
    private val INTERPRETER_INLINE = Regex("""\b(?:python3?|perl|ruby|node|php)\s+(?:-c|-e|-r)\b""")
    private val INTERPRETER_WRITE = Regex("""open\s*\([^)]*['"](?:w|wb|a|ab|r\+)['"]|writeFileSync|appendFileSync|fs\.rm|shutil\.rmtree|os\.remove|unlinkSync|File\.write|IO\.write|rename\(|\.delete""")
    private val FIND_DESTRUCT_ROOT = Regex("""\bfind\s+/\s[^\n]*(?:-delete|-exec\s+(?:rm|shred|truncate|dd)|-ok\s+rm|\|\s*xargs\s+(?:sudo\s+)?rm)""")
    private val REDIRECT_TARGET = Regex(""">>?\s*([^\s;&|]+)""")
    private val WIPE_ALL = setOf("*", "./*", ".", "./")
    private val COMMAND_SUBSTITUTION = Regex("""\$\(|`[^`]+`""")
    private val EVAL_OR_EXEC = Regex("""(?:^|[\s;&|])(?:eval|exec)\s+""")

    /**
     * Files a normal agent workflow has to be able to write: package mirrors, resolver state,
     * certificates, shell profile. Writing these is how the sandbox repairs itself
     * (`minis-sandbox mirror cn`, `minis-dns`, pip index fallback); blocking them turned every
     * network fix into an approval prompt. Everything else under /etc stays protected.
     */
    private val WRITABLE_ETC_PREFIXES = listOf(
        "/etc/apt/", "/etc/pip.conf", "/etc/npmrc", "/etc/hosts", "/etc/resolv.conf",
        "/etc/nsswitch.conf", "/etc/gai.conf", "/etc/environment", "/etc/profile",
        "/etc/profile.d/", "/etc/bash.bashrc", "/etc/timezone", "/etc/localtime",
        "/etc/ssl/certs/", "/etc/ca-certificates/", "/etc/minis/",
    )

    fun assess(command: String, cwd: String = "/root"): Assessment {
        val raw = stripComments(command.replace("\r\n", "\n"))
        val compact = raw.trim()
        if (compact.isEmpty()) return Assessment(Level.SAFE, emptyList())

        if (compact.replace(Regex("\\s+"), "").contains(FORK_BOMB.replace(" ", ""))) {
            return Assessment(
                Level.BLOCK,
                listOf("fork bomb"),
                "This command recursively spawns processes and would freeze the sandbox. " +
                    "It cannot accomplish any task; rewrite the work as ordinary commands.",
                rule = "fork_bomb",
            )
        }
        if (MKFS.containsMatchIn(compact)) {
            return Assessment(
                Level.BLOCK,
                listOf("mkfs formats a filesystem"),
                "Formatting is never part of a task inside this sandbox and would destroy the Linux " +
                    "environment. If you need a blank disk image, create a file and use it as a loopback image instead.",
                rule = "mkfs",
            )
        }
        val deviceWrite = blockDeviceWrite(compact)
        if (deviceWrite != null) {
            return Assessment(
                Level.BLOCK,
                listOf("dd writing to a block device: $deviceWrite"),
                "`dd of=/dev/...` overwrites a device. Inside this sandbox there are no devices to write; " +
                    "write to a regular file under /var/minis/workspace instead.",
                rule = "dd_device",
            )
        }
        if (FIND_DELETE_ROOT.containsMatchIn(compact)) {
            return Assessment(
                Level.BLOCK,
                listOf("find / -delete"),
                "Deleting from `/` recursively destroys the system tree. Target a specific directory " +
                    "under /var/minis/workspace.",
                rule = "find_delete_root",
            )
        }

        for (match in FIND_DESTRUCTIVE.findAll(compact)) {
            val searchPath = match.groupValues[1].trim().trim('\'', '"')
            if (searchPath.startsWith("/") && isProtectedTree(searchPath)) {
                return Assessment(
                    Level.BLOCK,
                    listOf("find on a protected tree with a destructive action"),
                    "`$searchPath` is part of the system or app state; deleting matches rewrites it. " +
                        "Run the same find under /var/minis/workspace, list the matches first, then delete.",
                    rule = "find_protected_tree",
                )
            }
        }

        if (FIND_DESTRUCT_ROOT.containsMatchIn(compact)) {
            return Assessment(
                Level.BLOCK,
                listOf("find / with a destructive action"),
                "Running find from `/` together with -delete/-exec rm rewrites or destroys the system tree. " +
                    "Target a specific directory under /var/minis/workspace and list the matches first.",
                rule = "find_destruct_root",
            )
        }
        if (CHAIN_TO_INTERPRETER.containsMatchIn(compact)) {
            return Assessment(
                Level.BLOCK,
                listOf("pipes a downloaded script into an interpreter"),
                "Running whatever a URL returns inside python/node is the same move as `| sh`, just harder to spot. " +
                    "Download the file, read it, then run it explicitly.",
                rule = "curl_pipe_interpreter",
            )
        }
        if (BASE64_TO_SHELL.containsMatchIn(compact) || DECODE_PIPE_TO_SHELL.containsMatchIn(compact)) {
            return Assessment(
                Level.BLOCK,
                listOf("decodes a blob and pipes it into a shell"),
                "Encoded payloads piped into a shell hide what is about to run. Write the decoded content " +
                    "to a file, inspect it, then run it if it is what you expect.",
                rule = "decode_pipe_shell",
            )
        }
        if (PROCESS_SUBST_EXEC.containsMatchIn(compact)) {
            return Assessment(
                Level.BLOCK,
                listOf("runs a shell with a downloaded process substitution"),
                "`sh <(curl ...)` executes a remote script without ever writing it to disk. Download it, " +
                    "read it, then run the file.",
                rule = "proc_subst_exec",
            )
        }
        protectedRedirect(compact)?.let { target ->
            return Assessment(
                Level.BLOCK,
                listOf("redirects output into a protected path: $target"),
                "Writing over the system tree breaks the environment. /etc/apt, /etc/pip.conf, " +
                    "/etc/hosts, /etc/resolv.conf, /etc/nsswitch.conf, /etc/profile.d, /etc/ssl/certs " +
                    "and /etc/minis are writable; everything else under /etc, /usr, /bin and " +
                    "/var/minis state files is not. Write into /var/minis/workspace for everything else.",
                rule = "protected_redirect",
            )
        }
        val escape = escapeInfo(compact, cwd)
        if (escape != null && escape.blocked) {
            return Assessment(
                Level.BLOCK,
                listOf("recursive delete leaves the sandbox: ${escape.resolved}"),
                "Climbing that far up leaves the workspace and removes parts of the sandbox itself. " +
                    "Delete specific paths inside /var/minis/workspace instead.",
                rule = "rm_escape",
            )
        }

        val rmHit = rmAgainstProtectedRoot(compact)
        if (rmHit != null) {
            return Assessment(
                Level.BLOCK,
                listOf("rm -rf $rmHit"),
                "`$rmHit` is part of the environment (or the user's whole workspace) and removing it " +
                    "breaks the session with no way back. Delete specific paths inside it instead, " +
                    "e.g. `rm -rf /var/minis/workspace/build`.",
                rule = "rm_protected_root",
            )
        }

        val warnings = ArrayList<String>()
        val codes = ArrayList<String>()
        fun warn(code: String, text: String) {
            codes.add(code)
            warnings.add(text)
        }
        if (CHAIN_TO_SHELL.containsMatchIn(compact)) {
            warn("curl_pipe_shell", "pipes a downloaded script straight into a shell")
        }
        // Command substitution is how ordinary shell scripting works — `$(pwd)`, `$(git rev-parse
        // HEAD)`, `$(date +%F)`. Asking about every one of those stopped long autonomous runs for
        // no safety gain; only substitution that hides a download or a destructive verb still
        // needs a decision.
        // A search term like `grep -rn kill ./src` or a filename like
        // `build-kill-list.txt` used to match the whole-command verb regex and
        // cost the user a confirmation. Only a risky verb in command position
        // inside the substitution / eval body is a reason to ask.
        val dynamicRisk = CommandIntent.dynamicRiskyVerb(compact)
        if (COMMAND_SUBSTITUTION.containsMatchIn(compact) && dynamicRisk) {
            warn("substitution_risky", "runs a download or destructive verb inside command substitution")
        }
        if (EVAL_OR_EXEC.containsMatchIn(compact) && dynamicRisk) {
            warn("eval_risky", "eval/exec wraps a download or destructive verb")
        }
        // A multi-line script is not itself a risk: every destructive or obfuscated shape
        // below is matched per line by the rules above, so asking the user to approve every
        // heredoc only stopped long autonomous work without making anything safer.
        if (RESET_HARD.containsMatchIn(compact)) warn("git_reset_hard", "git reset --hard discards uncommitted work")
        // A dry run deletes nothing (`git clean -ndx` is how you look before you leap), so it
        // must not cost the user a tap. Only flags that actually clean count as a warning.
        if (gitCleanDestructive(compact)) warn("git_clean_force", "git clean -fdx deletes untracked files")
        if (CHMOD_777.containsMatchIn(compact)) warn("chmod_777_root", "chmod 777 on a root path")
        if (INTERPRETER_INLINE.containsMatchIn(compact) && INTERPRETER_WRITE.containsMatchIn(compact)) {
            warn("interpreter_inline_write", "inline interpreter code writes files, which bypasses the shell-level write guard")
        }
        if (BROAD_KILL.containsMatchIn(compact)) warn("kill_all", "kills every process in the sandbox")
        if (escape != null && escape.warn) warn("rm_one_level_up", "recursive delete one level above the working directory")
        if (wipeAll(compact)) warn("rm_wipe_all", "deletes every entry in the current directory; target a specific path")
        if (warnings.isEmpty()) return Assessment(Level.SAFE, emptyList())

        return Assessment(
            Level.WARN,
            warnings,
            "This ran, but note: ${warnings.joinToString("; ")}. Prefer reversible steps " +
                "(commit or copy before resetting, fetch a file then inspect it before executing).",
            rule = "warn:" + codes.joinToString(","),
        )
    }

    /**
     * Full-line comments are stripped before analysis. A commented-out `# rm -rf /` in a
     * script nobody will run is not a reason to stop the agent; the line that executes is.
     * Only whole lines are dropped — a trailing ` #` stays, because it may sit inside quotes.
     */
    internal fun stripComments(command: String): String =
        command.lineSequence().filterNot { it.trimStart().startsWith("#") }.joinToString("\n")

    /** Device a `dd` writes to, or null when it writes to a regular file or a harmless sink. */
    internal fun blockDeviceWrite(command: String): String? {
        for (m in DD_DEVICE_TARGET.findAll(command)) {
            val target = m.groupValues[1].trim('\'', '"')
            if (!target.startsWith("/dev/")) continue
            if (target in HARMLESS_DEVICE_SINKS) continue
            return target
        }
        return null
    }

    /** True only when a `git clean` actually deletes: `-n` / `--dry-run` is a preview. */
    internal fun gitCleanDestructive(command: String): Boolean {
        for (segment in command.split(Regex("[;&|\\n]+"))) {
            if (!GIT_CLEAN.containsMatchIn(segment)) continue
            // `git clean -f -n` and `git clean --dry-run -fdx` are still previews.
            if (DRY_RUN_FLAG.containsMatchIn(segment)) continue
            return true
        }
        return false
    }

    private val ALLOWED_WRITE_ROOTS = listOf(
        "/var/minis/workspace", "/var/minis/sessions", "/var/minis/uploads",
        "/var/minis/outputs", "/tmp", "/var/tmp", "/root", "/dev/shm",
    )

    private val PROTECTED_REDIRECT_PREFIXES = listOf(
        "/etc/", "/proc/", "/sys/", "/system/", "/bin/", "/sbin/", "/usr/", "/lib/",
        "/lib64/", "/data/", "/var/minis/memory", "/var/minis/attachments",
        "/var/minis/mounts", "/var/minis/shared",
    )

    private val SAFE_DEVICE_SINKS = setOf("/dev/null", "/dev/stdout", "/dev/stderr", "/dev/tty")

    /** A redirect target that must not be written. Null when every target is acceptable. */
    internal fun protectedRedirect(command: String): String? {
        for (match in REDIRECT_TARGET.findAll(command)) {
            val raw = match.groupValues[1].trim().trim('\'', '"')
            if (raw.isEmpty() || raw.startsWith("&")) continue
            val target = lexicalResolve("/root", raw)
            if (target in SAFE_DEVICE_SINKS) continue
            if (target == "/root" || target.startsWith("/root/")) continue
            if (WRITABLE_ETC_PREFIXES.any { target == it.removeSuffix("/") || target.startsWith(it) }) continue
            if (PROTECTED_REDIRECT_PREFIXES.any { target.startsWith(it) || target == it.removeSuffix("/") }) {
                return raw
            }
        }
        return null
    }

    internal data class Escape(val depth: Int, val resolved: String, val blocked: Boolean, val warn: Boolean)

    /**
     * How far a `rm -rf ../..` climbs, and — the part that matters — where it lands. Two levels
     * up from a project directory is usually still inside the workspace; two levels up from
     * `/root` is `/`. Only the landed path decides.
     */
    internal fun escapeInfo(command: String, cwd: String = "/root"): Escape? {
        var depth: Int? = null
        var target: String? = null
        for (segment in command.split(Regex("[;&|\\n]+"))) {
            val tokens = tokenize(segment)
            val rmIdx = tokens.indexOfFirst { it == "rm" || it.endsWith("/rm") }
            if (rmIdx < 0) continue
            var recursive = false
            var force = false
            val targets = ArrayList<String>()
            for (t in tokens.drop(rmIdx + 1)) {
                when {
                    t == "--recursive" -> recursive = true
                    t == "--force" -> force = true
                    t.startsWith("--") -> Unit
                    t.startsWith("-") && t.length > 1 -> {
                        if (t.contains('r') || t.contains('R')) recursive = true
                        if (t.contains('f')) force = true
                    }
                    else -> targets.add(t)
                }
            }
            if (!recursive || !force) continue
            for (t in targets) {
                val norm = t.trim().trim('\'', '"')
                if (!norm.startsWith("..")) continue
                var d = 0
                for (part in norm.split('/')) {
                    if (part == "..") d++ else break
                }
                if (d > 0 && (depth == null || d > depth!!)) {
                    depth = d
                    target = norm
                }
            }
        }
        val d = depth ?: return null
        val resolved = lexicalResolve(cwd, target.orEmpty())
        val inside = ALLOWED_WRITE_ROOTS.any { resolved == it || resolved.startsWith("$it/") }
        val blocked = !inside || resolved == "/" || resolved in PROTECTED_ROOTS
        return Escape(depth = d, resolved = resolved, blocked = blocked && d >= 2, warn = d == 1 && !inside)
    }

    private fun lexicalResolve(cwd: String, path: String): String {
        val base = if (path.startsWith("/")) "" else cwd.trimEnd('/')
        val out = ArrayList<String>()
        for (seg in (base + "/" + path).split('/')) {
            when (seg) {
                "", "." -> Unit
                ".." -> if (out.isNotEmpty()) out.removeAt(out.size - 1)
                else -> out.add(seg)
            }
        }
        return "/" + out.joinToString("/")
    }

    internal fun rmAgainstProtectedRoot(command: String): String? {        var rootCwd = false
        for (segment in command.split(Regex("[;&|\\n]+"))) {
            val tokens = tokenize(segment)
            val cdIdx = tokens.indexOfFirst { it == "cd" }
            if (cdIdx >= 0) {
                val dest = tokens.getOrNull(cdIdx + 1)?.trim('\'', '"')
                rootCwd = dest == "/" || dest == "~" || dest == "\$HOME"
            }
            val rmIdx = tokens.indexOfFirst { it == "rm" || it.endsWith("/rm") }
            if (rmIdx < 0) continue
            var recursive = false
            var force = false
            val targets = ArrayList<String>()
            for (t in tokens.drop(rmIdx + 1)) {
                when {
                    t == "--recursive" -> recursive = true
                    t == "--force" -> force = true
                    t.startsWith("--") -> Unit
                    t.startsWith("-") && t.length > 1 -> {
                        if (t.contains('r') || t.contains('R')) recursive = true
                        if (t.contains('f')) force = true
                    }
                    else -> targets.add(t)
                }
            }
            if (!recursive || !force) continue
            for (t in targets) {
                val norm = normalizeTarget(t)
                if (norm in PROTECTED_ROOTS || norm.removeSuffix("/") in PROTECTED_ROOTS) return t
                if (rootCwd && !norm.startsWith("/") && "/$norm" in PROTECTED_ROOTS) return t
                // Resolve `..` lexically and protect system/state trees recursively, so
                // `rm -rf /usr/bin` and `rm -rf /var/minis/workspace/../memory` are caught too.
                val resolved = when {
                    norm.startsWith("/") -> lexicalResolve("/", norm)
                    rootCwd -> lexicalResolve("/", norm)
                    else -> null
                }
                if (resolved != null && isProtectedTree(resolved)) return t
            }
        }
        return null
    }

    internal fun relativeEscapeDepth(command: String): Int? {
        for (segment in command.split(Regex("[;&|\\n]+"))) {
            val tokens = tokenize(segment)
            val rmIdx = tokens.indexOfFirst { it == "rm" || it.endsWith("/rm") }
            if (rmIdx < 0) continue
            var recursive = false
            var force = false
            val targets = ArrayList<String>()
            for (t in tokens.drop(rmIdx + 1)) {
                when {
                    t == "--recursive" -> recursive = true
                    t == "--force" -> force = true
                    t.startsWith("--") -> Unit
                    t.startsWith("-") && t.length > 1 -> {
                        if (t.contains('r') || t.contains('R')) recursive = true
                        if (t.contains('f')) force = true
                    }
                    else -> targets.add(t)
                }
            }
            if (!recursive || !force) continue
            for (t in targets) {
                val norm = t.trim().trim('\'', '"')
                if (!norm.startsWith("..")) continue
                var depth = 0
                for (part in norm.split('/')) {
                    if (part == "..") depth++ else break
                }
                if (depth > 0) return depth
            }
        }
        return null
    }

    internal fun wipeAll(command: String): Boolean {
        for (segment in command.split(Regex("[;&|\\n]+"))) {
            val tokens = tokenize(segment)
            val rmIdx = tokens.indexOfFirst { it == "rm" || it.endsWith("/rm") }
            if (rmIdx < 0) continue
            var recursive = false
            var force = false
            val targets = ArrayList<String>()
            for (t in tokens.drop(rmIdx + 1)) {
                when {
                    t == "--recursive" -> recursive = true
                    t == "--force" -> force = true
                    t.startsWith("--") -> Unit
                    t.startsWith("-") && t.length > 1 -> {
                        if (t.contains('r') || t.contains('R')) recursive = true
                        if (t.contains('f')) force = true
                    }
                    else -> targets.add(t)
                }
            }
            if (!recursive) continue
            for (t in targets) {
                if (t.trim().trim('\'', '"') in WIPE_ALL) return true
            }
        }
        return false
    }

    private fun normalizeTarget(t: String): String {
        var s = t.trim().trim('\'', '"')
        if (s == "\$HOME" || s == "\${HOME}") s = "~"
        while (s.length > 1 && s.endsWith("/")) s = s.dropLast(1)
        return s
    }

    internal fun tokenize(segment: String): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var quote: Char? = null
        var i = 0
        while (i < segment.length) {
            val c = segment[i]
            when {
                quote != null -> {
                    if (c == quote) quote = null else cur.append(c)
                }
                c == '\'' || c == '"' -> quote = c
                c == ' ' || c == '\t' -> {
                    if (cur.isNotEmpty()) { out.add(cur.toString()); cur.setLength(0) }
                }
                else -> cur.append(c)
            }
            i++
        }
        if (cur.isNotEmpty()) out.add(cur.toString())
        return out
    }
}
