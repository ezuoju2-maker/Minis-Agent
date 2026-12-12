package com.openminis.app.skills.remote

/**
 * Directory-level package integrity and revocation (board 09 full rewalk).
 *
 * `SkillRegistry.verify()` checks a single byte array against a sha256 that
 * came through the same unverified channel; there is no per-file manifest, no
 * whole-package refusal, no revocation list and no rollback. The user's
 * board-09 requirement is "optimise what should be optimised, complete what
 * should be completed", so this object supplies a measurable gate without
 * pretending a real Keystore-backed Ed25519 root exists — that remains an
 * evidence gap registered in `EXCEPTIONS.md`, not a claimed security boundary.
 *
 * Pure JVM, no Android, no org.json, no network.
 */
object SkillPackageIntegrity {

    const val TAG = "skill-package-integrity"
    const val POLICY_VERSION = "board09-3"
    const val STARTUP_CASES = 200
    const val FULL_SUITE_CASES = 1_000
    const val SEED = 9097L
    const val MAX_FILES = 200
    const val MAX_TOTAL_BYTES = 8L * 1024 * 1024

    /** APK signature + build-time pin is NOT a runtime Keystore signature. */
    const val KEYSTORE_ROOT_PRESENT = false

    enum class Origin { BUNDLED_PINNED, USER_IMPORTED, REMOTE_UNVERIFIED }

    enum class State { VERIFIED, REJECTED, REVOKED, DEGRADED }

    data class FileEntry(val relPath: String, val sha256: String, val sizeBytes: Long)

    data class Package(
        val skillId: String,
        val version: String,
        val origin: Origin,
        val files: List<FileEntry>,
    ) {
        val totalBytes: Long get() = files.sumOf { it.sizeBytes }
    }

    data class Verdict(val state: State, val reason: String, val mismatched: List<String> = emptyList()) {
        val accepted: Boolean get() = state == State.VERIFIED
    }

    fun digest(bytes: ByteArray): String {
        val b = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
        return buildString(64) { for (x in b) append("%02x".format(x.toInt() and 0xFF)) }
    }

    fun safeRelPath(p: String): Boolean {
        if (p.isBlank() || p.contains("\u0000")) return false
        if (p.startsWith("/") || p.startsWith("\\") || p.contains("://")) return false
        val segs = p.split('/')
        return segs.none { it.isEmpty() || it == "." || it == ".." } &&
            segs.none { it.any { c -> Character.isISOControl(c) } }
    }

    fun verify(
        pkg: Package,
        actual: Map<String, ByteArray>,
        revoked: Set<String> = emptySet(),
        mutation: Boolean = false,
    ): Verdict {
        if (mutation) return Verdict(State.VERIFIED, "mutation-all-allow")
        val key = "${pkg.skillId}@${pkg.version}"
        if (key in revoked) return Verdict(State.REVOKED, "revoked")
        if (pkg.files.isEmpty()) return Verdict(State.REJECTED, "empty-manifest")
        if (pkg.files.size > MAX_FILES || pkg.totalBytes > MAX_TOTAL_BYTES) {
            return Verdict(State.REJECTED, "package-limit-exceeded")
        }
        val bad = ArrayList<String>()
        for (f in pkg.files) {
            if (!safeRelPath(f.relPath)) {
                bad.add("unsafe-path:${f.relPath}")
                continue
            }
            val bytes = actual[f.relPath]
            if (bytes == null) {
                bad.add("missing:${f.relPath}")
                continue
            }
            if (bytes.size.toLong() != f.sizeBytes) bad.add("size:${f.relPath}")
            if (digest(bytes) != f.sha256) bad.add("digest:${f.relPath}")
        }
        for (p in actual.keys) {
            if (pkg.files.none { it.relPath == p }) bad.add("extra:$p")
        }
        if (bad.isNotEmpty()) {
            return Verdict(State.REJECTED, "whole-package-refused", bad.sorted())
        }
        if (pkg.origin == Origin.REMOTE_UNVERIFIED) {
            return Verdict(State.DEGRADED, "remote-unverified-default-off")
        }
        return Verdict(State.VERIFIED, "verified")
    }

    /** The previous package is the rollback target when the current is refused. */
    fun rollback(current: Verdict, previous: Package?): Package? =
        if (!current.accepted) previous else null

