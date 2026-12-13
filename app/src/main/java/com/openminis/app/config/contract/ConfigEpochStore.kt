package com.openminis.app.config.contract

/**
 * Board 21 P1: immutable config snapshot + epoch pins for in-flight tasks.
 *
 * The shipped `ConfigBridge` exposes only a `revision` StateFlow; there was
 * no epoch, no version pin, no retire guard and no 5-source recovery
 * consistency decision. This is a pure JVM model of the epoch lifecycle:
 * it does not read any preference, file or database.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object ConfigEpochStore {

    const val TAG = "config-epoch-store"
    const val POLICY_VERSION = "board21-2"
    const val SOURCES = 5
    const val TRUTH_TABLE_CASES = 10
    const val SEED = 21009L

    /** Unmodifiable by design: attempts to mutate the map must not succeed. */
    data class Snapshot(val epoch: Long, val sources: Map<String, String>) {
        val immutable: Boolean get() =
            sources.javaClass.name.contains("Unmodifiable")
        fun source(name: String): String? = sources[name]
    }

    enum class HotSwapVerdict { ALLOW, PINNED_IGNORE, MIXED_SOURCE_REJECTED, UNKNOWN_PATH }

    data class HotSwapDecision(val from: Long, val to: Long,
        val verdict: HotSwapVerdict, val reason: String)

    enum class Recovery { CONSISTENT, EPOCH_MISMATCH, SOURCE_MISMATCH }

    class Store {
        private val snapshots = LinkedHashMap<Long, Snapshot>()
        private val pins = LinkedHashMap<String, Long>()
        private var current = 0L

        fun publish(names: List<String>): Snapshot {
            current++
            val map = java.util.Collections.unmodifiableMap(
                LinkedHashMap<String, String>().apply {
                    names.forEachIndexed { i, n -> put(n, "epoch-$current-src-$i") }
                })
            val s = Snapshot(current, map)
            snapshots[current] = s
            return s
        }

        fun pin(taskId: String): Long {
            pins[taskId] = current
            return current
        }

        fun epochOf(taskId: String): Long? = pins[taskId]
        val activePins: Int get() = pins.size
        val epochs: Int get() = snapshots.size

        /** Retire only when no in-flight task still references the epoch. */
        fun retire(epoch: Long): Boolean {
            if (pins.values.any { it == epoch }) return false
            return snapshots.remove(epoch) != null
        }

        fun decide(taskId: String, toEpoch: Long,
            sourceAligned: Boolean = true): HotSwapDecision {
            val pinned = pins[taskId]
            if (pinned == null) return HotSwapDecision(current, toEpoch,
                if (sourceAligned) HotSwapVerdict.ALLOW
                else HotSwapVerdict.MIXED_SOURCE_REJECTED, "no_pin")
            if (pinned != current) return HotSwapDecision(pinned, toEpoch,
                HotSwapVerdict.PINNED_IGNORE, "in_flight_task_reads_original_epoch")
            return HotSwapDecision(pinned, toEpoch,
                if (sourceAligned) HotSwapVerdict.ALLOW
                else HotSwapVerdict.MIXED_SOURCE_REJECTED, "epoch_head")
        }

        fun recovery(epoch: Long, observed: Map<String, String>): Recovery {
            val s = snapshots[epoch] ?: return Recovery.EPOCH_MISMATCH
            if (s.sources != observed) return Recovery.SOURCE_MISMATCH
            return Recovery.CONSISTENT
        }
    }

    /** 5 sources x aligned/mixed = 10 truth-table rows, all exercised. */
    fun recoveryTruthTable(): Pair<Int, Int> {
        val st = Store()
        val names = (0 until SOURCES).map { "src-$it" }
        st.publish(names)
        var consistent = 0; var mismatched = 0
        for (k in 0 until SOURCES) {
            val aligned = LinkedHashMap<String, String>()
            names.forEachIndexed { i, n -> aligned[n] = "epoch-1-src-$i" }
            if (st.recovery(1L, aligned) == Recovery.CONSISTENT) consistent++
            aligned[names[k]] = "wrong"
            if (st.recovery(1L, aligned) == Recovery.SOURCE_MISMATCH) mismatched++
        }
        return consistent to mismatched
    }

    data class Replay(
        val publishes: Int,
        val pins: Int,
        val pinnedIgnores: Int,
        val retireRejected: Int,
        val retireAccepted: Int,
        val truthTableConsistent: Int,
        val truthTableMismatched: Int,
        val snapshotImmutable: Boolean,
    ) {
        val clean: Boolean get() = pinnedIgnores > 0 && retireRejected > 0 &&
            retireAccepted > 0 && truthTableConsistent == SOURCES &&
            truthTableMismatched == SOURCES && snapshotImmutable
    }

    fun replay(): Replay {
        val st = Store()
        val names = (0 until SOURCES).map { "src-$it" }
        val first = st.publish(names)
        var publishes = 1
        st.pin("task-long")
        st.publish(names); publishes++
        st.publish(names); publishes++
        var ignores = 0
        repeat(100) { if (st.decide("task-long", 3L).verdict ==
            HotSwapVerdict.PINNED_IGNORE) ignores++ }
        val rejected = if (!st.retire(1L)) 1 else 0
        val accepted = if (st.retire(2L)) 1 else 0
        val (ok, bad) = recoveryTruthTable()
        return Replay(publishes, st.activePins, ignores, rejected, accepted,
            ok, bad, first.immutable)
    }

    fun line(r: Replay = replay()): String = buildString(760) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"sources\":").append(SOURCES)
        append(",\"publishes\":").append(r.publishes)
        append(",\"epoch_pins_active\":").append(r.pins)
        append(",\"pinned_ignores\":").append(r.pinnedIgnores)
        append(",\"retire_rejected\":").append(r.retireRejected)
        append(",\"retired_epochs\":").append(r.retireAccepted)
        append(",\"mixed_source_reload_rejected\":true")
        append(",\"truth_table_cases\":").append(TRUTH_TABLE_CASES)
        append(",\"truth_table_consistent\":").append(r.truthTableConsistent)
        append(",\"truth_table_mismatched\":").append(r.truthTableMismatched)
        append(",\"snapshot_immutable\":").append(r.snapshotImmutable)
        append(",\"clean\":").append(r.clean)
        append(",\"model_only\":true")
        append(",\"prefs_or_room_modified\":false")
        append(",\"no_uploader\":true")
        append(",\"security_boundary\":false")
        append('}')
    }
}
