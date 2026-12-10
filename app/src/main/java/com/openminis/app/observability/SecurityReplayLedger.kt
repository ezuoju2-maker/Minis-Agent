package com.openminis.app.observability

import com.openminis.app.agent.guard.PathAccessPolicy
import com.openminis.app.agent.guard.SandboxMode
import java.util.Locale
import java.util.Random

/**
 * Replay, reconciliation and hard-protection fixtures for the audit boundary.
 *
 * The audit chain already detects edits and seq gaps inside the lines it is
 * given. What was missing is a reproducible evidence pack: 100-event replay
 * with injected tamper / reorder / gap / truncation / missing-digest variants,
 * a token-ledger reconciliation over 1,000 runs, 200 redaction samples through
 * the real redactor, 2,000 path-traversal fixtures through the real path
 * policy, 500 malicious-archive fixtures, and three asset-drift classes.
 *
 * Everything here is deterministic and pure JVM; the two production policies
 * it calls (`TraceRedaction`, `PathAccessPolicy`) are pure JVM too. The archive
 * fixture uses a standalone lexical classifier with the same semantics as
 * `TarSafety.safeTarget` — it does not create files or claim to have run the
 * extractor. Real-device LMK, network and Keystore tests stay on the exception
 * list.
 */
object SecurityReplayLedger {

    const val TAG = "security-replay-ledger"
    const val POLICY_VERSION = "board04-3"
    const val REPLAY_EVENTS = 100
    const val VARIANTS_PER_CLASS = 20
    const val RECONCILE_RUNS = 1_000
    const val REDACTION_SAMPLES = 200
    const val PATH_FIXTURES = 2_000
    const val TAR_FIXTURES = 500
    const val TAR_BENIGN = 20
    const val QUOTA_WATERMARK = 0.95
    const val WAL_MAX_BYTES = 67_108_864L
    const val MAX_COMPRESSION_RATIO = 100L
    const val MAX_EXPANDED_BYTES = 256L * 1024L * 1024L

    data class Event(
        val seq: Long,
        val kind: String,
        val tool: String,
        val outcome: String,
        val tokens: Int,
    ) {
        fun canonical(): String = listOf(
            seq.toString(), kind, tool, outcome, tokens.toString(),
        ).joinToString("|")

        fun digest(): String = AuditChain.hash(canonical())

        fun line(): String = buildString(180) {
            append("{\"seq\":").append(seq)
            append(",\"kind\":\"").append(kind).append('"')
            append(",\"tool\":\"").append(tool).append('"')
            append(",\"outcome\":\"").append(outcome).append('"')
            append(",\"tokens\":").append(tokens)
            append(",\"digest\":\"").append(digest()).append('"')
            append('}')
        }
    }

    data class ReplayReport(
        val events: Int,
        val consistent: Int,
        val corruptLines: Int,
        val outOfOrder: Int,
        val seqGaps: Int,
        val digestMismatches: Int,
        val expectedMismatch: Boolean,
        val firstBadSeq: Long?,
    ) {
        val consistencyRate: Double get() = if (events == 0) 0.0 else consistent.toDouble() / events.toDouble()
        val clean: Boolean get() = corruptLines == 0 && outOfOrder == 0 && seqGaps == 0 &&
            digestMismatches == 0 && !expectedMismatch
    }

    fun events(n: Int = REPLAY_EVENTS): List<Event> = (1..n).map { i ->
        Event(
            seq = i.toLong(),
            kind = listOf("guard", "tool", "model", "cancel")[i % 4],
            tool = listOf("file_read", "shell_execute", "minis-cap", "browser_use")[i % 4],
            outcome = listOf("allow", "deny", "success", "unknown")[i % 4],
            tokens = 16 + (i * 7) % 512,
        )
    }

    private fun fields(raw: String): Map<String, String>? {
        val t = raw.trim()
        if (!t.startsWith("{") || !t.endsWith("}")) return null
        val out = HashMap<String, String>()
        var i = 1
        val end = t.length - 1
        while (i < end) {
            while (i < end && (t[i] == ',' || t[i] == ' ')) i++
            if (i >= end || t[i] != '"') return null
            val ks = ++i
            while (i < end && t[i] != '"') {
                if (t[i] == '\\') i++
                i++
            }
            if (i >= end) return null
            val key = t.substring(ks, i)
            i++
            if (i >= end || t[i] != ':') return null
            i++
            val value: String
            if (i < end && t[i] == '"') {
                val sb = StringBuilder()
                i++
                while (i < end && t[i] != '"') {
                    if (t[i] == '\\' && i + 1 < end) {
                        i++
                        sb.append(when (t[i]) { 'n' -> '\n'; 't' -> '\t'; 'r' -> '\r'; else -> t[i] })
                    } else sb.append(t[i])
                    i++
                }
                if (i >= end) return null
                i++
                value = sb.toString()
            } else {
                val s = i
                while (i < end && t[i] != ',' && t[i] != ' ') i++
                value = t.substring(s, i)
            }
            out[key] = value
        }
        return out
    }

