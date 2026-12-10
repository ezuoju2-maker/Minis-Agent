package com.openminis.app.data.context

/**
 * Prefix chain verification across a whole run.
 *
 * `PrefixStability.compare` checks one turn against the previous one. That is
 * enough to log a miss, but not to prove that a run keeps a byte-identical
 * prefix for N turns — a single mid-run change can be followed by another N-1
 * stable pairs and still look healthy. This object accumulates the chain and
 * answers three questions with one verdict:
 *
 *  - is every fingerprint identical to the first turn's?
 *  - did any volatile fragment (timestamp / uuid / long id) sit inside the
 *    cached prefix rather than the dynamic tail?
 *  - at which byte did the chain first break?
 *
 * Pure JVM: no Android, no org.json.
 */
class PrefixChainVerifier(private val requiredRounds: Int = 20) {

    companion object {
        const val TAG = "ctx-prefix-chain"
        const val POLICY_VERSION = "board02-1"
    }

    data class Sample(
        val turn: Int,
        val fingerprint: String,
        val equalToFirst: Boolean,
        val volatileInPrefix: Int,
        val dynamicTailOnly: Boolean,
        val firstDiffAt: Int,
    )

    data class Verdict(
        val rounds: Int,
        val requiredRounds: Int,
        val allEqual: Boolean,
        val volatileInPrefix: Int,
        val dynamicTailOnly: Boolean,
        val firstDiffAt: Int,
    ) {
        val passed: Boolean
            get() = rounds >= requiredRounds && allEqual &&
                volatileInPrefix == 0 && dynamicTailOnly
    }

    private val samples = ArrayList<Sample>()
    private var first: String? = null
    private var firstBreakAt = -1

    fun observe(
        turn: Int,
        fingerprint: String,
        volatileInPrefix: Int = 0,
        dynamicTailOnly: Boolean = true,
    ): Sample {
        val anchor = first ?: run { first = fingerprint; fingerprint }
        val equal = anchor == fingerprint
        var diffAt = -1
        if (!equal) {
            val n = minOf(anchor.length, fingerprint.length)
            var i = 0
            while (i < n && anchor[i] == fingerprint[i]) i++
            diffAt = i
            if (firstBreakAt < 0) firstBreakAt = i
        }
        val s = Sample(turn, fingerprint, equal, volatileInPrefix, dynamicTailOnly, diffAt)
        samples.add(s)
        return s
    }

    fun verdict(): Verdict = Verdict(
        rounds = samples.size,
        requiredRounds = requiredRounds,
        allEqual = samples.all { it.equalToFirst },
        volatileInPrefix = samples.sumOf { it.volatileInPrefix },
        dynamicTailOnly = samples.all { it.dynamicTailOnly },
        firstDiffAt = firstBreakAt,
    )

    fun line(s: Sample): String = buildString(180) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"turn\":").append(s.turn)
        append(",\"fingerprint\":\"").append(s.fingerprint.take(32)).append('"')
        append(",\"equal_to_first\":").append(s.equalToFirst)
        append(",\"volatile_in_prefix\":").append(s.volatileInPrefix)
        append(",\"dynamic_tail_only\":").append(s.dynamicTailOnly)
        append(",\"first_diff_at\":").append(s.firstDiffAt)
        append('}')
    }

    fun summaryLine(): String = buildString(220) {
        val v = verdict()
        append("{\"event\":\"").append(TAG).append("-summary\"")
        append(",\"rounds\":").append(v.rounds)
        append(",\"required_rounds\":").append(v.requiredRounds)
        append(",\"prefix_hash_equal_20_rounds\":").append(v.allEqual)
        append(",\"prefix_volatile_fields\":").append(v.volatileInPrefix)
        append(",\"dynamic_tail_only\":").append(v.dynamicTailOnly)
        append(",\"first_diff_at\":").append(v.firstDiffAt)
        append(",\"passed\":").append(v.passed)
        append('}')
    }
}
