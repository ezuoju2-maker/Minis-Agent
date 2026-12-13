package com.openminis.app.board24.contract

/**
 * 24-K: cross-resource budget ledger and cancellation propagation.
 *
 * Handles are string identifiers; the Android owner supplies the actual
 * adapter. `cancelAll` releases in reverse acquisition order and keeps
 * going when one release fails. Real battery savings are NOT claimed.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object ResourceBudgetLedger {

    const val TAG = "resource-budget-ledger"
    const val POLICY_VERSION = "board24-2"
    const val MAX_CONCURRENT_HANDLES = 8
    const val MAX_WAKE_MS = 300_000L
    const val CORPUS_SIZE = 6

    data class Budget(val maxWakeMs: Long = MAX_WAKE_MS,
        val maxDiskBytes: Long = 256L * 1024L * 1024L,
        val maxNetworkRetries: Int = 3,
        val maxConcurrentHandles: Int = MAX_CONCURRENT_HANDLES)

    enum class AcquireResult { ACQUIRED, OVER_BUDGET, DUPLICATE }
    data class LeakReport(val unbalanced: Int, val duplicateReleases: Int,
        val overBudget: Int, val releaseFailures: Int,
        val releasedInReverseOrder: Boolean)

    class Ledger(private val budget: Budget = Budget()) {
        private val order = ArrayList<String>()
        val held: Set<String> get() = order.toSet()
        var acquired = 0; private set
        var released = 0; private set
        var duplicateReleases = 0; private set
        var overBudget = 0; private set
        var releaseFailures = 0; private set
        var lastReverseOrder = true; private set

        fun acquire(id: String): AcquireResult {
            if (id in order) return AcquireResult.DUPLICATE
            if (order.size >= budget.maxConcurrentHandles) {
                overBudget++; return AcquireResult.OVER_BUDGET
            }
            order.add(id); acquired++
            return AcquireResult.ACQUIRED
        }

        fun release(id: String): Boolean {
            if (!order.remove(id)) { duplicateReleases++; return false }
            released++
            return true
        }

        /** Reverse order; a throwing release adapter must not stop the rest. */
        fun cancelAll(failOn: String = "", adapter: (String) -> Unit = {}): List<String> {
            val expected = order.reversed().filter { it != failOn }
            val done = ArrayList<String>()
            for (id in order.reversed()) {
                try {
                    if (id == failOn) throw IllegalStateException("release failed")
                    adapter(id)
                    done.add(id)
                } catch (e: IllegalStateException) {
                    releaseFailures++
                }
                order.remove(id); released++
            }
            lastReverseOrder = done == expected
            return done
        }

        fun report(): LeakReport = LeakReport(order.size,
            duplicateReleases, overBudget, releaseFailures, lastReverseOrder)
    }

    fun corpus(): List<LeakReport> {
        val a = Ledger(); a.acquire("wake"); a.report()
        val b = Ledger(); b.acquire("wake"); b.release("wake")
        b.release("wake")
        val c = Ledger(); repeat(9) { c.acquire("h$it") }
        val d = Ledger(); d.acquire("wake"); d.acquire("audio")
        d.cancelAll(failOn = "audio")
        val e = Ledger(); e.acquire("x"); e.cancelAll()
        val f = Ledger(Budget(maxWakeMs = 1)); f.acquire("wake")
        return listOf(a.report(), b.report(), c.report(), d.report(),
            e.report(), f.report())
    }

    fun invariants(c: List<LeakReport> = corpus()): List<String> = buildList {
        if (c.size != CORPUS_SIZE) add("CORPUS_SIZE:" + c.size)
        if (c[0].unbalanced != 1) add("UNBALANCED_NOT_DETECTED")
        if (c[1].duplicateReleases != 1) add("DUP_RELEASE_NOT_DETECTED")
        if (c[2].overBudget != 1) add("OVER_BUDGET_NOT_DETECTED")
        if (c[3].releaseFailures != 1 || c[3].unbalanced != 0)
            add("FAILING_RELEASE_STOPPED_OTHERS")
        if (c[4].unbalanced != 0) add("CANCEL_ALL_LEFT_HANDLES")
        if (c.any { !it.releasedInReverseOrder }) add("REVERSE_ORDER_BROKEN")
    }

    fun line(): String {
        val c = corpus()
        return buildString(820) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"max_concurrent_handles\":").append(MAX_CONCURRENT_HANDLES)
            append(",\"max_wake_ms\":").append(MAX_WAKE_MS)
            append(",\"corpus_cases\":").append(c.size)
            append(",\"handles_unbalanced\":").append(c.sumOf { it.unbalanced })
            append(",\"duplicate_releases\":").append(
                c.sumOf { it.duplicateReleases })
            append(",\"over_budget\":").append(c.sumOf { it.overBudget })
            append(",\"release_failures\":").append(c.sumOf { it.releaseFailures })
            append(",\"invariant_violations\":").append(invariants().size)
            append(",\"wakelock_held\":false")
            append(",\"battery_measured\":false")
            append(",\"model_only\":true")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
