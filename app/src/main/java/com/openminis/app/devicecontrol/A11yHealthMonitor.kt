package com.openminis.app.devicecontrol

/**
 * Connection state is not the same as authorisation state. A crashed service can
 * still appear in Settings, and a side-loaded install can be blocked by Android
 * 13 restricted settings. Both must freeze the action queue rather than let a
 * blind click through.
 */
object A11yHealthMonitor {
    enum class State { ENABLED, DISCONNECTED, RESTRICTED, UNKNOWN }

    data class Verdict(
        val state: State,
        val mayExecute: Boolean,
        val code: String,
        val message: String,
        val staleMs: Long,
        val freezes: Int,
    ) {
        val healthy: Boolean get() = state == State.ENABLED && mayExecute
    }

    private val lock = Any()
    private var state = State.UNKNOWN
    private var lastBeatMs = 0L
    private var freezes = 0
    private var transientUnbinds = 0
    private var rebinds = 0

    fun onServiceConnected(nowMs: Long = System.currentTimeMillis()): Unit = synchronized(lock) {
        state = State.ENABLED
        lastBeatMs = nowMs
        rebinds += 1
    }

    fun onServiceLost(nowMs: Long = System.currentTimeMillis()): Unit = synchronized(lock) {
        state = State.DISCONNECTED
        lastBeatMs = nowMs
    }

    /** Configuration changes rebind briefly; that is not a permanent disconnect. */
    fun onTransientUnbind(nowMs: Long = System.currentTimeMillis()): Unit = synchronized(lock) {
        transientUnbinds += 1
        lastBeatMs = nowMs
    }

    fun onSettingsChanged(enabledInSettings: Boolean, nowMs: Long = System.currentTimeMillis()): Unit = synchronized(lock) {
        if (!enabledInSettings) state = State.DISCONNECTED
        lastBeatMs = nowMs
    }

    fun evaluate(
        connected: Boolean,
        enabledInSettings: Boolean,
        restricted: Boolean,
        interactive: Boolean = true,
        nowMs: Long = System.currentTimeMillis(),
        heartbeatTimeoutMs: Long = 20_000L,
    ): Verdict = synchronized(lock) {
        val stale = if (lastBeatMs == 0L) 0L else (nowMs - lastBeatMs).coerceAtLeast(0L)
        state = when {
            restricted -> State.RESTRICTED
            !connected || !enabledInSettings -> State.DISCONNECTED
            stale > heartbeatTimeoutMs -> State.DISCONNECTED
            else -> State.ENABLED
        }
        lastBeatMs = nowMs
        val may = state == State.ENABLED && interactive
        if (!may) freezes += 1
        return@synchronized build(state, may, interactive, stale)
    }

    /** Read-only view for `service status`; does not refresh the heartbeat. */
    fun verdict(nowMs: Long = System.currentTimeMillis(), heartbeatTimeoutMs: Long = 20_000L): Verdict = synchronized(lock) {
        val stale = if (lastBeatMs == 0L) 0L else (nowMs - lastBeatMs).coerceAtLeast(0L)
        val observed = if (state == State.ENABLED && stale > heartbeatTimeoutMs) State.DISCONNECTED else state
        return@synchronized build(observed, observed == State.ENABLED, true, stale)
    }

    fun snapshot(nowMs: Long = System.currentTimeMillis()): String = synchronized(lock) {
        val stale = if (lastBeatMs == 0L) 0L else (nowMs - lastBeatMs).coerceAtLeast(0L)
        return@synchronized buildString(240) {
            append("{\"event\":\"a11y-health\"")
            append(",\"state\":\"").append(state.name.lowercase()).append('"')
            append(",\"stale_ms\":").append(stale)
            append(",\"freezes\":").append(freezes)
            append(",\"transient_unbinds\":").append(transientUnbinds)
            append(",\"rebinds\":").append(rebinds)
            append(",\"security_boundary\":false")
            append('}')
        }
    }

    fun freezeCount(): Int = synchronized(lock) { freezes }
    fun transientUnbindCount(): Int = synchronized(lock) { transientUnbinds }

    fun reset(): Unit = synchronized(lock) {
        state = State.UNKNOWN
        lastBeatMs = 0L
        freezes = 0
        transientUnbinds = 0
        rebinds = 0
    }

    private fun build(current: State, may: Boolean, interactive: Boolean, stale: Long): Verdict {
        val code = when {
            current == State.RESTRICTED -> "RESTRICTED_SETTINGS"
            current == State.DISCONNECTED -> "A11Y_DISCONNECTED"
            !interactive -> "DEVICE_NOT_INTERACTIVE"
            else -> "OK"
        }
        val message = when (code) {
            "RESTRICTED_SETTINGS" -> "Android is blocking the accessibility toggle for this install"
            "A11Y_DISCONNECTED" -> "the accessibility service is not connected; the action queue is frozen"
            "DEVICE_NOT_INTERACTIVE" -> "the device is locked or asleep; gestures are refused"
            else -> "service connected"
        }
        return Verdict(current, may, code, message, stale, freezes)
    }
}
