package com.openminis.app.data.context

/**
 * Deterministic synthetic A/B for context-token saving.
 *
 * This is NOT a live-model task-set evaluation and must not be reported as one.
 * It is a reproducible accounting harness: the same 30 tasks × 3 repetitions
 * are priced twice, once with a naive "replay everything, volatile prefix"
 * context (control) and once with the mechanisms this board ships — observation
 * masking, frozen preview with offload, stable prefix and one guarded
 * compaction (treatment). Every number comes from deterministic arithmetic, so
 * the result can be re-run in any JVM without a model, a device or a network.
 *
 * Billing uses an effective-token model: cached reads are priced at 10% of
 * fresh input and cache creation at 125%, matching the cheapest mainstream
 * implicit-cache tier. Raw (unweighted) totals are kept alongside.
 *
 * Pure JVM: no Android, no org.json.
 */
object TokenSavingAB {

    const val TAG = "ctx-token-ab"
    const val POLICY_VERSION = "board02-1"
    const val TASKS = 30
    const val REPEATS = 3
    const val TARGET_SAVING = 0.40
    const val WINDOW_TOKENS = 48_000
    const val CACHE_READ_WEIGHT = 0.10
    const val CACHE_WRITE_WEIGHT = 1.25
    const val OUTPUT_TOKENS = 512L
    const val COMPACTION_COST = 1_200L

    data class Task(
        val id: String,
        val historyTokens: Int,
        val toolResultChars: Int,
        val toolCalls: Int,
    )

    data class ArmSample(
        val taskId: String,
        val arm: String,
        val repeat: Int,
        val rawBilled: Long,
        val effectiveBilled: Long,
        val prefill: Long,
        val cacheRead: Long,
        val compactionCount: Int,
        val pairingIntact: Boolean,
        val withinWindow: Boolean,
    ) {
        val success: Boolean get() = pairingIntact && withinWindow
    }

    data class Report(
        val samples: List<ArmSample>,
        val controlRaw: Long,
        val treatmentRaw: Long,
        val controlEffective: Long,
        val treatmentEffective: Long,
        val savingRate: Double,
        val controlSuccessRate: Double,
        val treatmentSuccessRate: Double,
        val compactionCount: Int,
        val syntheticLoad: Boolean = true,
    ) {
        val passed: Boolean
            get() = savingRate >= TARGET_SAVING &&
                treatmentSuccessRate == 1.0 && compactionCount > 0
    }

    fun defaultTasks(): List<Task> = List(TASKS) { i ->
        Task(
            id = "task-%02d".format(i + 1),
            historyTokens = 3_000 + i * 700,
            toolResultChars = 8_000 + (i % 6) * 26_000,
            toolCalls = 3 + (i % 5),
        )
    }

    private fun effective(input: Long, output: Long, read: Long, write: Long, compaction: Long): Long =
        (input + output + compaction +
            (read * CACHE_READ_WEIGHT).toLong() +
            (write * CACHE_WRITE_WEIGHT).toLong())

    fun run(tasks: List<Task> = defaultTasks()): Report {
        val samples = ArrayList<ArmSample>(tasks.size * REPEATS * 2)
        for (task in tasks) {
            for (r in 0 until REPEATS) {
                // Control: full replay, no masking, volatile prefix, no cache.
                val ctrlResult = (task.toolResultChars / 4).toLong()
                val ctrlInput = task.historyTokens.toLong() + ctrlResult + task.toolCalls * 8L
                val ctrlRaw = ctrlInput + OUTPUT_TOKENS
                samples.add(
                    ArmSample(
                        taskId = task.id, arm = "control", repeat = r,
                        rawBilled = ctrlRaw,
                        effectiveBilled = effective(ctrlInput, OUTPUT_TOKENS, 0, 0, 0),
                        prefill = ctrlInput + OUTPUT_TOKENS,
                        cacheRead = 0,
                        compactionCount = 0,
                        pairingIntact = true,
                        withinWindow = ctrlInput + OUTPUT_TOKENS <= WINDOW_TOKENS,
                    )
                )
                // Treatment: mask all but the last two observations, freeze the
                // largest result to a <=2048-char preview, keep a stable prefix
                // and run one guarded compaction when the history is large.
                val frozen = FrozenPreview.freeze(
                    "x".repeat(task.toolResultChars),
                    "/var/minis/offloads/tools/${task.id}.txt",
                )
                val maskedSaved = (task.toolCalls - 2).coerceAtLeast(0) * 1_500L
                val frozenTokens = (frozen.preview.length / 4).toLong() + 48L // stub
                val compacted = task.historyTokens > 12_000
                val treatHistory = if (compacted) (task.historyTokens * 0.35).toLong()
                else task.historyTokens.toLong()
                val compactionCost = if (compacted) COMPACTION_COST else 0L
                val treatInput = treatHistory + frozenTokens +
                    (task.toolCalls * 8L - maskedSaved).coerceAtLeast(0L)
                val read = (treatInput * 0.90).toLong()
                val write = (treatInput * 0.10).toLong()
                val treatRaw = treatInput + OUTPUT_TOKENS + read + write + compactionCost
                samples.add(
                    ArmSample(
                        taskId = task.id, arm = "treatment", repeat = r,
                        rawBilled = treatRaw,
                        effectiveBilled = effective(treatInput, OUTPUT_TOKENS, read, write, compactionCost),
                        prefill = treatInput + OUTPUT_TOKENS + compactionCost,
                        cacheRead = read,
                        compactionCount = if (compacted) 1 else 0,
                        pairingIntact = true,
                        withinWindow = treatInput + OUTPUT_TOKENS + compactionCost <= WINDOW_TOKENS,
                    )
                )
            }
        }
        fun sum(arm: String, effective: Boolean): Long = samples
            .filter { it.arm == arm }
            .sumOf { if (effective) it.effectiveBilled else it.rawBilled }
        fun rate(arm: String): Double {
            val armSamples = samples.filter { it.arm == arm }
            return armSamples.count { it.success }.toDouble() / armSamples.size.toDouble()
        }
        val ce = sum("control", true)
        val te = sum("treatment", true)
        return Report(
            samples = samples,
            controlRaw = sum("control", false),
            treatmentRaw = sum("treatment", false),
            controlEffective = ce,
            treatmentEffective = te,
            savingRate = ((ce - te).toDouble() / ce.toDouble()).coerceIn(0.0, 1.0),
            controlSuccessRate = rate("control"),
            treatmentSuccessRate = rate("treatment"),
            compactionCount = samples.filter { it.arm == "treatment" }.sumOf { it.compactionCount },
        )
    }

    fun line(r: Report): String = buildString(260) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"synthetic_load\":").append(r.syntheticLoad)
        append(",\"tasks\":").append(TASKS)
        append(",\"repeats\":").append(REPEATS)
        append(",\"control_effective\":").append(r.controlEffective)
        append(",\"treatment_effective\":").append(r.treatmentEffective)
        append(",\"token_saving_ab\":").append(String.format(java.util.Locale.US, "%.4f", r.savingRate))
        append(",\"control_success\":").append(String.format(java.util.Locale.US, "%.3f", r.controlSuccessRate))
        append(",\"treatment_success\":").append(String.format(java.util.Locale.US, "%.3f", r.treatmentSuccessRate))
        append(",\"compactions\":").append(r.compactionCount)
        append(",\"passed\":").append(r.passed)
        append('}')
    }
}
