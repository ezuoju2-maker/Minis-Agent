package com.openminis.app.accessibility

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Live handles for the nodes we hand out.
 *
 * A node id is only a convenience: after a redraw the object behind it is gone,
 * so every lookup revalidates with refresh() and, when that fails, tries to find
 * the same element again by class + label + position. Without that, tapping a
 * stale id silently does nothing.
 */
class NodeRegistry {

    private data class Entry(
        val node: AccessibilityNodeInfo,
        val createdAt: Long,
        val cls: String,
        val label: String,
        val cx: Int,
        val cy: Int,
    )

    private val map = ConcurrentHashMap<String, Entry>()
    private val seq = AtomicLong(0)

    fun put(node: AccessibilityNodeInfo): String {
        evictExpired()
        if (map.size >= MAX_ENTRIES) evictOldest()
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val id = nextId()
        map[id] = Entry(
            node = node,
            createdAt = System.currentTimeMillis(),
            cls = node.className?.toString().orEmpty(),
            label = (node.text?.toString() ?: node.contentDescription?.toString()).orEmpty(),
            cx = rect.centerX(),
            cy = rect.centerY(),
        )
        return id
    }

    fun get(id: String): AccessibilityNodeInfo? {
        val e = map[id] ?: return null
        if (System.currentTimeMillis() - e.createdAt > TTL_MS) {
            map.remove(id)
            return null
        }
        val alive = runCatching { e.node.refresh() }.getOrDefault(false)
        if (alive) return e.node
        map.remove(id)
        return null
    }

    /**
     * The id went stale: look the element up again by the fingerprint captured
     * when it was handed out, preferring the closest position on screen.
     */
    fun relocate(id: String, roots: List<AccessibilityNodeInfo>): AccessibilityNodeInfo? {
        val e = map[id] ?: return null
        if (e.cls.isEmpty() && e.label.isEmpty()) return null
        var best: AccessibilityNodeInfo? = null
        var bestScore = Int.MAX_VALUE
        val matches = ArrayList<AccessibilityNodeInfo>()
        for (root in roots) collect(root, 0, 30, matches)
        for (n in matches) {
            val cls = n.className?.toString().orEmpty()
            val label = (n.text?.toString() ?: n.contentDescription?.toString()).orEmpty()
            if (e.cls.isNotEmpty() && cls != e.cls) continue
            if (e.label.isNotEmpty() && label != e.label) continue
            if (e.label.isEmpty() && cls.isEmpty()) continue
            val r = Rect(); n.getBoundsInScreen(r)
            val score = kotlin.math.abs(r.centerX() - e.cx) + kotlin.math.abs(r.centerY() - e.cy)
            if (score < bestScore) {
                bestScore = score
                best = n
            }
        }
        if (best != null) map[id] = e.copy(node = best, createdAt = System.currentTimeMillis())
        return best
    }

    private fun collect(
        node: AccessibilityNodeInfo?,
        depth: Int,
        maxDepth: Int,
        out: MutableList<AccessibilityNodeInfo>,
    ) {
        if (node == null || depth > maxDepth || out.size > 2000) return
        out.add(node)
        for (i in 0 until node.childCount) collect(node.getChild(i), depth + 1, maxDepth, out)
    }

    fun clear() = map.clear()

    private fun evictExpired() {
        val now = System.currentTimeMillis()
        val it = map.entries.iterator()
        while (it.hasNext()) {
            if (now - it.next().value.createdAt > TTL_MS) it.remove()
        }
    }

    private fun evictOldest() {
        map.entries.sortedBy { it.value.createdAt }
            .take(map.size / 4 + 1)
            .forEach { map.remove(it.key) }
    }

    private fun nextId(): String =
        java.lang.Long.toString(seq.incrementAndGet() and 0xFFFFFL, 36).padStart(4, '0')

    companion object {
        const val TTL_MS = 60_000L
        private const val MAX_ENTRIES = 3000
    }
}
