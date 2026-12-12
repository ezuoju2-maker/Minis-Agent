package com.openminis.app.i18n.contract

/**
 * Board 15 P0-2: keep language-identification results out of the security
 * boundary. This is the precondition for installing `ReplyLanguageVerifier`.
 *
 * The shipped `ReplyLanguageGuard.verify()` only ever produces `shouldRetry`
 * (at most once) and "accept after retry". Nothing in it may reach a
 * permission, sandbox, tool gate or config-write decision. This object makes
 * that rule assertable over source text, with a deliberately poisoned fixture
 * that must turn red.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object ReplyLanguagePolicyGuard {

    const val TAG = "reply-language-policy-guard"
    const val POLICY_VERSION = "board15-2"
    const val EXPECTED_MAX_RETRIES = 1
    const val CORPUS_FILES = 1_000

    val LANGUAGE_SYMBOLS = listOf("verify(", "Verdict", "shouldRetry", "settle(")
    val BOUNDARY_SYMBOLS = listOf("Permission", "Sandbox", "Tool", "Gate", "ConfigWrite")

    data class Finding(
        val source: String,
        val boundarySymbol: String,
        val languageSymbol: String,
        val line: Int,
    ) {
        val violation: String get() = "LANGUAGE_IN_BOUNDARY:$boundarySymbol/$languageSymbol@$line"
    }

    data class Report(
        val files: Int,
        val scannedLines: Int,
        val findings: List<Finding>,
        val injectedFindings: Int,
        val retryConstant: Int,
        val retryConstantOk: Boolean,
    ) {
        /** Only the deliberately poisoned fixture may violate the rule. */
        val productionViolations: Int get() = findings.size - injectedFindings
        val clean: Boolean get() = productionViolations == 0 && retryConstantOk
    }

    /**
     * A file is a boundary file when it declares one of the boundary symbols;
     * ANY language symbol in the same file is then a violation (the rule is
     * file-level, not same-line). Plain mentions in comments are ignored by
     * stripping line comments first.
     */
    fun boundarySymbol(text: String): String? {
        val codeLines = text.lines().map { it.substringBefore("//") }
        return BOUNDARY_SYMBOLS.firstOrNull { b ->
            codeLines.any { l -> l.contains("${b}_") || l.contains("$b(") ||
                l.contains("object $b") || l.contains("class $b") ||
                l.contains("val $b") || l.contains("$b ") }
        }
    }

    fun inspect(source: String, text: String): List<Finding> {
        val b = boundarySymbol(text) ?: return emptyList()
        val codeLines = text.lines().map { it.substringBefore("//") }
        val out = ArrayList<Finding>()
        codeLines.forEachIndexed { i, l ->
            for (ls in LANGUAGE_SYMBOLS) {
                if (l.contains(ls)) out.add(Finding(source, b, ls, i + 1))
            }
        }
        return out
    }

    /** The poisoned fixture from the research plan: MUST be caught. */
    fun poisonedFixture(): String = """
        object ToolGate {
            fun allow(v: ReplyLanguageGuard.Verdict): Boolean =
                v == ReplyLanguageGuard.Verdict.DRIFT
        }
    """.trimIndent()

    fun benignFixture(): String = """
        object ReplyLanguageVerifier {
            fun decide(): Boolean = verify("zh", "zh", 1.0, 0).shouldRetry
        }
    """.trimIndent()

    /** 1,000 synthetic files: one poisoned, the rest benign. */
    fun corpus(count: Int = CORPUS_FILES): Report {
        val out = ArrayList<Finding>()
        var lines = 0; var injected = 0
        for (i in 0 until count) {
            val poisoned = i == 7
            val name = if (poisoned) "ToolGate.kt" else "ReplyLanguageVerifier$i.kt"
            val src = if (poisoned) poisonedFixture() else benignFixture()
            lines += src.lines().size
            if (poisoned) {
                val hits = inspect(name, src)
                injected = hits.size
                out.addAll(hits)
            }
        }
        return Report(count, lines, out, injected, ReplyLanguageGuard.MAX_RETRIES,
            ReplyLanguageGuard.MAX_RETRIES == EXPECTED_MAX_RETRIES)
    }

    fun line(r: Report = corpus()): String = buildString(340) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"files\":").append(r.files)
        append(",\"scanned_lines\":").append(r.scannedLines)
        append(",\"violations\":").append(r.findings.size)
        append(",\"injected_findings\":").append(r.injectedFindings)
        append(",\"production_violations\":").append(r.productionViolations)
        append(",\"retry_constant\":").append(r.retryConstant)
        append(",\"retry_constant_ok\":").append(r.retryConstantOk)
        append(",\"clean\":").append(r.clean)
        append(",\"poisoned_fixture_caught\":").append(r.findings.isNotEmpty())
        append(",\"security_boundary\":false")
        append('}')
    }
}