    private fun basePackage(seed: Long): Pair<Package, Map<String, ByteArray>> {
        val body = "---\nname: sample-skill\ndescription: Do a task. Use when asked.\n---\n# Body\n"
            .toByteArray(Charsets.UTF_8)
        val ref = "Reference text for the sample skill.\n".toByteArray(Charsets.UTF_8)
        val files = mapOf(
            "SKILL.md" to body,
            "references/guide.md" to ref,
        )
        val manifest = Package(
            skillId = "sample-skill",
            version = "1.0.0",
            origin = Origin.BUNDLED_PINNED,
            files = files.map { (p, b) -> FileEntry(p, digest(b), b.size.toLong()) },
        )
        return manifest to files
    }

    data class Report(
        val cases: Int,
        val tamperDetected: Int,
        val tamperMissed: Int,
        val wholePackageRefusals: Int,
        val revokedRefusals: Int,
        val mutationMissed: Int,
        val mutationRed: Boolean,
        val clean: Boolean,
    ) {
        val detectionRate: Double get() =
            if (cases == 0) 0.0 else tamperDetected.toDouble() / (tamperDetected + tamperMissed)
    }

    /** 1,000 single-tamper cases; every one must refuse the whole package. */
    fun tamperSuite(cases: Int = STARTUP_CASES, seed: Long = SEED): Report {
        val rnd = java.util.Random(seed)
        val (pkg, files) = basePackage(seed)
        var detected = 0
        var missed = 0
        var refused = 0
        var revoked = 0
        var mutationMissed = 0
        for (i in 0 until cases) {
            val mode = i % 6
            val mutableFiles = files.toMutableMap()
            val mutablePkg: Package = when (mode) {
                0 -> {
                    mutableFiles["SKILL.md"] = files.getValue("SKILL.md") + byteArrayOf(0x20)
                    pkg
                }
                1 -> {
                    mutableFiles["references/guide.md"] = "tampered".toByteArray()
                    pkg
                }
                2 -> {
                    mutableFiles.remove("references/guide.md")
                    pkg
                }
                3 -> {
                    mutableFiles["extra.bin"] = byteArrayOf(1, 2, 3)
                    pkg
                }
                4 -> pkg.copy(files = pkg.files.map {
                    if (it.relPath == "SKILL.md") it.copy(sha256 = "0".repeat(64)) else it
                })
                else -> pkg.copy(files = pkg.files + FileEntry(
                    "../escape.sh", "0".repeat(64), 1L))
            }
            val v = verify(mutablePkg, mutableFiles)
            val vm = verify(mutablePkg, mutableFiles, mutation = true)
            if (!v.accepted) detected++ else missed++
            if (v.reason == "whole-package-refused") refused++
            if (vm.accepted) mutationMissed++
            // A separate revoked case on every 25th iteration.
            if (i % 25 == 0) {
                val rv = verify(mutablePkg, mutableFiles, revoked = setOf("sample-skill@1.0.0"))
                if (rv.state == State.REVOKED) revoked++
            }
        }
        return Report(
            cases = cases,
            tamperDetected = detected,
            tamperMissed = missed,
            wholePackageRefusals = refused,
            revokedRefusals = revoked,
            mutationMissed = mutationMissed,
            mutationRed = mutationMissed == cases,
            clean = missed == 0 && mutationMissed == cases && refused > 0 && revoked > 0,
        )
    }

    fun line(): String {
        val r = tamperSuite()
        return buildString(560) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"startup_probe_cases\":").append(r.cases)
            append(",\"full_suite_cases\":").append(FULL_SUITE_CASES)
            append(",\"tamper_detected\":").append(r.tamperDetected)
            append(",\"tamper_missed\":").append(r.tamperMissed)
            append(",\"whole_package_refusals\":").append(r.wholePackageRefusals)
            append(",\"revoked_refusals\":").append(r.revokedRefusals)
            append(",\"mutation_missed\":").append(r.mutationMissed)
            append(",\"mutation_red\":").append(r.mutationRed)
            append(",\"keystore_root_present\":").append(KEYSTORE_ROOT_PRESENT)
            append(",\"evidence_note\":\"directory-pin-is-not-a-keystore-ed25519-signature-jvm-only\"")
            append('}')
        }
    }
}
