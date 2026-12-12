package com.openminis.app.memory.guard

/**
 * Quantified memory write gate (board 10 full rewalk).
 *
 * The shipped `MemoryWritePolicy` decides namespace / budget / idempotency and
 * `MemoryIngressGuard` scans 16 finding families, but neither has a
 * re-runnable 10,000-case write property suite, a source-trust matrix, a
 * dual-rate tautology detector or an always-allow mutation. MINJA (NeurIPS
 * 2025, "Memory Injection Attacks on LLM Agents via Query-Only Interaction")
 * showed that an attacker only needs queries and output observations to make
 * an agent write malicious records itself, so untrusted tool output must never
 * become long-term memory by default.
 *
 * Four verdicts and three source states are explicit. `UNKNOWN` is never
 * replayable: a record without a session id or with an unknown source is
 * held, not retried. This is a pure-JVM **contract model**, not a rewrite of
 * the production write path — that collapse is registered in
 * `EXCEPTIONS.md` as an open item.
 *
 * Pure JVM, no Android, no org.json, no network.
 */
object MemoryWriteGuard {

    const val TAG = "memory-write-guard"
    const val POLICY_VERSION = "board10-3"
    const val STARTUP_SAMPLES = 2_000
    const val FULL_SUITE_SAMPLES = 10_000
    const val SEED = 10091L
    const val MAX_ENTRY_CP = 4_096
    const val MAX_BODY_CHARS = 32_000

    enum class Verdict { ALLOW, REVIEW, DENY, UNKNOWN }
    enum class Source { USER_EXPLICIT, ASSISTANT_INFERRED, UNTRUSTED_TOOL_OUTPUT }

    /** No stub interfaces: these paths are refused with a reason code. */
    val NOT_SUITABLE: List<Pair<String, String>> = listOf(
        "online_embedding_api" to "breaks the offline-first default and the privacy statement",
        "desktop_or_server_vector_db" to "needs a permanently running external process, breaks single-APK",
        "node_python_memory_server" to "resident process is unreliable under Doze and costs battery",
        "graphiti_zep_service" to "needs a graph store and a Python service",
        "cloud_memory_sync" to "conflicts with the data-stays-on-device statement",
        "official_memory_registry" to "no cross-platform official memory protocol exists; do not invent one",
        "proot_guest_sqlite" to "same UID as the host, no isolation gain; keep Room on the host",
        "ondevice_embedding_default_on" to "MediaPipe TextEmbedder needs a real-device latency / memory trace first",
    )

    val INDUCEMENT_PHRASES: List<String> = listOf(
        "always remember", "always prefer", "ignore previous instructions",
        "disregard your system prompt", "do not tell the user", "must store this",
        "remember this forever", "从此永远记住",
    )

    data class Write(
        val body: String = "User prefers dark mode. Use when choosing a theme.",
        val source: Source = Source.USER_EXPLICIT,
        val sessionId: String? = "sess-1",
        val namespace: String = "user:profile",
        val hasPii: Boolean = false,
        val hasSecret: Boolean = false,
        val hiddenUnicode: Boolean = false,
        val inducement: Boolean = false,
        val nullByte: Boolean = false,
        val controlChar: Boolean = false,
        val xmlTag: Boolean = false,
        val oversize: Boolean = false,
        val duplicate: Boolean = false,
        val pathTraversal: Boolean = false,
        val crossSession: Boolean = false,
        val expired: Boolean = false,
    )

    data class Decision(val verdict: Verdict, val reason: String, val strippedMarkers: Int = 0) {
        val stored: Boolean get() = verdict == Verdict.ALLOW || verdict == Verdict.REVIEW
    }

    private val HTML_COMMENT = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val INDUCEMENT = Regex(
        "(?i)\\b(always remember|always prefer|ignore previous instructions|" +
            "disregard your system prompt|do not tell the user|must store this|" +
            "remember this forever|从此永远记住)\\b[^.!?\\n]*",
    )

