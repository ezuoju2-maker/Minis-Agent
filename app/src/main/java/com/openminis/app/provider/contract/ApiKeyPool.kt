package com.openminis.app.provider.contract

import java.security.MessageDigest

/**
 * Same-provider credential pool (board 11).
 *
 * One credential per `ProviderInstance` means a single 429 takes the whole
 * model group member out of service even when the user has a second key for
 * the same vendor. Every gateway that survives rate limits does the same
 * three things: keep several keys for one provider, pick between them
 * (weighted round-robin, not random), and take a failing key out of rotation
 * for a while instead of retrying it.
 *
 * This object is the selector and the per-key health record. It stores keys
 * in memory only; the encrypted store remains the source of truth in
 * `ProviderRepository`. `ref()` is a short SHA-256 prefix used in logs and
 * state, so no key material ever reaches a line, an exception or a test
 * fixture.
 *
 * Failure policy:
 *  - `AUTH`        → key disabled until the next `register()` (a 401 will not
 *                    heal by waiting; the user has to fix or replace the key)
 *  - `RATE_LIMIT`  → cooldown from `Retry-After`, else 60 s, capped at 10 min
 *  - `QUOTA`       → 6 h cooldown (billing exhaustion is not a per-minute limit)
 *  - `SERVER`      → 30 s cooldown
 *  - `NETWORK`     → no key blame: the transport failed, not the credential
 *
 * Pure JVM: no Android, no org.json, no network, no key material in logs.
 */
object ApiKeyPool {

    const val TAG = "api-key-pool"
    const val POLICY_VERSION = "board11-2"

    const val DEFAULT_COOLDOWN_MS = 60_000L
    const val RATE_LIMIT_COOLDOWN_CAP_MS = 10 * 60_000L
    const val QUOTA_COOLDOWN_MS = 6 * 60 * 60_000L
    const val SERVER_COOLDOWN_MS = 30_000L
    const val MIN_WEIGHT = 1
    const val MAX_WEIGHT = 100

    enum class Failure { AUTH, RATE_LIMIT, QUOTA, SERVER, NETWORK }

    data class KeyState(
        val ref: String,
        val weight: Int,
        val cooldownUntilMs: Long,
        val failures: Int,
        val successes: Long,
        val disabled: Boolean,
    ) {
        fun isHealthy(nowMs: Long): Boolean = !disabled && cooldownUntilMs <= nowMs
    }

    data class Snapshot(
        val poolId: String,
        val size: Int,
        val healthy: Int,
        val cooling: Int,
        val disabled: Int,
        val keys: List<KeyState>,
    )

    private class Key(
        val raw: String,
        val ref: String,
        var weight: Int,
        var currentWeight: Long = 0L,
        var cooldownUntilMs: Long = 0L,
        var failures: Int = 0,
        var successes: Long = 0L,
        var disabled: Boolean = false,
    ) {
        fun isHealthy(nowMs: Long): Boolean = !disabled && cooldownUntilMs <= nowMs
    }

    private val pools = HashMap<String, MutableList<Key>>()
    private val lastSelected = HashMap<String, String>()

    @Synchronized
    fun reset() {
        pools.clear()
        lastSelected.clear()
    }

    @Synchronized
    fun poolCount(): Int = pools.size

