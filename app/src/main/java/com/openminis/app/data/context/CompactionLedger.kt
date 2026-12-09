package com.openminis.app.data.context

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale

/** What a compaction leaves behind so the removed content can be found again. */
enum class CompactionAnchorKind(val wire: String) {
    ARTIFACT("artifact"),
    PATH("path"),
    URL("url"),
    COMMAND("command"),
    CHECKSUM("checksum"),
    TOOL_RESULT("tool_result"),
    FAILED_ATTEMPT("failed_attempt"),
    ;

    companion object {
        fun parse(raw: String): CompactionAnchorKind? =
            values().firstOrNull { it.wire == raw }
    }
}

/**
 * A single recoverable reference. `byteStart`/`byteEnd` address a slice of an
 * offloaded artifact; `sha256` lets a reopen be verified rather than trusted.
 */
data class CompactionAnchor(
    val kind: CompactionAnchorKind,
    val value: String,
    val byteStart: Int = 0,
    val byteEnd: Int = 0,
    val sha256: String = "",
    val mime: String = "",
    val tokenEstimate: Int = 0,
) {
    init {
        require(value.isNotBlank()) { "anchor value required" }
        require(byteEnd >= byteStart) { "byteEnd must not precede byteStart" }
        require(byteStart >= 0 && byteEnd >= 0) { "byte offsets must not be negative" }
        require(sha256.isEmpty() || HEX64.matches(sha256)) { "sha256 must be 64 hex chars" }
        require(tokenEstimate >= 0) { "tokenEstimate must not be negative" }
    }

    fun toJson(): JSONObject = JSONObject()
        .put("kind", kind.wire)
        .put("value", value)
        .put("byte_start", byteStart)
        .put("byte_end", byteEnd)
        .put("sha256", sha256)
        .put("mime", mime)
        .put("token_estimate", tokenEstimate)

    companion object {
        private val HEX64 = Regex("[0-9a-fA-F]{64}")

        fun from(o: JSONObject): CompactionAnchor? {
            val kind = CompactionAnchorKind.parse(o.optString("kind", "")) ?: return null
            val value = o.optString("value", "")
            if (value.isBlank()) return null
            val start = o.optInt("byte_start", 0)
            val end = o.optInt("byte_end", 0)
            val sum = o.optString("sha256", "")
            if (end < start || start < 0 || (sum.isNotEmpty() && !HEX64.matches(sum))) return null
            return CompactionAnchor(
                kind = kind,
                value = value,
                byteStart = start,
                byteEnd = end,
                sha256 = sum,
                mime = o.optString("mime", ""),
                tokenEstimate = o.optInt("token_estimate", 0).coerceAtLeast(0),
            )
        }
    }
}

enum class CompactionStatus(val wire: String) {
    STARTED("started"), COMMITTED("committed"), ABORTED("aborted");

    companion object {
        fun parse(raw: String): CompactionStatus? = values().firstOrNull { it.wire == raw }
    }
}

enum class CompactionTrigger(val wire: String) {
    AUTO("auto"), MANUAL("manual"), POLICY("policy"), PRESSURE("pressure"), GUARD("guard");

    companion object {
        fun parse(raw: String): CompactionTrigger? = values().firstOrNull { it.wire == raw }
    }
}

enum class CompactionStrategy(val wire: String) {
    TRC("trc"), SUMMARIZE("summarize"), STACKED("stacked"), MASK("mask");

    companion object {
        fun parse(raw: String): CompactionStrategy? = values().firstOrNull { it.wire == raw }
    }
}

