package com.openminis.app.devicecontrol

import com.openminis.app.web.BrowserAuditBridge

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
        // Board 07 full rewalk: these used to be absent entirely, so a
        // `device-action` row could not name a chain block. Defaults keep
        // every existing caller unchanged.
        val traceId: String? = null,
        val spanId: String? = null,
        val sessionId: String? = null,
        val chainSeq: Long? = null,
        val eventHash: String? = null,
        val evidenceClass: String? = null,
        val runtimeClass: String? = null,
        val sideEffect: String? = null,
        val replayAllowed: Boolean? = null,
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
        chain: BrowserAuditBridge.ChainBlock? = null,
        effect: DeviceOutcomePolicy.SideEffect? = null,
        evidenceClass: String? = null,
        runtimeClass: String? = null,
    ): Record = synchronized(lock) {
        seq += 1
        val row = if (chain != null && effect != null) {
            DeviceAuditBridge.rowFor(chain, effect)
        } else null
        val r = Record(
            seq = seq,
            taskId = taskId,
            action = action,
            targetRef = targetRef,
            risk = risk,
            beforeFingerprint = beforeFingerprint,
            code = code.wire,
            elapsedMs = elapsedMs,
            timestampMs = nowMs,
            traceId = row?.traceId,
            spanId = row?.spanId,
            sessionId = chain?.sessionId,
            chainSeq = chain?.seq,
            eventHash = chain?.hash,
            evidenceClass = evidenceClass ?: if (chain != null) "SIMULATED" else null,
            runtimeClass = runtimeClass ?: if (chain != null) "JVM" else null,
            sideEffect = effect?.name,
            // One rule for both the journal and the bridge: IDEMPOTENT without
            // a business key is not replayable, even though a bare chain row
            // would allow it. Keeping two rules here caused a flag mismatch.
            replayAllowed = effect?.let {
                DeviceOutcomePolicy.replayAllowed(it, code, "")
            },
        )
        records.add(r)
        while (records.size > capacity) records.removeAt(0)
        return@synchronized r
    }

    fun size(): Int = synchronized(lock) { records.size }
    fun last(): Record? = synchronized(lock) { records.lastOrNull() }
    fun verifyTerminals(): Boolean = synchronized(lock) {
        records.all { it.code.isNotEmpty() && it.code != ActionCode.UNKNOWN.wire }
    }

    /** Side-effect-aware replay rule; UNKNOWN / DESTRUCTIVE are never replayable. */
    fun replayAllowed(r: Record): Boolean {
        val effect = r.sideEffect?.let {
            runCatching { DeviceOutcomePolicy.SideEffect.valueOf(it) }.getOrNull()
        } ?: DeviceOutcomePolicy.SideEffect.UNKNOWN
        val code = runCatching { ActionCode.valueOf(r.code.uppercase()) }
            .getOrDefault(ActionCode.UNKNOWN)
        return DeviceOutcomePolicy.replayAllowed(effect, code, "")
    }

    /** Records whose stored replay flag contradicts the policy. */
    fun verifyReplay(): List<String> = synchronized(lock) {
        records.filter { r ->
            r.replayAllowed != null && r.replayAllowed != replayAllowed(r)
        }.map { "REPLAY_FLAG_MISMATCH:${it.seq}" }
    }

    fun export(): List<String> = synchronized(lock) { records.map { line(it) } }

    /** Legacy-shaped row without correlation keys; `DeviceAuditBridge.attach` fills them. */
    fun bareLine(r: Record): String = line(r, includeBridge = false)

    /** Export with a real chain block attached; used by the bridged path. */
    fun exportBridged(blocks: List<BrowserAuditBridge.ChainBlock>): List<String> = synchronized(lock) {
        records.mapIndexed { i, r ->
            val block = blocks.getOrNull(i)
            if (block == null) line(r)
            else DeviceAuditBridge.attach(
                line(r, includeBridge = false), block,
                r.sideEffect?.let {
                    runCatching { DeviceOutcomePolicy.SideEffect.valueOf(it) }.getOrNull()
                } ?: DeviceOutcomePolicy.SideEffect.READ_ONLY,
            )
        }
    }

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

    private fun line(r: Record, includeBridge: Boolean = true): String = buildString(420) {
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
        if (includeBridge) {
            append(",\"trace_id\":").append(nullable(r.traceId))
            append(",\"span_id\":").append(nullable(r.spanId))
            append(",\"session_id\":").append(nullable(r.sessionId))
            append(",\"chain_seq\":").append(r.chainSeq?.toString() ?: "null")
            append(",\"event_hash\":").append(nullable(r.eventHash))
            append(",\"evidence_class\":").append(nullable(r.evidenceClass))
            append(",\"runtime_class\":").append(nullable(r.runtimeClass))
            append(",\"side_effect\":").append(nullable(r.sideEffect))
            append(",\"replay_allowed\":").append(r.replayAllowed?.toString() ?: "null")
        }
        append(",\"security_boundary\":false")
        append('}')
    }

    private fun nullable(v: String?): String =
        if (v == null) "null" else "\"" + ActionOutcome.esc(v) + "\""
}
