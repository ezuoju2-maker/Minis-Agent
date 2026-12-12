package com.openminis.app.data.session.contract

/**
 * Board 13 P3-6: the local carrier for multi-device work, explicitly NOT
 * multi-device convergence.
 *
 * CRDT convergence needs an optimistic-replication sync plane, replica
 * identity, and a delivery path; a single on-device Room database with UUID
 * primary keys has none of these. This object implements only the two pieces
 * that CAN be built here and proven with pure-JVM property tests: a version
 * vector carrier (commutative / associative / idempotent merge) and a
 * forward-compatible root-field parser that tolerates unknown fields so an
 * older client is not locked out by a newer one.
 *
 * `doesNotClaimConvergence` is deliberately emitted on every line.
 *
 * Pure JVM: no Android, no org.json.
 */
object SessionReplicaCarrier {

    const val TAG = "session-replica-carrier"
    const val POLICY_VERSION = "board13-2"
    const val CORPUS_CASES = 1_000

    /** Known root keys; everything else must be tolerated, not rejected. */
    val KNOWN_ROOT_FIELDS = setOf(
        "schema", "session_id", "seq", "kind", "fingerprint", "parent_session_id")

    enum class Order { BEFORE, AFTER, EQUAL, CONCURRENT }

    data class VectorClock(val entries: Map<String, Long>) {
        init { require(entries.values.all { it >= 0L }) { "negative counter" } }
        fun counter(replica: String): Long = entries[replica] ?: 0L
    }

    data class ParseVerdict(
        val accepted: Boolean,
        val knownFields: Int,
        val unknownFields: Int,
        val reason: String,
    ) {
        val forwardCompatible: Boolean get() = accepted && unknownFields > 0
    }

    data class Report(
        val cases: Int,
        val commutative: Int,
        val associative: Int,
        val idempotent: Int,
        val concurrentDetected: Int,
        val forwardCompatible: Int,
        val violations: Int,
    ) {
        val algebraicLawsHold: Boolean get() = violations == 0 &&
            commutative == cases && associative == cases && idempotent == cases
        val doesNotClaimConvergence: Boolean get() = true
    }

    fun merge(a: VectorClock, b: VectorClock): VectorClock {
        val keys = a.entries.keys + b.entries.keys
        return VectorClock(keys.associateWith { k -> maxOf(a.counter(k), b.counter(k)) })
    }

    fun compare(a: VectorClock, b: VectorClock): Order {
        if (a.entries == b.entries) return Order.EQUAL
        var aNewer = false; var bNewer = false
        for (k in (a.entries.keys + b.entries.keys)) {
            val x = a.counter(k); val y = b.counter(k)
            if (x > y) aNewer = true
            if (y > x) bNewer = true
        }
        return when {
            aNewer && bNewer -> Order.CONCURRENT
            aNewer -> Order.AFTER
            bNewer -> Order.BEFORE
            else -> Order.EQUAL
        }
    }

    /** Unknown root fields are counted and tolerated, never a parse failure. */
    fun parseRootFields(raw: String): ParseVerdict {
        if (raw.isBlank()) return ParseVerdict(false, 0, 0, "empty-root")
        val fields = raw.split(',')
            .map { it.trim().substringBefore('=').trim() }
            .filter { it.isNotEmpty() }
        if (fields.isEmpty()) return ParseVerdict(false, 0, 0, "no-root-fields")
        val known = fields.count { it in KNOWN_ROOT_FIELDS }
        val unknown = fields.size - known
        return ParseVerdict(true, known, unknown,
            if (unknown == 0) "all-root-fields-known" else "unknown-root-fields-tolerated")
    }

    /**
     * 1,000 triples of clocks plus a forward-compat corpus. The merge must
     * satisfy commutativity, associativity and idempotence on every triple.
     */
    fun corpus(count: Int = CORPUS_CASES): Report {
        var comm = 0; var assoc = 0; var idem = 0; var concurrent = 0
        var fwd = 0; var violations = 0
        for (i in 0 until count) {
            val a = VectorClock(mapOf("r1" to (i % 7).toLong(), "r2" to (i % 5).toLong()))
            val b = VectorClock(mapOf("r1" to (i % 3).toLong(), "r3" to (i % 11).toLong()))
            val c = VectorClock(mapOf("r2" to (i % 13).toLong(), "r3" to (i % 2).toLong()))
            if (merge(a, b) == merge(b, a)) comm++ else violations++
            if (merge(merge(a, b), c) == merge(a, merge(b, c))) assoc++ else violations++
            if (merge(a, a) == a) idem++ else violations++
            if (compare(a, b) == Order.CONCURRENT) concurrent++
            val parsed = parseRootFields("schema=2,session_id=s-$i,seq=$i" +
                if (i % 4 == 0) ",future_field_from_newer_client=1" else "")
            if (parsed.forwardCompatible) fwd++
        }
        return Report(count, comm, assoc, idem, concurrent, fwd, violations)
    }

    fun line(r: Report = corpus()): String = buildString(320) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"cases\":").append(r.cases)
        append(",\"commutative\":").append(r.commutative)
        append(",\"associative\":").append(r.associative)
        append(",\"idempotent\":").append(r.idempotent)
        append(",\"concurrent_detected\":").append(r.concurrentDetected)
        append(",\"forward_compatible\":").append(r.forwardCompatible)
        append(",\"violations\":").append(r.violations)
        append(",\"algebraic_laws_hold\":").append(r.algebraicLawsHold)
        append(",\"does_not_claim_convergence\":").append(r.doesNotClaimConvergence)
        append(",\"security_boundary\":false")
        append('}')
    }
}