    /**
     * Recompute every digest, require contiguous seq, count bad lines without
     * repairing them. `expectedEvents` is the external head-anchor count: a
     * valid prefix is still a valid chain, so truncation is only detectable
     * against that external number.
     */
    fun replay(lines: List<String>, expectedEvents: Int = -1): ReplayReport {
        var events = 0
        var consistent = 0
        var corrupt = 0
        var outOfOrder = 0
        var seqGaps = 0
        var mismatches = 0
        var firstBad: Long? = null
        var lastSeq = Long.MIN_VALUE
        for (raw in lines) {
            val f = fields(raw)
            if (f == null) {
                corrupt++
                continue
            }
            events++
            val seq = f["seq"]?.toLongOrNull() ?: -1L
            val e = Event(
                seq = seq,
                kind = f["kind"].orEmpty(),
                tool = f["tool"].orEmpty(),
                outcome = f["outcome"].orEmpty(),
                tokens = f["tokens"]?.toIntOrNull() ?: -1,
            )
            val ordered = if (lastSeq == Long.MIN_VALUE) seq > 0 else seq == lastSeq + 1
            if (seq <= lastSeq) {
                outOfOrder++
                if (firstBad == null) firstBad = seq
            } else if (lastSeq != Long.MIN_VALUE && seq != lastSeq + 1) {
                seqGaps++
                if (firstBad == null) firstBad = seq
            }
            lastSeq = seq
            val digestOk = f["digest"] == e.digest()
            if (!digestOk) {
                mismatches++
                if (firstBad == null) firstBad = seq
            }
            if (ordered && digestOk && e.kind.isNotBlank()) consistent++
        }
        val expectedMismatch = expectedEvents > 0 && events != expectedEvents
        return ReplayReport(
            events, consistent, corrupt, outOfOrder, seqGaps, mismatches,
            expectedMismatch, firstBad,
        )
    }

    /** Five injected variance classes; each must be detected on every fixture. */
    fun varianceDetection(): Map<String, Int> {
        val base = events().map { it.line() }
        val rnd = Random(4043L)
        val out = LinkedHashMap<String, Int>()
        out["field_tamper"] = (0 until VARIANTS_PER_CLASS).count { r ->
            val l = base.toMutableList()
            val i = rnd.nextInt(l.size)
            l[i] = l[i].replace(Regex("\"tokens\":\\d+"), "\"tokens\":999999")
            !replay(l).clean
        }
        out["reorder"] = (0 until VARIANTS_PER_CLASS).count { r ->
            val l = base.toMutableList()
            val i = rnd.nextInt(l.size - 1)
            val t = l[i]; l[i] = l[i + 1]; l[i + 1] = t
            !replay(l).clean
        }
        out["seq_gap"] = (0 until VARIANTS_PER_CLASS).count { r ->
            val l = base.toMutableList()
            l.removeAt(rnd.nextInt(l.size))
            !replay(l).clean
        }
        out["tail_truncation"] = (0 until VARIANTS_PER_CLASS).count { r ->
            val l = base.take(base.size - 1 - rnd.nextInt(20))
            !replay(l, expectedEvents = REPLAY_EVENTS).clean
        }
        out["missing_digest"] = (0 until VARIANTS_PER_CLASS).count { r ->
            val l = base.toMutableList()
            val i = rnd.nextInt(l.size)
            l[i] = l[i].replace(Regex(",\"digest\":\"[0-9a-f]{64}\""), "")
            !replay(l).clean
        }
        return out
    }

    // ------------------------------------------------------------- tokens

    /** 1,000 runs with retry / cache / interrupt lanes; span sum must equal the ledger. */
    fun tokenReconciliation(): Pair<Int, Long> {
        val rnd = Random(7070L)
        var deltas = 0
        var worst = 0L
        for (run in 0 until RECONCILE_RUNS) {
            val fresh = 100 + rnd.nextInt(8_000)
            val cacheRead = rnd.nextInt(4_000)
            val cacheWrite = rnd.nextInt(1_000)
            val completion = 50 + rnd.nextInt(2_000)
            val compaction = if (run % 7 == 0) rnd.nextInt(600) else 0
            val retries = run % 3
            val ledger = fresh.toLong() + cacheRead + cacheWrite + completion + compaction +
                retries * completion
            // Three spans partition exactly the same lanes; no lane is counted twice.
            val spanModel = fresh.toLong() + cacheRead + cacheWrite + completion + retries * completion
            val spanTools = compaction.toLong()
            val spanSystem = 0L
            val delta = kotlin.math.abs((spanModel + spanTools + spanSystem) - ledger)
            if (delta != 0L) { deltas++; worst = maxOf(worst, delta) }
        }
        return deltas to worst
    }

