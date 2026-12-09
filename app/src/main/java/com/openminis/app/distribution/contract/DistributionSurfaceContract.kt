package com.openminis.app.distribution.contract

/**
 * Machine-readable capability contract for UPDATE AND DISTRIBUTION
 * (user-sequence board 19 / board19-1, "cleanup only").
 *
 * Boards 08..18 declared 17 / 18 / 19 / 20 / 21 / 22 / 23 / 24 / 25 / 26 /
 * 27 capabilities (9..19 PROVIDED, 2 PARTIAL, 6 ABSENT). Board 19 declares
 * **28 (20/2/6)** — one more PROVIDED row. `requiredGates()` grows from 49
 * to **50**.
 *
 * SCOPE LINE: board 18 owns the portable `.minisbak` package, the platform
 * Auto Backup / D2D extraction rules, restore consistency and the format /
 * schema / credential boundary. Board 19 owns the *shape of a release*:
 * which APK exists, how it is signed, how it is versioned, how the user
 * obtains it, and — this round's whole point — the dead residue left behind
 * when the in-app updater was deleted. Board 19 touches `app/build.gradle.kts`,
 * `CHANGELOG.md`, 31 `strings*.xml` files under `res/values`-qualified dirs, `docs/distribution.md`,
 * the existing `DistributionSurfaceTest.kt` and `ChatViewModel.kt`. It does
 * NOT add an updater, a store channel, an install permission, a signing
 * scheme or any new distribution feature.
 *
 * Numbering note: like boards 14..18, `docs/` has no `board 19` label (0
 * hits), so this board adds no new collision. The historical ones remain and
 * are NOT renamed: `docs/roadmap.md` + `docs/sandbox-execution.md` use
 * `board 13` for sandbox runtime audit, `docs/mcp.md` + `docs/security.md`
 * use `board 12` for MCP isolation, `docs/security.md` has four `(board 04)`
 * sections, `docs/i18n.md` uses board 15, `docs/agent-loop.md` uses board 16,
 * `docs/permissions.md` uses `board17-1`, `docs/architecture.md` has the
 * board 13 / board 14 / board 18 sections, and the remote `main` commit message itself
 * says `(board 13)`.
 *
 * The 2 PARTIAL rows are exactly the two directions board 19 improves:
 *  - **Residue-guard coverage** gains a real behaviour change: the existing
 *    `DistributionSurfaceTest.kt` is extended with four assertions (the
 *    orphan BuildConfig field, the 101 dead resource lines, the rewritten
 *    CHANGELOG entry and the intentionally preserved classes). Still absent:
 *    a CI step that scans zero-reference resources, and a locale regression
 *    test that re-adds one translation without re-adding the others.
 *  - **Release-asset verification** keeps its real controls (16 KB ELF gate
 *    on the actual APK, rolling `latest-build` prerelease, fail-closed
 *    release signing) but has no SHA256SUMS asset manifest, no anonymous
 *    download re-check, no published signer digest, no key-rotation lineage
 *    and no real-device over-install / downgrade test.
 *
 * The 6 ABSENT rows are repo-wide zero hits verified against HEAD (kt / xml
 * / gradle / md / yml, comments and string literals excluded).
 *
 * Every line carries `security_boundary: false`. Pure JVM: no Android, no
 * Compose, no org.json, no network.
 */
object DistributionSurfaceContract {

    const val TAG = "update-distribution-surface"
    const val POLICY_VERSION = "board19-1"
    const val DISTRIBUTION_DOC_LINES_AT_HEAD = 42
    const val ROADMAP_DOC_LINES_AT_HEAD = 91
    const val CHANGELOG_LINES_AT_HEAD = 459
    const val SURFACE_TEST_LINES_AT_HEAD = 64
    const val RESOURCE_XML_FILES_TOUCHED = 31
    const val DEAD_RESOURCE_LINES_REMOVED = 101
    const val PROVIDED_COUNT = 20
    const val PARTIAL_COUNT = 2
    const val ABSENT_COUNT = 6

    enum class Status { PROVIDED, PARTIAL, ABSENT }

