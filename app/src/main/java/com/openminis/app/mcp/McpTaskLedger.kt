package com.openminis.app.mcp

/**
 * Bounded state machine for MCP tasks (SEP-1686 / SEP-2663; an extension in
 * the 2026-07-28 era). Terminal states are final, `input_required` returns to
 * `working` once the user answers, and polling honours the server's
 * `pollIntervalMs` with bounded exponential backoff.
 */
class McpTaskLedger(
    private val maxTasks: Int = 128,
    private val defaultTtlMs: Long = 900_000L,
    private val maxPollMs: Long = 30_000L,
) {
    init {
        require(maxTasks > 0) { "maxTasks must be positive" }
    }

    enum class State(val wire: String) {
        WORKING("working"),
        INPUT_REQUIRED("input_required"),
        COMPLETED("completed"),
        FAILED("failed"),
        CANCELLED("cancelled");

        val terminal: Boolean get() = this == COMPLETED || this == FAILED || this == CANCELLED
    }

    data class Task(
        val id: String,
        val state: State,
        val ttlMs: Long,
        val pollIntervalMs: Long?,
        val pollAttempt: Int,
        val inputRequests: List<String>,
    )

    private val lock = Any()
    private val tasks = LinkedHashMap<String, Task>()
    private val order = ArrayList<String>()

    fun create(id: String, ttlMs: Long? = null, pollIntervalMs: Long? = null): Boolean = synchronized(lock) {
        if (tasks.containsKey(id)) return@synchronized false
        if (tasks.size >= maxTasks) evictOldestTerminal()
        if (tasks.size >= maxTasks) return@synchronized false
        tasks[id] = Task(id, State.WORKING, ttlMs ?: defaultTtlMs, pollIntervalMs, 0, emptyList())
        order.add(id)
        true
    }

    fun update(
        id: String,
        state: State,
        inputRequests: List<String> = emptyList(),
    ): Boolean = synchronized(lock) {
        val current = tasks[id] ?: return@synchronized false
        if (current.state.terminal) return@synchronized false
        tasks[id] = current.copy(
            state = state,
            pollAttempt = 0,
            inputRequests = if (state == State.INPUT_REQUIRED) inputRequests else emptyList(),
        )
        true
    }

    fun respond(id: String): Boolean = synchronized(lock) {
        val current = tasks[id] ?: return false
        if (current.state != State.INPUT_REQUIRED) return@synchronized false
        tasks[id] = current.copy(state = State.WORKING, pollAttempt = 0, inputRequests = emptyList())
        true
    }

    fun cancel(id: String): Boolean = update(id, State.CANCELLED)

    fun pollDelayMs(id: String): Long = synchronized(lock) {
        val current = tasks[id] ?: return@synchronized 0L
        val base = current.pollIntervalMs ?: 1_000L
        val attempt = current.pollAttempt
        tasks[id] = current.copy(pollAttempt = attempt + 1)
        val shift = attempt.coerceAtMost(5)
        (base * (1L shl shift)).coerceAtMost(maxPollMs).coerceAtLeast(0L)
    }

    fun expire(id: String): Boolean = synchronized(lock) {
        val removed = tasks.remove(id) != null
        if (removed) order.remove(id)
        removed
    }

    fun get(id: String): Task? = synchronized(lock) { tasks[id] }

    fun size(): Int = synchronized(lock) { tasks.size }

    private fun evictOldestTerminal() {
        val victim = order.firstOrNull { tasks[it]?.state?.terminal == true } ?: return
        tasks.remove(victim)
        order.remove(victim)
    }
}
