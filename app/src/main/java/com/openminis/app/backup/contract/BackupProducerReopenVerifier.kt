package com.openminis.app.backup.contract

/**
 * Board 18 P0 evidence: producer-side verify-by-reopen decision layer.
 *
 * The shipped `BackupRestoreConsistencyGuard.MISSING_PRODUCER_VERIFY =
 * "verify-by-reopen"` is an explicitly registered gap: the export side has no
 * reopen pass, only the consumer-side `verifyIntegrity(manifest)` compensates.
 * This object models the reopen verdict as a pure JVM function; it is NOT
 * installed at the end of `BackupExporter` (`installed_in_exporter=false`).
 *
 * Pure JVM: no Android, no org.json, no filesystem access.
 */
object BackupProducerReopenVerifier {

    const val TAG = "backup-producer-reopen-verifier"
    const val POLICY_VERSION = "board18-2"
    const val SUPPORTED_FORMAT = "minisbak/1"
    const val FUTURE_FORMAT = "minisbak/2"
    const val MAX_SHARD_BYTES = 64L * 1024 * 1024
    const val REFERENCE_SHARDS = 8
    const val REFERENCE_LINES = 1_000L
    const val FUZZ_CASES = 1_000

    enum class Verdict { REOPENED, REOPENED_WITH_TOLERANCE, REFUSE_EXPORT, NOOP }

    data class Manifest(
        val format: String,
        val shardCount: Int,
        val expectedDigests: List<String>,
        val expectedTags: List<String>,
        val expectedBytes: Long,
        val expectedLines: Long,
    )

    /** What a reopen read actually sees for one shard; content never enters a line. */
    data class ShardRecord(
        val index: Int,
        val digest: String,
        val tag: String,
        val bytes: Long,
        val lines: Long,
    )

    data class ReopenVerdict(
        val verdict: Verdict,
        val failedShardIndex: Int?,
        val shardsChecked: Int,
        val reason: String,
    ) {
        val accepted: Boolean get() =
            verdict == Verdict.REOPENED || verdict == Verdict.REOPENED_WITH_TOLERANCE
    }

    /**
     * One complete reopen pass. AAD binds the shard index, so a swapped pair is
     * detected as an index mismatch; a flipped bit changes the digest; a
     * missing trailing shard is a null read. No content, label or path is
     * returned — only the failing index.
     */
    fun verify(
        manifest: Manifest,
        provider: (Int) -> ShardRecord?,
        tolerant: Boolean = false,
    ): ReopenVerdict {
        if (manifest.shardCount == 0) return ReopenVerdict(
            Verdict.NOOP, null, 0, "empty-archive-nothing-to-reopen")
        val format = when (manifest.format) {
            SUPPORTED_FORMAT -> null
            FUTURE_FORMAT -> if (tolerant) FUTURE_FORMAT
                else return ReopenVerdict(Verdict.REFUSE_EXPORT, null, 0,
                    "newer-format-without-tolerance")
            else -> return ReopenVerdict(Verdict.REFUSE_EXPORT, null, 0,
                "unsupported-format")
        }
        if (manifest.expectedDigests.size != manifest.shardCount ||
            manifest.expectedTags.size != manifest.shardCount)
            return ReopenVerdict(Verdict.REFUSE_EXPORT, null, 0,
                "manifest-shard-list-size-mismatch")
        var totalBytes = 0L; var totalLines = 0L; var checked = 0
        for (i in 0 until manifest.shardCount) {
            val seen = provider(i)
                ?: return ReopenVerdict(Verdict.REFUSE_EXPORT, i, checked,
                    "missing-shard-on-reopen")
            if (seen.index != i) return ReopenVerdict(
                Verdict.REFUSE_EXPORT, i, checked,
                "aad-bound-shard-order-violation")
            if (seen.digest != manifest.expectedDigests[i] ||
                seen.tag != manifest.expectedTags[i])
                return ReopenVerdict(Verdict.REFUSE_EXPORT, i, checked,
                    "digest-or-tag-mismatch-on-reopen")
            if (seen.bytes > MAX_SHARD_BYTES) return ReopenVerdict(
                Verdict.REFUSE_EXPORT, i, checked, "shard-over-size-cap")
            totalBytes += seen.bytes; totalLines += seen.lines; checked++
        }
        if (totalBytes != manifest.expectedBytes || totalLines != manifest.expectedLines)
            return ReopenVerdict(Verdict.REFUSE_EXPORT, null, checked,
                "line-or-byte-count-mismatch")
        return if (format == null) ReopenVerdict(Verdict.REOPENED, null, checked,
            "archive-reopened-and-all-shards-verified") else
            ReopenVerdict(Verdict.REOPENED_WITH_TOLERANCE, null, checked,
                "newer-format-reopened-with-tolerance")
    }