    enum class Gap {
        SINGLE_GITHUB_FLAVOUR, FAIL_CLOSED_RELEASE_SIGNING,
        PUBLIC_DEV_KEY_ISOLATION, MONOTONIC_VERSION_CODE, TARGET_SDK_36,
        MIN_SDK_26, SIXTEEN_KB_ELF_GATE, ROLLING_PRERELEASE_LINK,
        NO_STORE_LISTING_DECISION, NO_IN_APP_UPDATER_DECISION,
        INSTALL_SURFACE_GUARD_TEST, DISTRIBUTION_DOC_TRUTHFUL,
        ROADMAP_EXPLICITLY_NOT_PLANNED, CHANGELOG_VERSION_CONSISTENCY,
        NO_INSTALL_PERMISSION, NO_PACKAGE_INSTALLER_SESSION,
        APK_FILE_PREVIEW_IS_NOT_INSTALL, PACKAGE_SOURCE_READ_ONLY,
        RESIDUE_CLEANUP_COMPLETE, ACCUMULATED_BOARD18_CONTRACT,
        RESIDUE_GUARD_COVERAGE, RELEASE_ASSET_VERIFICATION,
        SHA256SUMS_ASSET_MANIFEST, SIGNER_CERT_DIGEST_PUBLICATION,
        SIGNING_KEY_ROTATION_LINEAGE, REAL_DEVICE_OVERINSTALL_TEST,
        DEAD_RESOURCE_CI_GATE, RELEASE_CHECKLIST_AUTOMATION,
    }

    data class GapFact(
        val gap: Gap,
        val status: Status,
        val evidence: String,
        val residual: String = "",
        val mitigation: String = "",
    )