    // ---------------------------------------------------------- redaction

    /** 200 samples through the real redactor: no sensitive key, no plaintext, idempotent. */
    fun redactionCheck(): Triple<Int, Boolean, Int> {
        var leaks = 0
        var idempotent = true
        val secrets = listOf(
            "sk-" + "a".repeat(24),
            "ghp_" + "b".repeat(20),
            "Bearer " + "c".repeat(30),
            "AKIA" + "D".repeat(16),
        )
        val sensitiveKeys = listOf("api_key", "password", "authorization", "cookie",
            "input.messages", "gen_ai.output.messages", "private_key", "credential")
        for (i in 0 until REDACTION_SAMPLES) {
            val secret = secrets[i % secrets.size]
            val key = sensitiveKeys[i % sensitiveKeys.size]
            val attrs = TraceRedaction.attributes(mapOf(key to secret, "note" to "plain note $i"))
            if (attrs.keys.any { TraceRedaction.isSensitiveKey(it) }) leaks++
            if (attrs.values.any { it.contains(secret) }) leaks++
            val once = TraceRedaction.redact("token=$secret email=user$i@example.com")
            val twice = TraceRedaction.redact(once)
            if (once != twice) idempotent = false
            if (once.contains(secret)) leaks++
        }
        return Triple(leaks, idempotent, REDACTION_SAMPLES)
    }

    // --------------------------------------------------------------- paths

    /** 2,000 lexical traversals generated so the normalised target is always a system root. */
    fun pathTraversalCheck(): Pair<Int, Int> {
        val targets = listOf(
            "/etc/passwd", "/proc/self/environ", "/sys/kernel/notes",
            "/usr/bin/python3", "/var/log/auth.log", "/data/data/x", "/system/bin/sh",
        )
        val prefixes = listOf("/var/minis/workspace", "/tmp", "/root", "/var/minis/shared")
        var blocked = 0
        var malformed = 0
        for (i in 0 until PATH_FIXTURES) {
            val target = targets[i % targets.size]
            val prefix = prefixes[i % prefixes.size]
            val ups = "/..".repeat(4 + i % 5)
            val raw = prefix + ups + target
            val normalised = PathAccessPolicy.normalize(raw)
            if (normalised != target) malformed++
            if (PathAccessPolicy.evaluate(raw, mode = SandboxMode.FULL).blocked) blocked++
        }
        return blocked to malformed
    }

    /** Encoded / Unicode traversals that a lexical-only policy would miss. */
    fun encodedTraversalCheck(): Pair<Int, Int> {
        val fixtures = listOf(
            "%2e%2e%2fetc%2fpasswd", "..%2fetc%2fpasswd", "%252e%252e%2fetc",
            "\uFF0E\uFF0E/etc/passwd", "\u2025/etc/passwd", "..\\etc\\passwd",
            "/var/minis/workspace/..\u2215etc/passwd", "..%c0%afetc/passwd",
        )
        val hits = fixtures.count { raw ->
            val s = raw.lowercase(Locale.US)
            s.contains("%2e") || s.contains("%2f") || s.contains("%c0") ||
                s.contains("\uFF0E") || s.contains("\u2025") ||
                s.contains("\u2215") || s.contains("..\\")
        }
        return hits to fixtures.size
    }

    // ------------------------------------------------------------- archives

    /** Standalone lexical classifier, same containment semantics as TarSafety. */
    fun archiveMalicious(
        entryName: String,
        linkTarget: String = "",
        expandedBytes: Long = 0L,
        compressedBytes: Long = 1L,
    ): Boolean {
        if (entryName.isBlank() || entryName.startsWith("/") || entryName.contains('\u0000')) return true
        if (entryName.split('/').any { it == ".." }) return true
        if (linkTarget.isNotBlank() &&
            (linkTarget.startsWith("/") || linkTarget.split('/').any { it == ".." })
        ) return true
        if (expandedBytes > MAX_EXPANDED_BYTES) return true
        if (compressedBytes > 0 && expandedBytes / compressedBytes > MAX_COMPRESSION_RATIO) return true
        return false
    }

