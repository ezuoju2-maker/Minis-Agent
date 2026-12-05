package com.openminis.app.evals

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Minimal scorecard for agent-behaviour evals: each named check records whether
 * it passed and why, results are written as JSON + Markdown so CI can publish
 * and diff them instead of relying on a human reading test logs.
 */
class EvalScorecard(private val suite: String) {

    data class Check(val name: String, val passed: Boolean, val detail: String)

    private val checks = ArrayList<Check>()

    fun check(name: String, detail: String = "", block: () -> Boolean) {
        val passed = runCatching(block)
        checks += Check(
            name = name,
            passed = passed.getOrDefault(false),
            detail = passed.exceptionOrNull()?.let { "${it.javaClass.simpleName}: ${it.message}" } ?: detail,
        )
    }

    /** Convenience: the check passes when [actual] equals [expected]. */
    fun <T> expect(name: String, expected: T, actual: T) {
        check(name, detail = "expected=$expected actual=$actual") { expected == actual }
    }

    val passed: Int get() = checks.count { it.passed }
    val total: Int get() = checks.size
    val allPassed: Boolean get() = checks.isNotEmpty() && passed == total

    fun json(): JSONObject = JSONObject()
        .put("suite", suite)
        .put("passed", passed)
        .put("total", total)
        .put("score", if (total == 0) 0.0 else passed.toDouble() / total)
        .put("checks", JSONArray().apply {
            checks.forEach { c ->
                put(JSONObject().put("name", c.name).put("passed", c.passed).put("detail", c.detail))
            }
        })

    fun markdown(): String = buildString {
        append("### eval suite: ").append(suite).append("\n\n")
        append("**").append(passed).append("/").append(total).append("** checks passed\n\n")
        append("| check | result | detail |\n|---|---|---|\n")
        for (c in checks) {
            append("| ").append(c.name).append(" | ")
                .append(if (c.passed) "pass" else "**FAIL**").append(" | ")
                .append(c.detail.replace("|", "\\|").take(160)).append(" |\n")
        }
    }

    fun writeTo(dir: File = File("build/reports/evals")): File {
        dir.mkdirs()
        val safe = suite.replace(Regex("[^A-Za-z0-9_.-]"), "-")
        File(dir, "$safe.json").writeText(json().toString(2))
        val md = File(dir, "$safe.md")
        md.writeText(markdown())
        return md
    }

    fun assertAllPassed() {
        val failed = checks.filterNot { it.passed }
        if (failed.isNotEmpty()) {
            throw AssertionError(
                "eval suite '$suite' failed ${failed.size}/$total:\n" +
                    failed.joinToString("\n") { " - ${it.name}: ${it.detail}" },
            )
        }
    }
}
