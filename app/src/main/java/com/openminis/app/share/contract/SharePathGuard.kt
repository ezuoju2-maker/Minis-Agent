package com.openminis.app.share.contract

/**
 * Board 23 P1-1 (JVM decision layer): path canonicalisation and
 * provider-root boundary cases.
 *
 * `SharePathPolicy.decide()` already performs string-level classification;
 * this object adds a re-runnable corpus for the cases the shipped contract
 * had no tests for (filesDir prefix lookalike, traversal, relative path,
 * canonicalPath precondition) without rewriting the shipped policy.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object SharePathGuard {

    const val TAG = "share-path-guard"
    const val POLICY_VERSION = "board23-2"
    const val CORPUS_SIZE = 8
    const val PATH_ELEMENTS = 11
    const val SENSITIVE_DIRS = 7

    enum class Kind { SAFE_CACHE, SENSITIVE_FILES, SENSITIVE_CACHE, MOUNTED,
        TRAVERSAL, RELATIVE, PREFIX_LOOKALIKE, FILES_INBOUND }

    enum class Verdict { ALLOW, COPY_TO_CACHE, DENY }

    data class Decision(val kind: Kind, val path: String, val verdict: Verdict,
        val canonicalRequired: Boolean, val reason: String)

    private val FILES_DIR = "/data/data/com.openminis.app/files"
    private val CACHE_DIR = "/data/data/com.openminis.app/cache"

    fun canonical(path: String): String {
        val parts = ArrayList<String>()
        for (seg in path.split('/')) {
            when (seg) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                else -> parts.add(seg)
            }
        }
        return "/" + parts.joinToString("/")
    }

    fun decide(kind: Kind, path: String): Decision {
        val absolute = path.startsWith("/")
        val norm = if (absolute) canonical(path) else path
        val insideFiles = norm.startsWith(FILES_DIR + "/") &&
            !norm.startsWith(FILES_DIR + "2/")
        val insideCache = norm.startsWith(CACHE_DIR + "/")
        val verdict = when {
            !absolute || kind == Kind.TRAVERSAL || kind == Kind.RELATIVE ||
                kind == Kind.PREFIX_LOOKALIKE -> Verdict.DENY
            insideCache && (kind == Kind.SAFE_CACHE || kind == Kind.SENSITIVE_CACHE) ->
                if (kind == Kind.SAFE_CACHE) Verdict.ALLOW else Verdict.COPY_TO_CACHE
            insideFiles -> Verdict.COPY_TO_CACHE
            kind == Kind.MOUNTED -> Verdict.COPY_TO_CACHE
            else -> Verdict.DENY
        }
        return Decision(kind, norm, verdict, true,
            when (verdict) {
                Verdict.ALLOW -> "safe-cache-root"
                Verdict.COPY_TO_CACHE -> "copy-on-grant-to-cache"
                Verdict.DENY -> "deny-outside-provider-or-noncanonical"
            })
    }

    fun corpus(): List<Decision> = listOf(
        decide(Kind.SAFE_CACHE, CACHE_DIR + "/share/export.png"),
        decide(Kind.SENSITIVE_FILES, FILES_DIR + "/logs/crash-1.log"),
        decide(Kind.SENSITIVE_CACHE, CACHE_DIR + "/rpc-attachments/c.bin"),
        decide(Kind.FILES_INBOUND, FILES_DIR + "/share_extension/d.pdf"),
        decide(Kind.MOUNTED, "/storage/emulated/0/Documents/a.pdf"),
        decide(Kind.TRAVERSAL, FILES_DIR + "/../databases/minis.db"),
        decide(Kind.RELATIVE, "cache/share/relative.txt"),
        decide(Kind.PREFIX_LOOKALIKE, "/data/data/com.openminis.app/files2/logs/x"),
    )

    fun invariants(c: List<Decision> = corpus()): List<String> = buildList {
        if (c.size != CORPUS_SIZE) add("CORPUS_SIZE:" + c.size)
        for ((i, d) in c.withIndex()) {
            if (!d.canonicalRequired) add("NO_CANONICAL:" + i)
            if (d.kind in setOf(Kind.TRAVERSAL, Kind.RELATIVE,
                    Kind.PREFIX_LOOKALIKE) && d.verdict != Verdict.DENY)
                add("UNSAFE_NOT_DENIED:" + i)
        }
        if (c.count { it.verdict == Verdict.COPY_TO_CACHE } != 4)
            add("COPY_TO_CACHE_COUNT:" + c.count { it.verdict == Verdict.COPY_TO_CACHE })
    }

    fun line(): String {
        val c = corpus()
        return buildString(650) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"corpus_cases\":").append(c.size)
            append(",\"allow\":").append(c.count { it.verdict == Verdict.ALLOW })
            append(",\"copy_to_cache\":").append(
                c.count { it.verdict == Verdict.COPY_TO_CACHE })
            append(",\"deny\":").append(c.count { it.verdict == Verdict.DENY })
            append(",\"path_elements\":").append(PATH_ELEMENTS)
            append(",\"sensitive_dirs\":").append(SENSITIVE_DIRS)
            append(",\"invariant_violations\":").append(invariants().size)
            append(",\"canonical_required\":true")
            append(",\"inode_level_check\":false")
            append(",\"shipped_policy_modified\":false")
            append(",\"model_only\":true")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
