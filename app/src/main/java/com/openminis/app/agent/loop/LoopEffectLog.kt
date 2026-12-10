package com.openminis.app.agent.loop

/**
 * Effect log with sealed results and cancellation propagation.
 *
 * A tool call can finish, be killed, or vanish with the process (LMK). Only the
 * first case has a known result. Everything else must be recorded as UNKNOWN and
 * must never be replayed, because the command may already have written a file,
 * sent a message or spent a quota. This is the loop-side counterpart of the
 * sandbox's `ShellTermination` / `PendingWAL` vocabulary.
 *
 * Lifecycle: begin -> seal(resultDigest) OR markUnknown. [cancel] drains every
 * unsealed effect to UNKNOWN and reports the residual running count, so a stop
 * cannot leave a phantom tool still executing. [resume] reuses only SEALED
 * results and never replays UNKNOWN ones.
 *
 * Pure JVM, synchronised: the dispatcher runs tool slots concurrently.
 */
class LoopEffectLog {

    companion object {
        const val TAG = "loop-effect"
        const val POLICY_VERSION = "board01-1"
    }

    enum class EffectState(val wire: String) {
        PLANNED("planned"), RUNNING("running"), SEALED("sealed"), UNKNOWN("unknown"),
    }

    data class Effect(
        val id: String,
        val tool: String,
        val idempotent: Boolean,
        val state: EffectState,
        val resultDigest: String? = null,
    )

    data class CancelReport(
        val drained: List<Effect>,
        val residual: Int,
        val replayAllowed: Boolean,
    )

    data class ResumePlan(
        val reusable: List<Effect>,
        val unknown: List<Effect>,
        val replayAllowed: Boolean,
    )

    private val effects = LinkedHashMap<String, Effect>()

    /** Duplicate ids are rejected: one execution id, one effect. */
    @Synchronized
    fun begin(id: String, tool: String, idempotent: Boolean = false): Boolean {
        if (id.isBlank() || effects.containsKey(id)) return false
        effects[id] = Effect(id.take(96), tool.take(64), idempotent, EffectState.PLANNED)
        return true
    }

    @Synchronized
    fun markRunning(id: String): Boolean {
        val e = effects[id] ?: return false
        if (e.state != EffectState.PLANNED) return false
        effects[id] = e.copy(state = EffectState.RUNNING)
        return true
    }

    @Synchronized
    fun seal(id: String, resultDigest: String): Boolean {
        val e = effects[id] ?: return false
        if (e.state == EffectState.SEALED || e.state == EffectState.UNKNOWN) return false
        effects[id] = e.copy(state = EffectState.SEALED, resultDigest = resultDigest.take(128))
        return true
    }

    @Synchronized
    fun markUnknown(id: String): Boolean {
        val e = effects[id] ?: return false
        if (e.state == EffectState.SEALED) return false
        effects[id] = e.copy(state = EffectState.UNKNOWN, resultDigest = null)
        return true
    }

    @Synchronized
    fun snapshot(): List<Effect> = effects.values.toList()

    @Synchronized
    fun residualTools(): Int = effects.values.count {
        it.state == EffectState.PLANNED || it.state == EffectState.RUNNING
    }

    /** Stop: drain unsealed effects, report that nothing is left running. */
    @Synchronized
    fun cancel(): CancelReport {
        val pending = effects.values.filter {
            it.state == EffectState.PLANNED || it.state == EffectState.RUNNING
        }
        for (e in pending) effects[e.id] = e.copy(state = EffectState.UNKNOWN, resultDigest = null)
        return CancelReport(pending, residualTools(), replayAllowed = false)
    }

    /** Cold start: only sealed results are reusable; UNKNOWN is query-only. */
    @Synchronized
    fun resume(): ResumePlan = ResumePlan(
        reusable = effects.values.filter { it.state == EffectState.SEALED },
        unknown = effects.values.filter { it.state == EffectState.UNKNOWN },
        replayAllowed = false,
    )

    fun line(cancel: CancelReport? = null): String = buildString {
        val snap = snapshot()
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"effects\":").append(snap.size)
        append(",\"sealed\":").append(snap.count { it.state == EffectState.SEALED })
        append(",\"unknown\":").append(snap.count { it.state == EffectState.UNKNOWN })
        append(",\"residual_tools\":").append(residualTools())
        append(",\"cancelled\":").append(cancel != null)
        cancel?.let {
            append(",\"drained\":").append(it.drained.size)
            append(",\"replay_allowed\":").append(it.replayAllowed)
        }
        append('}')
    }
}
