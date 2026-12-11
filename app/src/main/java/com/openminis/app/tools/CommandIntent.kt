package com.openminis.app.tools

/**
 * The real execution surface of a shell command.
 *
 * A whole-command regex is a blunt instrument: `grep -rn "rm" ./src`,
 * `cat mv.txt` and `which rm` all contain a write verb as *data*, and a
 * read-only session used to refuse them. The same mistake made
 * `echo $(grep -rn kill ./src)` look like a destructive substitution.
 *
 * This object tokenises with quote awareness, strips harmless wrappers,
 * normalises git/interpreter subcommands and only then classifies. Every
 * decision carries a stable rule id so the NDJSON line explains itself
 * instead of leaving a reviewer to grep the event stream.
 *
 * Pure JVM: no Android, no org.json, no regex on untrusted input.
 */
object CommandIntent {

    const val TAG = "command-intent"
    const val POLICY_VERSION = "board04-2"

    data class Intent(
        val command: String,
        val segments: List<String>,
        val argv0: String,
        val write: Boolean,
        val writeReason: String,
        val strippedWrappers: List<String>,
        val confidence: Int,
        val dynamicRiskyVerb: Boolean,
    )

    private val SAFE_WRAPPERS = setOf("timeout", "nice", "stdbuf", "nohup", "env", "command", "builtin")
    private val SENSITIVE_ENV = setOf("LD_PRELOAD", "PATH", "BASH_ENV", "LD_LIBRARY_PATH", "IFS")

    private val WRITE_ARGV0 = setOf(
        "rm", "rmdir", "mv", "cp", "mkdir", "touch", "truncate", "chmod", "chown",
        "ln", "dd", "install", "tee", "mkfifo", "mknod", "shred", "unlink", "rename",
    )
    private val GIT_WRITE = setOf(
        "checkout", "reset", "clean", "apply", "merge", "rebase", "stash", "commit",
        "clone", "init", "pull", "fetch", "restore", "submodule", "push", "add",
        "cherry-pick", "revert", "switch", "worktree", "tag",
    )
    private val PKG_WRITE = setOf("install", "add", "remove", "uninstall", "update", "upgrade", "purge", "download")
    private val PKG_MANAGERS = setOf(
        "apt", "apt-get", "apk", "yum", "dnf", "pip", "pip3", "pipx",
        "npm", "pnpm", "yarn", "gem", "composer", "cargo", "go",
    )
    private val RISKY_VERBS = setOf(
        "curl", "wget", "nc", "ssh", "scp", "rm", "dd", "mkfs", "shred",
        "chmod", "chown", "kill", "pkill",
    )
    private val SINKS = setOf(
        "/dev/null", "/dev/stdout", "/dev/stderr", "/dev/tty", "/dev/full",
        "/dev/zero", "/dev/fd/1", "/dev/fd/2",
    )
    private val INTERPRETERS = setOf("python", "python3", "node", "ruby", "perl", "php")
    private val INLINE_WRITE_SIGNS = listOf(
        "'w'", "\"w\"", "'wb'", "\"wb\"", "'a'", "\"a\"", "'r+'", "\"r+\"",
        "writeFileSync", "appendFileSync", "fs.rm", "shutil.rmtree", "os.remove",
        "unlinkSync", "File.write", "IO.write", "rename(", ".write(",
    )

    fun stripComments(command: String): String =
        command.replace("\r\n", "\n").lineSequence()
            .filterNot { it.trimStart().startsWith("#") }.joinToString("\n")

    private fun flush(cur: StringBuilder, out: MutableList<String>) {
        val s = cur.toString().trim()
        if (s.isNotEmpty()) out.add(s)
        cur.setLength(0)
    }

