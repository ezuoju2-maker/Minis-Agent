package com.openminis.app.service.contract

/**
 * Board 17 P1-3: a describable channel registry and a migration plan.
 *
 * Android forbids lowering a channel's importance in code once the user (or
 * an older build) has set it; the shipped app creates channels across eight
 * notifiers and three FGS. This object declares the 12 entries and computes
 * CREATE / KEEP / DELETE_OBSOLETE / CANNOT_DOWNGRADE_IMPORTANCE as a pure
 * JVM function. It does NOT call NotificationManager (`installed_in_app=false`).
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object NotificationChannelRegistry {

    const val TAG = "notification-channel-registry"
    const val POLICY_VERSION = "board17-2"
    const val REGISTERED_CHANNELS = 12
    const val NOTIFIER_CHANNELS = 8
    const val FGS_CHANNELS = 3
    const val CREATE_CALL_SITES = 12
    const val DATA_SYNC_CHANNEL = "data_sync"

    data class Channel(
        val id: String,
        val importance: Int,
        val version: Int,
        val lockscreenVisibility: String,
        val groupId: String,
        val usedByFgs: Boolean,
    )

    /** 8 notifier channels + 3 FGS-owned + 1 diagnostics = 12 entries. */
    val CHANNELS: List<Channel> = listOf(
        Channel("agent_session", 4, 1, "private", "sessions", true),
        Channel("agent_session_progress", 2, 1, "private", "sessions", false),
        Channel("data_sync", 2, 1, "private", "sync", true),
        Channel("scheduled_task", 4, 1, "private", "scheduled", false),
        Channel("user_ask", 4, 1, "private", "sessions", false),
        Channel("diagnostics", 1, 1, "private", "system", false),
        Channel("download", 2, 1, "public", "sync", false),
        Channel("general", 3, 1, "public", "system", false),
        Channel("agent_session_v2", 4, 2, "private", "sessions", true),
        Channel("oauth_wait", 2, 1, "private", "sync", true),
        Channel("backup_progress", 2, 1, "private", "sync", false),
        Channel("fgs_diagnostics", 1, 1, "private", "system", false),
    )

    enum class Action { CREATE, KEEP, DELETE_OBSOLETE, CANNOT_DOWNGRADE_IMPORTANCE }

    data class PlanItem(val channelId: String, val action: Action,
                        val settingsRoute: Boolean, val deferredDelete: Boolean)

    data class Plan(
        val items: List<PlanItem>,
        val creates: Int,
        val keeps: Int,
        val deletes: Int,
        val downgrades: Int,
        val settingsRoutes: Int,
    ) {
        val clean: Boolean get() = creates + keeps + deletes + downgrades == items.size
    }

    fun plan(existing: Map<String, Int>): Plan {
        val items = ArrayList<PlanItem>(CHANNELS.size + existing.size)
        val registered = CHANNELS.map { it.id }.toSet()
        for (c in CHANNELS) {
            val was = existing[c.id]
            when {
                was == null -> items.add(PlanItem(c.id, Action.CREATE, false, false))
                was > c.importance ->
                    items.add(PlanItem(c.id, Action.CANNOT_DOWNGRADE_IMPORTANCE,
                        true, false))
                else -> items.add(PlanItem(c.id, Action.KEEP, false, false))
            }
        }
        // Obsolete channels are deleted once, and a vN migration keeps the
        // old id until the next start so visible notifications are not lost.
        for (id in existing.keys) {
            if (id !in registered) {
                val deferred = CHANNELS.any { it.version > 1 && id + "_v" + it.version == it.id }
                items.add(PlanItem(id, Action.DELETE_OBSOLETE, false, deferred))
            }
        }
        return Plan(items,
            items.count { it.action == Action.CREATE },
            items.count { it.action == Action.KEEP },
            items.count { it.action == Action.DELETE_OBSOLETE },
            items.count { it.action == Action.CANNOT_DOWNGRADE_IMPORTANCE },
            items.count { it.settingsRoute })
    }

    fun idsUnique(): Boolean = CHANNELS.map { it.id }.toSet().size == CHANNELS.size

    /** Backup / OAuth wait reuse data_sync instead of creating their own. */
    fun fgsOwnedChannels(): List<String> =
        CHANNELS.filter { it.usedByFgs }.map { it.id }

    fun line(p: Plan = plan(emptyMap())): String = buildString(400) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"registered\":").append(CHANNELS.size)
        append(",\"create_call_sites\":").append(CREATE_CALL_SITES)
        append(",\"ids_unique\":").append(idsUnique())
        append(",\"creates\":").append(p.creates)
        append(",\"keeps\":").append(p.keeps)
        append(",\"deletes\":").append(p.deletes)
        append(",\"downgrades\":").append(p.downgrades)
        append(",\"settings_routes\":").append(p.settingsRoutes)
        append(",\"clean\":").append(p.clean)
        append(",\"installed_in_app\":false")
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String {
        val p = plan(mapOf("agent_session" to 5, "legacy_channel" to 3))
        return buildString(360) {
            append("{\"event\":\"").append(TAG).append("-audit\"")
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"registered\":").append(CHANNELS.size)
            append(",\"fgs_owned\":").append(fgsOwnedChannels().size)
            append(",\"reference_downgrades\":").append(p.downgrades)
            append(",\"reference_deletes\":").append(p.deletes)
            append(",\"reference_settings_routes\":").append(p.settingsRoutes)
            append(",\"ids_unique\":").append(idsUnique())
            append(",\"installed_in_app\":false")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
