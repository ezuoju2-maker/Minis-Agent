package com.openminis.app.devicecontrol

/**
 * Side-effect policy and in-flight gesture accounting for board 07.
 *
 * The shipped `ActionJournal.verifyTerminals()` only checks that a record's
 * code is not UNKNOWN. It has no rule saying "a click or a gesture that may
 * already have reached the UI must never be replayed", and no way to say
 * "dispatched, callback never came back". `MinisAccessibilityService`
 * dispatches a gesture on the main looper and waits on a latch: on timeout the
 * call returns false, but the system may still be executing the stroke. That
 * is the classic UNKNOWN_OUTCOME that board 06 already fixed for CDP.
 *
 * This object reuses the existing `ActionCode` vocabulary and adds the missing
 * replay rule plus a four-state in-flight ledger (sent / acked / cancelled /
 * unknown) with disconnect reconciliation. It is deliberately pure JVM so the
 * whole lifecycle can be exercised without an AccessibilityService.
 *
 * Pure JVM, deterministic clock injection, no Android, no org.json.
 */
object DeviceOutcomePolicy {

    const val TAG = "device-outcome-policy"
    const val POLICY_VERSION = "board07-2"

    enum class SideEffect { READ_ONLY, IDEMPOTENT, UNKNOWN, DESTRUCTIVE }

    /** Shared instance used by the host service; injectable clock for tests. */
    val gestureLedger = DeviceGestureLedger()

    fun classify(action: String, risk: String): SideEffect {
        val a = action.trim().lowercase()
        val r = risk.trim().lowercase()
        return when {
            r == "dangerous" || r == "destructive" -> SideEffect.DESTRUCTIVE
            r == "unknown" || a.contains("gesture") || a.contains("tap xy") -> SideEffect.UNKNOWN
            a.startsWith("ui ") || a.startsWith("wait") || a.startsWith("journal") ||
                a.startsWith("service") || a.startsWith("goal") || a.contains("dump") ||
                a.contains("screen") || a.contains("extract") -> SideEffect.READ_ONLY
            a.contains("input") || a.contains("settext") || a.contains("click") ||
                a.contains("scroll") || a.contains("key") -> SideEffect.IDEMPOTENT
            else -> SideEffect.UNKNOWN
        }
    }

    /**
     * A replay is allowed only for a read-only action, or an idempotent action
     * with a real business key, and only when the outcome is known. Anything
     * dispatched-but-unacknowledged is never safe to send twice.
     */
    fun replayAllowed(
        effect: SideEffect,
        code: ActionCode,
        idempotencyKey: String,
    ): Boolean {
        if (effect == SideEffect.UNKNOWN || effect == SideEffect.DESTRUCTIVE) return false
        if (code == ActionCode.UNKNOWN || code == ActionCode.GESTURE_CANCELLED ||
            code == ActionCode.A11Y_DISCONNECTED
        ) return false
        if (effect == SideEffect.IDEMPOTENT && idempotencyKey.isBlank()) return false
        return true
    }

    data class Decision(
        val effect: SideEffect,
        val code: ActionCode,
        val idempotencyKey: String,
        val replayAllowed: Boolean,
    )

    fun decide(action: String, risk: String, code: ActionCode, idempotencyKey: String = ""): Decision {
        val effect = classify(action, risk)
        return Decision(effect, code, idempotencyKey, replayAllowed(effect, code, idempotencyKey))
    }

    fun invariants(decisions: List<Decision>): List<String> = buildList {
        for ((i, d) in decisions.withIndex()) {
            if (d.replayAllowed && (d.effect == SideEffect.UNKNOWN ||
                    d.effect == SideEffect.DESTRUCTIVE)
            ) add("UNKNOWN_OR_DESTRUCTIVE_REPLAY_ALLOWED:$i")
            if (d.replayAllowed && d.code == ActionCode.UNKNOWN) add("UNKNOWN_CODE_REPLAY_ALLOWED:$i")
            if (d.replayAllowed && d.effect == SideEffect.IDEMPOTENT &&
                d.idempotencyKey.isBlank()
            ) add("IDEMPOTENT_WITHOUT_KEY_REPLAY_ALLOWED:$i")
        }
    }

    fun line(): String {
        val s = gestureLedger.stats()
        return buildString(300) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"inflight_sent\":").append(s.sent)
            append(",\"inflight_acked\":").append(s.acked)
            append(",\"inflight_cancelled\":").append(s.cancelled)
            append(",\"inflight_unknown\":").append(s.unknown)
            append(",\"late_acks\":").append(s.lateAcks)
            append(",\"replay_refusals\":").append(s.replayRefusals)
            append(",\"replay_allowed_on_acked\":").append(s.replayAllowedOnAcked)
            append(",\"evidence_note\":\"jvm-ledger-no-device-dispatch\"")
            append('}')
        }
    }
}