    val GAPS: List<GapFact> = listOf(
        GapFact(Gap.SINGLE_GITHUB_FLAVOUR, Status.PROVIDED,
            "app/build.gradle.kts: flavorDimensions += \"distribution\" and exactly one productFlavor create(\"github\") { dimension = \"distribution\"; isDefault = true }. Root build.gradle.kts declares no second flavour; DistributionSurfaceTest asserts create(\"store\") is absent and create(\"github\") is present"),
        GapFact(Gap.FAIL_CLOSED_RELEASE_SIGNING, Status.PROVIDED,
            "app/build.gradle.kts: gradle.taskGraph.whenReady throws GradleException when any assemble*Release task is requested without MINIS_STORE_FILE. The checked-in app/signing/minis-signing.b64 is decoded into build/signing/minis-signing.jks and used only by debug / perf [citation:10][citation:20]"),
        GapFact(Gap.PUBLIC_DEV_KEY_ISOLATION, Status.PROVIDED,
            "docs/distribution.md states the dev key is public, so a dev build can never upgrade an official install and vice versa; Android reports INSTALL_FAILED_UPDATE_INCOMPATIBLE. Signature v2 covers the whole APK blob, v3 adds key rotation, v4 is incremental; Android 11+ requires v2+ for a targetSdk-30 app [citation:2][citation:12][citation:19][citation:22]"),
        GapFact(Gap.MONOTONIC_VERSION_CODE, Status.PROVIDED,
            "versionCode = 250 with versionName = \"2.2.19-security-2026-12-07\"; CHANGELOG.md records 227..250 monotonically. Android blocks a lower code with INSTALL_FAILED_VERSION_DOWNGRADE and Play caps the value at 2100000000 [citation:3][citation:13][citation:23]"),
        GapFact(Gap.TARGET_SDK_36, Status.PROVIDED,
            "compileSdk = 36, targetSdk = 36. From 2026-08-31 Google Play requires new apps and updates to target Android 16 (API 36), and existing apps to target at least API 35 to stay available on newer devices [citation:5][citation:15][citation:25]"),
        GapFact(Gap.MIN_SDK_26, Status.PROVIDED,
            "minSdk = 26 keeps Android 8 installable; API 26 is also the boundary where the unknown-sources install permission became per-app [citation:1][citation:8][citation:21]"),
        GapFact(Gap.SIXTEEN_KB_ELF_GATE, Status.PROVIDED,
            ".github/workflows/android.yml runs scripts/verify_16kb_elf.py against the actual APK (not CMake flags), checking every 64-bit .so PT_LOAD segment, including the rclone AAR, onnxruntime and webrtc; the report is uploaded as an artifact [citation:24]"),
        GapFact(Gap.ROLLING_PRERELEASE_LINK, Status.PROVIDED,
            ".github/workflows/android.yml publishes a `latest-build` prerelease on every push to main with --clobber, because CI artifacts need a signed-in session to download while a release asset gives a plain https link [citation:4]"),
        GapFact(Gap.NO_STORE_LISTING_DECISION, Status.PROVIDED,
            "docs/distribution.md: \"There is no app-store listing and no in-app updater\". docs/roadmap.md lists a store listing under \"Explicitly not planned\". This is a decision, not a missing feature"),
        GapFact(Gap.NO_IN_APP_UPDATER_DECISION, Status.PROVIDED,
            "docs/roadmap.md: \"An in-app updater or an app-store listing: a new version is an APK the user installs.\" DistributionSurfaceTest walks every main .kt file as raw text and asserts the deleted checker / policy / state-store / auto-checker / pending-store classes, the release-repo constant and the two update preference keys never return"),
        GapFact(Gap.INSTALL_SURFACE_GUARD_TEST, Status.PROVIDED,
            "app/src/test/java/com/openminis/app/distribution/DistributionSurfaceTest.kt (64 lines at HEAD) asserts the install permission is absent from the manifest, the session API / install action / unknown-source settings action / runtime capability probe / install-shaped MIME combination are absent from main sources, no second flavour exists, and docs/distribution.md describes the build that exists"),
        GapFact(Gap.DISTRIBUTION_DOC_TRUTHFUL, Status.PROVIDED,
            "docs/distribution.md (42 lines at HEAD) documents assembleGithubDebug / assembleGithubRelease, the four injected signing variables, the public dev key, the INSTALL_FAILED_UPDATE_INCOMPATIBLE consequence and a 4-step release checklist"),
        GapFact(Gap.ROADMAP_EXPLICITLY_NOT_PLANNED, Status.PROVIDED,
            "docs/roadmap.md (91 lines at HEAD) has an \"Explicitly not planned\" section that names cloud execution, a second agent framework layer and the updater/store listing, so the absence is a recorded product decision rather than drift"),
        GapFact(Gap.CHANGELOG_VERSION_CONSISTENCY, Status.PROVIDED,
            "CHANGELOG.md (459 lines at HEAD) top entry is 2.2.19-security-2026-12-07 (versionCode 250), matching versionName / versionCode in app/build.gradle.kts and the newest remote tag v2.2.19-security-2026-12-07"),
        GapFact(Gap.NO_INSTALL_PERMISSION, Status.PROVIDED,
            "AndroidManifest.xml declares no install permission. Google Play restricts that permission to apps whose core function is sending/receiving packages and letting the user start an install; a non-compliant declaration can get an app removed [citation:1][citation:21]"),
        GapFact(Gap.NO_PACKAGE_INSTALLER_SESSION, Status.PROVIDED,
            "0 hits across main .kt for the session API, the install action, the unknown-source settings action and the runtime capability probe; DownloadManager and the APK download-complete broadcast are also 0 hits [citation:7][citation:8][citation:18]"),
        GapFact(Gap.APK_FILE_PREVIEW_IS_NOT_INSTALL, Status.PROVIDED,
            "ui/sandbox/FilePreviewScreen.kt opens an APK with an external viewer using the APK MIME and the filepreview_apk_install label (1 real R.string reference in 23 locales). It does not start an install session, and the surface test only forbids the install-shaped MIME + Intent.FLAG combination"),
        GapFact(Gap.PACKAGE_SOURCE_READ_ONLY, Status.PROVIDED,
            "accessibility/RestrictedSettingsManager.kt reads two package-source constants to decide whether to explain Android's \"restricted settings\" screen to a sideloaded build; it never creates a session. RestrictedSettingsManagerTest pins it [citation:1][citation:21]"),
        GapFact(Gap.RESIDUE_CLEANUP_COMPLETE, Status.PROVIDED,
            "board 19 removes the orphan update-channel BuildConfig field (1 hit, 0 readers), rewrites the stale CHANGELOG 2.2.19 \"update\" entry that advertised a deleted feature, deletes 3 update_error_* resources in 23 locales and 4 config-readability labels in 8 locales (101 dead lines / 31 XML files, all 0 R.string references), and rewrites the \"update checks\" phrase in the base + zh network route copy"),
        GapFact(Gap.ACCUMULATED_BOARD18_CONTRACT, Status.PROVIDED,
            "backup/contract/BackupSurfaceContract.kt still declares 27 capabilities (19 PROVIDED / 2 PARTIAL / 6 ABSENT) with 49 requiredGates(); boards 08-17 contracts keep their 17..26 counts and policy_version strings; ChatViewModel still emits all eleven accumulated contract lines"),

        GapFact(Gap.RESIDUE_GUARD_COVERAGE, Status.PARTIAL,
            "board 19 REALLY extends the existing DistributionSurfaceTest with four assertions: the orphan BuildConfig field is gone, the 5 dead resource keys are gone from every locale, the CHANGELOG no longer advertises the deleted feature, and the 4 intentionally preserved classes are still present. Board 19 also adds three new pure-JVM guard objects and three test files",
            residual = "there is no CI step that mechanically scans zero-reference resources, no locale regression test that re-adds one translation without the others, and no automated check that a future CHANGELOG entry does not re-describe a removed feature",
            mitigation = "DistributionResiduePolicy.shipped() returns CLEAN_WITH_PRESERVED with 6 cleaned / 4 preserved classes, 101 removed lines and 31 touched files; regressed() models a forbidden identifier returning to main sources"),
        GapFact(Gap.RELEASE_ASSET_VERIFICATION, Status.PARTIAL,
            "the repo has real controls: fail-closed release signing, a 16 KB ELF gate on the actual APK, a rolling prerelease link, a 4-step release checklist in docs/distribution.md, unit tests + strict source audit + eval scorecard in CI",
            residual = "no SHA256SUMS / checksum asset manifest, no anonymous re-download verification of published assets, no published signer certificate digest, no v3 key-rotation lineage, no real-device over-install / downgrade / signature-mismatch test, and the checklist is prose rather than a scripted gate [citation:4][citation:10][citation:14][citation:20]",
            mitigation = "ReleaseIdentityGuard.shipped() returns RELEASE_READY and installable_over_current=true; mismatch() / downgrade() / devBuild() model the three refusal paths; InstallSurfaceGuard.shipped() returns SIDELOAD_ONLY"),

        GapFact(Gap.SHA256SUMS_ASSET_MANIFEST, Status.ABSENT,
            "0 hits for SHA256SUMS / checksum asset manifests in .github/workflows and docs/distribution.md; the release checklist says \"paste the SHA-256 into the release notes\" but no machine-readable manifest is produced",
            residual = "a published APK can be replaced without a reproducible per-asset integrity record; mature GitHub-release flows verify the checksum table itself first, then every asset, then re-download anonymously after publication [citation:4][citation:14]",
            mitigation = "recorded as an ABSENT row; ReleaseIdentityGuard.audit() pins the 16 KB / version / target-SDK constants so at least the identity boundary is machine-readable"),
        GapFact(Gap.SIGNER_CERT_DIGEST_PUBLICATION, Status.ABSENT,
            "0 hits for GET_SIGNING_CERTIFICATES / signingInfo / signer digest in main sources, even though CHANGELOG 2.2.19 claimed a signature certificate was compared before install",
            residual = "users sideloading from a mirror cannot compare the signing certificate against a published digest; the platform already exposes the signing certificate history on API 28+ [citation:9][citation:12][citation:19]",
            mitigation = "board 19 rewrites that stale CHANGELOG line instead of implementing the feature; the discrepancy is documented as an exception rather than silently left in the release notes"),
        GapFact(Gap.SIGNING_KEY_ROTATION_LINEAGE, Status.ABSENT,
            "0 hits for a v3 rotation proof / lineage block; docs/distribution.md says a key rotation needs a separate transition build signed with the old key",
            residual = "v3 (API 28) added SDK-range + rotation-proof lineage and v3.1 (API 33) narrowed rotation to Android 13+, but this app has no rotation plan beyond a prose note [citation:2][citation:12][citation:22]",
            mitigation = "ReleaseIdentityGuard.schemes() enumerates v1..v4 and audit() pins their minimum API levels; no rotation is attempted"),
        GapFact(Gap.REAL_DEVICE_OVERINSTALL_TEST, Status.ABSENT,
            "0 hits for an over-install / downgrade / signature-mismatch instrumented test; CI runs assembleDebug, unit tests, evals and a static audit, but no install-on-top-of-previous-build scenario",
            residual = "the three ways an update can fail on a real device (lower versionCode, different signing key, target-SDK behaviour change) are only modelled in a pure-JVM object, not observed [citation:3][citation:13][citation:23][citation:25]",
            mitigation = "ReleaseIdentityGuard.canInstallOver() encodes the two hard platform gates; devBuild() / mismatch() / downgrade() make the three refusal paths assertable in JVM tests"),
        GapFact(Gap.DEAD_RESOURCE_CI_GATE, Status.ABSENT,
            "0 hits for a CI step that scans res/values* for string resources with zero R.string references; board 19 deletes 101 such lines by hand",
            residual = "the next deleted feature can leave the same dead copy behind with no gate failing; lint's UnusedResources is not wired into .github/workflows/android.yml",
            mitigation = "the extended DistributionSurfaceTest asserts the five specific dead keys are absent from every locale, which is a targeted regression net rather than a general scanner"),
        GapFact(Gap.RELEASE_CHECKLIST_AUTOMATION, Status.ABSENT,
            "docs/distribution.md has a 4-step prose release checklist; 0 hits for a script or CI job that enforces versionCode bump, CHANGELOG entry, signing variables and 16 KB alignment together",
            residual = "a forgotten version bump or CHANGELOG line is only caught by review; a scripted checklist catches it before upload, which is the cheapest rejection to avoid [citation:10][citation:20]",
            mitigation = "DistributionSurfaceContract.requiredGates() names 50 derived controls so the boundaries are at least machine-readable, but no gate is executed at release time"),
    )