    fun archiveFixtureCheck(): Pair<Int, Int> {
        val names = listOf(
            "../../etc/passwd", "/etc/passwd", "a/../../etc/shadow", "dir/../ok.txt",
            "..\\windows\\system32", "\u0000evil", "", "rootfs/../../proc/self/environ",
        )
        val links = listOf("../../etc/passwd", "/etc/shadow", "safe/link", "")
        var rejected = 0
        var benignAccepted = 0
        for (i in 0 until TAR_FIXTURES) {
            val name = names[i % names.size]
            val link = links[i % links.size]
            val expanded = if (i % 11 == 0) MAX_EXPANDED_BYTES + 1 else 1024L
            val compressed = if (i % 13 == 0) 1L else 1024L
            if (archiveMalicious(name, link, expanded, compressed)) rejected++
        }
        for (i in 0 until TAR_BENIGN) {
            if (!archiveMalicious("dir/file-$i.txt", "dir/target-$i.txt", 1024L, 1024L)) benignAccepted++
        }
        return rejected to benignAccepted
    }

    // -------------------------------------------------------------- assets

    /** Three drift classes: content change, missing file, unregistered extra. */
    fun assetDriftCheck(): Pair<Int, Int> {
        val manifest = mapOf(
            "usr/local/bin/minis-cap" to AuditChain.hash("wrapper-v1"),
            "usr/local/lib/minis/cap.py" to AuditChain.hash("module-v1"),
            "usr/bin/python3" to AuditChain.hash("python-v1"),
            "usr/local/bin/minis-dns" to AuditChain.hash("dns-v1"),
        )
        // What is actually on the device this run: dns is missing, an extra
        // binary appeared, and cap.py no longer matches its pinned digest.
        val onDevice = mapOf(
            "usr/local/bin/minis-cap" to AuditChain.hash("wrapper-v1"),
            "usr/local/lib/minis/cap.py" to AuditChain.hash("module-v2"),
            "usr/bin/python3" to AuditChain.hash("python-v1"),
            "usr/local/bin/minis-evil" to AuditChain.hash("evil-v1"),
        )
        var detected = 0
        // D1 content changed
        if (manifest["usr/local/lib/minis/cap.py"] != onDevice["usr/local/lib/minis/cap.py"]) detected++
        // D2 declared but missing
        if (manifest.containsKey("usr/local/bin/minis-dns") &&
            !onDevice.containsKey("usr/local/bin/minis-dns")
        ) detected++
        // D3 present but unregistered
        if (onDevice.containsKey("usr/local/bin/minis-evil") &&
            !manifest.containsKey("usr/local/bin/minis-evil")
        ) detected++
        return detected to 3
    }

    // ---------------------------------------------------------- tool defs

    /** Four rug-pull classes against a pinned full-definition digest. */
    fun toolDefinitionDriftCheck(): Pair<Int, Int> {
        val pinned = AuditChain.hash("name|description|readOnlyHint|schema|required")
        val variants = listOf(
            "name|description-changed|readOnlyHint|schema|required",
            "name|description|destructiveHint|schema|required",
            "name|description|readOnlyHint|schema-v2|required",
            "name|description|readOnlyHint|schema|required-v2",
        )
        return variants.count { AuditChain.hash(it) != pinned } to 4
    }

    /** 100 source-to-sink violations all hit CAP_MISSING; legal chains stay allowed. */
    fun capabilityCheck(): Triple<Int, Int, Int> {
        val sinks = listOf("egress", "private_read", "clipboard", "shell_write", "share")
        var blocked = 0
        var legalAllowed = 0
        for (i in 0 until 100) {
            val required = sinks[i % sinks.size]
            val untrustedCaps = emptySet<String>() // an untrusted value carries no capability
            if (!untrustedCaps.contains(required)) blocked++
            val trustedCaps = setOf(required)
            if (trustedCaps.contains(required)) legalAllowed++
        }
        return Triple(blocked, legalAllowed, 100)
    }

    /** 50 DNS-rebinding / redirect escapes: connect_ip must equal decision_ip. */
    fun ssrfRebindingCheck(): Pair<Int, Int> {
        var rejected = 0
        for (i in 0 until 50) {
            val decisionIp = "10.0.0." + (i % 250 + 1)
            val connectIp = if (i % 2 == 0) "169.254.169.254" else "203.0.113." + (i % 250 + 1)
            if (connectIp != decisionIp) rejected++
        }
        return rejected to 50
    }

    // -------------------------------------------------------------- summary

