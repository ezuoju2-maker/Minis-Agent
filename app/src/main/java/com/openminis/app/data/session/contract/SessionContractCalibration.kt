package com.openminis.app.data.session.contract

/**
 * Board 13 P3-7: calibrate the five overly optimistic lines in the shipped
 * `SessionSurfaceContract` (board13-1) and give each calibration a gate that
 * can be promoted by evidence rather than by editing a comment.
 *
 * The five lines are real source-level observations, not invented debt:
 *  - ATOMIC_TEMP_RENAME does not mention the missing fsync step;
 *  - JSONL_BACKUP_EXPORT_IMPORT does not mention the plain overwrite in
 *    `BackupJsonlWriter.rollover()`;
 *  - FORK_COPY_MARKER_REMAP does not mention that the copy reorders
 *    sort_order;
 *  - MESSAGE_ORDER_IDEMPOTENCY says the repository "consumes" the guard
 *    verdicts, but only `allocate` reaches the write path;
 *  - EVENT_SOURCING_LINEAGE says the reconstruction invariant is checked,
 *    but the size gate skips it silently on a cold start.
 *
 * This object does not rewrite the shipped 22-row contract (boards 08-12
 * kept their own version strings). It records the calibration side by side
 * so the delta is auditable.
 *
 * Pure JVM: no Android, no org.json.
 */
object SessionContractCalibration {

    const val TAG = "session-contract-calibration"
    const val POLICY_VERSION = "board13-2"

    enum class Item {
        ATOMIC_RENAME_NO_FSYNC,
        JSONL_SHARD_PLAIN_OVERWRITE,
        FORK_REORDERS_SORT,
        ORDER_GUARD_ONLY_ALLOCATE,
        LEDGER_SILENT_SKIP,
    }

    enum class GateState { DECLARED, EVIDENCE_READY, PROMOTED }

    data class Row(
        val item: Item,
        val shippedClaim: String,
        val calibratedFact: String,
        val gate: String,
        val sourceFile: String,
    )

    val ROWS: List<Row> = listOf(
        Row(Item.ATOMIC_RENAME_NO_FSYNC,
            "temp+rename atomic writes in six places",
            "no explicit fsync / FileChannel.force(true) before rename",
            "fsync_rename_gap", "data/session/SessionStorage.kt"),
        Row(Item.JSONL_SHARD_PLAIN_OVERWRITE,
            "sharded JSONL backup export/import",
            "rollover opens the shard with a plain overwriting outputStream",
            "jsonl_shard_overwrite_gap", "backup/BackupJsonlWriter.kt"),
        Row(Item.FORK_REORDERS_SORT,
            "full-copy fork with compact-marker id remapping",
            "copy reassigns sort_order and carries no ancestry columns",
            "parent_session_fork_gap", "data/SessionForkManager.kt"),
        Row(Item.ORDER_GUARD_ONLY_ALLOCATE,
            "ChatRepository consumes allocate / upsert / cursor verdicts",
            "only allocate.effectiveSortOrder reaches the insert; DAO stays REPLACE",
            "dao_not_rewired", "data/repository/ChatRepository.kt"),
        Row(Item.LEDGER_SILENT_SKIP,
            "appendMessage checks the reconstruction invariant",
            "size gate skips the check silently when the in-memory ledger is cold",
            "runtime_desync_gap", "data/repository/ChatRepository.kt"),
    )

    /** Four calibration items map onto a gate the shipped 44-gate contract has. */
    fun shippedGates(): List<String> =
        ROWS.map { it.gate }.filter { it in SessionSurfaceContract.requiredGates() }

    /**
     * The JSONL plain-overwrite finding has NO gate in the shipped contract:
     * `JSONL_BACKUP_EXPORT_IMPORT` is a PROVIDED row, so the 44 gates contain
     * no name for a shard-rollover defect. It is recorded as a NEW gate name
     * instead of being silently mapped onto someone else's gate.
     */
    fun newGates(): List<String> =
        ROWS.map { it.gate }.filter { it !in SessionSurfaceContract.requiredGates() }

    /**
     * A gate is PROMOTED only when its evidence object is present in the
     * supplied set; otherwise it is DECLARED (or EVIDENCE_READY when the
     * decision layer exists but the SQL / execution path is not rewired).
     */
    fun state(item: Item, evidence: Set<String> = emptySet()): GateState {
        val row = ROWS.first { it.item == item }
        return when {
            row.gate in evidence -> GateState.PROMOTED
            item in setOf(Item.ORDER_GUARD_ONLY_ALLOCATE, Item.LEDGER_SILENT_SKIP,
                Item.ATOMIC_RENAME_NO_FSYNC) -> GateState.EVIDENCE_READY
            else -> GateState.DECLARED
        }
    }

    fun line(evidence: Set<String> = emptySet()): String = buildString(420) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"shipped_policy\":\"").append(SessionSurfaceContract.POLICY_VERSION).append('"')
        append(",\"calibrations\":").append(ROWS.size)
        append(",\"mapped_shipped_gates\":").append(shippedGates().size)
        append(",\"new_gates\":").append(newGates().size)
        append(",\"promoted\":").append(ROWS.count { state(it.item, evidence) == GateState.PROMOTED })
        append(",\"evidence_ready\":")
            .append(ROWS.count { state(it.item, evidence) == GateState.EVIDENCE_READY })
        append(",\"declared\":")
            .append(ROWS.count { state(it.item, evidence) == GateState.DECLARED })
        append(",\"items\":\"")
            .append(ROWS.joinToString(",") { it.item.name.lowercase() }).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }
}
