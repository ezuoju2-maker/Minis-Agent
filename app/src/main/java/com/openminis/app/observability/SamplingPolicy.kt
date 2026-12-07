package com.openminis.app.observability

/**
 * Deterministic, trace-scoped sampling.
 *
 * A live collector sees every event, so sampling must not be a coin flip at
 * each event: half of a trace would be missing its parent. The decision is
 * made once per `traceId` from a stable FNV-1a hash, so the same session is
 * always sampled or always dropped, every span of that run agrees, and the
 * W3C `sampled` flag can be derived from the same policy.
 *
 * Pure JVM, no Android, no `SecureRandom` in the hot path.
 */
class SamplingPolicy private constructor(
    val ratio: Double,
    private val salt: String,
) {

    init {
        require(ratio >= 0.0 && ratio <= 1.0 && !ratio.isNaN()) {
            "sampling ratio must be in 0.0..1.0, got $ratio"
        }
    }

    /** True when every span of this trace should be kept. */
    val sampledFlag: Boolean get() = ratio > 0.0

    fun shouldSample(traceId: String): Boolean = when {
        ratio <= 0.0 -> false
        ratio >= 1.0 -> true
        else -> uniform(traceId) < ratio
    }

    /**
     * FNV-1a 64 over `salt|traceId`, then a splitmix64 finalizer. FNV's high
     * bits avalanche poorly for short, similar ids (`trace-0`, `trace-1`…), so
     * without the finalizer a 25% ratio would keep ~50% of sessions. Top 53
     * bits of the mixed value map to [0, 1).
     */
    private fun uniform(traceId: String): Double {
        var hash = -3750763034362895579L // FNV offset basis, signed
        for (c in "$salt|$traceId") {
            hash = (hash xor c.code.toLong()) * 1099511628211L // FNV prime
        }
        var z = hash
        z = (z xor (z ushr 30)) * -4658895280553007687L
        z = (z xor (z ushr 27)) * -7723592293110705685L
        z = z xor (z ushr 31)
        val bits = (z ushr 11).toDouble() // 53 non-negative bits
        return bits / 9007199254740992.0 // 2^53
    }

    companion object {
        val ALWAYS_ON: SamplingPolicy = SamplingPolicy(1.0, "minis")
        val ALWAYS_OFF: SamplingPolicy = SamplingPolicy(0.0, "minis")

        fun ratio(value: Double, salt: String = "minis"): SamplingPolicy =
            SamplingPolicy(value.coerceIn(0.0, 1.0), salt)
    }
}
