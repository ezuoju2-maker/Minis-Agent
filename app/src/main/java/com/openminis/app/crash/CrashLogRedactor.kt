package com.openminis.app.crash

/**
 * Crash files carry 200 lines of logcat, and logcat can carry paths, arguments,
 * page text and pasted credentials. Everything written to a crash file goes
 * through [redact] first.
 *
 * This is the last line of defence, not the first: `ShellExecutor` logs a command
 * shape ("tool args=3 id=…") instead of the command itself.
 */
object CrashLogRedactor {

    private val RULES: List<Pair<Regex, String>> = listOf(
        Regex("""\bsk-ant-[A-Za-z0-9_-]{12,}""") to "<anthropic-key>",
        Regex("""\bsk-[A-Za-z0-9_-]{16,}""") to "<sk-key>",
        Regex("""\bgh[pousr]_[A-Za-z0-9]{20,}""") to "<github-token>",
        Regex("""\bgithub_pat_[A-Za-z0-9_]{20,}""") to "<github-pat>",
        Regex("""\b(?:AKIA|ASIA)[0-9A-Z]{16}""") to "<aws-key>",
        Regex("""\bAIza[0-9A-Za-z_-]{20,}""") to "<google-key>",
        Regex("""\bxox[abprs]-[A-Za-z0-9-]{8,}""") to "<slack-token>",
        Regex("""-----BEGIN [A-Z ]*PRIVATE KEY-----[\s\S]*?-----END [A-Z ]*PRIVATE KEY-----""") to "<private-key>",
        Regex("""(?i)\bBearer\s+[A-Za-z0-9._~+/-]{12,}=*""") to "Bearer <redacted>",
        Regex("""(?i)(api[_-]?key|token|secret|password|passwd)["']?\s*[=:]\s*["']?(?!<)[^\s"',;]{6,}""") to "$1=<redacted>",
        Regex("""(?i)\bexport\s+[A-Z0-9_]+\s*=\s*["']?(?!<)[^\s"']{6,}""") to "export <redacted>",
    )

    private const val MAX_LINE = 400
    private const val MAX_TOTAL = 24_000

    fun redact(text: String): String {
        if (text.isEmpty()) return text
        var out = text
        for ((pattern, replacement) in RULES) out = pattern.replace(out, replacement)
        out = out.lineSequence().joinToString("\n") { line ->
            if (line.length > MAX_LINE) line.take(MAX_LINE) + "…" else line
        }
        return if (out.length > MAX_TOTAL) out.take(MAX_TOTAL) + "\n…truncated" else out
    }
}
