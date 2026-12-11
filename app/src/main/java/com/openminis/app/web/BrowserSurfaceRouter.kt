package com.openminis.app.web

/**
 * Capability-first dispatch for the three web surfaces.
 *
 * A capability that a requested backend cannot provide is rerouted *before*
 * the tool runs. Rerouting after a failed call costs a model turn and may
 * already have produced a side effect. The matrix is data so a new capability
 * cannot quietly become "supported everywhere".
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object BrowserSurfaceRouter {

    const val TAG = "browser-route"
    const val POLICY_VERSION = "board06-2"

    enum class Capability {
        NAVIGATE,
        HISTORY,
        RELOAD,
        SEMANTIC_TREE,
        AX_SNAPSHOT,
        READABLE_TEXT,
        MAIN_CONTENT_MARKDOWN,
        LINKS,
        RAW_HTML,
        FIND_TEXT,
        PAGE_PROBE,
        CLICK_SELECTOR,
        TYPE_TEXT,
        PRESS_KEY,
        SCROLL,
        WAIT_FOR_SELECTOR,
        WAIT_FOR_DOM_STABLE,
        EVAL_JS,
        NETWORK_INTERCEPT,
        SCREENSHOT,
        PRINT_TO_PDF,
        COORDINATE_CLICK,
        COOKIES,
        STORAGE_STATE,
        TAB_MANAGEMENT,
        DOWNLOAD,
        FILE_UPLOAD,
    }

    private val S = BrowserSurfaceContract.Surface.STATIC_FETCH
    private val H = BrowserSurfaceContract.Surface.HEADLESS
    private val O = BrowserSurfaceContract.Surface.ON_DEVICE

    /** Reroute order when the requested backend cannot provide the capability. */
    private val COST_ORDER = listOf(S, H, O)

    /** Static capability matrix. Runtime availability is intersected by [route]. */
    val MATRIX: Map<Capability, Set<BrowserSurfaceContract.Surface>> = mapOf(
        Capability.NAVIGATE to setOf(S, H, O),
        Capability.HISTORY to setOf(H, O),
        Capability.RELOAD to setOf(H, O),
        Capability.SEMANTIC_TREE to setOf(H),
        Capability.AX_SNAPSHOT to setOf(O),
        Capability.READABLE_TEXT to setOf(S, H, O),
        Capability.MAIN_CONTENT_MARKDOWN to setOf(S, H, O),
        Capability.LINKS to setOf(S, H, O),
        Capability.RAW_HTML to setOf(S, H, O),
        Capability.FIND_TEXT to setOf(S, H, O),
        Capability.PAGE_PROBE to setOf(S, H, O),
        Capability.CLICK_SELECTOR to setOf(H, O),
        Capability.TYPE_TEXT to setOf(H, O),
        Capability.PRESS_KEY to setOf(H, O),
        Capability.SCROLL to setOf(H, O),
        Capability.WAIT_FOR_SELECTOR to setOf(H, O),
        Capability.WAIT_FOR_DOM_STABLE to setOf(H, O),
        Capability.EVAL_JS to setOf(H, O),
        Capability.NETWORK_INTERCEPT to setOf(H),
        Capability.SCREENSHOT to setOf(O),
        Capability.PRINT_TO_PDF to setOf(O),
        Capability.COORDINATE_CLICK to setOf(O),
        Capability.COOKIES to setOf(O),
        Capability.STORAGE_STATE to setOf(O),
        Capability.TAB_MANAGEMENT to setOf(H, O),
        Capability.DOWNLOAD to setOf(O),
        Capability.FILE_UPLOAD to setOf(O),
    )

    data class Decision(
        val capability: Capability,
        val requested: BrowserSurfaceContract.Surface,
        val surface: BrowserSurfaceContract.Surface?,
        val rerouted: Boolean,
        val unsupported: Boolean,
        val reason: String,
    ) {
        val dispatched: Boolean get() = surface != null && !unsupported
    }

    fun capableSurfaces(capability: Capability): Set<BrowserSurfaceContract.Surface> =
        MATRIX.getValue(capability)

    /**
     * [available] is the set of backends that are actually up. Passing a smaller
     * set is how a fault injection test proves a reroute can fail honestly
     * instead of silently dispatching to a dead backend.
     */
    fun route(
        capability: Capability,
        preferred: BrowserSurfaceContract.Surface,
        available: Set<BrowserSurfaceContract.Surface> = BrowserSurfaceContract.Surface.values().toSet(),
        needsLogin: Boolean = false,
        needsVisible: Boolean = false,
    ): Decision {
        val capable = MATRIX.getValue(capability).intersect(available)
        if (needsLogin || needsVisible) {
            return if (O in capable) {
                Decision(
                    capability, preferred, O, preferred != O, false,
                    if (preferred == O) "on-device-required" else "rerouted-for-login-or-visibility",
                )
            } else {
                Decision(capability, preferred, null, false, true, "requires-on-device-surface")
            }
        }
        if (preferred in capable) {
            return Decision(capability, preferred, preferred, false, false, "preferred-capable")
        }
        val fallback = COST_ORDER.firstOrNull { it in capable }
        return if (fallback != null) {
            Decision(capability, preferred, fallback, true, false, "capability-unsupported-on-requested-surface")
        } else {
            Decision(capability, preferred, null, false, true, "no-capable-surface")
        }
    }

    /** Bounded summary for acceptance evidence; every capability must have a backend. */
    fun coverage(): Map<String, Int> = mapOf(
        "capabilities" to Capability.values().size,
        "covered" to MATRIX.count { it.value.isNotEmpty() },
        "static_fetch" to MATRIX.count { S in it.value },
        "headless" to MATRIX.count { H in it.value },
        "on_device" to MATRIX.count { O in it.value },
        "single_backend" to MATRIX.count { it.value.size == 1 },
    )

    /** One redacted NDJSON line. No URL, query, page body or selector is written. */
    fun line(d: Decision): String = buildString(220) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"capability\":\"").append(esc(d.capability.name.lowercase())).append('"')
        append(",\"requested\":\"").append(d.requested.wire).append('"')
        append(",\"surface\":\"").append(d.surface?.wire ?: "none").append('"')
        append(",\"rerouted\":").append(d.rerouted)
        append(",\"unsupported\":").append(d.unsupported)
        append(",\"reason\":\"").append(esc(d.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    private fun esc(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (ch < ' ') sb.append(' ') else sb.append(ch)
        }
        return sb.toString()
    }
}
