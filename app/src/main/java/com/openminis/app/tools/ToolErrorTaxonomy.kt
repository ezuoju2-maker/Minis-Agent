package com.openminis.app.tools

/**
 * A tool failure is not one thing. "Retry" helps a reset connection and wastes
 * a turn on a missing required argument; a timeout on a write may have already
 * changed state. The loop detector sees a repeated call, the health rollup sees
 * a failure counter, but neither could say *what kind* of failure it was.
 *
 * This classifies a failure into a small machine-readable taxonomy, decides the
 * recovery, and gives the model one short hint. The hint is deliberately part
 * of the tool result: an agent that cannot tell a schema error from an outage
 * will otherwise spin on the same call.
 *
 * Pure JVM, no Android, no org.json.
 */
object ToolErrorTaxonomy {

    const val TAG = "tool-error"

    enum class Kind {
        ARGUMENT_CONTRACT, VALIDATION_BUSINESS, PERMISSION_DENIED, TRANSIENT,
        RATE_LIMITED, TIMEOUT, FORMAT, UNKNOWN,
    }

    enum class Recovery {
        SELF_CORRECT, BACKOFF_RETRY, ESCALATE, NO_RETRY, UNKNOWN_EXECUTION,
    }

    data class Verdict(
        val kind: Kind,
        val retryable: Boolean,
        val recovery: Recovery,
        val modelHint: String,
        val reason: String,
        /** Characters actually scanned. Bounded, never the whole 8 MB output. */
        val scanChars: Int = 0,
        /** True when the tail window was needed to see the real error. */
        val tailWindowUsed: Boolean = false,
    )

    private val RATE_LIMIT = Regex(
        """(?i)(\b429\b|rate.?limit|quota|too many requests|throttl)"""
    )
    /** Narrow on purpose: a bare "refused" also matches "connection refused", which is transient. */
    private val PERMISSION = Regex(
        """(?i)(permission denied|not permitted|not authorized|unauthori[sz]ed|forbidden|access denied|denied by|permission refused|access refused|blocked by the safety policy|无权限|权限拒绝|拒绝访问|未授权)"""
    )
    private val TRANSIENT = Regex(
        """(?i)(connection reset|connection refused|econnreset|econnrefused|network unreachable|socket|temporarily unavailable|\b502\b|\b503\b|\b504\b|broken pipe|try again|reset by peer)"""
    )
    private val FORMAT = Regex(
        """(?i)(invalid json|malformed json|json parse|unexpected token|syntaxerror|not valid json|cannot parse|unparseable|格式错误)"""
    )
    private val BUSINESS = Regex(
        """(?i)(not found|no such|does not exist|already exists|out of range|no such file|不存在|找不到|已存在|越界)"""
    )
    private val CONTRACT = Regex(
        """(?i)(missing required|required field|invalid argument|unknown parameter|unexpected argument|empty or missing|参数不对|缺少参数)"""
    )

    /**
     * Errors are not evenly distributed in a tool result. Build logs, test
     * runners and PRoot stderr put the decisive line ("Invalid JSON",
     * "permission denied", "connection reset") at the very end, while the
     * first 4,000 characters are ordinary progress output. Scanning only the
     * head classified those as UNKNOWN and told the model merely "do not retry
     * blindly" instead of the actionable recovery the taxonomy exists to give.
     *
     * The two windows are disjoint and bounded: head 4K + tail 4K. A short
     * output is scanned whole. This is pure JVM and deterministic.
     */
    const val HEAD_SCAN_CHARS = 4_000
    const val TAIL_SCAN_CHARS = 4_000

    fun scanWindow(output: String): String {
        if (output.length <= HEAD_SCAN_CHARS) return output
        val tailStart = (output.length - TAIL_SCAN_CHARS).coerceAtLeast(HEAD_SCAN_CHARS)
        return output.take(HEAD_SCAN_CHARS) + "\n" + output.substring(tailStart)
    }

    fun classify(
        toolName: String,
        timedOut: Boolean,
        output: String,
        preflightError: String? = null,
    ): Verdict {
        if (preflightError != null) {
            return Verdict(
                Kind.ARGUMENT_CONTRACT, false, Recovery.SELF_CORRECT,
                "This is an argument/schema error in your call, not a tool outage. " +
                    "Re-issue with corrected arguments; do not retry the same payload.",
                "preflight:$preflightError",
            )
        }
        if (timedOut) {
            return Verdict(
                Kind.TIMEOUT, false, Recovery.UNKNOWN_EXECUTION,
                "This tool hit its deadline and may or may not have executed. " +
                    "Check state before retrying a write; never assume it did nothing.",
                "deadline-exceeded",
            )
        }
        val text = scanWindow(output)
        val tailUsed = output.length > HEAD_SCAN_CHARS
        fun verdict(
            kind: Kind, retryable: Boolean, recovery: Recovery,
            hint: String, reason: String,
        ) = Verdict(kind, retryable, recovery, hint, reason, text.length, tailUsed)
        return when {
            CONTRACT.containsMatchIn(text) -> verdict(
                Kind.ARGUMENT_CONTRACT, false, Recovery.SELF_CORRECT,
                "This is an argument/schema error in your call, not a tool outage. " +
                    "Re-issue with corrected arguments; do not retry the same payload.",
                "contract-mismatch",
            )
            RATE_LIMIT.containsMatchIn(text) -> verdict(
                Kind.RATE_LIMITED, true, Recovery.BACKOFF_RETRY,
                "Rate limited. Back off before retrying; do not spin on this call.",
                "rate-limit",
            )
            PERMISSION.containsMatchIn(text) -> verdict(
                Kind.PERMISSION_DENIED, false, Recovery.NO_RETRY,
                "Permission or safety policy denied this call. Do not retry a variant; " +
                    "use a narrower/safer alternative or ask the user.",
                "permission-denied",
            )
            FORMAT.containsMatchIn(text) -> verdict(
                Kind.FORMAT, false, Recovery.SELF_CORRECT,
                "The result could not be parsed. Re-read it in smaller pieces or fix the " +
                    "format; do not treat the raw text as valid structured data.",
                "format-error",
            )
            TRANSIENT.containsMatchIn(text) -> verdict(
                Kind.TRANSIENT, true, Recovery.BACKOFF_RETRY,
                "Transient infrastructure failure. A short backoff retry may work; " +
                    "if it repeats, switch approach instead of looping.",
                "transient",
            )
            BUSINESS.containsMatchIn(text) -> verdict(
                Kind.VALIDATION_BUSINESS, false, Recovery.ESCALATE,
                "The tool ran but rejected the request. Do not retry unchanged; " +
                    "inspect the target and change the inputs.",
                "business-rejection",
            )
            else -> verdict(
                Kind.UNKNOWN, false, Recovery.ESCALATE,
                "The tool failed. Read the error above before deciding; do not retry blindly.",
                "unclassified",
            )
        }
    }

    fun line(turn: Int, tool: String, v: Verdict, outputChars: Int): String = buildString(220) {
        append("{\"turn\":").append(turn)
        append(",\"tool\":\"").append(esc(tool)).append('"')
        append(",\"error_type\":\"").append(v.kind.name.lowercase()).append('"')
        append(",\"retryable\":").append(v.retryable)
        append(",\"recovery\":\"").append(v.recovery.name.lowercase()).append('"')
        append(",\"output_chars\":").append(outputChars)
        append(",\"scan_chars\":").append(v.scanChars)
        append(",\"tail_window\":").append(v.tailWindowUsed)
        append(",\"reason\":\"").append(esc(v.reason)).append('"')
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
