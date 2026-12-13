package com.openminis.app.config.contract

/**
 * Board 21 P1: secret-key classification as a superset of the shipped 5 keys.
 *
 * `ConfigValue.SECRET_KEYS` has only 5 case-sensitive leaf names. This model
 * adds a suffix/regex heuristic WITHOUT changing the shipped 5-key semantics
 * and without a one-size-fits-all rule: `host`, `model`, `name` must never
 * be masked (board 04's precision-over-block lesson). It also models a CI
 * gate over registered SENSITIVE leaf names; no file is read.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object SecretKeyClassifier {

    const val TAG = "secret-key-classifier"
    const val POLICY_VERSION = "board21-2"
    const val SHIPPED_SECRET_KEYS = 5
    const val NEW_KEYS = 9
    const val SAFE_KEYS = 8
    const val CORPUS_SIZE = 22

    /** Exact leaf names shipped today; semantics untouched. */
    val SHIPPED: List<String> = listOf("api_key", "token", "secret",
        "password", "private_key")

    /** Case-insensitive suffix / pattern heuristics for the superset. */
    private val PATTERNS: List<Regex> = listOf(
        Regex(".*token", RegexOption.IGNORE_CASE),
        Regex(".*secret", RegexOption.IGNORE_CASE),
        Regex(".*password", RegexOption.IGNORE_CASE),
        Regex(".*credential", RegexOption.IGNORE_CASE),
        Regex("private_key|privatekey|api_key|apikey|authorization|client_secret|access_key",
            RegexOption.IGNORE_CASE),
    )

    /** Explicit allow-list wins: these are normal, non-secret config fields. */
    val ALLOW: List<String> = listOf("host", "model", "name", "label",
        "caption", "timeout", "turn", "region")

    /** Explicit deny-list always wins over ALLOW. */
    val DENY: List<String> = listOf("model_token", "host_secret")

    val NEW_KEY_CORPUS: List<String> = listOf("accessToken", "AuthToken",
        "clientSecret", "client_secret", "authorization", "privateKey",
        "device_credential", "apiKey", "userPassword")

    fun isSecret(key: String): Boolean {
        val leaf = key.substringAfterLast('.')
        if (DENY.any { it.equals(leaf, ignoreCase = true) }) return true
        if (ALLOW.any { it.equals(leaf, ignoreCase = true) }) return false
        if (SHIPPED.any { it.equals(leaf, ignoreCase = true) }) return true
        return PATTERNS.any { it.matches(leaf) }
    }

    fun mask(value: String): String = "<redacted>"

    data class CorpusReport(
        val cases: Int,
        val masked: Int,
        val safePreserved: Int,
        val falsePositives: Int,
        val mutationKills: Int,
        val clean: Boolean,
    )

    /** Removing any one heuristic pattern must leave at least one key unmasked. */
    fun evaluate(active: Set<Int> = PATTERNS.indices.toSet()): CorpusReport {
        val keys = NEW_KEY_CORPUS + ALLOW + SHIPPED
        var masked = 0; var safe = 0; var falsePositives = 0
        for (k in keys) {
            val hit = DENY.any { it.equals(k, ignoreCase = true) } ||
                SHIPPED.any { it.equals(k, ignoreCase = true) } ||
                active.any { PATTERNS[it].matches(k) }
            val expectedSecret = NEW_KEY_CORPUS.contains(k) || SHIPPED.contains(k) ||
                DENY.any { it.equals(k, ignoreCase = true) }
            if (hit && expectedSecret) masked++
            if (!hit && !expectedSecret) safe++
            if (hit && !expectedSecret) falsePositives++
        }
        var kills = 0
        for (r in PATTERNS.indices) {
            val subset = active - r
            val broken = NEW_KEY_CORPUS.any { k ->
                !subset.any { PATTERNS[it].matches(k) } &&
                    !SHIPPED.any { it.equals(k, ignoreCase = true) }
            }
            if (broken) kills++
        }
        return CorpusReport(keys.size, masked, safe, falsePositives, kills,
            falsePositives == 0 && safe == SAFE_KEYS &&
                kills == PATTERNS.size && masked >= NEW_KEYS)
    }

    /** CI gate over registered SENSITIVE leaf names, injectable for tests. */
    enum class GateVerdict { PASS, UNCOVERED_SENSITIVE }

    data class Gate(val verdict: GateVerdict, val uncovered: List<String>,
        val registered: Int)

    fun ciGate(registered: List<String>): Gate {
        val uncovered = registered.filterNot { isSecret(it) }
        return Gate(if (uncovered.isEmpty()) GateVerdict.PASS
            else GateVerdict.UNCOVERED_SENSITIVE, uncovered, registered.size)
    }

    fun line(r: CorpusReport = evaluate()): String = buildString(740) {
        val gate = ciGate(NEW_KEY_CORPUS + SHIPPED)
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"shipped_secret_keys\":").append(SHIPPED_SECRET_KEYS)
        append(",\"heuristic_patterns\":").append(PATTERNS.size)
        append(",\"new_keys\":").append(NEW_KEYS)
        append(",\"corpus_cases\":").append(r.cases)
        append(",\"masked\":").append(r.masked)
        append(",\"safe_preserved\":").append(r.safePreserved)
        append(",\"false_positive_rate_on_corpus\":")
        append(java.lang.String.format(java.util.Locale.US, "%.3f",
            r.falsePositives.toDouble() / r.cases))
        append(",\"mutation_kills\":").append(r.mutationKills)
        append(",\"ci_gate_verdict\":\"").append(gate.verdict.name.lowercase()).append('"')
        append(",\"ci_gate_uncovered\":").append(gate.uncovered.size)
        append(",\"ci_gate_registered\":").append(gate.registered)
        append(",\"clean\":").append(r.clean)
        append(",\"shipped_key_semantics_modified\":false")
        append(",\"json_payload_validator_modified\":false")
        append(",\"model_only\":true")
        append(",\"no_uploader\":true")
        append(",\"security_boundary\":false")
        append('}')
    }
}
