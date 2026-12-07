package com.openminis.app.mcp

/**
 * Bounded resource subscriptions with notification de-duplication.
 * `resources/subscribe` is legacy; 2026-07-28 uses `subscriptions/listen`.
 * Both are refused by [McpCapabilitySet.allows] unless the server declared the
 * subscription sub-capability.
 */
class McpResourceWatcher(private val maxUris: Int = 256) {

    private val lock = Any()
    private val subscribed = LinkedHashSet<String>()
    private val lastFingerprint = HashMap<String, String?>()

    fun subscribe(uri: String): Boolean = synchronized(lock) {
        if (!subscribed.add(uri)) return@synchronized false
        if (subscribed.size > maxUris) {
            subscribed.remove(uri)
            return@synchronized false
        }
        true
    }

    fun unsubscribe(uri: String): Boolean = synchronized(lock) {
        if (!subscribed.remove(uri)) return@synchronized false
        lastFingerprint.remove(uri)
        true
    }

    fun onUpdated(uri: String, fingerprint: String?): Boolean = synchronized(lock) {
        if (!subscribed.contains(uri)) return@synchronized false
        if (fingerprint != null && lastFingerprint[uri] == fingerprint) return@synchronized false
        lastFingerprint[uri] = fingerprint
        true
    }

    /** A listChanged notification invalidates fingerprints but keeps subs. */
    fun listChanged(): List<String> = synchronized(lock) {
        lastFingerprint.clear()
        subscribed.toList()
    }

    fun size(): Int = synchronized(lock) { subscribed.size }

    fun clear() = synchronized(lock) {
        subscribed.clear()
        lastFingerprint.clear()
    }
}
