package com.openminis.app.tools

/**
 * Single-writer lease per target for a parallel tool batch.
 *
 * The dispatcher runs tool slots concurrently. Reads can share a wave, but two
 * writes to the same file, or a read and a write to the same file, must not.
 * Without an explicit lease the last writer wins and a read may observe a
 * half-written file. This planner assigns each call a wave number from the
 * preceding conflicting calls, so the same-target writes are serialised while
 * unrelated targets stay parallel.
 *
 * Pure JVM, deterministic: the same batch always produces the same waves.
 */
object TargetWriteLease {

    const val TAG = "tool-lease"
    const val POLICY_VERSION = "board03-1"

    data class Call(
        val id: String,
        val tool: String,
        val target: String,
        val write: Boolean,
    )

    data class Plan(
        val waves: List<List<Int>>,
        val writers: Int,
        val readers: Int,
        val leasedTargets: Int,
        val interleavings: Int,
    ) {
        val clean: Boolean get() = interleavings == 0
    }

    /** Two calls conflict when their targets match and at least one writes. */
    private fun conflicts(a: Call, b: Call): Boolean =
        a.target.isNotBlank() && a.target == b.target && (a.write || b.write)

    /** Pull a path-like argument out of a tool-call JSON string, without a regex. */
    fun targetFromArgs(raw: String): String {
        for (key in listOf("path", "file", "target")) {
            val at = raw.indexOf("\"$key\"")
            if (at < 0) continue
            val colon = raw.indexOf(':', at + key.length + 2)
            if (colon < 0) continue
            val q1 = raw.indexOf('"', colon + 1)
            if (q1 < 0) continue
            val q2 = raw.indexOf('"', q1 + 1)
            if (q2 > q1) return raw.substring(q1 + 1, q2).take(256)
        }
        return ""
    }

    fun plan(calls: List<Call>): Plan {
        if (calls.isEmpty()) return Plan(emptyList(), 0, 0, 0, 0)
        val waveOf = IntArray(calls.size)
        for (i in calls.indices) {
            var w = 0
            for (j in 0 until i) {
                if (conflicts(calls[i], calls[j])) w = maxOf(w, waveOf[j] + 1)
            }
            waveOf[i] = w
        }
        val maxWave = waveOf.maxOrNull() ?: 0
        val waves = (0..maxWave).map { w -> waveOf.indices.filter { waveOf[it] == w } }
            .filter { it.isNotEmpty() }
        var interleavings = 0
        for (wave in waves) {
            for (x in wave.indices) {
                for (y in x + 1 until wave.size) {
                    if (conflicts(calls[wave[x]], calls[wave[y]])) interleavings++
                }
            }
        }
        return Plan(
            waves = waves,
            writers = calls.count { it.write },
            readers = calls.count { !it.write },
            leasedTargets = calls.map { it.target }.filter { it.isNotBlank() }.distinct().size,
            interleavings = interleavings,
        )
    }

    /**
     * Runtime hook: the indices this call must wait for before it may start.
     * The dispatcher already waits for coarse writer-before-reader ordering;
     * this adds the per-target conflicts that a name-only rule cannot see.
     */
    /**
     * Compute every call's predecessors once. Calling [predecessors] inside the
     * dispatcher for each slot re-runs the O(n²) plan every time; a batch of n
     * slots would cost O(n³). A single map keeps the same answer at O(n²).
     */
    fun predecessorMap(calls: List<Call>): Map<Int, List<Int>> {
        if (calls.isEmpty()) return emptyMap()
        val plan = plan(calls)
        val waveOf = IntArray(calls.size)
        plan.waves.forEachIndexed { w, members -> members.forEach { i -> waveOf[i] = w } }
        return calls.indices.associateWith { i ->
            (0 until i).filter { j ->
                conflicts(calls[j], calls[i]) && waveOf[j] < waveOf[i]
            }
        }
    }

    fun predecessors(calls: List<Call>, index: Int): List<Int> {
        if (index !in calls.indices) return emptyList()
        return predecessorMap(calls)[index].orEmpty()
    }

    /** Bounded NDJSON summary for the run report. */
    fun line(p: Plan): String = buildString(200) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"waves\":").append(p.waves.size)
        append(",\"writers\":").append(p.writers)
        append(",\"readers\":").append(p.readers)
        append(",\"leased_targets\":").append(p.leasedTargets)
        append(",\"interleavings\":").append(p.interleavings)
        append(",\"clean\":").append(p.clean)
        append('}')
    }
}