/** One structured compaction boundary: pre/post tokens, trigger, state and anchors. */
data class CompactionEvent(
    val runId: String,
    val seq: Int,
    val preTokens: Int,
    val postTokens: Int,
    val trigger: CompactionTrigger,
    val strategy: CompactionStrategy,
    val status: CompactionStatus,
    val durationMs: Long,
    val rawEventRef: String,
    val summarySha256: String = "",
    val anchors: List<CompactionAnchor> = emptyList(),
    val failedAttempts: List<String> = emptyList(),
    val note: String = "",
    val createdAtMs: Long = 0L,
) {
    init {
        require(preTokens >= 0 && postTokens >= 0) { "token counts must not be negative" }
        require(rawEventRef.isNotBlank()) { "rawEventRef required" }
    }

    val savedTokens: Int get() = (preTokens - postTokens).coerceAtLeast(0)
    val shrinkRatio: Double
        get() = if (preTokens > 0) 1.0 - postTokens.toDouble() / preTokens.toDouble() else 0.0
    val effective: Boolean get() = status == CompactionStatus.COMMITTED && savedTokens > 0

    /** AC-01: outside [0.30, 0.85] is a warning, not an automatic retry. */
    val inExpectedBand: Boolean
        get() = status == CompactionStatus.COMMITTED && shrinkRatio in 0.30..0.85

    fun toJson(): JSONObject {
        val arr = JSONArray()
        anchors.forEach { arr.put(it.toJson()) }
        val failed = JSONArray()
        failedAttempts.forEach { failed.put(it) }
        return JSONObject()
            .put("schema_version", SCHEMA_VERSION)
            .put("run_id", runId)
            .put("seq", seq)
            .put("pre_tokens", preTokens)
            .put("post_tokens", postTokens)
            .put("trigger", trigger.wire)
            .put("strategy", strategy.wire)
            .put("status", status.wire)
            .put("duration_ms", durationMs)
            .put("raw_event_ref", rawEventRef)
            .put("summary_sha256", summarySha256)
            .put("anchors", arr)
            .put("failed_attempts", failed)
            .put("note", note)
            .put("created_at_ms", createdAtMs)
    }

    companion object {
        const val SCHEMA_VERSION = 1

        fun from(o: JSONObject): CompactionEvent? {
            if (o.optInt("schema_version", SCHEMA_VERSION) != SCHEMA_VERSION) return null
            val trigger = CompactionTrigger.parse(o.optString("trigger", "")) ?: return null
            val strategy = CompactionStrategy.parse(o.optString("strategy", "")) ?: return null
            val status = CompactionStatus.parse(o.optString("status", "")) ?: return null
            val ref = o.optString("raw_event_ref", "")
            if (ref.isBlank()) return null
            val anchors = ArrayList<CompactionAnchor>()
            val arr = o.optJSONArray("anchors")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val a = arr.optJSONObject(i)?.let { CompactionAnchor.from(it) } ?: continue
                    anchors.add(a)
                }
            }
            val failed = ArrayList<String>()
            val fa = o.optJSONArray("failed_attempts")
            if (fa != null) {
                for (i in 0 until fa.length()) {
                    val text = fa.optString(i, "")
                    if (text.isNotEmpty()) failed.add(text)
                }
            }
            val pre = o.optInt("pre_tokens", 0).coerceAtLeast(0)
            val post = o.optInt("post_tokens", 0).coerceAtLeast(0)
            return CompactionEvent(
                runId = o.optString("run_id", ""),
                seq = o.optInt("seq", 0),
                preTokens = pre,
                postTokens = post,
                trigger = trigger,
                strategy = strategy,
                status = status,
                durationMs = o.optLong("duration_ms", 0L),
                rawEventRef = ref,
                summarySha256 = o.optString("summary_sha256", ""),
                anchors = anchors,
                failedAttempts = failed,
                note = o.optString("note", ""),
                createdAtMs = o.optLong("created_at_ms", 0L),
            )
        }
    }
}

data class CompactionAccount(
    val events: Int,
    val committed: Int,
    val aborted: Int,
    val started: Int,
    val preTokens: Long,
    val postTokens: Long,
    val savedTokens: Long,
)

/**
 * Copy-on-write ledger for compaction boundaries.
 *
 * A STARTED event is written before the original history is touched. Only a
 * COMMITTED event may reclaim the old segment; an ABORTED event leaves the
 * original history intact. A cold start calls recover() to roll every leftover
 * STARTED back to ABORTED, which is the state the process died in.
 *
 * Pure JVM, bounded, exportable as NDJSON. No Android dependency.
 */
