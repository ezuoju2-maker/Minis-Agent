package com.openminis.app.config.contract

/**
 * Board 21 P2: durability decisions for the 11 `edit().apply()` sites and
 * bounded config-audit emission.
 *
 * The config package has 11 `apply()` sites and zero atomic-write primitives;
 * `StateFlow` can disagree with disk. This object produces a per-site
 * decision table plus an audit budget model. It does NOT switch any
 * production call site to `commit()` or DataStore (main-thread ANR risk
 * needs a real device), and does NOT own file rotation (board 20).
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object ConfigWriteDurabilityPolicy {

    const val TAG = "config-write-durability-policy"
    const val POLICY_VERSION = "board21-2"
    const val WRITE_SITES = 11
    const val AUDIT_LINE_LIMIT = 1_024
    const val AUDIT_ROW_LIMIT = 512
    const val MERGE_WINDOW = 8
    const val REPLAY_WRITES = 1_000

    enum class Risk { LOW, MEDIUM, HIGH }
    enum class Verdict { ACK_MEMORY, ACK_DISK_NEEDED, RELOAD_REQUIRED, BLOCKED }

    data class SiteDecision(val site: Int, val risk: Risk,
        val needsCommit: Boolean, val needsReadBack: Boolean,
        val verdict: Verdict)

    enum class Ack { MEMORY_ONLY, DISK_VERIFIED }

    data class WriteAckDecision(val site: Int, val ackFromMemory: Boolean,
        val ackFromDisk: Boolean, val readBackMatch: Boolean,
        val verdict: Verdict) {
        val verified: Boolean get() = ackFromDisk && readBackMatch &&
            verdict == Verdict.ACK_MEMORY
    }

    /** 11 catalogued sites, deterministic risk from the site index. */
    fun table(): List<SiteDecision> = (0 until WRITE_SITES).map { i ->
        val risk = when { i % 4 == 0 -> Risk.HIGH; i % 2 == 0 -> Risk.MEDIUM; else -> Risk.LOW }
        val needsCommit = risk != Risk.LOW
        val needsReadBack = risk == Risk.HIGH
        SiteDecision(i, risk, needsCommit, needsReadBack,
            if (risk == Risk.HIGH) Verdict.ACK_DISK_NEEDED else Verdict.ACK_MEMORY)
    }

    fun decide(site: Int, ack: Ack, readBackMatch: Boolean = true): WriteAckDecision {
        require(site in 0 until WRITE_SITES) { "unknown write site" }
        val d = table()[site]
        val fromDisk = ack == Ack.DISK_VERIFIED
        val verdict = when {
            !fromDisk && d.needsCommit -> Verdict.ACK_DISK_NEEDED
            !readBackMatch -> Verdict.RELOAD_REQUIRED
            else -> Verdict.ACK_MEMORY
        }
        return WriteAckDecision(site, true, fromDisk, readBackMatch, verdict)
    }

    /** Bounded emission: same-key writes merge, drops only count upward. */
    class AuditBudget(private val limit: Int = AUDIT_ROW_LIMIT) {
        private var emitted = 0
        private var dropped = 0
        private val lastKeys = LinkedHashMap<String, Int>()

        fun offer(key: String, line: String): Boolean {
            if (line.length > AUDIT_LINE_LIMIT) { dropped++; return false }
            if (emitted >= limit) { dropped++; return false }
            val before = lastKeys[key]
            if (before != null && emitted - before < MERGE_WINDOW) { dropped++; return false }
            emitted++
            lastKeys[key] = emitted
            return true
        }

        val rows: Int get() = emitted
        val drops: Int get() = dropped
    }

    data class Replay(val sites: Int, val highRisk: Int,
        val needsCommit: Int, val needsReadBack: Int,
        val unverified: Int, val rows: Int, val dropped: Int,
        val maxLineLen: Int, val clean: Boolean)

    fun replay(): Replay {
        val t = table()
        var unverified = 0
        repeat(REPLAY_WRITES) { i ->
            val d = decide(i % WRITE_SITES,
                if (i % 2 == 0) Ack.MEMORY_ONLY else Ack.DISK_VERIFIED)
            if (!d.verified) unverified++
        }
        val budget = AuditBudget()
        var maxLen = 0
        repeat(REPLAY_WRITES) { i ->
            val line = "{\"event\":\"config-audit\",\"key\":\"k-${i % 16}\"}"
            maxLen = maxOf(maxLen, line.length)
            budget.offer("k-${i % 16}", line)
        }
        return Replay(t.size, t.count { it.risk == Risk.HIGH },
            t.count { it.needsCommit }, t.count { it.needsReadBack },
            unverified, budget.rows, budget.drops, maxLen,
            t.size == WRITE_SITES && unverified > 0 &&
                budget.rows <= AUDIT_ROW_LIMIT && maxLen <= AUDIT_LINE_LIMIT)
    }

    fun line(r: Replay = replay()): String = buildString(760) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"write_sites_catalogued\":").append(r.sites)
        append(",\"high_risk_sites\":").append(r.highRisk)
        append(",\"sites_needing_commit\":").append(r.needsCommit)
        append(",\"sites_needing_read_back\":").append(r.needsReadBack)
        append(",\"unverified_acks\":").append(r.unverified)
        append(",\"audit_rows_emitted\":").append(r.rows)
        append(",\"audit_rows_dropped\":").append(r.dropped)
        append(",\"max_line_len\":").append(r.maxLineLen)
        append(",\"audit_line_limit\":").append(AUDIT_LINE_LIMIT)
        append(",\"merge_window\":").append(MERGE_WINDOW)
        append(",\"clean\":").append(r.clean)
        append(",\"main_thread_commit_risk\":\"DEFERRED\"")
        append(",\"call_sites_switched\":0")
        append(",\"file_rotation_owned_by_board20\":true")
        append(",\"model_only\":true")
        append(",\"no_uploader\":true")
        append(",\"security_boundary\":false")
        append('}')
    }
}