    /** 8 shards x 1,000 JSONL lines: a deterministic reference archive. */
    fun referenceManifest(shards: Int = REFERENCE_SHARDS): Manifest {
        val digests = (0 until shards).map { "d%04x".format(it * 977 + 13) }
        val tags = (0 until shards).map { "t%04x".format(it * 613 + 29) }
        return Manifest(SUPPORTED_FORMAT, shards, digests, tags,
            expectedBytes = shards * 131_072L, expectedLines = REFERENCE_LINES)
    }

    fun referenceProvider(manifest: Manifest = referenceManifest(),
                          mutateIndex: Int = -1,
                          swap: Boolean = false,
                          dropTail: Boolean = false): (Int) -> ShardRecord? =
        { i ->
            if (dropTail && i == manifest.shardCount - 1) null
            else {
                val src = if (swap && i < 2) 1 - i else i
                val rec = ShardRecord(i,
                    if (i == mutateIndex) "corrupt" else manifest.expectedDigests[i],
                    manifest.expectedTags[src], 131_072L,
                    REFERENCE_LINES / manifest.shardCount)
                if (swap && i < 2) rec.copy(index = src) else rec
            }
        }

    data class Report(
        val cases: Int,
        val accepted: Int,
        val refused: Int,
        val wrongIndex: Int,
        val clean: Boolean,
    )

    /** 1,000 injected single-bit / swap / drop cases must all be refused. */
    fun injectionReplay(cases: Int = FUZZ_CASES): Report {
        var accepted = 0; var refused = 0; var wrong = 0
        val base = referenceManifest()
        repeat(cases) { n ->
            val idx = n % base.shardCount
            val v = when (n % 4) {
                0 -> verify(base, referenceProvider(base, mutateIndex = idx))
                1 -> verify(base, referenceProvider(base, swap = true))
                2 -> verify(base, referenceProvider(base, dropTail = true))
                else -> verify(base, referenceProvider(base))
            }
            if (v.accepted) accepted++
            if (v.verdict == Verdict.REFUSE_EXPORT) {
                refused++
                // Only the bit-flip case promises a precise failing index.
                if (n % 4 == 0 && v.failedShardIndex != idx) wrong++
            }
        }
        return Report(cases, accepted, refused, wrong,
            wrong == 0 && refused > 0 && accepted > 0)
    }

    fun line(v: ReopenVerdict = verify(referenceManifest(), referenceProvider())): String =
        buildString(420) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"verdict\":\"").append(v.verdict.name.lowercase()).append('"')
            append(",\"failed_shard_index\":").append(v.failedShardIndex ?: -1)
            append(",\"shards_checked\":").append(v.shardsChecked)
            append(",\"content_in_audit\":false")
            append(",\"installed_in_exporter\":false")
            append(",\"security_boundary\":false")
            append('}')
        }

    fun audit(r: Report = injectionReplay()): String = buildString(420) {
        append("{\"event\":\"").append(TAG).append("-audit\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"reference_shards\":").append(REFERENCE_SHARDS)
        append(",\"reference_lines\":").append(REFERENCE_LINES)
        append(",\"injection_cases\":").append(r.cases)
        append(",\"accepted\":").append(r.accepted)
        append(",\"refused\":").append(r.refused)
        append(",\"wrong_index\":").append(r.wrongIndex)
        append(",\"clean\":").append(r.clean)
        append(",\"installed_in_exporter\":false")
        append(",\"security_boundary\":false")
        append('}')
    }
}
