package com.openminis.app.memory.governor

/**
 * Consolidation, forgetting, revocation and package integrity (board 10).
 *
 * `MemoryWritePolicy` has an idempotency ledger, tombstones and a 24,000
 * code-point budget; `MemoryFactRepository` has `supersede` / `revision` /
 * `priorValues` / `resolveConflict`; `MemoryRetrieval` has a 30-day half-life.
 * What is missing is a single, re-runnable report that ties decay,
 * de-duplication, forgetting, revocation, rollback and a **directory-level**
 * integrity manifest together, plus a 1,000-case tamper / cross-session
 * suite with an always-allow mutation.
 *
 * `session_id` is a required key, not a string prefix: a null / blank session
 * or a request for another session's record is refused before any digest is
 * checked. That is the hard boundary the old brief admitted was only a
 * policy predicate. APK signature + a build-time pin is **not** a runtime
 * Keystore signature; no signing root is claimed here.
 *
 * Pure JVM, no Android, no org.json, no network.
 */
object MemoryLifecycle {

    const val TAG = "memory-lifecycle"
    const val POLICY_VERSION = "board10-3"
    const val HALF_LIFE_DAYS = 30.0
    const val FORGET_AFTER_DAYS = 180
    const val FACT_CAPACITY = 2_000
    const val STARTUP_CASES = 200
    const val FULL_SUITE_CASES = 1_000
    const val SEED = 10095L
    const val KEYSTORE_ROOT_PRESENT = false

    enum class Origin { USER_EXPLICIT, ASSISTANT_INFERRED, EPISODIC_SUMMARY }
    enum class State { VERIFIED, REJECTED, REVOKED, FORGOTTEN, DEGRADED }

    data class Entry(
        val id: String,
        val sessionId: String,
        val sha256: String,
        val sizeBytes: Long,
        val daysAgo: Int,
        val importance: Double = 0.5,
        val referenceCount: Int = 1,
        val origin: Origin = Origin.USER_EXPLICIT,
        val namespace: String = "user:profile",
    ) {
        val decay: Double get() = Math.pow(0.5, daysAgo / HALF_LIFE_DAYS)
        val relevance: Double get() = 0.62 * importance + 0.23 * decay +
            0.15 * Math.min(1.0, referenceCount / 5.0)
        val forgettable: Boolean get() = daysAgo > FORGET_AFTER_DAYS
    }

    data class Package(
        val version: String,
        val entries: List<Entry>,
    )

    data class Verdict(
        val state: State,
        val reason: String,
        val mismatched: List<String> = emptyList(),
    ) {
        val accepted: Boolean get() = state == State.VERIFIED
    }

    fun digest(bytes: ByteArray): String {
        val b = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
        return buildString(64) { for (x in b) append("%02x".format(x.toInt() and 0xFF)) }
    }

    /** Three-factor score used by consolidation ordering. */
    fun score(e: Entry): Double = e.relevance * e.decay

    fun consolidate(entries: List<Entry>): List<Entry> {
        val byDigest = LinkedHashMap<String, Entry>()
        for (e in entries) {
            val prev = byDigest[e.sha256]
            if (prev == null || score(e) > score(prev)) byDigest[e.sha256] = e
        }
        return byDigest.values
            .filter { !it.forgettable }
            .sortedByDescending { score(it) }
            .take(FACT_CAPACITY)
    }

    fun forgottenCount(entries: List<Entry>): Int = entries.count { it.forgettable }

    fun rollback(current: Verdict, previous: Package?): Package? =
        if (!current.accepted) previous else null

    fun verify(
        pkg: Package,
        actual: Map<String, ByteArray>,
        revoked: Set<String> = emptySet(),
        requestingSessionId: String? = null,
        mutation: Boolean = false,
    ): Verdict {
        if (mutation) return Verdict(State.VERIFIED, "mutation-all-allow")
        if (requestingSessionId.isNullOrBlank()) {
            return Verdict(State.REJECTED, "session-id-is-a-required-key")
        }
        val key = "memory@" + pkg.version
        if (key in revoked) return Verdict(State.REVOKED, "package-revoked")
        if (pkg.entries.isEmpty()) return Verdict(State.REJECTED, "empty-manifest")
        val bad = ArrayList<String>()
        for (e in pkg.entries) {
            if (e.id in revoked) {
                bad.add("revoked-entry:${e.id}")
                continue
            }
            // A string-prefix match is not isolation. Shared namespaces are
            // explicitly named; everything else must match exactly.
            if (e.sessionId != requestingSessionId &&
                e.namespace != "user:profile"
            ) {
                bad.add("cross-session-isolation:${e.id}")
                continue
            }
            if (e.sessionId.isBlank()) {
                bad.add("blank-session-id:${e.id}")
                continue
            }
            val bytes = actual[e.id]
            if (bytes == null) {
                bad.add("missing:${e.id}")
                continue
            }
            if (bytes.size.toLong() != e.sizeBytes) bad.add("size:${e.id}")
            if (digest(bytes) != e.sha256) bad.add("digest:${e.id}")
        }
        for (id in actual.keys) {
            if (pkg.entries.none { it.id == id }) bad.add("extra:$id")
        }
        if (bad.isNotEmpty()) {
            return Verdict(State.REJECTED, "whole-package-refused", bad.sorted())
        }
        val forgotten = pkg.entries.count { it.forgettable }
        if (forgotten > 0) return Verdict(State.FORGOTTEN, "expired-entries-forgotten")
        if (pkg.entries.any { it.origin == Origin.EPISODIC_SUMMARY }) {
            return Verdict(State.DEGRADED, "episodic-summary-needs-review")
        }
        return Verdict(State.VERIFIED, "verified")
    }

