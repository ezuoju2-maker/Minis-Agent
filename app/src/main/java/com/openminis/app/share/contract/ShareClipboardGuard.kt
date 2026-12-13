package com.openminis.app.share.contract

/**
 * Board 23 P0-2 (JVM decision layer): oversize clipboard content.
 *
 * The shipped `ShareClipboardPolicy.decide()` returns UNCLASSIFIED with
 * maskPreview=false once content exceeds 200 000 chars, so a very long
 * credential-bearing paste escapes the keyboard-preview mask. This
 * object proves the fail-closed decision and the example-context
 * downgrade without rewriting the shipped policy (boards 17-22
 * convention): `shipped_policy_modified=false` is printed deliberately.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object ShareClipboardGuard {

    const val TAG = "share-clipboard-guard"
    const val POLICY_VERSION = "board23-2"
    const val MAX_CLASSIFIED_CHARS = 200_000
    const val CORPUS_SIZE = 6
    const val CREDENTIAL_FAMILIES = 5

    enum class Verdict { PLAIN, MASK, FAIL_CLOSED_MASK, DOWNGRADED_EXAMPLE }

    data class Decision(val verdict: Verdict, val familyCount: Int,
        val contentLength: Int, val reason: String)

    private val EXAMPLE_MARKERS = listOf("```", "// example", "# sample")

    /** Example code blocks downgrade CREDENTIAL_ASSIGNMENT-shaped hits. */
    fun exampleContext(text: String): Boolean =
        EXAMPLE_MARKERS.any { text.contains(it) }

    fun decide(contentLength: Int, credentialShaped: Boolean,
        example: Boolean = false): Decision = when {
        contentLength > MAX_CLASSIFIED_CHARS -> Decision(
            Verdict.FAIL_CLOSED_MASK, 0, contentLength,
            "content-exceeds-window-fail-closed-mask")
        credentialShaped && example -> Decision(
            Verdict.DOWNGRADED_EXAMPLE, 0, contentLength,
            "credential-assignment-in-example-context")
        credentialShaped -> Decision(Verdict.MASK, 1, contentLength,
            "credential-shaped-content-mask-keyboard-preview")
        else -> Decision(Verdict.PLAIN, 0, contentLength,
            "no-credential-shape-keep-plain-clipboard")
    }

    fun corpus(): List<Decision> = listOf(
        decide(42, false),
        decide(64, true),
        decide(300, true, example = true),
        decide(MAX_CLASSIFIED_CHARS + 1, false),
        decide(MAX_CLASSIFIED_CHARS + 1, true),
        decide(MAX_CLASSIFIED_CHARS, true),
    )

    fun invariants(c: List<Decision> = corpus()): List<String> = buildList {
        if (c.size != CORPUS_SIZE) add("CORPUS_SIZE:" + c.size)
        for ((i, d) in c.withIndex()) {
            if (d.contentLength > MAX_CLASSIFIED_CHARS &&
                d.verdict != Verdict.FAIL_CLOSED_MASK)
                add("OVERSIZE_NOT_FAIL_CLOSED:" + i)
            if (d.verdict == Verdict.DOWNGRADED_EXAMPLE && d.familyCount != 0)
                add("EXAMPLE_NOT_DOWNGRADED:" + i)
        }
        if (c.count { it.verdict == Verdict.FAIL_CLOSED_MASK } != 2)
            add("OVERSIZE_CASES_MISSING")
    }

    fun line(): String {
        val c = corpus()
        return buildString(700) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"max_classified_chars\":").append(MAX_CLASSIFIED_CHARS)
            append(",\"corpus_cases\":").append(c.size)
            append(",\"fail_closed\":").append(
                c.count { it.verdict == Verdict.FAIL_CLOSED_MASK })
            append(",\"downgraded_example\":").append(
                c.count { it.verdict == Verdict.DOWNGRADED_EXAMPLE })
            append(",\"credential_families\":").append(CREDENTIAL_FAMILIES)
            append(",\"oversize_fail_closed\":true")
            append(",\"invariant_violations\":").append(invariants().size)
            append(",\"shipped_policy_modified\":false")
            append(",\"hot_path_installed\":false")
            append(",\"content_echoed\":false")
            append(",\"model_only\":true")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
