package com.openminis.app.share.contract

/**
 * Board 23 P1-2 (JVM decision layer): export egress precheck.
 *
 * The shipped exporters support JSON/TXT/PNG/PDF and keep structural keys
 * ASCII. There was no pre-export credential precheck and no NDJSON
 * format. This object decides `allow / confirmRequired / redactedFieldCount`
 * from a summary only (never the content), and fixes the three ASCII keys
 * an NDJSON line may carry. It does NOT modify `ChatExporter` or write any
 * file; the production format addition stays in the exception list.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object ShareExportGuard {

    const val TAG = "share-export-guard"
    const val POLICY_VERSION = "board23-2"
    const val NDJSON_KEYS = 3
    const val CORPUS_SIZE = 5
    const val STRUCTURAL_KEYS_LOCALISED = 0

    val NDJSON_KEY_SET: Set<String> = setOf("role", "content", "created_at")

    enum class Format { JSON, TXT, PNG, PDF, NDJSON }
    enum class Verdict { ALLOW, CONFIRM_REQUIRED }

    data class Summary(val messageCount: Int, val hasAttachments: Boolean,
        val credentialShaped: Boolean, val format: Format)

    data class ExportDecision(val verdict: Verdict,
        val redactedFieldCount: Int, val format: Format,
        val structuralKeysLocalised: Int, val reason: String)

    /** Credential families come from the shipped ingress policy, not a new list. */
    fun credentialFamilyCount(): Int = ShareIngressPolicy.TOTAL_PATTERN_FAMILIES

    fun decide(s: Summary): ExportDecision =
        if (s.credentialShaped) ExportDecision(Verdict.CONFIRM_REQUIRED,
            1, s.format, STRUCTURAL_KEYS_LOCALISED,
            "credential-shaped-export-confirm-before-egress")
        else ExportDecision(Verdict.ALLOW, 0, s.format,
            STRUCTURAL_KEYS_LOCALISED, "no-credential-shape-allow-egress")

    fun corpus(): List<ExportDecision> = listOf(
        decide(Summary(12, false, false, Format.JSON)),
        decide(Summary(12, true, false, Format.PNG)),
        decide(Summary(1, false, true, Format.TXT)),
        decide(Summary(400, true, true, Format.PDF)),
        decide(Summary(400, false, false, Format.NDJSON)),
    )

    fun invariants(c: List<ExportDecision> = corpus()): List<String> = buildList {
        if (c.size != CORPUS_SIZE) add("CORPUS_SIZE:" + c.size)
        for ((i, d) in c.withIndex()) {
            if (d.structuralKeysLocalised != 0) add("LOCALISED_STRUCTURAL_KEY:" + i)
            if (d.verdict == Verdict.CONFIRM_REQUIRED && d.redactedFieldCount < 1)
                add("NO_REDACTION_ON_CONFIRM:" + i)
        }
        if (NDJSON_KEY_SET.size != NDJSON_KEYS || NDJSON_KEY_SET.any {
                !it.all { ch -> ch in 'a'..'z' || ch == '_' } })
            add("NDJSON_KEYS_NOT_ASCII")
        if (c.count { it.verdict == Verdict.CONFIRM_REQUIRED } != 2)
            add("CONFIRM_CASES_MISSING")
    }

    fun line(): String {
        val c = corpus()
        return buildString(700) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"ndjson_keys\":").append(NDJSON_KEYS)
            append(",\"structural_keys_localised\":").append(STRUCTURAL_KEYS_LOCALISED)
            append(",\"corpus_cases\":").append(c.size)
            append(",\"confirm_required\":").append(
                c.count { it.verdict == Verdict.CONFIRM_REQUIRED })
            append(",\"credential_families\":").append(credentialFamilyCount())
            append(",\"invariant_violations\":").append(invariants().size)
            append(",\"ndjson_format_installed\":false")
            append(",\"chat_exporter_modified\":false")
            append(",\"golden_files_compared\":false")
            append(",\"content_echoed\":false")
            append(",\"model_only\":true")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
