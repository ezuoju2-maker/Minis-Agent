package com.openminis.app.distribution.contract

/**
 * Board 19 P2: "decide only, do not implement" for release-asset verification.
 *
 * The contract marks four asset-verification rows ABSENT. Their ownership is
 * the final delivery step (GitHub Actions build + Release upload), NOT this
 * board. This object defines the shape of that gate without generating,
 * uploading, downloading or hashing any real file, and without adding any
 * update/distribution capability.
 *
 * Pure JVM: no Android, no org.json, no I/O, no network.
 */
object ReleaseAssetChecklist {

    const val TAG = "release-asset-checklist"
    const val POLICY_VERSION = "board19-2"
    const val SHA256_HEX_LENGTH = 64
    const val REFERENCE_ASSETS = 4

    enum class Verdict { READY, MISSING_MANIFEST, BLOCKED, NOOP }
    enum class Strategy { INJECT_FROM_BUILDCONFIG, RENAME_TO_AT_BOARD19, UNDECIDED }

    data class Asset(val nameClass: String, val sha256: String)

    data class Decision(
        val verdict: Verdict,
        val assetsInManifest: Int,
        val signerDigestPublished: Boolean,
        val anonymousRecheckOk: Boolean,
        val overInstallTested: Boolean,
        val reason: String,
    ) {
        val ready: Boolean get() = verdict == Verdict.READY
    }

    private fun shaLooksValid(s: String): Boolean =
        s.length == SHA256_HEX_LENGTH && s.all { it in '0'..'9' || it in 'a'..'f' }

    fun evaluate(
        assets: List<Asset> = emptyList(),
        signerDigestPublished: Boolean = false,
        anonymousRecheckOk: Boolean = false,
        overInstallTested: Boolean = false,
    ): Decision {
        val v = when {
            assets.isEmpty() && !signerDigestPublished && !anonymousRecheckOk &&
                !overInstallTested -> Verdict.NOOP
            assets.isEmpty() -> Verdict.MISSING_MANIFEST
            assets.any { !shaLooksValid(it.sha256) } -> Verdict.BLOCKED
            !signerDigestPublished -> Verdict.BLOCKED
            !anonymousRecheckOk -> Verdict.BLOCKED
            !overInstallTested -> Verdict.BLOCKED
            else -> Verdict.READY
        }
        val reason = when (v) {
            Verdict.READY -> "manifest-signer-anonymous-recheck-and-over-install-all-present"
            Verdict.MISSING_MANIFEST -> "no-sha256sums-manifest-asset"
            Verdict.BLOCKED -> "asset-or-identity-verification-incomplete"
            Verdict.NOOP -> "no-release-asset-verification-requested"
        }
        return Decision(v, assets.size, signerDigestPublished,
            anonymousRecheckOk, overInstallTested, reason)
    }

    /** Shipped state: the gate is absent, so this is NOOP, never READY. */
    fun shipped(): Decision = evaluate()

    fun readyModel(): Decision {
        val a = (0 until REFERENCE_ASSETS).map {
            Asset("asset%02d".format(it), "a".repeat(SHA256_HEX_LENGTH))
        }
        return evaluate(a, true, true, true)
    }

    fun versionMirrorStrategy(): Strategy = Strategy.UNDECIDED

    fun line(d: Decision = shipped()): String = buildString(520) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verdict\":\"").append(d.verdict.name.lowercase()).append('"')
        append(",\"assets_in_manifest\":").append(d.assetsInManifest)
        append(",\"signer_digest_published\":").append(d.signerDigestPublished)
        append(",\"anonymous_recheck_ok\":").append(d.anonymousRecheckOk)
        append(",\"over_install_tested\":").append(d.overInstallTested)
        append(",\"reason\":\"").append(d.reason).append('"')
        append(",\"version_mirror_strategy\":\"").append(
            versionMirrorStrategy().name.lowercase()).append('"')
        append(",\"sha_in_audit\":false")
        append(",\"asset_names_in_audit\":false")
        append(",\"installed_in_release_flow\":false")
        append(",\"no_updater_implemented\":true")
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(460) {
        val s = shipped(); val r = readyModel()
        append("{\"event\":\"").append(TAG).append("-audit\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"shipped_verdict\":\"").append(s.verdict.name.lowercase()).append('"')
        append(",\"ready_model_verdict\":\"").append(r.verdict.name.lowercase()).append('"')
        append(",\"reference_assets\":").append(REFERENCE_ASSETS)
        append(",\"sha256_hex_length\":").append(SHA256_HEX_LENGTH)
        append(",\"bad_sha_rejected\":").append(
            evaluate(listOf(Asset("x", "bad")), true, true, true).verdict ==
                Verdict.BLOCKED)
        append(",\"manifest_missing_rejected\":").append(
            evaluate(emptyList(), true, false, false).verdict ==
                Verdict.MISSING_MANIFEST)
        append(",\"installed_in_release_flow\":false")
        append(",\"no_updater_implemented\":true")
        append(",\"security_boundary\":false")
        append('}')
    }
}
