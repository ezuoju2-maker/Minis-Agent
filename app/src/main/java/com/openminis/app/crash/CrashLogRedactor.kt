package com.openminis.app.crash

/**
 * Crash files carry 200 lines of logcat, and logcat can carry paths, arguments,
 * page text and pasted credentials. Everything written to a crash file goes
 * through the shared [RULES] first — either [redact] (bounded) or
 * [redactUnbounded] (for callers that already cap the payload themselves).
 *
 * Board 19→20 finding: `ExitInfoCollector` wrote `exitinfo-*.log` into the very
 * same `filesDir/logs/` directory as `crash-*.log`, but its body (platform
 * `description`, tombstone summary and up to 256 kB of raw tombstone) bypassed
 * this redactor entirely. Both writers now share [RULES]; the exit-info path
 * uses [redactUnbounded] so its existing 256 kB cap is not silently replaced
 * by the 24 kB crash-file cap.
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

    // 400 was enough for a logcat line and too small for a verifier message:
    // ART puts the reason AFTER the full method signature, so
    // "Verifier rejected class ... failed to verify: <reason>" was cut exactly
    // where the diagnosis starts. The cap now fits one such line and still
    // bounds a pasted blob.
    private const val MAX_LINE = 2_000
    private const val MAX_TOTAL = 24_000

    /**
     * Apply the shared secret/credential substitutions without any size cap.
     * For callers that already bound their own input (e.g. `ExitInfoCollector`
     * caps a tombstone at 256 kB). Truncation is deliberately NOT done here:
     * a silent 24 kB cut would destroy the evidence this report exists to keep.
     */
    fun redactUnbounded(text: String): String {
        if (text.isEmpty()) return text
        var out = text
        for ((pattern, replacement) in RULES) out = pattern.replace(out, replacement)
        return out
    }

    fun redact(text: String): String {
        if (text.isEmpty()) return text
        var out = redactUnbounded(text)
        var truncated = false
        out = out.lineSequence().joinToString("\n") { line ->
            if (line.length > MAX_LINE) {
                truncated = true
                line.take(MAX_LINE) + "…"
            } else line
        }
        if (out.length > MAX_TOTAL) {
            out = out.take(MAX_TOTAL)
            truncated = true
        }
        return if (truncated) out + "\n…truncated" else out
    }
}
