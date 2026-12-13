package com.openminis.app.diagnostics.contract

/**
 * Board 20 P0: audit-chain rotation continuity as a pure JVM model.
 *
 * `LogRetentionGuard` bounds TTL / count / bytes, but the moment the 2 MiB
 * audit file rotates, `prev_hash / chain_seq` continuity was unspecified.
 * This model proves the continuation rule and that a broken link turns red;
 * it does not touch the shipped audit writer or any file.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object AuditRotationLinker {

    const val TAG = "audit-rotation-linker"
    const val POLICY_VERSION = "board20-2"
    const val ROTATE_BYTES = 2 * 1024 * 1024
    const val ROWS_PER_SEGMENT = 200
    const val SEGMENTS = 4
    const val SEED = 20011L

    data class Row(val seq: Int, val prevHash: String, val hash: String)

    enum class Verdict { CONTINUOUS, SEQ_GAP, HASH_BREAK, NOOP }

    data class Report(
        val segments: Int,
        val rows: Int,
        val verdict: Verdict,
        val gaps: Int,
        val breaks: Int,
        val continued: Boolean,
        val mutationRed: Boolean,
    ) {
        val clean: Boolean get() =
            verdict == Verdict.CONTINUOUS && gaps == 0 && breaks == 0 &&
                continued && mutationRed
    }

    private fun hashOf(seq: Int): String =
        java.lang.String.format(java.util.Locale.US, "%08x",
            (seq.toLong() * 2654435761L + 0x5bd1e995L) % 0x100000000L)

    /** Build SEGMENTS segments; the last hash of n becomes the first prev of n+1. */
    fun build(segments: Int = SEGMENTS, rowsPerSegment: Int = ROWS_PER_SEGMENT,
        mutate: Boolean = false): List<Row> {
        val out = ArrayList<Row>(segments * rowsPerSegment)
        var prev = "genesis"
        var seq = 0
        repeat(segments) { s ->
            repeat(rowsPerSegment) { k ->
                val h = hashOf(seq)
                out.add(Row(seq, prev, h))
                prev = h
                seq++
                if (mutate && s == segments / 2 && k == rowsPerSegment / 2) {
                    seq++
                    prev = "tampered"
                }
            }
        }
        return out
    }

    fun verify(rows: List<Row>): Report {
        if (rows.isEmpty()) return Report(0, 0, Verdict.NOOP, 0, 0, false, false)
        var gaps = 0; var breaks = 0
        for (i in 1 until rows.size) {
            if (rows[i].seq != rows[i - 1].seq + 1) gaps++
            if (rows[i].prevHash != rows[i - 1].hash) breaks++
        }
        val verdict = when {
            gaps > 0 -> Verdict.SEQ_GAP
            breaks > 0 -> Verdict.HASH_BREAK
            else -> Verdict.CONTINUOUS
        }
        return Report(SEGMENTS, rows.size, verdict, gaps, breaks,
            verdict == Verdict.CONTINUOUS, false)
    }

    /** Computed outside verify() to keep the checker recursion-free. */
    fun mutationRed(): Boolean =
        verify(build(mutate = true)).verdict != Verdict.CONTINUOUS &&
            verify(build()).verdict == Verdict.CONTINUOUS

    fun line(rows: List<Row> = build()): String {
        val r = verify(rows).copy(mutationRed = mutationRed())
        return buildString(560) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"rotate_bytes\":").append(ROTATE_BYTES)
        append(",\"segments\":").append(r.segments)
        append(",\"rows\":").append(r.rows)
        append(",\"verdict\":\"").append(r.verdict.name.lowercase()).append('"')
        append(",\"seq_gaps\":").append(r.gaps)
        append(",\"hash_breaks\":").append(r.breaks)
        append(",\"continued\":").append(r.continued)
        append(",\"mutation_red\":").append(r.mutationRed)
        append(",\"clean\":").append(r.clean)
        append(",\"hash_in_audit\":false")
        append(",\"model_only\":true")
        append(",\"no_uploader\":true")
        append(",\"security_boundary\":false")
        append('}')
        }
    }
}
