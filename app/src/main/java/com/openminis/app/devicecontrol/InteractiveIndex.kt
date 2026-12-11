package com.openminis.app.devicecontrol

/**
 * The model sees `frameId + index`, never a raw node object. Execution resolves
 * the index back to a NodeRef and checks the composite key before acting.
 */
class InteractiveIndex(private val maxFrames: Int = 8) {
    private data class Frame(val id: String, val createdAtMs: Long, val refs: List<NodeRef>)

    private val lock = Any()
    private val frames = LinkedHashMap<String, Frame>()
    private var seq = 0L

    fun publish(refs: List<NodeRef>, nowMs: Long = System.currentTimeMillis()): String = synchronized(lock) {
        seq += 1
        val id = "f" + seq.toString(36)
        frames[id] = Frame(id, nowMs, refs.toList())
        while (frames.size > maxFrames) {
            val oldest = frames.keys.iterator().next()
            frames.remove(oldest)
        }
        return@synchronized id
    }

    fun resolve(
        frameId: String,
        index: Int,
        nowMs: Long = System.currentTimeMillis(),
        ttlMs: Long = 60_000L,
    ): NodeRef? = synchronized(lock) {
        val frame = frames[frameId] ?: return@synchronized null
        if (nowMs - frame.createdAtMs > ttlMs) {
            frames.remove(frameId)
            return@synchronized null
        }
        return@synchronized frame.refs.getOrNull(index)
    }

    /** False means NODE_STALE: re-observe instead of pressing old bounds. */
    fun sameNode(frameId: String, index: Int, current: NodeRef): Boolean = synchronized(lock) {
        val frame = frames[frameId] ?: return@synchronized false
        val original = frame.refs.getOrNull(index) ?: return@synchronized false
        return@synchronized original.key() == current.key()
    }

    fun frameCount(): Int = synchronized(lock) { frames.size }

    fun reset(): Unit = synchronized(lock) {
        frames.clear()
        seq = 0L
    }
}