    /** Quote-aware split on ; | || && & newline. `&>` stays inside its segment. */
    fun splitSegments(command: String): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var quote: Char? = null
        var i = 0
        while (i < command.length) {
            val c = command[i]
            when {
                quote != null -> {
                    if (c == quote) quote = null
                    cur.append(c)
                }
                c == '\'' || c == '"' -> { quote = c; cur.append(c) }
                c == '\n' || c == ';' -> flush(cur, out)
                c == '|' -> {
                    flush(cur, out)
                    if (i + 1 < command.length && command[i + 1] == '|') i++
                }
                c == '&' -> {
                    if (i + 1 < command.length && command[i + 1] == '>') {
                        cur.append(c)
                    } else {
                        flush(cur, out)
                        if (i + 1 < command.length && command[i + 1] == '&') i++
                    }
                }
                else -> cur.append(c)
            }
            i++
        }
        flush(cur, out)
        return out
    }

    /** Quote-aware tokens; quotes are removed but their content is kept. */
    fun tokenize(segment: String): List<String> {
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

    private fun isDuration(t: String): Boolean =
        t.isNotEmpty() && t[0].isDigit() && t.all { it.isDigit() || it in "smhd." }

    /** Returns (remaining argv, stripped wrapper names, sensitive env present). */
    fun stripWrappers(argv: List<String>): Triple<List<String>, List<String>, Boolean> {
        val stripped = ArrayList<String>()
        var sensitive = false
        var i = 0
        while (i < argv.size) {
            val head = argv[i].substringAfterLast('/')
            if (head !in SAFE_WRAPPERS) break
            if (head == "env") {
                var j = i + 1
                var bad = false
                while (j < argv.size && '=' in argv[j]) {
                    val key = argv[j].substringBefore('=')
                    if (key in SENSITIVE_ENV || key.startsWith("LD_")) bad = true
                    j++
                }
                if (bad) {
                    sensitive = true
                    stripped.add("sensitive:env")
                    break
                }
                stripped.add(head)
                i = j
                continue
            }
            stripped.add(head)
            i++
            when (head) {
                "timeout" -> if (i < argv.size && isDuration(argv[i])) i++
                "nice" -> {
                    if (i < argv.size && argv[i] == "-n") i++
                    if (i < argv.size && isDuration(argv[i])) i++
                }
                "stdbuf" -> if (i < argv.size && argv[i].startsWith("-")) i++
            }
        }
        return Triple(argv.drop(i), stripped, sensitive)
    }

    /** `git -C repo status` and `git --no-pager log` both resolve to a plain subcommand. */
    fun gitSubcommand(argv: List<String>): String? {
        if (argv.isEmpty() || argv[0].substringAfterLast('/') != "git") return null
        var i = 1
        while (i < argv.size) {
            val t = argv[i]
            when {
                t == "-C" || t == "--git-dir" || t == "--work-tree" || t == "-c" -> i += 2
                t.startsWith("-C") && t.length > 2 -> i++
                t.startsWith("-c") && t.length > 2 -> i++
                t.startsWith("-") -> i++
                else -> return t.lowercase()
            }
        }
        return null
    }

    /** First real redirect target, or null when the redirect is a sink / fd copy. */
    fun redirectTarget(segment: String): String? {
        var quote: Char? = null
        var i = 0
        while (i < segment.length) {
            val c = segment[i]
            if (quote != null) { if (c == quote) quote = null; i++; continue }
            if (c == '\'' || c == '"') { quote = c; i++; continue }
            if (c == '>') {
                val prev = if (i > 0) segment[i - 1] else ' '
                val next = if (i + 1 < segment.length) segment[i + 1] else ' '
                if (prev == '>' || prev in "-=<>" || next == '=' || next.isDigit()) { i++; continue }
                var j = i + 1
                if (j < segment.length && segment[j] == '>') j++
                while (j < segment.length && (segment[j] == ' ' || segment[j] == '\t' || segment[j] == '|')) j++
                if (j >= segment.length || segment[j] == '&') return null
                val sb = StringBuilder()
                var q: Char? = null
                while (j < segment.length) {
                    val d = segment[j]
                    if (q != null) { if (d == q) q = null else sb.append(d); j++; continue }
                    if (d == '\'' || d == '"') { q = d; j++; continue }
                    if (d == ' ' || d == '\t' || d == ';' || d == '&' || d == '|') break
                    sb.append(d); j++
                }
                return sb.toString().ifEmpty { null }
            }
            i++
        }
        return null
    }

    private fun isSink(target: String): Boolean = target in SINKS

    private fun hasOutputFile(argv: List<String>): Boolean {
        for (i in argv.indices) {
            val t = argv[i]
            when {
                t == "-o" || t == "--output" || t == "-O" || t == "--output-document" -> {
                    val v = argv.getOrNull(i + 1)
                    if (v != null && v != "-" && !v.startsWith("-")) return true
                }
                t.startsWith("-o") && t.length > 2 && !t.startsWith("--") ->
                    if (t.substring(2) != "-") return true
                t.startsWith("-O") && t.length > 2 && !t.startsWith("--") ->
                    if (t.substring(2) != "-") return true
            }
        }
        return false
    }

    private fun hasTarWrite(argv: List<String>): Boolean = argv.drop(1).any { t ->
        t == "--extract" || t == "--create" || t == "-x" || t == "-c" ||
            (t.startsWith("-") && !t.startsWith("--") && ('x' in t || 'c' in t))
    }

    private fun hasInlineWrite(argv: List<String>): Boolean {
        val marker = argv.indexOfFirst { it == "-c" || it == "-e" || it == "-r" }
        if (marker < 0) return false
        val body = argv.drop(marker + 1).joinToString(" ")
        return INLINE_WRITE_SIGNS.any { body.contains(it) }
    }

    /** (writes, stable rule id, stripped wrappers, sensitive wrapper) for one segment. */
    private fun classifySegment(segment: String): Triple<Boolean, String, Triple<List<String>, List<String>, Boolean>> {
        val argv = tokenize(segment)
        val stripped = stripWrappers(argv)
        val rest = stripped.first
        val head = rest.firstOrNull()?.substringAfterLast('/')?.lowercase() ?: ""
        val target = redirectTarget(segment)
        if (target != null && !isSink(target)) {
            return Triple(true, "redirect:$target", stripped)
        }
        val gitSub: String? = if (head == "git") gitSubcommand(rest) else null
        val pkgSub: String = rest.drop(1).firstOrNull { !it.startsWith("-") }?.lowercase() ?: ""
        val reason: String? = when {
            head in WRITE_ARGV0 -> "argv0:$head"
            head == "sed" && argv.any {
                it == "-i" || it == "--in-place" ||
                    (it.startsWith("-") && !it.startsWith("--") && 'i' in it)
            } -> "sed-inplace"
            head == "find" && argv.any {
                it == "-delete" || it == "-exec" || it == "-execdir" || it == "-ok" ||
                    it.startsWith("-fprint")
            } -> "find-destructive"
            gitSub != null && gitSub in GIT_WRITE -> "git:$gitSub"
            head in PKG_MANAGERS && pkgSub in PKG_WRITE -> "package:$head:$pkgSub"
            (head == "curl" || head == "wget") && hasOutputFile(argv) -> "download-file:$head"
            (head == "unzip" || head == "7z") && argv.any { it == "-d" || it == "--directory" } ->
                "archive-extract:$head"
            head == "tar" && hasTarWrite(argv) -> "tar-write"
            head in INTERPRETERS && hasInlineWrite(argv) -> "inline-write:$head"
            else -> null
        }
        return Triple(reason != null, reason ?: "read:$head", stripped)
    }

    fun intentOf(command: String): Intent {
        val clean = stripComments(command)
        val segments = splitSegments(clean)
        var write = false
        var writeReason = "read"
        val wrappers = LinkedHashSet<String>()
        var sensitive = false
        for (segment in segments) {
            val (w, reason, stripped) = classifySegment(segment)
            wrappers.addAll(stripped.second)
            sensitive = sensitive || stripped.third
            if (w) { write = true; writeReason = reason; break }
        }
        val first = segments.firstOrNull()?.let { tokenize(it) } ?: emptyList()
        val argv0 = stripWrappers(first).first.firstOrNull()?.substringAfterLast('/') ?: "?"
        val confidence = when {
            sensitive -> 80
            write -> 100
            else -> 95
        }
        return Intent(
            command = clean,
            segments = segments,
            argv0 = argv0,
            write = write,
            writeReason = writeReason,
            strippedWrappers = wrappers.toList(),
            confidence = confidence,
            dynamicRiskyVerb = dynamicRiskyVerb(clean),
        )
    }

    fun isWriteCommand(command: String): Boolean = intentOf(command).write

    /** Extract `$( ... )` and backtick bodies; one level of nesting is enough here. */
    private fun substitutionBodies(text: String, out: MutableList<String>) {
        var i = 0
        while (i < text.length) {
            if (text[i] == '`' ) {
                val end = text.indexOf('`', i + 1)
                if (end > i) { out.add(text.substring(i + 1, end)); i = end + 1; continue }
            }
            if (text[i] == '$' && i + 1 < text.length && text[i + 1] == '(') {
                val sb = StringBuilder()
                var depth = 1
                var j = i + 2
                while (j < text.length && depth > 0) {
                    val c = text[j]
                    if (c == '(') depth++
                    else if (c == ')') { depth--; if (depth == 0) break }
                    sb.append(c)
                    j++
                }
                out.add(sb.toString())
                i = j + 1
                continue
            }
            i++
        }
    }

    private fun hasRiskyHead(chunk: String): Boolean {
        for (segment in splitSegments(chunk)) {
            val argv = tokenize(segment)
            val head = stripWrappers(argv).first.firstOrNull()?.substringAfterLast('/')?.lowercase()
                ?: continue
            if (head in RISKY_VERBS) return true
        }
        return false
    }

    /**
     * True only when a risky verb sits in *command position* inside a command
     * substitution or an eval/exec argument. A search term or a filename that
     * merely contains "kill" or "rm" is data, not an action.
     */
    fun dynamicRiskyVerb(command: String): Boolean {
        val chunks = ArrayList<String>()
        substitutionBodies(command, chunks)
        for (segment in splitSegments(command)) {
            val argv = tokenize(segment)
            val idx = argv.indexOfFirst { it == "eval" || it == "exec" }
            if (idx >= 0) chunks.add(argv.drop(idx + 1).joinToString(" "))
        }
        return chunks.any { hasRiskyHead(it) }
    }

    /** One NDJSON line. Never contains the raw command, only its shape and the rule id. */
    fun line(i: Intent): String = buildString(260) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"argv0\":\"").append(esc(i.argv0)).append('"')
        append(",\"write\":").append(i.write)
        append(",\"write_reason\":\"").append(esc(i.writeReason)).append('"')
        append(",\"segments\":").append(i.segments.size)
        append(",\"stripped_wrappers\":\"").append(esc(i.strippedWrappers.joinToString(","))).append('"')
        append(",\"confidence\":").append(i.confidence)
        append(",\"dynamic_risky_verb\":").append(i.dynamicRiskyVerb)
        append(",\"cmd_len\":").append(i.command.length)
        append('}')
    }

    private fun esc(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\t' -> sb.append("\\t")
            else -> if (ch < ' ') sb.append(' ') else sb.append(ch)
        }
        return sb.toString()
    }
}
