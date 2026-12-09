package com.openminis.app.share.contract

/**
 * Outbound share surface: FileProvider path scope + send-intent completeness
 * (user-sequence board 23 / board23-1).
 *
 * PART 1 — the config contradicts its own documentation.
 * `res/xml/file_provider_paths.xml` declares **11** path elements: 1
 * `<root-path name="device-storage" path="storage/">`, 7 `<files-path>`
 * and 3 `<cache-path>`. The `<files-path>` set includes `logs/` (crash and
 * diagnostic logs), `minis-sessions/` (the session DB), `minis-global/`,
 * `Backups/`, `updates/` and `ubuntu-rootfs/`. Android's own guidance says
 * never to use `<root-path>` (it maps to the device root), to share only a
 * narrow path range, and that PII must not sit under a broadly shared root
 * [citation:2][citation:12].
 *
 * Yet `share/FileSharing.kt` says verbatim in its KDoc: "Anything else ...
 * must not be exposed by widening the provider to all of /storage — that
 * would let one bad path hand any app on the device read access to
 * everything the user owns. Instead we copy the file into the app cache and
 * share that copy". The comment describes a defence the config does not
 * implement. Board 23 does NOT delete `<root-path>`: mounted folders (SD
 * cards) are a first-class feature and `MountedFileProviderRootTest` guards
 * it. Instead `FileSharing.uriFor()` now consults this policy and copies any
 * file under a sensitive internal directory into `cacheDir/share/` before
 * granting a URI — the behaviour the comment already promised.
 *
 * PART 2 — Android 12+ share-sheet previews need `clipData`.
 * Of the **13** `Intent.createChooser` call sites carrying `EXTRA_STREAM`,
 * only **1** (`LogManagementScreen.kt:502`, `clipData = ClipData.newRawUri`)
 * sets it. The other **12** can hit
 * `SecurityException: requires the provider be exported, or grantUriPermission()`
 * because the system process needs a ClipData grant to render the preview
 * [citation:11]. Board 23 adds `FileSharing.attachStream()` (clipData +
 * EXTRA_STREAM + read grant), wires it into the chat-share preview, and adds
 * a CI verifier that fails on any NEW unprotected site. The remaining 11
 * legacy sites are recorded as PARTIAL rather than claimed as fixed.
 *
 * Pure JVM, state-free, ADVISORY for the decision; `FileSharing` performs the
 * actual copy and Intent mutation. No path, URI or file name is logged.
 */
object SharePathPolicy {

    const val TAG = "share-path"
    const val POLICY_VERSION = "board23-1"

    const val PATH_ELEMENTS = 11
    const val ROOT_PATH_ELEMENTS = 1
    const val FILES_PATH_ELEMENTS = 7
    const val CACHE_PATH_ELEMENTS = 3
    const val SENSITIVE_FILES_DIRS = 6
    const val SENSITIVE_CACHE_DIRS = 1
    const val SENSITIVE_DIRS_TOTAL = 7
    const val SAFE_CACHE_DIRS = 2
    const val CHOOSER_STREAM_SITES = 13
    const val CLIPDATA_COVERED_BEFORE = 1
    const val CLIPDATA_MISSING_BEFORE = 12
    const val CLIPDATA_WIRED_BY_BOARD23 = 1
    const val CLIPDATA_MISSING_AFTER = 11
    const val MAX_COPY_BYTES = 1L * 1024 * 1024 * 1024
    const val SAFE_NAME_MAX = 80

    /** First path segment under filesDir that must never be granted directly. */
    val SENSITIVE_FILES_SEGMENTS: Set<String> = setOf(
        "logs", "minis-sessions", "minis-global", "Backups", "updates", "ubuntu-rootfs",
    )
    /** First path segment under cacheDir that must never be granted directly. */
    val SENSITIVE_CACHE_SEGMENTS: Set<String> = setOf("rpc-attachments")
    /** The one cacheDir segment that is already a sanitised share copy. */
    val SAFE_CACHE_SEGMENTS: Set<String> = setOf("share", "shared")
    /** Inbound staging area: external, untrusted bytes. Never grant directly. */
    const val STAGING_SEGMENT = "share_extension"
    const val MOUNTED_ROOT_SEGMENT = "storage"

    enum class Verdict { ALLOW, COPY_TO_CACHE, DENY }
    enum class Risk { READY, DEGRADED, BLOCKED, UNKNOWN }
    enum class Family {
        SAFE_SHARE_CACHE, SENSITIVE_FILES_DIR, SENSITIVE_CACHE_DIR,
        INBOUND_STAGING, MOUNTED_STORAGE, PATH_TRAVERSAL, OUTSIDE_APP_DIRS,
    }

    data class Decision(
        val verdict: Verdict,
        val risk: Risk,
        val family: Family,
        val copyToShareCache: Boolean,
        val shippable: Boolean,
        val reason: String,
    )

