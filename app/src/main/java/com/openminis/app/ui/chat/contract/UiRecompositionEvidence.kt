package com.openminis.app.ui.chat.contract

/**
 * Board 14 P2: make recomposition / stability "invisible" claims measurable
 * as a declared static inventory, not as a fake Compose compiler report.
 *
 * `recompositionCount` / `skippedCount` / `compositionCount` and
 * `composables.txt` are 0 hits in main; `StreamPerfMonitor` measures OUR
 * flattening code, not Compose recomposition. This object inventories the
 * stable-identity conventions that DO exist, assigns each a declared
 * stability class, and emits a skip-budget verdict over a deterministic
 * streaming sequence. It explicitly refuses to claim a real compiler report
 * or recomposition counter: `compiler_report_generated=false` and
 * `recomposition_counter_measured=false` are first-class outputs.
 *
 * Pure JVM: no Android, no org.json.
 */
object UiRecompositionEvidence {

    const val TAG = "ui-recomposition-evidence"
    const val POLICY_VERSION = "board14-2"
    const val CORPUS_TICKS = 1_000
    const val DECLARED_STABLE_SITES = 6

    enum class Stability { DECLARED_STABLE, DERIVED_STATE_GATED, UNMEASURED }

    data class Site(
        val key: String,
        val sourceFile: String,
        val stability: Stability,
        val reason: String,
    )

    val SITES: List<Site> = listOf(
        Site("stable_row_keys_content_types", "ui/chat/ChatFlatItems.kt",
            Stability.DECLARED_STABLE, "12 key/contentType pairs keyed by ids-not-index"),
        Site("derived_state_of", "ui/chat/ChatAssistantMessageUI.kt",
            Stability.DERIVED_STATE_GATED, "high-frequency-to-low-frequency filter"),
        Site("snapshot_flow", "ui/chat/ChatFlatItems.kt",
            Stability.DERIVED_STATE_GATED, "snapshotFlow collectLatest withFrameNanos"),
        Site("conflate_sample", "ui/chat/ChatScreen.kt",
            Stability.UNMEASURED, "two wall-clock sample literals without frame link"),
        Site("remember_saveable_slots", "ui/chat/ChatScreen.kt",
            Stability.DECLARED_STABLE, "local composable state with stableKey"),
        Site("compiler_stability_report", "no-file",
            Stability.UNMEASURED, "no composables.txt / classes.txt in main or CI"),
    )

    data class Verdict(
        val tick: Int,
        val frameMs: Double,
        val skipBudget: Int,
        val restartsAllowed: Int,
        val declaredStableSites: Int,
        val unmeasuredSites: Int,
        val reason: String,
    ) {
        /** Declared policy only; no Compose counter backs this number. */
        val measured: Boolean get() = false
    }

    data class Report(
        val ticks: Int,
        val declaredStable: Int,
        val derivedStateGated: Int,
        val unmeasured: Int,
        val restartsAllowed: Int,
        val slowFrames: Int,
        val violations: Int,
    ) {
        val inventoryComplete: Boolean get() =
            declaredStable + derivedStateGated + unmeasured == SITES.size
        val noMeasuredClaim: Boolean get() = violations == 0
    }

    fun decide(tick: Int, frameMs: Double): Verdict {
        val budget = StreamFrameBudget.coalesceBudget(frameMs)
        val stable = SITES.count { it.stability == Stability.DECLARED_STABLE }
        val unknown = SITES.count { it.stability == Stability.UNMEASURED }
        return Verdict(tick, frameMs, budget, budget, stable, unknown,
            if (frameMs > StreamFrameBudget.JANK_MS)
                "slow-frame-coalesce-budget-declared-only" else "within-budget")
    }

    /**
     * 1,000 streaming ticks. The skip budget is the shipped guard's
     * coalesceBudget(); nothing here is a Compose compiler metric.
     */
    fun corpus(count: Int = CORPUS_TICKS): Report {
        var slow = 0; var restarts = 0; var violations = 0
        for (i in 0 until count) {
            val frameMs = if (i % 9 == 0) 20.0 + (i % 70) else 6.0 + (i % 9)
            val v = decide(i, frameMs)
            restarts += v.restartsAllowed
            if (frameMs > StreamFrameBudget.JANK_MS) slow++
            if (v.measured) violations++
            if (v.skipBudget < 1) violations++
        }
        return Report(count,
            SITES.count { it.stability == Stability.DECLARED_STABLE },
            SITES.count { it.stability == Stability.DERIVED_STATE_GATED },
            SITES.count { it.stability == Stability.UNMEASURED },
            restarts, slow, violations)
    }

    fun line(v: Verdict): String = buildString(320) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"tick\":").append(v.tick)
        append(",\"frame_ms\":").append(v.frameMs)
        append(",\"skip_budget_declared\":").append(v.skipBudget)
        append(",\"declared_stable_sites\":").append(v.declaredStableSites)
        append(",\"unmeasured_sites\":").append(v.unmeasuredSites)
        append(",\"compiler_report_generated\":false")
        append(",\"recomposition_counter_measured\":").append(v.measured)
        append(",\"reason\":\"").append(v.reason).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(r: Report = corpus()): String = buildString(360) {
        append("{\"event\":\"").append(TAG).append("-audit\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"ticks\":").append(r.ticks)
        append(",\"declared_stable\":").append(r.declaredStable)
        append(",\"derived_state_gated\":").append(r.derivedStateGated)
        append(",\"unmeasured\":").append(r.unmeasured)
        append(",\"restarts_allowed_declared\":").append(r.restartsAllowed)
        append(",\"slow_frames\":").append(r.slowFrames)
        append(",\"violations\":").append(r.violations)
        append(",\"inventory_complete\":").append(r.inventoryComplete)
        append(",\"no_measured_claim\":").append(r.noMeasuredClaim)
        append(",\"compiler_report_generated\":false")
        append(",\"security_boundary\":false")
        append('}')
    }
}
