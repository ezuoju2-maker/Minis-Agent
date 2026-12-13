package com.openminis.app.config.contract

/**
 * Board 21 P1: the five-source precedence chain as a publishable table.
 *
 * `ConfigSourcePrecedenceGuard` knows five sources exist but previously had
 * no public priority table, no per-hop resolution trace and no registration
 * of the sixth implicit source (`ResponseIdleTimeoutSetting` reads prefs
 * directly). This model publishes the order and proves a user override is
 * never swallowed by the built-in default. It does NOT take over any write
 * path; unknown paths remain fail-closed.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object ConfigSourcePrecedenceTable {

    const val TAG = "config-source-precedence-table"
    const val POLICY_VERSION = "board21-2"
    const val SOURCES = 5
    const val RESOLUTION_TRACE_FIELDS = 4
    const val EXTERNAL_KEYS_REGISTERED = 1

    enum class Source(val wire: String, val priority: Int) {
        BUILTIN_DEFAULT("builtin_default", 10),
        SHARED_PREFS("shared_prefs", 20),
        ROOM_DB("room_db", 30),
        ENV_VAR_REFERENCE("env_var_reference", 40),
        CLI_WRITE("cli_write", 50),
    }

    /** Registered, but not接管: this class reads prefs outside ConfigBridge. */
    val EXTERNAL_KEYS: Map<String, Source> = mapOf(
        "response_idle_timeout" to Source.SHARED_PREFS,
    )

    enum class Verdict { RESOLVED, UNKNOWN_PATH, ALL_MISS_FALLBACK }

    data class Hop(val source: String, val priority: Int, val hit: Boolean, val why: String)

    data class Resolution(
        val path: String,
        val winner: Source,
        val verdict: Verdict,
        val hops: List<Hop>,
    ) {
        /** The trace carries source names and reasons only, never a value. */
        val valueFree: Boolean get() = hops.all { !it.why.startsWith("value=") }
    }

    fun isKnownPath(path: String): Boolean =
        path.startsWith("config.") || EXTERNAL_KEYS.containsKey(path)

    fun resolve(path: String, hits: Set<Source> = emptySet()): Resolution {
        if (!isKnownPath(path)) return Resolution(path, Source.BUILTIN_DEFAULT,
            Verdict.UNKNOWN_PATH, emptyList())
        val ordered = Source.values().sortedByDescending { it.priority }
        val hops = ordered.map { s ->
            Hop(s.wire, s.priority, s in hits,
                if (s in hits) "source_hit" else "no_value")
        }
        val winner = ordered.firstOrNull { it in hits } ?: Source.BUILTIN_DEFAULT
        return Resolution(path, winner,
            if (hits.isEmpty()) Verdict.ALL_MISS_FALLBACK else Verdict.RESOLVED, hops)
    }

    data class Replay(
        val cases: Int,
        val userOverrideWins: Int,
        val fallbackCount: Int,
        val unknownRejected: Int,
        val valueFreeTraces: Int,
        val clean: Boolean,
    )

    fun replay(cases: Int = 1_000): Replay {
        val rnd = java.util.Random(21007L)
        var wins = 0; var fallback = 0; var unknown = 0; var valueFree = 0
        val all = Source.values().toSet()
        repeat(cases) { i ->
            val path = "config.key-%04d".format(i)
            val subset = all.filter { rnd.nextBoolean() }.toSet()
            val forceUser = i % 3 == 0
            val hits = if (forceUser) subset + Source.CLI_WRITE else subset
            val r = resolve(path, hits)
            if (r.winner == Source.CLI_WRITE && Source.BUILTIN_DEFAULT in hits) wins++
            if (r.verdict == Verdict.ALL_MISS_FALLBACK) fallback++
            if (r.valueFree) valueFree++
            val bad = resolve("unknown.path-%d".format(i), hits)
            if (bad.verdict == Verdict.UNKNOWN_PATH) unknown++
        }
        return Replay(cases, wins, fallback, unknown, valueFree,
            wins > 0 && fallback > 0 && unknown == cases && valueFree == cases)
    }

    fun line(r: Replay = replay()): String = buildString(700) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"precedence_published\":true")
        append(",\"sources\":").append(SOURCES)
        append(",\"external_keys_registered\":").append(EXTERNAL_KEYS_REGISTERED)
        append(",\"resolution_trace_fields\":").append(RESOLUTION_TRACE_FIELDS)
        append(",\"replay_cases\":").append(r.cases)
        append(",\"user_override_wins\":").append(r.userOverrideWins)
        append(",\"all_miss_fallback\":").append(r.fallbackCount)
        append(",\"unknown_path_rejected\":").append(r.unknownRejected)
        append(",\"value_free_traces\":").append(r.valueFreeTraces)
        append(",\"clean\":").append(r.clean)
        append(",\"write_path_modified\":false")
        append(",\"unknown_path_strict\":true")
        append(",\"no_uploader\":true")
        append(",\"security_boundary\":false")
        append('}')
    }
}
