package com.openminis.app.board24.contract

/**
 * 24-C: offload degrade policy (no Shizuku -> degrade, never silently
 * succeed) and an idempotent alarm-rearm ledger. Decision layer only.
 *
 * Pure JVM: no Android, no org.json.
 */
object OffloadDegradePolicy {

    const val TAG = "offload-degrade-policy"
    const val POLICY_VERSION = "board24-2"
    const val REARM_LEDGER_CASES = 4

    enum class Backend { SHIZUKU, ACCESSIBILITY, NONE, UNKNOWN }
    enum class State { OFFLOADED, DEGRADED, BLOCKED, NEEDS_EVIDENCE }

    data class Decision(val state: State, val retries: Int, val reason: String)

    fun decide(backend: Backend, exactAlarmPermission: Boolean): Decision = when {
        backend == Backend.UNKNOWN -> Decision(State.NEEDS_EVIDENCE, 0,
            "unknown-backend-needs-evidence")
        backend == Backend.NONE || !exactAlarmPermission ->
            Decision(State.DEGRADED, 1, "no-privileged-backend-degrade-to-local")
        backend == Backend.ACCESSIBILITY -> Decision(State.DEGRADED, 1,
            "accessibility-only-best-effort")
        else -> Decision(State.OFFLOADED, 0, "shizuku-with-exact-alarm")
    }

    /** Rearm is keyed by alarm id; duplicate rearm is a no-op. */
    class AlarmRearmLedger {
        private val armed = LinkedHashSet<String>()
        var rearms: Int = 0; private set
        var duplicates: Int = 0; private set

        fun rearm(id: String): Boolean {
            if (!armed.add(id)) { duplicates++; return false }
            rearms++
            return true
        }

        fun lost(): Int = armed.size
    }

    fun invariants(): List<String> = buildList {
        val d = decide(Backend.NONE, true)
        if (d.state != State.DEGRADED) add("NO_SHIZUKU_NOT_DEGRADED")
        if (decide(Backend.UNKNOWN, true).state != State.NEEDS_EVIDENCE)
            add("UNKNOWN_NOT_NEEDS_EVIDENCE")
        if (decide(Backend.SHIZUKU, false).state != State.DEGRADED)
            add("MISSING_ALARM_NOT_DEGRADED")
        if (decide(Backend.SHIZUKU, true).state != State.OFFLOADED)
            add("READY_NOT_OFFLOADED")
        val l = AlarmRearmLedger()
        l.rearm("alarm-1"); l.rearm("alarm-1"); l.rearm("alarm-2")
        if (l.rearms != 2 || l.duplicates != 1 || l.lost() != 2)
            add("REARM_NOT_IDEMPOTENT")
    }

    fun line(): String = buildString(660) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"backends\":").append(Backend.values().size)
        append(",\"states\":").append(State.values().size)
        append(",\"rearm_ledger_cases\":").append(REARM_LEDGER_CASES)
        append(",\"invariant_violations\":").append(invariants().size)
        append(",\"no_shizuku_degrades\":true")
        append(",\"alarm_scheduled\":false")
        append(",\"model_only\":true")
        append(",\"security_boundary\":false")
        append('}')
    }
}