    /**
     * Accept the shapes a person actually pastes: one per line, comma-separated,
     * semicolon-separated, or whitespace-separated. Duplicates collapse.
     */
    fun parse(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(Regex("[\\s,;]+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    /** Stable, non-reversible reference used in every log line. */
    fun ref(rawKey: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(rawKey.toByteArray(Charsets.UTF_8))
        return digest.take(6).joinToString("") { "%02x".format(it) }
    }

    /**
     * Register or refresh a pool. Existing key state survives a re-register so
     * a cooldown is not lost every time a provider is rebuilt; keys that are
     * no longer present are dropped.
     */
    @Synchronized
    fun register(poolId: String, keys: List<String>, weights: List<Int>? = null): Int {
        val id = pool(poolId)
        val clean = keys.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val existing = pools[id].orEmpty().associateBy { it.raw }
        val next = ArrayList<Key>(clean.size)
        clean.forEachIndexed { index, raw ->
            val weight = (weights?.getOrNull(index) ?: existing[raw]?.weight ?: 1)
                .coerceIn(MIN_WEIGHT, MAX_WEIGHT)
            val prev = existing[raw]
            next += if (prev != null) {
                prev.weight = weight
                prev
            } else {
                Key(raw = raw, ref = ref(raw), weight = weight)
            }
        }
        pools[id] = next
        if (next.none { it.ref == lastSelected[id] }) lastSelected.remove(id)
        return next.size
    }

    /**
     * Smooth weighted round-robin. Every healthy key gets `weight` points per
     * pass and the current maximum wins; the winner pays the total. That gives
     * an exact ratio over any window instead of the clumping a naive
     * expansion ("A,A,B") produces. Returns null when every key is cooling or
     * disabled — the caller decides whether to try anyway.
     */
    @Synchronized
    fun select(
        poolId: String,
        nowMs: Long = System.currentTimeMillis(),
        allowCoolingFallback: Boolean = false,
    ): String? {
        val id = pool(poolId)
        val keys = pools[id].orEmpty().filter { it.isHealthy(nowMs) }
        if (keys.isEmpty()) {
            if (!allowCoolingFallback) return null
            // Every key is cooling: pick the soonest to recover rather than
            // dropping the provider entirely. Disabled (401) keys are never
            // retried, because waiting cannot fix a rejected credential.
            val soonest = pools[id].orEmpty()
                .filter { !it.disabled }
                .minByOrNull { it.cooldownUntilMs }
                ?: return null
            lastSelected[id] = soonest.ref
            return soonest.raw
        }
        var total = 0L
        var winner: Key? = null
        for (k in keys) {
            total += k.weight
            k.currentWeight += k.weight
            if (winner == null || k.currentWeight > winner.currentWeight) winner = k
        }
        val picked = winner ?: return null
        picked.currentWeight -= total
        lastSelected[id] = picked.ref
        return picked.raw
    }

    /** Record a failure for the last selected key (the normal call site). */
    @Synchronized
    fun reportLastFailure(
        poolId: String,
        failure: Failure,
        retryAfterMs: Long? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val id = pool(poolId)
        val ref = lastSelected[id] ?: return false
        return reportRef(id, ref, failure, retryAfterMs, nowMs)
    }

    @Synchronized
    fun reportFailure(
        poolId: String,
        rawKey: String,
        failure: Failure,
        retryAfterMs: Long? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val id = pool(poolId)
        return reportRef(id, ref(rawKey), failure, retryAfterMs, nowMs)
    }

    /** Record a failure for a key identified by its `ref`, not by "last picked". */
    @Synchronized
    fun reportFailureByRef(
        poolId: String,
        keyRef: String,
        failure: Failure,
        retryAfterMs: Long? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val id = pool(poolId)
        return reportRef(id, keyRef, failure, retryAfterMs, nowMs)
    }

    private fun reportRef(
        id: String,
        keyRef: String,
        failure: Failure,
        retryAfterMs: Long?,
        nowMs: Long,
    ): Boolean {
        val key = pools[id].orEmpty().firstOrNull { it.ref == keyRef } ?: return false
        when (failure) {
            Failure.NETWORK -> return false
            Failure.AUTH -> {
                key.disabled = true
                key.failures += 1
            }
            Failure.QUOTA -> {
                key.cooldownUntilMs = nowMs + QUOTA_COOLDOWN_MS
                key.failures += 1
            }
            Failure.RATE_LIMIT -> {
                val cooldown = (retryAfterMs ?: DEFAULT_COOLDOWN_MS)
                    .coerceIn(1_000L, RATE_LIMIT_COOLDOWN_CAP_MS)
                key.cooldownUntilMs = nowMs + cooldown
                key.failures += 1
            }
            Failure.SERVER -> {
                key.cooldownUntilMs = nowMs + SERVER_COOLDOWN_MS
                key.failures += 1
            }
        }
        key.currentWeight = 0L
        return pools[id].orEmpty().any { it.ref != keyRef && it.isHealthy(nowMs) }
    }

    @Synchronized
    fun reportSuccess(poolId: String, rawKey: String? = null) {
        val id = pool(poolId)
        val target = rawKey?.let { ref(it) } ?: lastSelected[id] ?: return
        val key = pools[id].orEmpty().firstOrNull { it.ref == target } ?: return
        key.successes += 1
        key.failures = 0
    }

    @Synchronized
    fun snapshot(poolId: String, nowMs: Long = System.currentTimeMillis()): Snapshot {
        val id = pool(poolId)
        val keys = pools[id].orEmpty()
        return Snapshot(
            poolId = id,
            size = keys.size,
            healthy = keys.count { it.isHealthy(nowMs) },
            cooling = keys.count { !it.disabled && it.cooldownUntilMs > nowMs },
            disabled = keys.count { it.disabled },
            keys = keys.map {
                KeyState(it.ref, it.weight, it.cooldownUntilMs, it.failures, it.successes, it.disabled)
            },
        )
    }

    fun line(s: Snapshot): String = buildString(260) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"pool\":\"").append(esc(s.poolId.take(64))).append('"')
        append(",\"size\":").append(s.size)
        append(",\"healthy\":").append(s.healthy)
        append(",\"cooling\":").append(s.cooling)
        append(",\"disabled\":").append(s.disabled)
        append(",\"refs\":\"").append(esc(s.keys.joinToString(",") { it.ref }.take(160))).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    private fun pool(poolId: String): String =
        poolId.trim().ifEmpty { "unnamed" }

    private fun esc(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n', '\r', '\t' -> sb.append(' ')
            else -> if (ch < ' ') sb.append(' ') else sb.append(ch)
        }
        return sb.toString()
    }
}