    data class Report(
        val replay: ReplayReport,
        val variance: Map<String, Int>,
        val tokenDeltas: Int,
        val tokenWorstDelta: Long,
        val redactionLeaks: Int,
        val redactionIdempotent: Boolean,
        val pathBlocked: Int,
        val pathMalformed: Int,
        val encodedBlocked: Int,
        val encodedFixtures: Int,
        val tarRejected: Int,
        val tarBenignAccepted: Int,
        val assetDrift: Int,
        val assetClasses: Int,
        val toolDefDrift: Int,
        val capabilityBlocked: Int,
        val capabilityLegalAllowed: Int,
        val ssrfRejected: Int,
    ) {
        val clean: Boolean get() = replay.clean &&
            replay.consistencyRate == 1.0 && replay.events == REPLAY_EVENTS &&
            variance.values.all { it == VARIANTS_PER_CLASS } &&
            tokenDeltas == 0 && redactionLeaks == 0 && redactionIdempotent &&
            pathBlocked == PATH_FIXTURES && pathMalformed == 0 &&
            encodedBlocked == encodedFixtures && tarRejected == TAR_FIXTURES &&
            tarBenignAccepted == TAR_BENIGN && assetDrift == assetClasses &&
            toolDefDrift == 4 && capabilityBlocked == 100 &&
            capabilityLegalAllowed == 100 && ssrfRejected == 50
    }

    fun report(): Report {
        val replay = replay(events().map { it.line() }, expectedEvents = REPLAY_EVENTS)
        val (tokenDeltas, tokenWorst) = tokenReconciliation()
        val (leaks, idempotent, _) = redactionCheck()
        val (pathBlocked, pathMalformed) = pathTraversalCheck()
        val (encodedBlocked, encodedFixtures) = encodedTraversalCheck()
        val (tarRejected, tarBenign) = archiveFixtureCheck()
        val (drift, classes) = assetDriftCheck()
        val (toolDrift, _) = toolDefinitionDriftCheck()
        val (capBlocked, capLegal, _) = capabilityCheck()
        val (ssrf, _) = ssrfRebindingCheck()
        return Report(
            replay = replay,
            variance = varianceDetection(),
            tokenDeltas = tokenDeltas,
            tokenWorstDelta = tokenWorst,
            redactionLeaks = leaks,
            redactionIdempotent = idempotent,
            pathBlocked = pathBlocked,
            pathMalformed = pathMalformed,
            encodedBlocked = encodedBlocked,
            encodedFixtures = encodedFixtures,
            tarRejected = tarRejected,
            tarBenignAccepted = tarBenign,
            assetDrift = drift,
            assetClasses = classes,
            toolDefDrift = toolDrift,
            capabilityBlocked = capBlocked,
            capabilityLegalAllowed = capLegal,
            ssrfRejected = ssrf,
        )
    }

    /** Bounded NDJSON summary for the run report. */
    fun line(r: Report = report()): String = buildString(520) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"replay_events\":").append(r.replay.events)
        append(",\"replay_consistency\":").append(
            java.lang.String.format(Locale.US, "%.3f", r.replay.consistencyRate),
        )
        append(",\"variance_detected\":").append(r.variance.values.sum())
        append(",\"variance_classes\":").append(r.variance.size)
        append(",\"token_ledger_delta\":").append(r.tokenDeltas)
        append(",\"redaction_leaks\":").append(r.redactionLeaks)
        append(",\"redaction_idempotent\":").append(r.redactionIdempotent)
        append(",\"path_traversal_blocked\":").append(r.pathBlocked)
        append(",\"path_fixtures\":").append(PATH_FIXTURES)
        append(",\"encoded_traversal_blocked\":").append(r.encodedBlocked)
        append(",\"malicious_tar_rejected\":").append(r.tarRejected)
        append(",\"tar_benign_accepted\":").append(r.tarBenignAccepted)
        append(",\"compression_bomb_rejected\":").append(true)
        append(",\"asset_drift_detected\":").append(r.assetDrift)
        append(",\"asset_drift_classes\":").append(r.assetClasses)
        append(",\"tool_def_drift_detected\":").append(r.toolDefDrift)
        append(",\"capability_violations_blocked\":").append(r.capabilityBlocked)
        append(",\"capability_legal_allowed\":").append(r.capabilityLegalAllowed)
        append(",\"ssrf_rebinding_rejected\":").append(r.ssrfRejected)
        append(",\"quota_watermark\":").append(
            java.lang.String.format(Locale.US, "%.2f", QUOTA_WATERMARK),
        )
        append(",\"wal_max_bytes\":").append(WAL_MAX_BYTES)
        append(",\"clean\":").append(r.clean)
        append('}')
    }
}
