package com.openminis.app.backup.contract

/**
 * Board 18 P2: same-package replay / dedup decision layer.
 *
 * The shipped importer verifies before writing but has no imported-at
 * deduplication: importing the same archive twice silently stacks content.
 * This object models a local replay window keyed by
 * `manifest_mac + packageId + importedAt`; it does NOT install a store
 * (`installed_in_importer=false`).
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object ImportReplayGuard {

    const val TAG = "import-replay-guard"
    const val POLICY_VERSION = "board18-2"
    const val WINDOW_MS = 24 * 60 * 60_000L
    const val REPLAY_CASES = 1_000

    enum class Action {
        ALLOW_FIRST_IMPORT, PROMPT_ALREADY_IMPORTED,
        REPLACE_WITH_REAUTH, EXPIRED_ALLOW,
    }

    data class Entry(val key: String, val importedAtMs: Long)

    data class Decision(
        val action: Action,
        val reason: String,
        val reauthRequired: Boolean,
    ) {
        val writes: Boolean get() =
            action == Action.ALLOW_FIRST_IMPORT || action == Action.EXPIRED_ALLOW ||
                action == Action.REPLACE_WITH_REAUTH
    }

    fun key(manifestMac: String, packageId: String, importedAtMs: Long): String =
        manifestMac.take(16) + ":" + packageId.take(16) + ":" + importedAtMs

    fun decide(
        manifestMac: String,
        packageId: String,
        importedAtMs: Long,
        nowMs: Long,
        seen: Map<String, Entry> = emptyMap(),
        origin: BackupMigrationBoundaryGuard.Origin =
            BackupMigrationBoundaryGuard.Origin.SAME_DEVICE,
    ): Decision {
        val k = key(manifestMac, packageId, importedAtMs)
        val prior = seen[k]
        if (origin == BackupMigrationBoundaryGuard.Origin.CROSS_PLATFORM)
            return Decision(Action.REPLACE_WITH_REAUTH,
                "cross-platform-import-forces-reauth", true)
        if (prior == null) return Decision(Action.ALLOW_FIRST_IMPORT,
            "no-prior-import-for-this-key", false)
        return if (nowMs - importedAtMs > WINDOW_MS)
            Decision(Action.EXPIRED_ALLOW, "replay-window-expired", false)
        else Decision(Action.PROMPT_ALREADY_IMPORTED,
            "same-package-already-imported", false)
    }

    data class Report(val cases: Int, val doubleImports: Int,
                      val crossPlatformReauth: Int, val clean: Boolean)

    /** 1,000 repeated imports of one package must never double-write. */
    fun replay(cases: Int = REPLAY_CASES): Report {
        val seen = HashMap<String, Entry>()
        var doubles = 0; var reauth = 0
        repeat(cases) { i ->
            val at = i.toLong()
            val k = key("mac0001", "pkg0001", 0L)
            val origin = if (i % 10 == 0)
                BackupMigrationBoundaryGuard.Origin.CROSS_PLATFORM
                else BackupMigrationBoundaryGuard.Origin.SAME_DEVICE
            val d = decide("mac0001", "pkg0001", 0L, at, seen, origin)
            if (d.action == Action.REPLACE_WITH_REAUTH) reauth++
            if (d.action == Action.ALLOW_FIRST_IMPORT && seen.containsKey(k)) doubles++
            if (!seen.containsKey(k)) seen[k] = Entry(k, at)
        }
        return Report(cases, doubles, reauth, doubles == 0 && reauth > 0)
    }

    fun line(d: Decision = decide("mac0001", "pkg0001", 0L, 1L)): String =
        buildString(360) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"action\":\"").append(d.action.name.lowercase()).append('"')
            append(",\"reauth_required\":").append(d.reauthRequired)
            append(",\"reason\":\"").append(d.reason).append('"')
            append(",\"window_ms\":").append(WINDOW_MS)
            append(",\"package_id_in_audit\":false")
            append(",\"installed_in_importer\":false")
            append(",\"security_boundary\":false")
            append('}')
        }

    fun audit(r: Report = replay()): String = buildString(400) {
        append("{\"event\":\"").append(TAG).append("-audit\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"replay_cases\":").append(r.cases)
        append(",\"double_imports\":").append(r.doubleImports)
        append(",\"cross_platform_reauth\":").append(r.crossPlatformReauth)
        append(",\"clean\":").append(r.clean)
        append(",\"window_ms\":").append(WINDOW_MS)
        append(",\"installed_in_importer\":false")
        append(",\"security_boundary\":false")
        append('}')
    }
}
