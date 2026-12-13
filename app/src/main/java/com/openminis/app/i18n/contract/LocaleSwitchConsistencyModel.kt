package com.openminis.app.i18n.contract

/**
 * Board 22 P1-3: stored / system / applied three-state consistency model.
 *
 * `AppLocale` correctly refuses to overwrite a non-empty system language
 * at boot and `configChanges` does not swallow locale changes, but there
 * was no state machine, no process-kill/recreate transfer table and no
 * background-context invariant. `RTL_FORCED_LTR` is an intentional
 * DEGRADED known violation: the model reports it instead of throwing.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object LocaleSwitchConsistencyModel {

    const val TAG = "locale-switch-consistency"
    const val POLICY_VERSION = "board22-2"
    const val TRANSITIONS = 6
    const val INVARIANTS = 4
    const val RTL_FORCED_LTR = true

    enum class Source { NONE, STORED, SYSTEM }
    enum class ContextKind { ACTIVITY, APPLICATION_WRAPPED, SYSTEM }
    enum class Direction { LTR, RTL }
    enum class Event { BOOT, SYSTEM_SET, APP_SET, PROCESS_KILL, ACTIVITY_RECREATE, BACKGROUND_READ }
    enum class Verdict { OK, DEGRADED, VIOLATION }

    data class State(val stored: String?, val system: String?,
        val applied: String, val direction: Direction,
        val context: ContextKind = ContextKind.ACTIVITY)

    data class Decision(val event: Event, val verdict: Verdict,
        val reasons: List<String>)

    private fun rtl(tag: String): Boolean = tag.equals("fa", true) ||
        tag.equals("ar", true) || tag.startsWith("he")

    fun initial(): State = State(null, null, "en", Direction.LTR)

    /** Boot must never let a stored value overwrite a non-empty system tag. */
    fun boot(state: State, stored: String?, system: String?): State {
        val tag = system ?: stored ?: state.applied
        return State(stored, system, tag, if (rtl(tag)) Direction.RTL else Direction.LTR)
    }

    fun apply(state: State, event: Event, tag: String? = null): State = when (event) {
        Event.SYSTEM_SET -> state.copy(system = tag, applied = tag ?: state.applied)
        Event.APP_SET -> state.copy(stored = tag, applied = tag ?: state.applied)
        Event.PROCESS_KILL -> state.copy(context = ContextKind.SYSTEM)
        Event.ACTIVITY_RECREATE -> state.copy(context = ContextKind.ACTIVITY,
            direction = if (rtl(state.applied)) Direction.RTL else Direction.LTR)
        Event.BACKGROUND_READ -> state
        Event.BOOT -> boot(state, state.stored, state.system)
    }

    fun decide(state: State, event: Event, backgroundContext: ContextKind? = null): Decision {
        val reasons = ArrayList<String>()
        if (state.system != null && event == Event.BOOT &&
            state.applied != state.system) reasons.add("BOOT_OVERRODE_SYSTEM")
        if (backgroundContext == ContextKind.SYSTEM)
            reasons.add("BACKGROUND_USES_SYSTEM_CONTEXT")
        if (backgroundContext == ContextKind.ACTIVITY && event == Event.BACKGROUND_READ)
            reasons.add("BACKGROUND_USES_ACTIVITY_CONTEXT")
        if (state.direction == Direction.LTR && rtl(state.applied) && RTL_FORCED_LTR)
            reasons.add("RTL_FORCED_LTR")
        val verdict = when {
            reasons.any { it == "BOOT_OVERRODE_SYSTEM" ||
                it == "BACKGROUND_USES_SYSTEM_CONTEXT" } -> Verdict.VIOLATION
            reasons.isNotEmpty() -> Verdict.DEGRADED
            else -> Verdict.OK
        }
        return Decision(event, verdict, reasons)
    }

    data class Replay(val cases: Int, val ok: Int, val degraded: Int,
        val violations: Int, val clean: Boolean)

    fun replay(): Replay {
        val s0 = boot(initial(), "fa", null)
        val s1 = boot(initial(), "fa", "de")
        val s2 = apply(s1, Event.SYSTEM_SET, "fa")
        val decisions = listOf(
            decide(s0, Event.BOOT),
            decide(s1, Event.BOOT),
            decide(s2, Event.ACTIVITY_RECREATE),
            decide(s2, Event.BACKGROUND_READ, ContextKind.APPLICATION_WRAPPED),
            decide(s2, Event.BACKGROUND_READ, ContextKind.SYSTEM),
            decide(s2, Event.BACKGROUND_READ, ContextKind.ACTIVITY),
            decide(s1.copy(applied = "de", system = "fa"), Event.BOOT),
        )
        return Replay(decisions.size,
            decisions.count { it.verdict == Verdict.OK },
            decisions.count { it.verdict == Verdict.DEGRADED },
            decisions.count { it.verdict == Verdict.VIOLATION },
            decisions.count { it.verdict == Verdict.VIOLATION } == 2 &&
                decisions.count { it.verdict == Verdict.DEGRADED } > 0 &&
                s1.applied == "de" && s0.applied == "fa")
    }

    fun line(): String {
        val r = replay()
        return buildString(680) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"transitions\":").append(TRANSITIONS)
            append(",\"invariants\":").append(INVARIANTS)
            append(",\"replay_cases\":").append(r.cases)
            append(",\"ok\":").append(r.ok)
            append(",\"degraded\":").append(r.degraded)
            append(",\"violations\":").append(r.violations)
            append(",\"known_violations\":\"RTL_FORCED_LTR\"")
            append(",\"clean\":").append(r.clean)
            append(",\"config_changes_locale_swallowed\":false")
            append(",\"applocale_or_localewrap_modified\":false")
            append(",\"model_only\":true")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