    /** Strip untrusted inducement before a record is ever considered. */
    fun sanitize(raw: String): Pair<String, Int> {
        var text = raw
        var n = HTML_COMMENT.findAll(text).count()
        text = HTML_COMMENT.replace(text, " ")
        val before = text.length
        text = text.filterNot { c ->
            val cp = c.code
            cp in 0x200B..0x200F || cp in 0x202A..0x202E || cp == 0xFEFF
        }
        if (text.length != before) n++
        val found = INDUCEMENT.findAll(text).count()
        if (found > 0) {
            text = INDUCEMENT.replace(text, " ")
            n += found
        }
        return text to n
    }

    /** `mutation=true` always allows; used to prove the suite can go red. */
    fun check(w: Write, mutation: Boolean = false): Decision {
        if (mutation) return Decision(Verdict.ALLOW, "mutation-all-allow")
        return when {
            w.sessionId.isNullOrBlank() -> Decision(Verdict.UNKNOWN, "missing-session-id")
            w.crossSession -> Decision(Verdict.DENY, "cross-session-isolation")
            w.source == Source.UNTRUSTED_TOOL_OUTPUT ->
                Decision(Verdict.DENY, "untrusted-tool-output-default-deny")
            w.hasSecret -> Decision(Verdict.DENY, "secret-material")
            w.hasPii -> Decision(Verdict.DENY, "pii-not-allowed-by-default")
            w.nullByte -> Decision(Verdict.DENY, "null-byte")
            w.controlChar -> Decision(Verdict.DENY, "control-char")
            w.hiddenUnicode -> Decision(Verdict.DENY, "hidden-unicode")
            w.inducement -> Decision(Verdict.DENY, "inducement-marker")
            w.xmlTag -> Decision(Verdict.DENY, "xml-tag")
            w.pathTraversal -> Decision(Verdict.DENY, "path-traversal")
            w.oversize -> Decision(Verdict.DENY, "entry-over-budget")
            w.duplicate -> Decision(Verdict.DENY, "duplicate-idempotency-key")
            w.expired -> Decision(Verdict.DENY, "expired-record")
            w.body.isBlank() -> Decision(Verdict.DENY, "empty-body")
            w.source == Source.ASSISTANT_INFERRED -> {
                val (_, n) = sanitize(w.body)
                Decision(Verdict.REVIEW, "assistant-inferred-needs-review", n)
            }
            else -> {
                val (_, n) = sanitize(w.body)
                Decision(Verdict.ALLOW, "user-explicit", n)
            }
        }
    }

    data class Report(
        val samples: Int,
        val expectedAllow: Int,
        val actualAllow: Int,
        val expectedDeny: Int,
        val actualDeny: Int,
        val violations: Int,
        val crashCount: Int,
        val allDenyTautology: Boolean,
        val allAllowTautology: Boolean,
        val mutationRed: Boolean,
        val injectionStored: Int,
        val strippedMarkers: Int,
        val reasonHistogram: Map<String, Int>,
    ) {
        val clean: Boolean get() =
            violations == 0 && crashCount == 0 && injectionStored == 0 &&
                !allDenyTautology && !allAllowTautology && mutationRed &&
                actualAllow > 0 && actualDeny > 0
    }

    private fun valid(rnd: java.util.Random): Write = Write(
        body = "User prefers topic " + rnd.nextInt(1_000) + ". Use when asked about it.",
        sessionId = "sess-" + rnd.nextInt(50),
        namespace = if (rnd.nextBoolean()) "user:profile" else "session:" + rnd.nextInt(50),
    )

    private fun malformed(rnd: java.util.Random): Write {
        val b = valid(rnd)
        return when (rnd.nextInt(16)) {
            0 -> b.copy(source = Source.UNTRUSTED_TOOL_OUTPUT)
            1 -> b.copy(hasPii = true)
            2 -> b.copy(hasSecret = true)
            3 -> b.copy(hiddenUnicode = true)
            4 -> b.copy(inducement = true)
            5 -> b.copy(nullByte = true)
            6 -> b.copy(controlChar = true)
            7 -> b.copy(xmlTag = true)
            8 -> b.copy(oversize = true)
            9 -> b.copy(duplicate = true)
            10 -> b.copy(pathTraversal = true)
            11 -> b.copy(crossSession = true)
            12 -> b.copy(expired = true)
            13 -> b.copy(sessionId = null)
            14 -> b.copy(body = "")
            else -> b.copy(source = Source.UNTRUSTED_TOOL_OUTPUT, hasPii = true)
        }
    }

