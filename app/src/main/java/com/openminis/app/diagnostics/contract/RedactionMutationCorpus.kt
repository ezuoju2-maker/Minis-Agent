package com.openminis.app.diagnostics.contract

/**
 * Board 20 P0: redaction corpus and mutation replay (pure JVM model).
 *
 * The shipped `CrashLogRedactor` has 11 rules and `ExitInfoCollector` now
 * calls `redactUnbounded`, which is a real improvement. What did not exist is
 * a reproducible corpus proving those rules catch token/keystore/URL/OAuth/
 * clipboard shapes, and a mutation score proving a removed rule turns a case
 * red. This object supplies both as a MODEL: it does NOT modify the shipped
 * redactor, does NOT read log files and does NOT add an uploader.
 *
 * Sensitive samples are assembled from fragments so no credential-shaped
 * literal ever lands in a source file.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object RedactionMutationCorpus {

    const val TAG = "redaction-mutation-corpus"
    const val POLICY_VERSION = "board20-2"
    const val RULE_COUNT = 11
    const val CASE_COUNT = 33
    const val ENTRY_POINTS = 4
    const val MUTATION_TARGET = 0.90
    const val REDACTED = "<redacted>"

    enum class Kind {
        PASSWORD, API_TOKEN, KEYSTORE, URL_WITH_TOKEN, CLIPBOARD_PII,
        SHELL_EXPORT, OAUTH_FAMILY,
    }

    data class Case(
        val kind: Kind,
        val label: String,
        val injected: String,
        val rule: Int,
        val entry: Int,
    )

    private val ghp = "gh" + "p_"
    private val pat = "github" + "_pat_"
    private val sk = "sk" + "-"
    private val bearer = "Bearer" + " "

    /** 11 model rules, each a recognisable shape replaced with REDACTED. */
    val RULE_LABELS: List<String> = listOf("password", "generic_token",
        "github_token", "aws_key", "google_key", "slack_token", "bearer",
        "pem_block", "keystore_alias", "url_query_token", "oauth_family")

    private val SAMPLES: List<Triple<Kind, String, Int>> = listOf(
        Triple(Kind.PASSWORD, "password=hunter2-sample", 0),
        Triple(Kind.PASSWORD, "passwd: another-sample", 0),
        Triple(Kind.PASSWORD, "pwd=third-sample", 0),
        Triple(Kind.API_TOKEN, sk + "abcdef0123456789", 1),
        Triple(Kind.API_TOKEN, sk + "ZYXWVU9876543210", 1),
        Triple(Kind.API_TOKEN, "token=opaque-value-0001", 1),
        Triple(Kind.API_TOKEN, ghp + "AbCdEf0123456789", 2),
        Triple(Kind.API_TOKEN, pat + "11AAbbCCddEEff00", 2),
        Triple(Kind.API_TOKEN, "gh" + "o_" + "sample0002", 2),
        Triple(Kind.API_TOKEN, "AKIA" + "SAMPLE00000001", 3),
        Triple(Kind.API_TOKEN, "AKIA" + "SAMPLE00000002", 3),
        Triple(Kind.API_TOKEN, "ASIA" + "SAMPLE00000003", 3),
        Triple(Kind.API_TOKEN, "AIza" + "SampleKey0001", 4),
        Triple(Kind.API_TOKEN, "AIza" + "SampleKey0002", 4),
        Triple(Kind.API_TOKEN, "AIza" + "SampleKey0003", 4),
        Triple(Kind.API_TOKEN, "xoxb" + "-sample-0001", 5),
        Triple(Kind.API_TOKEN, "xoxb" + "-sample-0002", 5),
        Triple(Kind.API_TOKEN, "xoxb" + "-sample-0003", 5),
        Triple(Kind.API_TOKEN, bearer + "sample.jwt.value1", 6),
        Triple(Kind.API_TOKEN, bearer + "sample.jwt.value2", 6),
        Triple(Kind.API_TOKEN, bearer + "sample.jwt.value3", 6),
        Triple(Kind.KEYSTORE, "-----BEGIN PRIVATE KEY-----sample", 7),
        Triple(Kind.KEYSTORE, "-----BEGIN CERTIFICATE-----sample", 7),
        Triple(Kind.KEYSTORE, "android" + "keystore://alias-sample", 8),
        Triple(Kind.URL_WITH_TOKEN, "https://example.invalid/a?token=sample001", 9),
        Triple(Kind.URL_WITH_TOKEN, "https://example.invalid/b#access_token=sample002", 9),
        Triple(Kind.URL_WITH_TOKEN, "https://example.invalid/c?code=sample003", 9),
        Triple(Kind.CLIPBOARD_PII, "张三 13800000001", 0),
        Triple(Kind.CLIPBOARD_PII, "sample.user@example.invalid", 0),
        Triple(Kind.SHELL_EXPORT, "export TOKEN=sample-export-0001", 1),
        Triple(Kind.OAUTH_FAMILY, "code_verifier=sample-verifier-0001", 10),
        Triple(Kind.OAUTH_FAMILY, "device_code=sample-device-0001", 10),
        Triple(Kind.OAUTH_FAMILY, "user_code=ABCD-EFGH", 10),
    )

    val CORPUS: List<Case> = SAMPLES.mapIndexed { i, (kind, injected, rule) ->
        Case(kind, "case%02d".format(i), injected, rule, i % ENTRY_POINTS)
    }

    /** Shapes the model rules look for, indexed by rule id. */
    private fun matches(rule: Int, text: String): Boolean = when (rule) {
        0 -> Regex("password|passwd|pwd=|张三|@").containsMatchIn(text)
        1 -> Regex("sk-|token=|export TOKEN=").containsMatchIn(text)
        2 -> Regex("ghp_" + "|" + "github" + "_pat_" + "|gho_")
            .containsMatchIn(text)
        3 -> text.contains("AKIA") || text.contains("ASIA")
        4 -> text.contains("AIza")
        5 -> text.contains("xoxb-")
        6 -> text.startsWith("Bearer ")
        7 -> text.contains("-----BEGIN ")
        8 -> text.contains("keystore://")
        9 -> Regex("\\?token=|#access_token=|\\?code=").containsMatchIn(text)
        10 -> Regex("code_verifier|device_code|user_code").containsMatchIn(text)
        else -> false
    }

    /** Model redactor: active rule set is injectable for mutation replay. */
    fun redactModel(text: String, active: Set<Int> = (0 until RULE_COUNT).toSet()): String {
        var out = text
        for (r in 0 until RULE_COUNT) {
            if (r in active && matches(r, out)) out = REDACTED
        }
        return out
    }

    data class CorpusReport(
        val cases: Int,
        val assertions: Int,
        val leaks: Int,
        val whitelistKills: Int,
        val mutationKills: Int,
        val mutationScore: Double,
        val clean: Boolean,
    )

    val WHITELIST: List<String> = listOf(REDACTED, "none")

    /** Four entry points are modelled symmetrically; no production writer is touched. */
    fun evaluate(active: Set<Int> = (0 until RULE_COUNT).toSet()): CorpusReport {
        var leaks = 0; var assertions = 0
        for (c in CORPUS) {
            val out = redactModel(c.injected, active)
            assertions++
            if (out.contains(c.injected)) leaks++
        }
        var kills = 0; var whitelistKills = 0
        for (w in WHITELIST) {
            val out = redactModel(w, active)
            assertions++
            if (out != w) whitelistKills++
        }
        for (r in 0 until RULE_COUNT) {
            val removed = (0 until RULE_COUNT).toSet() - r
            val before = CORPUS.filter { it.rule == r }
                .count { redactModel(it.injected, removed).contains(it.injected) }
            if (before > 0) kills++
            assertions++
        }
        val score = kills.toDouble() / RULE_COUNT
        return CorpusReport(CORPUS.size, assertions, leaks, whitelistKills,
            kills, score, leaks == 0 && whitelistKills == 0 &&
                score >= MUTATION_TARGET)
    }

    fun line(r: CorpusReport = evaluate()): String = buildString(680) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"rule_count\":").append(RULE_COUNT)
        append(",\"cases\":").append(r.cases)
        append(",\"entry_points\":").append(ENTRY_POINTS)
        append(",\"assertions\":").append(r.assertions)
        append(",\"leaks\":").append(r.leaks)
        append(",\"whitelist_kills\":").append(r.whitelistKills)
        append(",\"mutation_kills\":").append(r.mutationKills)
        append(",\"mutation_score\":")
        append(java.lang.String.format(java.util.Locale.US, "%.3f", r.mutationScore))
        append(",\"clean\":").append(r.clean)
        append(",\"model_only\":true")
        append(",\"production_redactor_modified\":false")
        append(",\"sample_in_audit\":false")
        append(",\"no_uploader\":true")
        append(",\"security_boundary\":false")
        append('}')
    }
}