    val BY_GAP: Map<Gap, GapFact> = GAPS.associateBy { it.gap }

    fun status(g: Gap): Status = BY_GAP.getValue(g).status

    fun absent(): List<Gap> = GAPS.filter { it.status == Status.ABSENT }.map { it.gap }

    fun counts(): Triple<Int, Int, Int> = Triple(
        GAPS.count { it.status == Status.PROVIDED },
        GAPS.count { it.status == Status.PARTIAL },
        GAPS.count { it.status == Status.ABSENT },
    )

    /** Compensating controls derived from what is NOT fully provided. */
    fun requiredGates(): List<String> {
        val gates = LinkedHashSet<String>()
        gates += listOf(
            "single_github_flavour", "fail_closed_release_signing",
            "public_dev_key_isolation", "monotonic_version_code",
            "target_sdk_36", "min_sdk_26", "sixteen_kb_elf_gate",
            "rolling_prerelease_link", "no_store_listing_decision",
            "no_in_app_updater_decision", "install_surface_guard_test",
            "distribution_doc_truthful", "roadmap_explicitly_not_planned",
            "changelog_version_consistency", "no_install_permission",
            "no_installer_session_api", "apk_preview_not_install",
            "package_source_read_only", "residue_cleanup_complete",
        )
        if (status(Gap.RESIDUE_GUARD_COVERAGE) != Status.PROVIDED) {
            gates += listOf(
                "dead_resource_scan", "build_config_channel_removed",
                "changelog_stale_entry_rewritten",
                "three_update_error_keys_removed",
                "two_config_labels_removed", "network_route_copy_rewritten",
                "surface_test_extended", "four_preserved_classes_documented",
            )
        }
        if (status(Gap.RELEASE_ASSET_VERIFICATION) != Status.PROVIDED) {
            gates += listOf(
                "sixteen_kb_gate_on_real_apk", "latest_build_prerelease_link",
                "release_signing_fail_closed", "changelog_entry_per_release",
                "signing_doc_published", "unit_tests_in_ci",
                "strict_source_audit_in_ci", "eval_scorecard_in_ci",
            )
        }
        gates += listOf(
            "sha256sums_asset_manifest_gap", "anonymous_download_recheck_gap",
            "signer_cert_digest_gap", "signing_key_rotation_lineage_gap",
            "v3_lineage_gap", "real_device_overinstall_gap",
            "downgrade_install_test_gap", "signature_mismatch_test_gap",
            "dead_resource_ci_gap", "release_checklist_automation_gap",
            "r8_full_mode_gap", "baseline_profile_gap",
            "apk_size_budget_gap", "staged_rollout_gap",
            "rollback_plan_gap",
        )
        return gates.toList()
    }

