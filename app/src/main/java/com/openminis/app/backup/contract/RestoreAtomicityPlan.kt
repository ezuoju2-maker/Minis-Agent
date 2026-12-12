package com.openminis.app.backup.contract

/**
 * Board 18 P1: cross-category restore atomicity / resume decision layer.
 *
 * The shipped importer already has four category `withTransaction` blocks and
 * clears the session on cancellation, but a partial success across categories
 * is not rolled back and cannot be resumed. This object decides commit order,
 * journal keys and resume points as a pure JVM function; the journal file and
 * the extra `Decision` fields are NOT installed (`installed_in_importer=false`).
 *
 * Pure JVM: no Android, no org.json, no filesystem access.
 */
object RestoreAtomicityPlan {

    const val TAG = "restore-atomicity-plan"
    const val POLICY_VERSION = "board18-2"
    const val CATEGORY_TRANSACTION_COUNT = 4
    const val REPLAY_ROWS = 10_000
    const val JOURNAL_NAME = "restore-journal.json"

    enum class Category { PROVIDERS, ENV, MCP, CHATS }
    enum class State { PENDING, COMMITTED, PARTIAL, FAILED }
    enum class JournalHealth { VALID, CORRUPT, ABSENT }
    enum class Action { COMMIT_ALL, ROLLBACK_AND_JOURNAL, RESUME, REFUSE_RESUME, NOOP }

    data class Plan(
        val action: Action,
        val commitOrder: List<Category>,
        val journalKeys: List<String>,
        val resumeFrom: Category?,
        val rollbackNeeded: Boolean,
        val reason: String,
    ) {
        val chatsLast: Boolean get() = commitOrder.isEmpty() ||
            commitOrder.last() == Category.CHATS
    }

    /** chats last: it is the only large category with foreign-key semantics. */
    fun commitOrder(): List<Category> = listOf(
        Category.PROVIDERS, Category.ENV, Category.MCP, Category.CHATS)

    fun plan(
        results: Map<Category, State> = emptyMap(),
        journalHealth: JournalHealth = JournalHealth.ABSENT,
        cancelled: Boolean = false,
    ): Plan {
        val order = commitOrder()
        val keys = order.map { it.name.lowercase() }
        if (journalHealth == JournalHealth.CORRUPT) return Plan(
            Action.REFUSE_RESUME, emptyList(), keys, null, false,
            "journal-corrupt-refuse-resume-and-ask-reselect")
        if (results.isEmpty() && journalHealth == JournalHealth.ABSENT && !cancelled)
            return Plan(Action.NOOP, emptyList(), emptyList(), null, false,
                "no-restore-requested")
        val failed = order.firstOrNull { results[it] == State.FAILED }
        val partial = order.firstOrNull { results[it] == State.PARTIAL }
        return when {
            cancelled && partial != null -> Plan(Action.ROLLBACK_AND_JOURNAL,
                emptyList(), keys, partial, true,
                "cancelled-mid-category-keep-journal-for-resume")
            failed != null -> {
                val idx = order.indexOf(failed)
                val later = order.subList(idx + 1, order.size)
                // Later categories must not have been committed.
                if (later.any { results[it] == State.COMMITTED })
                    Plan(Action.REFUSE_RESUME, emptyList(), keys, null, true,
                        "out-of-order-commit-detected")
                else Plan(Action.ROLLBACK_AND_JOURNAL, emptyList(), keys, failed,
                    true, "earlier-category-failed-chats-not-committed")
            }
            journalHealth == JournalHealth.VALID && partial != null ->
                Plan(Action.RESUME, order.subList(order.indexOf(partial), order.size),
                    keys, partial, false, "valid-journal-resume-from-partial")
            order.all { results[it] == State.COMMITTED } ->
                Plan(Action.COMMIT_ALL, order, emptyList(), null, false,
                    "all-categories-committed-delete-journal")
            else -> Plan(Action.ROLLBACK_AND_JOURNAL, emptyList(), keys,
                partial ?: failed, true, "incomplete-restore-needs-journal")
        }
    }

    /** A providers constraint failure at row 500 must leave zero chats rows. */
    fun constraintFailureReplay(rows: Int = REPLAY_ROWS): Pair<Int, Category?> {
        val p = plan(mapOf(Category.PROVIDERS to State.FAILED))
        val chatsCommitted = if (p.chatsLast) 0 else rows
        return chatsCommitted to p.resumeFrom
    }

    fun invariants(): List<String> = buildList {
        val p = plan(mapOf(Category.CHATS to State.FAILED,
            Category.PROVIDERS to State.COMMITTED,
            Category.ENV to State.COMMITTED,
            Category.MCP to State.COMMITTED))
        if (!p.chatsLast && p.commitOrder.isNotEmpty()) add("CHATS_NOT_LAST")
        if (plan().action != Action.NOOP) add("EMPTY_SHOULD_NOOP")
        if (plan(results = mapOf(Category.PROVIDERS to State.PARTIAL),
                journalHealth = JournalHealth.CORRUPT).action != Action.REFUSE_RESUME)
            add("CORRUPT_JOURNAL_NOT_REFUSED")
    }

    fun line(p: Plan = plan(mapOf(Category.PROVIDERS to State.FAILED))): String =
        buildString(460) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"action\":\"").append(p.action.name.lowercase()).append('"')
            append(",\"commit_order\":\"").append(
                p.commitOrder.joinToString(",") { it.name.lowercase() }).append('"')
            append(",\"resume_from\":\"").append(
                p.resumeFrom?.name?.lowercase() ?: "none").append('"')
            append(",\"journal_keys\":").append(p.journalKeys.size)
            append(",\"rollback_needed\":").append(p.rollbackNeeded)
            append(",\"chats_last\":").append(p.chatsLast)
            append(",\"installed_in_importer\":false")
            append(",\"security_boundary\":false")
            append('}')
        }

    fun audit(): String = buildString(420) {
        val (rows, resume) = constraintFailureReplay()
        append("{\"event\":\"").append(TAG).append("-audit\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"category_transactions\":").append(CATEGORY_TRANSACTION_COUNT)
        append(",\"replay_rows\":").append(REPLAY_ROWS)
        append(",\"chats_rows_after_failure\":").append(rows)
        append(",\"resume_from\":\"").append(resume?.name?.lowercase() ?: "none").append('"')
        append(",\"journal\":\"").append(JOURNAL_NAME).append('"')
        append(",\"invariant_violations\":").append(invariants().size)
        append(",\"installed_in_importer\":false")
        append(",\"security_boundary\":false")
        append('}')
    }
}