    /**
     * @param path absolute canonical path of the file the caller wants to share
     * @param filesDir canonical app filesDir
     * @param cacheDir canonical app cacheDir
     * @param mountedRoot canonical root of the mounted-storage tree (may be "")
     */
    fun decide(path: String, filesDir: String, cacheDir: String, mountedRoot: String = ""): Decision {
        if (path.isEmpty() || !path.startsWith("/") || path.contains("..")) {
            return Decision(Verdict.DENY, Risk.BLOCKED, Family.PATH_TRAVERSAL,
                false, false, "non-absolute-or-traversal-path")
        }
        fun rel(base: String): String? =
            if (base.isNotEmpty() && path.startsWith(base + "/"))
                path.removePrefix(base + "/") else null

        val cacheRel = rel(cacheDir)
        if (cacheRel != null) {
            val first = cacheRel.substringBefore('/')
            return when {
                first == STAGING_SEGMENT ->
                    Decision(Verdict.COPY_TO_CACHE, Risk.DEGRADED, Family.INBOUND_STAGING,
                        true, true, "inbound-share-staging-must-be-copied-first")
                first in SENSITIVE_CACHE_SEGMENTS ->
                    Decision(Verdict.COPY_TO_CACHE, Risk.DEGRADED, Family.SENSITIVE_CACHE_DIR,
                        true, true, "rpc-attachment-cache-must-be-copied-first")
                first in SAFE_CACHE_SEGMENTS ->
                    Decision(Verdict.ALLOW, Risk.READY, Family.SAFE_SHARE_CACHE,
                        false, true, "already-a-sanitised-share-copy")
                else ->
                    Decision(Verdict.COPY_TO_CACHE, Risk.DEGRADED, Family.OUTSIDE_APP_DIRS,
                        true, true, "unknown-cache-subdir-copied-to-share-cache")
            }
        }

        val filesRel = rel(filesDir)
        if (filesRel != null) {
            val first = filesRel.substringBefore('/')
            // `SharedShareStore.sharedFileDirectory()` is File(filesDir,
            // "share_extension"): inbound bytes from other apps live HERE,
            // not under cacheDir. Keep the cache-side check below as a
            // defensive guard in case the layout ever moves.
            return when {
                first == STAGING_SEGMENT ->
                    Decision(Verdict.COPY_TO_CACHE, Risk.DEGRADED, Family.INBOUND_STAGING,
                        true, true, "inbound-share-staging-must-be-copied-first")
                first in SENSITIVE_FILES_SEGMENTS ->
                    Decision(Verdict.COPY_TO_CACHE, Risk.DEGRADED, Family.SENSITIVE_FILES_DIR,
                        true, true, "sensitive-internal-dir-must-be-copied-first")
                else ->
                    Decision(Verdict.ALLOW, Risk.READY, Family.OUTSIDE_APP_DIRS,
                        false, true, "non-sensitive-files-dir")
            }
        }

        if (mountedRoot.isNotEmpty() && path.startsWith(mountedRoot + "/")) {
            // First-class feature: mounted folders / SD cards stay shareable.
            return Decision(Verdict.ALLOW, Risk.READY, Family.MOUNTED_STORAGE,
                false, true, "mounted-storage-is-an-intentional-share-target")
        }
        return Decision(Verdict.COPY_TO_CACHE, Risk.DEGRADED, Family.OUTSIDE_APP_DIRS,
            true, true, "path-outside-app-dirs-copied-to-share-cache")
    }

    fun shipped(): Decision = decide("/data/user/0/app/cache/share/export.png",
        "/data/user/0/app/files", "/data/user/0/app/cache")
    fun sensitiveLogs(): Decision = decide("/data/user/0/app/files/logs/crash-1.log",
        "/data/user/0/app/files", "/data/user/0/app/cache")
    fun mounted(): Decision = decide("/storage/emulated/0/Documents/a.pdf",
        "/data/user/0/app/files", "/data/user/0/app/cache", "/storage")
    fun traversal(): Decision = decide("/data/user/0/app/files/../databases/minis.db",
        "/data/user/0/app/files", "/data/user/0/app/cache")

    fun line(d: Decision): String = buildString(420) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verdict\":\"").append(d.verdict.name.lowercase()).append('"')
        append(",\"risk\":\"").append(d.risk.name.lowercase()).append('"')
        append(",\"family\":\"").append(d.family.name.lowercase()).append('"')
        append(",\"copy_to_share_cache\":").append(d.copyToShareCache)
        append(",\"shippable\":").append(d.shippable)
        append(",\"path_logged\":false")
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(560) {
        append("{\"path_elements\":").append(PATH_ELEMENTS)
        append(",\"root_path_elements\":").append(ROOT_PATH_ELEMENTS)
        append(",\"files_path_elements\":").append(FILES_PATH_ELEMENTS)
        append(",\"cache_path_elements\":").append(CACHE_PATH_ELEMENTS)
        append(",\"sensitive_files_dirs\":").append(SENSITIVE_FILES_DIRS)
        append(",\"sensitive_cache_dirs\":").append(SENSITIVE_CACHE_DIRS)
        append(",\"sensitive_dirs_total\":").append(SENSITIVE_DIRS_TOTAL)
        append(",\"safe_cache_dirs\":").append(SAFE_CACHE_DIRS)
        append(",\"chooser_stream_sites\":").append(CHOOSER_STREAM_SITES)
        append(",\"clipdata_covered_before\":").append(CLIPDATA_COVERED_BEFORE)
        append(",\"clipdata_missing_before\":").append(CLIPDATA_MISSING_BEFORE)
        append(",\"clipdata_wired_by_board23\":").append(CLIPDATA_WIRED_BY_BOARD23)
        append(",\"clipdata_missing_after\":").append(CLIPDATA_MISSING_AFTER)
        append(",\"max_copy_bytes\":").append(MAX_COPY_BYTES)
        append(",\"safe_name_max\":").append(SAFE_NAME_MAX)
        append(",\"verdicts\":").append(Verdict.values().size)
        append(",\"risks\":").append(Risk.values().size)
        append(",\"families\":").append(Family.values().size)
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append('}')
    }
}