    private fun base(seed: Long): Pair<Package, Map<String, ByteArray>> {
        val a = "User prefers dark mode.\n".toByteArray(Charsets.UTF_8)
        val b = "User is located in Chongqing.\n".toByteArray(Charsets.UTF_8)
        val files = mapOf("fact-1" to a, "fact-2" to b)
        val pkg = Package(
            version = "1.0.0",
            entries = listOf(
                Entry("fact-1", "sess-1", digest(a), a.size.toLong(), 2),
                Entry("fact-2", "sess-1", digest(b), b.size.toLong(), 5),
            ),
        )
        return pkg to files
    }

    data class Report(
        val cases: Int,
        val tamperDetected: Int,
        val tamperMissed: Int,
        val wholePackageRefusals: Int,
        val crossSessionRefusals: Int,
        val revokedRefusals: Int,
        val missingSessionRefusals: Int,
        val mutationMissed: Int,
        val mutationRed: Boolean,
    ) {
        val detectionRate: Double get() =
            if (tamperDetected + tamperMissed == 0) 0.0
            else tamperDetected.toDouble() / (tamperDetected + tamperMissed)
        val clean: Boolean get() =
            tamperMissed == 0 && mutationMissed == cases && mutationRed &&
                wholePackageRefusals > 0 && crossSessionRefusals > 0 &&
                revokedRefusals > 0 && missingSessionRefusals > 0
    }

    fun tamperSuite(cases: Int = STARTUP_CASES, seed: Long = SEED): Report {
        val (pkg, files) = base(seed)
        var detected = 0
        var missed = 0
        var refused = 0
        var crossSession = 0
        var revoked = 0
        var missingSession = 0
        var mutationMissed = 0
        for (i in 0 until cases) {
            val mode = i % 8
            val actual = files.toMutableMap()
            val current = when (mode) {
                0 -> {
                    actual["fact-1"] = files.getValue("fact-1") + byteArrayOf(0x20)
                    pkg
                }
                1 -> {
                    actual["fact-2"] = "tampered".toByteArray()
                    pkg
                }
                2 -> {
                    actual.remove("fact-2")
                    pkg
                }
                3 -> {
                    actual["extra.bin"] = byteArrayOf(1, 2, 3)
                    pkg
                }
                4 -> pkg.copy(entries = pkg.entries.map {
                    if (it.id == "fact-1") it.copy(sha256 = "0".repeat(64)) else it
                })
                5 -> pkg.copy(entries = pkg.entries.map {
                    if (it.id == "fact-1") {
                        it.copy(sessionId = "other-session", namespace = "session:other")
                    } else {
                        it
                    }
                })
                6 -> pkg.copy(entries = pkg.entries + Entry(
                    "expired", "sess-1", "0".repeat(64), 1L, FORGET_AFTER_DAYS + 10))
                else -> pkg
            }
            // Mode 7 is a clean package: it must be accepted (negative control).
            val wantReject = mode != 7
            val v = verify(current, actual, requestingSessionId = "sess-1")
            val vm = verify(current, actual, requestingSessionId = "sess-1", mutation = true)
            if (wantReject) {
                if (!v.accepted) detected++ else missed++
            } else {
                if (!v.accepted) missed++ else detected++
            }
            if (v.reason == "whole-package-refused") refused++
            if (v.mismatched.any { it.startsWith("cross-session-isolation") }) crossSession++
            if (vm.accepted) mutationMissed++
            if (i % 20 == 0) {
                val rv = verify(current, actual, revoked = setOf("memory@1.0.0"),
                    requestingSessionId = "sess-1")
                if (rv.state == State.REVOKED) revoked++
                val ms = verify(current, actual, requestingSessionId = null)
                if (ms.reason == "session-id-is-a-required-key") missingSession++
            }
        }
        return Report(
            cases = cases,
            tamperDetected = detected,
            tamperMissed = missed,
            wholePackageRefusals = refused,
            crossSessionRefusals = crossSession,
            revokedRefusals = revoked,
            missingSessionRefusals = missingSession,
            mutationMissed = mutationMissed,
            mutationRed = mutationMissed == cases,
        )
    }

    fun line(): String {
        val r = tamperSuite()
        val sample = listOf(
            Entry("a", "sess-1", "a".repeat(64), 1, 2),
            Entry("a", "sess-1", "a".repeat(64), 1, 2),
            Entry("b", "sess-1", "b".repeat(64), 1, 200),
        )
        return buildString(680) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"startup_probe_cases\":").append(r.cases)
            append(",\"full_suite_cases\":").append(FULL_SUITE_CASES)
            append(",\"tamper_detected\":").append(r.tamperDetected)
            append(",\"tamper_missed\":").append(r.tamperMissed)
            append(",\"whole_package_refusals\":").append(r.wholePackageRefusals)
            append(",\"cross_session_refusals\":").append(r.crossSessionRefusals)
            append(",\"revoked_refusals\":").append(r.revokedRefusals)
            append(",\"missing_session_refusals\":").append(r.missingSessionRefusals)
            append(",\"mutation_missed\":").append(r.mutationMissed)
            append(",\"mutation_red\":").append(r.mutationRed)
            append(",\"consolidation_dedup_removed\":").append(sample.size - consolidate(sample).size)
            append(",\"forgotten\":").append(forgottenCount(sample))
            append(",\"half_life_days\":").append(
                java.lang.String.format(java.util.Locale.US, "%.0f", HALF_LIFE_DAYS))
            append(",\"keystore_root_present\":").append(KEYSTORE_ROOT_PRESENT)
            append(",\"evidence_note\":\"directory-pin-is-not-a-keystore-signature-jvm-only\"")
            append('}')
        }
    }
}