class CompactionLedger(private val maxEvents: Int = 512) {

    private val lock = Any()
    private val events = ArrayList<CompactionEvent>()
    private var nextSeq = 1

    init {
        require(maxEvents > 0) { "maxEvents must be positive" }
    }

    fun clear() = synchronized(lock) {
        events.clear()
        nextSeq = 1
    }

    fun size(): Int = synchronized(lock) { events.size }

    fun all(): List<CompactionEvent> = synchronized(lock) { events.toList() }

    fun pending(): List<CompactionEvent> =
        synchronized(lock) { events.filter { it.status == CompactionStatus.STARTED } }

    fun committed(): List<CompactionEvent> =
        synchronized(lock) { events.filter { it.status == CompactionStatus.COMMITTED } }

    fun begin(
        runId: String,
        preTokens: Int,
        trigger: CompactionTrigger,
        strategy: CompactionStrategy,
        rawEventRef: String,
        nowMs: Long = System.currentTimeMillis(),
    ): CompactionEvent = synchronized(lock) {
        val e = CompactionEvent(
            runId = runId,
            seq = nextSeq++,
            preTokens = preTokens,
            postTokens = preTokens,
            trigger = trigger,
            strategy = strategy,
            status = CompactionStatus.STARTED,
            durationMs = 0L,
            rawEventRef = rawEventRef,
            createdAtMs = nowMs,
        )
        add(e)
        e
    }

    fun commit(
        seq: Int,
        postTokens: Int,
        summarySha256: String = "",
        anchors: List<CompactionAnchor> = emptyList(),
        failedAttempts: List<String> = emptyList(),
        rawEventRef: String? = null,
        note: String = "",
        nowMs: Long = System.currentTimeMillis(),
    ): CompactionEvent? = replace(seq) { old ->
        old.copy(
            postTokens = postTokens.coerceAtLeast(0),
            status = CompactionStatus.COMMITTED,
            durationMs = (nowMs - old.createdAtMs).coerceAtLeast(0L),
            rawEventRef = rawEventRef ?: old.rawEventRef,
            summarySha256 = summarySha256,
            anchors = anchors,
            failedAttempts = failedAttempts,
            note = note,
        )
    }

    fun abort(seq: Int, reason: String, nowMs: Long = System.currentTimeMillis()): CompactionEvent? =
        replace(seq) { old ->
            old.copy(
                postTokens = old.preTokens,
                status = CompactionStatus.ABORTED,
                durationMs = (nowMs - old.createdAtMs).coerceAtLeast(0L),
                note = reason,
            )
        }

    /** Terminal decision from CompactionGuard; this is the wired production entry. */
    fun recordDecision(
        replacedTokens: Int,
        summaryTokens: Int,
        accepted: Boolean,
        runId: String = "",
        summarySha256: String = "",
        nowMs: Long = System.currentTimeMillis(),
    ): CompactionEvent = synchronized(lock) {
        val e = CompactionEvent(
            runId = runId,
            seq = nextSeq++,
            preTokens = replacedTokens.coerceAtLeast(0),
            postTokens = summaryTokens.coerceAtLeast(0),
            trigger = CompactionTrigger.GUARD,
            strategy = CompactionStrategy.SUMMARIZE,
            status = if (accepted) CompactionStatus.COMMITTED else CompactionStatus.ABORTED,
            durationMs = 0L,
            rawEventRef = "guard:" + sha256("$replacedTokens:$summaryTokens:$accepted"),
            summarySha256 = summarySha256,
            note = if (accepted) "guard-accept" else "guard-reject",
            createdAtMs = nowMs,
        )
        add(e)
        e
    }

    /** Cold-start recovery: an uncommitted compaction never reclaimed the old history. */
    fun recover(): Int = synchronized(lock) {
        var rolled = 0
        for (i in events.indices) {
            val e = events[i]
            if (e.status == CompactionStatus.STARTED) {
                events[i] = e.copy(status = CompactionStatus.ABORTED, note = "recovered-uncommitted")
                rolled++
            }
        }
        rolled
    }

