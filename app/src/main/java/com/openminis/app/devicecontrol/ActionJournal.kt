package com.openminis.app.devicecontrol

/** Bounded, exportable action history. Replay checks the before-fingerprint. */
class ActionJournal(private val capacity: Int = 200) {
    data class Record(
        val seq: Long,
        val taskId: String,
        val action: String,
        val targetRef: String,
        val risk: String,
        val beforeFingerprint: String,
        val code: String,
        val elapsedMs: Long,
        val timestampMs: Long,
    )

    data class Replay(val checked: Int, val mismatchAt: Int, val deterministic: Boolean) {
        val ok: Boolean get() = deterministic && mismatchAt < 0
    }

    private val lock = Any()
    private val records = ArrayList<Record>()
    private var seq = 0L

    fun record(
        taskId: String,
        action: String,
        targetRef: String,
        risk: String,
        beforeFingerprint: String,
        code: ActionCode,
        elapsedMs: Long,
        nowMs: Long = System.currentTimeMillis(),
    ): Record = synchronized(lock) {
        seq += 1
        val r = Record(seq, taskId, action, targetRef, risk, beforeFingerprint, code.wire, elapsedMs, nowMs)
        records.add(r)
        while (records.size > capacity) records.removeAt(0)
        return@synchronized r
    }

    fun size(): Int = synchronized(lock) { records.size }
    fun last(): Record? = synchronized(lock) { records.lastOrNull() }
    fun verifyTerminals(): Boolean = synchronized(lock) {
        records.all { it.code.isNotEmpty() && it.code != ActionCode.UNKNOWN.wire }
    }

    fun export(): List<String> = synchronized(lock) { records.map { line(it) } }

    fun replay(observedBefore: List<String>): Replay = synchronized(lock) {
        val n = minOf(records.size, observedBefore.size)
        for (i in 0 until n) {
            if (records[i].beforeFingerprint != observedBefore[i]) {
                return@synchronized Replay(i + 1, i, false)
            }
        }
        return@synchronized Replay(n, -1, true)
    }

    fun reset(): Unit = synchronized(lock) {
        records.clear()
        seq = 0L
    }

    private fun line(r: Record): String = buildString(300) {
        append("{\"seq\":").append(r.seq)
        append(",\"event\":\"device-action\"")
        append(",\"task\":\"").append(ActionOutcome.esc(r.taskId)).append('"')
        append(",\"action\":\"").append(ActionOutcome.esc(r.action)).append('"')
        append(",\"target\":\"").append(ActionOutcome.esc(r.targetRef)).append('"')
        append(",\"risk\":\"").append(ActionOutcome.esc(r.risk)).append('"')
        append(",\"before\":\"").append(ActionOutcome.esc(r.beforeFingerprint)).append('"')
        append(",\"code\":\"").append(ActionOutcome.esc(r.code)).append('"')
        append(",\"elapsed_ms\":").append(r.elapsedMs)
        append(",\"ts\":").append(r.timestampMs)
        append(",\"security_boundary\":false")
        append('}')
    }
}
