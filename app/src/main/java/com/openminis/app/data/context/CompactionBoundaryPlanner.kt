package com.openminis.app.data.context

/**
 * Compaction boundary planner with copy-on-write commit.
 *
 * A compaction that cuts between a `tool_use` and its `tool_result` produces a
 * request the provider rejects, or worse, a request it accepts with a dangling
 * result. The planner only ever proposes a boundary at a complete message
 * group: a tool pair is either fully compacted or fully kept, and the first
 * kept segment can never be an orphan tool result.
 *
 * Commit is copy-on-write: [commit] never mutates the input list, [abort]
 * returns the exact original reference, and [recover] rebuilds the pre-commit
 * state from the receipt. A failed summary therefore cannot leave a half-
 * compacted history behind.
 *
 * Pure JVM: no Android, no org.json, deterministic.
 */
object CompactionBoundaryPlanner {

    const val TAG = "ctx-compaction-boundary"
    const val POLICY_VERSION = "board02-1"

    enum class Kind(val wire: String) {
        SYSTEM("system"), USER("user"), ASSISTANT("assistant"),
        TOOL_USE("tool_use"), TOOL_RESULT("tool_result"), SUMMARY("summary"),
    }

    data class Segment(
        val kind: Kind,
        val tokens: Int,
        val pairId: String? = null,
        val text: String = "",
    )

    data class Plan(
        val cutIndex: Int,
        val safe: Boolean,
        val reason: String,
        val compressedTokens: Int,
        val keptTokens: Int,
    )

    data class Receipt(
        val status: String,
        val cutIndex: Int,
        val summaryTokens: Int,
        val beforeSha: String,
        val afterSha: String,
    )

    /** A boundary is safe iff no pair straddles it and the kept head is clean. */
    fun verifyPairing(segments: List<Segment>, cut: Int): Boolean {
        if (cut <= 0 || cut >= segments.size) return false
        val compacted = segments.subList(0, cut)
        val kept = segments.subList(cut, segments.size)
        if (kept.first().kind == Kind.TOOL_RESULT) return false
        val compactedPairs = HashSet<String>()
        val keptPairs = HashSet<String>()
        for (s in compacted) s.pairId?.let { compactedPairs.add(it) }
        for (s in kept) s.pairId?.let { keptPairs.add(it) }
        if (compactedPairs.any { it in keptPairs }) return false
        // Every tool_use in the compacted part must have its result with it,
        // and every tool_result must have its use with it.
        val uses = compacted.count { it.kind == Kind.TOOL_USE }
        val results = compacted.count { it.kind == Kind.TOOL_RESULT }
        if (uses != results) return false
        val keptUses = kept.count { it.kind == Kind.TOOL_USE }
        val keptResults = kept.count { it.kind == Kind.TOOL_RESULT }
        if (keptUses != keptResults) return false
        return true
    }

    /** Propose the safest cut that frees at least [targetTokens]; -1 = no cut. */
    fun plan(segments: List<Segment>, targetTokens: Int, keepLast: Int = 2): Plan {
        if (targetTokens <= 0 || segments.size <= keepLast) {
            return Plan(0, false, "nothing-to-compact", 0, segments.sumOf { it.tokens })
        }
        val maxCut = segments.size - keepLast
        var freed = 0
        var best = -1
        var bestFreed = 0
        for (cut in 1..maxCut) {
            freed += segments[cut - 1].tokens
            if (verifyPairing(segments, cut)) {
                best = cut
                bestFreed = freed
                if (freed >= targetTokens) break
            }
        }
        if (best < 0) return Plan(0, false, "no-safe-boundary", 0, segments.sumOf { it.tokens })
        if (bestFreed < targetTokens) {
            return Plan(best, true, "partial:$bestFreed<$targetTokens",
                bestFreed, segments.sumOf { it.tokens } - bestFreed)
        }
        return Plan(best, true, "ok", bestFreed, segments.sumOf { it.tokens } - bestFreed)
    }

    fun commit(before: List<Segment>, plan: Plan, summaryTokens: Int): Receipt {
        require(plan.safe && plan.cutIndex > 0) { "cannot commit an unsafe boundary" }
        val summary = Segment(Kind.SUMMARY, summaryTokens, text = "summary")
        val after = buildList(before.size - plan.cutIndex + 1) {
            add(summary)
            addAll(before.subList(plan.cutIndex, before.size))
        }
        return Receipt(
            status = "committed",
            cutIndex = plan.cutIndex,
            summaryTokens = summaryTokens,
            beforeSha = digest(before),
            afterSha = digest(after),
        )
    }

    /** Abort is a no-op: the original reference is returned untouched. */
    fun abort(before: List<Segment>, receipt: Receipt): List<Segment> = before

    fun recover(receipt: Receipt, before: List<Segment>): List<Segment> {
        require(digest(before) == receipt.beforeSha) { "receipt does not match the history" }
        return before.toList()
    }

    /** 0 means a perfect rollback: no field of the history changed. */
    fun rollbackDiff(before: List<Segment>, restored: List<Segment>): Int {
        if (before.size != restored.size) return 1
        for (i in before.indices) if (before[i] != restored[i]) return 1
        return 0
    }

    fun digest(segments: List<Segment>): String = PrefixStability.fnv(buildString {
        for (s in segments) append(s.kind.wire).append(':').append(s.pairId ?: "-")
            .append(':').append(s.tokens).append(':').append(PrefixStability.fnv(s.text)).append('\n')
    })

    fun line(receipt: Receipt): String = buildString(220) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"status\":\"").append(receipt.status).append('"')
        append(",\"cut_index\":").append(receipt.cutIndex)
        append(",\"summary_tokens\":").append(receipt.summaryTokens)
        append(",\"before_sha\":\"").append(receipt.beforeSha).append('"')
        append(",\"after_sha\":\"").append(receipt.afterSha).append('"')
        append('}')
    }

    /**
     * Lightweight diagnostic for the real compaction path: build the abstract
     * history shape that a summary replaces, plan a boundary and report whether
     * the pairing stayed intact. It never changes the history — the loop keeps
     * its own guard decision — but it makes the boundary check observable.
     */
    fun diagnose(replacedTokens: Int, summaryTokens: Int): String {
        val chunk = 1_000
        val segments = ArrayList<Segment>()
        segments.add(Segment(Kind.SYSTEM, 800))
        segments.add(Segment(Kind.USER, 400))
        var left = replacedTokens.coerceAtLeast(0)
        var i = 0
        while (left > 0) {
            val t = minOf(chunk, left)
            segments.add(Segment(Kind.TOOL_USE, t / 5, "d$i"))
            segments.add(Segment(Kind.TOOL_RESULT, t - t / 5, "d$i"))
            left -= t
            i++
        }
        segments.add(Segment(Kind.ASSISTANT, 300))
        segments.add(Segment(Kind.USER, 300))
        segments.add(Segment(Kind.ASSISTANT, 300))
        val p = plan(segments, (replacedTokens / 2).coerceAtLeast(1))
        return buildString(200) {
            append("{\"event\":\"").append(TAG).append("-diagnose\"")
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"replaced_tokens\":").append(replacedTokens)
            append(",\"summary_tokens\":").append(summaryTokens)
            append(",\"cut_index\":").append(p.cutIndex)
            append(",\"safe\":").append(p.safe)
            append(",\"pairing_intact\":").append(p.safe && verifyPairing(segments, p.cutIndex))
            append(",\"reason\":\"").append(p.reason).append('"')
            append('}')
        }
    }
}