/**
 * Four-state in-flight ledger for `dispatchGesture`. The host layer records
 * `sent` before posting to the main looper, settles on `onCompleted` /
 * `onCancelled`, and marks UNKNOWN_OUTCOME when the latch times out. A service
 * disconnect turns every still-SENT entry into UNKNOWN_OUTCOME; a later
 * callback is a late ack and must be reported, not silently applied.
 */
class DeviceGestureLedger(private val clock: () -> Long = { System.currentTimeMillis() }) {

    enum class State { SENT, ACKED, CANCELLED, UNKNOWN_OUTCOME }

    data class Entry(
        val id: String,
        val method: String,
        val effect: DeviceOutcomePolicy.SideEffect,
        val sentAt: Long,
        val state: State,
        val note: String = "",
    )

    data class Disconnect(val unknownIds: List<String>, val at: Long) {
        val unknownCount: Int get() = unknownIds.size
    }

    data class Reconciliation(
        val lateAcks: Int,
        val orphanIds: List<String>,
        val unknownIds: List<String>,
        val replayRefusals: Int,
        /** Control: known-output entries that ARE replayable. Zero here means
         * "replay is always refused", which would be a tautology, not evidence. */
        val replayAllowedOnAcked: Int,
    )

    data class Stats(
        val sent: Int,
        val acked: Int,
        val cancelled: Int,
        val unknown: Int,
        val lateAcks: Int,
        val replayRefusals: Int,
        val replayAllowedOnAcked: Int,
    )

    private val lock = Any()
    private val entries = LinkedHashMap<String, Entry>()
    private var seq = 0L
    private var lateAcks = 0

    fun sent(method: String, effect: DeviceOutcomePolicy.SideEffect): String = synchronized(lock) {
        seq += 1
        val id = "g" + seq.toString(36)
        entries[id] = Entry(id, method, effect, clock(), State.SENT)
        id
    }

    private fun settle(id: String, state: State, note: String): Boolean = synchronized(lock) {
        val e = entries[id] ?: return false
        if (e.state != State.SENT) {
            // A duplicate settle is a caller error, not a late ack. Only the
            // explicit `lateAck()` path counts one; otherwise a single late
            // callback would be counted twice and the state note overwritten.
            return false
        }
        entries[id] = e.copy(state = state, note = note)
        true
    }

    fun acked(id: String): Boolean = settle(id, State.ACKED, "on-completed")

    fun cancelled(id: String): Boolean = settle(id, State.CANCELLED, "on-cancelled")

    fun unknown(id: String, reason: String): Boolean = settle(id, State.UNKNOWN_OUTCOME, reason)

    fun lateAck(id: String): Boolean = synchronized(lock) {
        val e = entries[id] ?: return false
        if (e.state == State.SENT) return false
        lateAcks += 1
        entries[id] = e.copy(note = "late-ack-after-disconnect")
        true
    }

    fun disconnect(reason: String): Disconnect = synchronized(lock) {
        val pending = entries.filter { it.value.state == State.SENT }
        for ((id, e) in pending) {
            entries[id] = e.copy(state = State.UNKNOWN_OUTCOME, note = reason)
        }
        Disconnect(pending.keys.sorted(), clock())
    }

    fun reconcile(remoteIds: Set<String>): Reconciliation = synchronized(lock) {
        val late = entries.values.count { it.note == "late-ack-after-disconnect" }
        val orphans = remoteIds.filter { !entries.containsKey(it) }.sorted()
        val unknown = entries.filter { it.value.state == State.UNKNOWN_OUTCOME }.map { it.key }.sorted()
        val refusals = unknown.count { !mayReplay(it) }
        val allowedOnAcked = entries.values.count {
            it.state == State.ACKED && mayReplay(it.id)
        }
        Reconciliation(late, orphans, unknown, refusals, allowedOnAcked)
    }

    fun mayReplay(id: String): Boolean = synchronized(lock) {
        val e = entries[id] ?: return false
        if (e.state != State.ACKED) return false
        DeviceOutcomePolicy.replayAllowed(e.effect, ActionCode.OK, "business-key")
    }

    fun snapshot(): List<Entry> = synchronized(lock) { entries.values.toList() }

    fun stats(): Stats = synchronized(lock) {
        val vals = entries.values
        Stats(
            sent = vals.size,
            acked = vals.count { it.state == State.ACKED },
            cancelled = vals.count { it.state == State.CANCELLED },
            unknown = vals.count { it.state == State.UNKNOWN_OUTCOME },
            lateAcks = lateAcks,
            replayRefusals = vals.count {
                it.state == State.UNKNOWN_OUTCOME && !mayReplay(it.id)
            },
            replayAllowedOnAcked = vals.count {
                it.state == State.ACKED && mayReplay(it.id)
            },
        )
    }

    fun reset() = synchronized(lock) {
        entries.clear()
        seq = 0L
        lateAcks = 0
    }
}
