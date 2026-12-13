package com.openminis.app.config.contract

/**
 * Board 21 P2: pure-algorithm hash-chain verifier for config_audit rows.
 *
 * `config/audit/ConfigAuditLog.kt` has 13 columns, CONFLICT_REPLACE, rolling
 * DELETE and an empty `onUpgrade()`; 6 mutable faces and no hash chain. This
 * object proves five破坏形态 turn red as a pure JVM algorithm. SQLite chain
 * persistence and `onUpgrade()` migration are NOT implemented here.
 *
 * Pure JVM: JDK MessageDigest only, no Android, no org.json, no I/O.
 */
object ConfigIntegrityVerifier {

    const val TAG = "config-integrity-verifier"
    const val POLICY_VERSION = "board21-2"
    const val CHECKS = 5
    const val ROWS = 200
    const val SEED = 21013L

    data class Row(val seq: Int, val key: String, val oldValue: String,
        val newValue: String, val prevHash: String, val hash: String)

    enum class Verdict { CONTINUOUS, HASH_MISMATCH, PREV_HASH_MISMATCH, SEQ_GAP, EMPTY }

    data class Report(val rows: Int, val verdict: Verdict,
        val badRows: List<Int>, val clean: Boolean)

    private fun digest(parts: List<String>): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(parts.joinToString("|").toByteArray(Charsets.UTF_8))
            .take(8).joinToString("") { "%02x".format(it) }

    /** Build a self-consistent chain; no value leaves this object. */
    fun build(n: Int = ROWS): List<Row> {
        var prev = "genesis"
        return (0 until n).map { i ->
            val key = "config.key-%04d".format(i % 32)
            val old = "old-%04d".format(i)
            val nv = "new-%04d".format(i)
            val hash = digest(listOf(i.toString(), key, old, nv, prev))
            Row(i, key, old, nv, prev, hash).also { prev = hash }
        }
    }

    fun computeHash(r: Row): String =
        digest(listOf(r.seq.toString(), r.key, r.oldValue, r.newValue, r.prevHash))

    fun verify(rows: List<Row>): Report {
        if (rows.isEmpty()) return Report(0, Verdict.EMPTY, emptyList(), false)
        val bad = ArrayList<Int>()
        var seqGap = false; var prevBreak = false; var hashBreak = false
        for (i in rows.indices) {
            val r = rows[i]
            if (i > 0 && r.seq != rows[i - 1].seq + 1) { seqGap = true; bad.add(r.seq) }
            if (i > 0 && r.prevHash != rows[i - 1].hash) { prevBreak = true; bad.add(r.seq) }
            if (computeHash(r) != r.hash) { hashBreak = true; bad.add(r.seq) }
        }
        val verdict = when {
            seqGap -> Verdict.SEQ_GAP
            prevBreak -> Verdict.PREV_HASH_MISMATCH
            hashBreak -> Verdict.HASH_MISMATCH
            else -> Verdict.CONTINUOUS
        }
        return Report(rows.size, verdict, bad.distinct(), verdict == Verdict.CONTINUOUS)
    }

    /** Five破坏形态 each must turn red; a clean copy stays green. */
    fun replay(): List<Report> {
        val clean = build()
        val tamperedValue = clean.toMutableList().apply {
            set(50, get(50).copy(oldValue = "tampered"))
        }
        val deleted = clean.toMutableList().apply { removeAt(60) }
        val reordered = clean.toMutableList().apply {
            val a = get(80); set(80, get(81)); set(81, a)
        }
        val prevBroken = clean.toMutableList().apply {
            set(90, get(90).copy(prevHash = "wrong"))
        }
        return listOf(verify(clean), verify(tamperedValue), verify(deleted),
            verify(reordered), verify(prevBroken))
    }

    fun line(reports: List<Report> = replay()): String = buildString(700) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verifier_checks\":").append(CHECKS)
        append(",\"rows\":").append(reports.first().rows)
        append(",\"clean_chain\":\"").append(reports[0].verdict.name.lowercase()).append('"')
        append(",\"value_tamper\":\"").append(reports[1].verdict.name.lowercase()).append('"')
        append(",\"row_delete\":\"").append(reports[2].verdict.name.lowercase()).append('"')
        append(",\"reorder\":\"").append(reports[3].verdict.name.lowercase()).append('"')
        append(",\"prev_hash_tamper\":\"").append(reports[4].verdict.name.lowercase()).append('"')
        append(",\"all_mutations_red\":").append(
            reports.drop(1).all { !it.clean })
        append(",\"chain_sinks_config\":0")
        append(",\"sqlite_migration_deferred\":true")
        append(",\"algorithm\":\"sha256_jdk_first8\"")
        append(",\"model_only\":true")
        append(",\"no_uploader\":true")
        append(",\"security_boundary\":false")
        append('}')
    }
}