    fun account(): CompactionAccount = synchronized(lock) {
        val c = events.filter { it.status == CompactionStatus.COMMITTED }
        CompactionAccount(
            events = events.size,
            committed = c.size,
            aborted = events.count { it.status == CompactionStatus.ABORTED },
            started = events.count { it.status == CompactionStatus.STARTED },
            preTokens = c.sumOf { it.preTokens.toLong() },
            postTokens = c.sumOf { it.postTokens.toLong() },
            savedTokens = c.sumOf { it.savedTokens.toLong() },
        )
    }

    /** Anchors plus failure evidence, fed back into the next context after a compaction. */
    fun reopenSummary(): String = synchronized(lock) {
        val last = events.lastOrNull { it.status == CompactionStatus.COMMITTED }
            ?: return "(no committed compaction)"
        buildString {
            append("Compaction seq=").append(last.seq)
            append(" tokens ").append(last.preTokens).append(" -> ").append(last.postTokens)
            append(" (saved ").append(last.savedTokens).append(")\n")
            append("raw_event_ref: ").append(last.rawEventRef).append('\n')
            if (last.anchors.isEmpty()) {
                append("Anchors: (none)\n")
            } else {
                append("Anchors:\n")
                last.anchors.forEach { a ->
                    append("- ").append(a.kind.wire).append(": ").append(a.value)
                    if (a.byteEnd > a.byteStart) append(" [").append(a.byteStart).append('-').append(a.byteEnd).append(']')
                    if (a.sha256.isNotEmpty()) append(" sha256=").append(a.sha256)
                    append('\n')
                }
            }
            if (last.failedAttempts.isEmpty()) {
                append("Failed attempts: (none)\n")
            } else {
                append("Failed attempts (keep, do not repeat blindly):\n")
                last.failedAttempts.forEach { append("- ").append(it).append('\n') }
            }
        }.trimEnd()
    }

    fun toJsonl(): String = synchronized(lock) {
        buildString {
            events.forEach { append(it.toJson().toString()).append('\n') }
        }
    }

    fun loadJsonl(raw: String): Int = synchronized(lock) {
        val parsed = ArrayList<CompactionEvent>()
        var maxSeq = 0
        for (line in raw.lineSequence()) {
            val text = line.trim()
            if (text.isEmpty()) continue
            val e = try {
                CompactionEvent.from(JSONObject(text))
            } catch (_: Exception) {
                null
            } ?: continue
            parsed.add(e)
            if (e.seq > maxSeq) maxSeq = e.seq
        }
        if (parsed.isEmpty()) return 0
        events.clear()
        val skip = (parsed.size - maxEvents).coerceAtLeast(0)
        parsed.drop(skip).forEach { events.add(it) }
        nextSeq = maxSeq + 1
        events.size
    }

    private fun replace(seq: Int, transform: (CompactionEvent) -> CompactionEvent): CompactionEvent? =
        synchronized(lock) {
            val idx = events.indexOfFirst { it.seq == seq }
            if (idx < 0) return null
            val old = events[idx]
            if (old.status != CompactionStatus.STARTED) return null
            val updated = transform(old)
            events[idx] = updated
            updated
        }

    private fun add(e: CompactionEvent) {
        events.add(e)
        while (events.size > maxEvents) events.removeAt(0)
    }

    companion object {
        fun sha256(text: String): String {
            val bytes = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            val sb = StringBuilder(64)
            bytes.forEach { sb.append(String.format(Locale.US, "%02x", it.toInt() and 0xff)) }
            return sb.toString()
        }
    }
}

/** Process-wide receipt sink. CompactionGuard writes here on every real decision. */
object CompactionReceipts {
    val ledger = CompactionLedger()

    fun record(replacedTokens: Int, summaryTokens: Int, accepted: Boolean) =
        ledger.recordDecision(replacedTokens, summaryTokens, accepted)
}