    /** One bounded NDJSON line per request. No label, key, URL or credential. */
    fun line(modelId: String = ""): String = buildString(900) {
        val (provided, partial, absent) = counts()
        val gates = requiredGates()
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        if (modelId.isNotEmpty()) {
            append(",\"model\":\"").append(esc(modelId.take(96))).append('"')
        }
        append(",\"distribution_doc_lines\":").append(DISTRIBUTION_DOC_LINES_AT_HEAD)
        append(",\"roadmap_doc_lines\":").append(ROADMAP_DOC_LINES_AT_HEAD)
        append(",\"changelog_lines\":").append(CHANGELOG_LINES_AT_HEAD)
        append(",\"surface_test_lines\":").append(SURFACE_TEST_LINES_AT_HEAD)
        append(",\"resource_xml_files_touched\":").append(RESOURCE_XML_FILES_TOUCHED)
        append(",\"dead_resource_lines_removed\":").append(DEAD_RESOURCE_LINES_REMOVED)
        append(",\"capabilities\":").append(GAPS.size)
        append(",\"provided\":").append(provided)
        append(",\"partial\":").append(partial)
        append(",\"absent\":").append(absent)
        append(",\"absent_names\":\"")
            .append(esc(absent().joinToString(",") { it.name.lowercase() })).append('"')
        append(",\"required_gates\":").append(gates.size)
        append(",\"gates\":\"").append(esc(gates.joinToString(","))).append('"')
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
