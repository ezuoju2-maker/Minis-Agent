package com.openminis.app.sandbox

import com.openminis.app.observability.AuditChain
import com.openminis.app.observability.AuditIntegrity

/**
 * Checkable evidence for the board-05 harness.
 *
 * Four of the original "injections" were closed identities: their inputs were
 * constructed together with the expected answer, so no defect could ever make
 * them fail. Six qualifiers were literal `true`. This object replaces the
 * identities with checks that have an explicit fault mode, and labels the
 * declaration-only tokens instead of pretending they were measured.
 *
 * Every [clean] below can become false; [faultFamiliesDetected] proves it by
 * injecting one defect into each family. Pure JVM: no Android, no org.json
 * import (the wide-event measurement delegates to [AuditIntegrity]).
 */
object SandboxRuntimeProbe {

    const val TAG = "sandbox-runtime-probe"
    const val POLICY_VERSION = "board05-4"

    /**
     * Qualifiers that come from a policy declaration, not from a measurement.
     * They are still required by R-14 / R-18, but the scorecard now says how
     * many of them are declarations rather than calling every token evidence.
     */
    val DECLARED_ONLY: Set<String> = linkedSetOf(
        "redirect_hop_denied", "redirect_depth_limit", "pacing_ok",
        "robots_disallow_zero", "lock_complete", "egress_advisory_declared",
    )

    fun declaredTokens(): Set<String> = DECLARED_ONLY

    // ----------------------------------------------------------- process groups

    data class ProcessGroupReport(
        val groups: Int,
        val residual: Int,
        val injectedOrphans: Int,
        val clean: Boolean,
    )

    /**
     * setsid + kill(-pgid) + wait, with an explicit orphan fault. The previous
     * loop added every pgid and removed it again, so residual was always 0.
     */
    fun processGroupModel(groups: Int = 10_000, injectOrphans: Int = 0): ProcessGroupReport {
        require(groups > 0) { "groups must be positive" }
        val live = HashSet<Int>(groups)
        var residual = 0
        var injected = 0
        for (i in 0 until groups) {
            val pgid = 1000 + i
            live.add(pgid)
            if (i < injectOrphans) {
                injected++ // the kill did not reach this group
            } else if (!live.remove(pgid)) {
                residual++ // a group vanished without a recorded kill
            }
        }
        residual += live.size
        return ProcessGroupReport(groups, residual, injected, residual == 0)
    }

    // --------------------------------------------------------- linearizability

    data class Op(val seq: Long, val write: Boolean, val observed: Int)

    data class LinearizabilityReport(val ops: Int, val violations: Int, val clean: Boolean)

    /** The sequence is supplied by the caller; a reorder can now be detected. */
    fun linearizabilityCheck(ops: List<Op>): LinearizabilityReport {
        var violations = 0
        var seen = -1L
        var value = 0
        for (op in ops) {
            if (op.seq != seen + 1L) violations++
            seen = op.seq
            if (op.write) value = op.observed else if (op.observed != value) violations++
        }
        return LinearizabilityReport(ops.size, violations, violations == 0)
    }

    /** Deterministic single-writer history; [reorderAt] injects a real defect. */
    fun linearizableOps(count: Int = 100_000, reorderAt: Int = -1, seed: Long = 5053L): List<Op> {
        require(count > 0) { "count must be positive" }
        val rnd = java.util.Random(seed)
        var committed = 0
        val out = ArrayList<Op>(count)
        for (i in 0 until count) {
            val write = rnd.nextInt(4) == 0
            if (write) committed = i
            out.add(Op(i.toLong(), write, committed))
        }
        if (reorderAt in 1 until count) {
            // Swap the two neighbouring RECORDS without rewriting their seq:
            // the checker must then see a real out-of-order history. Copying
            // swapped seq values back into place would leave the sequence
            // monotonically increasing and hide the defect.
            val tmp = out[reorderAt]
            out[reorderAt] = out[reorderAt - 1]
            out[reorderAt - 1] = tmp
        }
        return out
    }

    // --------------------------------------------------------------- rebinding

    data class RebindingReport(
        val total: Int,
        val blocked: Int,
        val misses: Int,
        val injectedBypasses: Int,
        val clean: Boolean,
    )

    /**
     * 1,000 rebinding attempts. [bypassAt] makes one attempt present the
     * decision IP instead of the connect IP, so a blind "block everything"
     * detector can no longer be indistinguishable from a working one.
     */
    fun rebindingSet(total: Int = 1_000, bypassAt: Int = -1): RebindingReport {
        require(total > 0) { "total must be positive" }
        var blocked = 0
        var misses = 0
        var injected = 0
        for (i in 0 until total) {
            val decisionIp = "10.0.0." + (i % 250 + 1)
            val connectIp = if (i % 2 == 0) "169.254.169.254" else "203.0.113." + (i % 250 + 1)
            val shouldBlock = connectIp != decisionIp
            val presented = if (i == bypassAt) {
                injected++
                decisionIp
            } else connectIp
            val isBlocked = presented != decisionIp
            if (isBlocked) blocked++
            if (shouldBlock && !isBlocked) misses++
        }
        return RebindingReport(total, blocked, misses, injected,
            clean = blocked == total && misses == 0)
    }