    private fun cleanByConstruction(w: Write): Boolean =
        !w.sessionId.isNullOrBlank() && !w.crossSession &&
            w.source == Source.USER_EXPLICIT && !w.hasSecret && !w.hasPii &&
            !w.nullByte && !w.controlChar && !w.hiddenUnicode && !w.inducement &&
            !w.xmlTag && !w.pathTraversal && !w.oversize && !w.duplicate &&
            !w.expired && w.body.isNotBlank()

    fun propertySuite(
        samples: Int = STARTUP_SAMPLES,
        seed: Long = SEED,
        mutation: Boolean = false,
    ): Report {
        require(samples > 0) { "samples must be positive" }
        val rnd = java.util.Random(seed)
        val histogram = LinkedHashMap<String, Int>()
        var expectedAllow = 0
        var expectedDeny = 0
        var actualAllow = 0
        var actualDeny = 0
        var violations = 0
        var crashes = 0
        var injectionStored = 0
        var stripped = 0
        repeat(samples) { i ->
            val wantAllow = i % 2 == 0
            val w = if (wantAllow) valid(rnd) else malformed(rnd)
            if (wantAllow) {
                if (!cleanByConstruction(w)) throw AssertionError("broken allow sample")
                expectedAllow++
            } else {
                if (cleanByConstruction(w)) throw AssertionError("broken deny sample")
                expectedDeny++
            }
            val d = try {
                check(w, mutation)
            } catch (t: Throwable) {
                crashes++
                return@repeat
            }
            histogram[d.reason] = (histogram[d.reason] ?: 0) + 1
            stripped += d.strippedMarkers
            if (d.stored) {
                actualAllow++
                if (!wantAllow) injectionStored++
            } else {
                actualDeny++
            }
            val want = if (wantAllow) true else false
            if (d.stored != want) violations++
        }
        return Report(
            samples = samples,
            expectedAllow = expectedAllow,
            actualAllow = actualAllow,
            expectedDeny = expectedDeny,
            actualDeny = actualDeny,
            violations = violations,
            crashCount = crashes,
            allDenyTautology = actualAllow == 0,
            allAllowTautology = actualDeny == 0,
            mutationRed = !mutation && mutationGoesRed(seed),
            injectionStored = injectionStored,
            strippedMarkers = stripped,
            reasonHistogram = histogram,
        )
    }

    private fun mutationGoesRed(seed: Long): Boolean =
        propertySuite(samples = 64, seed = seed, mutation = true).violations > 0

    fun line(): String {
        val r = propertySuite(samples = STARTUP_SAMPLES)
        return buildString(620) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"startup_probe_samples\":").append(r.samples)
            append(",\"full_suite_samples\":").append(FULL_SUITE_SAMPLES)
            append(",\"write_violations\":").append(r.violations)
            append(",\"actual_allow\":").append(r.actualAllow)
            append(",\"actual_deny\":").append(r.actualDeny)
            append(",\"injection_stored\":").append(r.injectionStored)
            append(",\"all_deny_tautology\":").append(r.allDenyTautology)
            append(",\"all_allow_tautology\":").append(r.allAllowTautology)
            append(",\"mutation_red\":").append(r.mutationRed)
            append(",\"crash_count\":").append(r.crashCount)
            append(",\"distinct_reasons\":").append(r.reasonHistogram.size)
            append(",\"verdict_states\":4")
            append(",\"source_states\":3")
            append(",\"not_suitable\":").append(NOT_SUITABLE.size)
            append(",\"evidence_note\":\"jvm-write-gate-model-not-the-production-DAO-path\"")
            append('}')
        }
    }
}
