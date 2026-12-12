package com.openminis.app.backup.contract

/**
 * Board 18 P2 decision layer for the `ACTION_OPEN_DOCUMENT_IMPORT` ABSENT row.
 *
 * Research recommends a SAF single-file entry that copies the URI into
 * cacheDir and reuses the existing restore-pick path, with NO persistable URI
 * permission. This object only decides extension / MIME / size / openability;
 * the UI entry point is NOT implemented (`installed_in_ui=false`) and needs
 * product confirmation before a second import entry is added.
 *
 * Pure JVM: no Android, no org.json, no filesystem access.
 */
object SingleFileImportPolicy {

    const val TAG = "single-file-import-policy"
    const val POLICY_VERSION = "board18-2"
    const val EXTENSION = "minisbak"
    const val MIME = "application/x-minisbak"
    const val MAX_SHARD_BYTES = 64L * 1024 * 1024
    const val MAX_SHARDS = 8
    const val MAX_TOTAL_BYTES = MAX_SHARD_BYTES * MAX_SHARDS
    const val ACTION = "android.intent.action.OPEN_DOCUMENT"
    const val CATEGORY = "android.intent.category.OPENABLE"
    const val CASES = 96

    enum class Verdict { ACCEPT, REJECT_EXTENSION, REJECT_MIME, REJECT_SIZE,
        REJECT_NOT_OPENABLE, NOOP }
    enum class Permission { NONE, PERSISTABLE_NOT_REQUESTED }

    data class Decision(
        val verdict: Verdict,
        val permission: Permission,
        val copyToCacheFirst: Boolean,
        val reuseExistingRestorePath: Boolean,
        val reason: String,
    ) {
        val accepted: Boolean get() = verdict == Verdict.ACCEPT
    }

    fun decide(
        displayName: String?,
        mime: String?,
        bytes: Long,
        openable: Boolean = true,
    ): Decision {
        val v = when {
            displayName.isNullOrBlank() && mime.isNullOrBlank() && bytes == 0L ->
                Verdict.NOOP
            !openable -> Verdict.REJECT_NOT_OPENABLE
            displayName == null || !displayName.endsWith("." + EXTENSION, true) ->
                Verdict.REJECT_EXTENSION
            mime != MIME -> Verdict.REJECT_MIME
            bytes <= 0L || bytes > MAX_TOTAL_BYTES -> Verdict.REJECT_SIZE
            else -> Verdict.ACCEPT
        }
        val reason = when (v) {
            Verdict.ACCEPT -> "single-file-copy-to-cache-then-reuse-restore-pick"
            Verdict.REJECT_EXTENSION -> "extension-not-in-whitelist"
            Verdict.REJECT_MIME -> "mime-not-in-whitelist"
            Verdict.REJECT_SIZE -> "over-64mib-x-8-cap-or-empty"
            Verdict.REJECT_NOT_OPENABLE -> "content-uri-not-openable"
            Verdict.NOOP -> "no-document-selected"
        }
        return Decision(v, Permission.PERSISTABLE_NOT_REQUESTED,
            v == Verdict.ACCEPT, v == Verdict.ACCEPT, reason)
    }

    data class Report(val cases: Int, val accepted: Int, val rejected: Int,
                      val persistableRequested: Int, val clean: Boolean)

    /** 32-case whitelist / size / openability table. */
    fun truthTable(): Report {
        var ok = 0; var bad = 0; var persist = 0
        val names = listOf("b.minisbak", "B.MINISBAK", "b.bak", null)
        val mimes = listOf(MIME, "application/octet-stream", null)
        val sizes = listOf(1L, MAX_TOTAL_BYTES, MAX_TOTAL_BYTES + 1, 0L)
        val openables = listOf(true, false)
        var cases = 0
        for (n in names) for (m in mimes) for (s in sizes) for (o in openables) {
            cases++
            val d = decide(n, m, s, o)
            if (d.accepted) ok++ else bad++
            if (d.permission != Permission.PERSISTABLE_NOT_REQUESTED) persist++
        }
        return Report(cases, ok, bad, persist,
            persist == 0 && ok > 0 && bad > 0)
    }

    fun line(d: Decision = decide("b.minisbak", MIME, 1024L)): String =
        buildString(420) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"verdict\":\"").append(d.verdict.name.lowercase()).append('"')
            append(",\"permission\":\"").append(d.permission.name.lowercase()).append('"')
            append(",\"copy_to_cache_first\":").append(d.copyToCacheFirst)
            append(",\"reuse_existing_restore_path\":").append(d.reuseExistingRestorePath)
            append(",\"action\":\"").append(ACTION).append('"')
            append(",\"reason\":\"").append(d.reason).append('"')
            append(",\"installed_in_ui\":false")
            append(",\"security_boundary\":false")
            append('}')
        }

    fun audit(r: Report = truthTable()): String = buildString(420) {
        append("{\"event\":\"").append(TAG).append("-audit\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"extension\":\"").append(EXTENSION).append('"')
        append(",\"mime\":\"").append(MIME).append('"')
        append(",\"max_total_bytes\":").append(MAX_TOTAL_BYTES)
        append(",\"cases\":").append(r.cases)
        append(",\"accepted\":").append(r.accepted)
        append(",\"rejected\":").append(r.rejected)
        append(",\"persistable_requested\":").append(r.persistableRequested)
        append(",\"clean\":").append(r.clean)
        append(",\"installed_in_ui\":false")
        append(",\"security_boundary\":false")
        append('}')
    }
}