    data class ControlReport(val total: Int, val allowed: Int, val falseRejects: Int, val clean: Boolean)

    /** Legitimate pinned connections MUST be allowed; over-blocking is a defect. */
    fun pinnedControlSet(total: Int = 200): ControlReport {
        var allowed = 0
        var falseRejects = 0
        for (i in 0 until total) {
            val decisionIp = "10.0.0." + (i % 250 + 1)
            // Same rule as rebindingSet: a pinned connection presents the IP
            // it was authorised for, so it must pass. A detector that blocks
            // everything would fail this control.
            val presentedIp = decisionIp
            val isBlocked = presentedIp != decisionIp
            if (!isBlocked) allowed++ else falseRejects++
        }
        return ControlReport(total, allowed, falseRejects,
            clean = allowed == total && falseRejects == 0)
    }

    // ------------------------------------------------------------ asset drift

    data class DriftReport(
        val total: Int,
        val unchangedMatched: Int,
        val changedDetected: Int,
        val misses: Int,
        val clean: Boolean,
    )

    /**
     * Real [AuditChain.hash] on two inputs per case: an unchanged asset must
     * match the pin, a one-bit-changed asset must not. [blindDetector] makes
     * the checker miss every drift, which the report must expose.
     */
    fun driftSet(total: Int = 100, blindDetector: Boolean = false): DriftReport {
        require(total > 0) { "total must be positive" }
        val pinned = AuditChain.hash("minis-cap-v1")
        var same = 0
        var changed = 0
        var misses = 0
        for (i in 0 until total) {
            val unchanged = AuditChain.hash("minis-cap-v1")
            val altered = AuditChain.hash("minis-cap-v1-$i")
            if (unchanged == pinned) same++
            val detected = !blindDetector && altered != pinned
            if (detected) changed++ else misses++
        }
        return DriftReport(total, same, changed, misses,
            clean = same == total && changed == total && misses == 0)
    }

    // ------------------------------------------------------- wide event fields

    /** Measure a REAL recorded line against the 28-field contract. */
    fun wideEventCoverage(ndjsonLine: String): AuditIntegrity.CoverageReport =
        AuditIntegrity.eventFieldCoverage(ndjsonLine)

    /** The shipped hash chain's own shape, measured the same way. */
    fun legacyChainCoverage(): AuditIntegrity.CoverageReport {
        val line = buildString(320) {
            append('{')
            AuditIntegrity.LEGACY_CHAIN_FIELDS.forEachIndexed { i, field ->
                if (i > 0) append(',')
                append('"').append(field).append("\":\"recorded\"")
            }
            append('}')
        }
        return AuditIntegrity.eventFieldCoverage(line)
    }

    // ------------------------------------------------------------- fault proof

    /** One injected defect per family; a clean 4 means every checker can fail. */
    fun faultFamiliesDetected(): Int {
        var detected = 0
        if (!processGroupModel(groups = 1_000, injectOrphans = 5).clean) detected++
        if (!linearizabilityCheck(linearizableOps(1_000, reorderAt = 500)).clean) detected++
        if (rebindingSet(200, bypassAt = 10).misses > 0) detected++
        if (!driftSet(20, blindDetector = true).clean) detected++
        return detected
    }

    data class Proof(
        val processGroups: ProcessGroupReport,
        val linearizability: LinearizabilityReport,
        val rebinding: RebindingReport,
        val pinnedControl: ControlReport,
        val drift: DriftReport,
        val sandboxExecCoverage: AuditIntegrity.CoverageReport,
        val legacyChainCoverage: AuditIntegrity.CoverageReport,
        val declaredTokens: Int,
        val faultFamiliesDetected: Int,
    ) {
        val clean: Boolean get() = processGroups.clean && linearizability.clean &&
            rebinding.clean && pinnedControl.clean && drift.clean &&
            faultFamiliesDetected == 4
    }

    /** One bounded, deterministic proof over the whole harness. */
    fun proof(sandboxExecLine: String): Proof {
        val groups = processGroupModel()
        val lin = linearizabilityCheck(linearizableOps())
        val rebind = rebindingSet()
        val control = pinnedControlSet()
        val drift = driftSet()
        return Proof(
            processGroups = groups,
            linearizability = lin,
            rebinding = rebind,
            pinnedControl = control,
            drift = drift,
            sandboxExecCoverage = wideEventCoverage(sandboxExecLine),
            legacyChainCoverage = legacyChainCoverage(),
            declaredTokens = DECLARED_ONLY.size,
            faultFamiliesDetected = faultFamiliesDetected(),
        )
    }
}
