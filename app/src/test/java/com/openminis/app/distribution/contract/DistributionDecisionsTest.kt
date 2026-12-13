package com.openminis.app.distribution.contract

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DistributionDecisionsTest {

    private val S = DistributionResidueScan
    private val K = DistributionAuditCalibration
    private val C = ResidueReferenceCounter
    private val M = InstallSurfaceMutationHarness
    private val A = ReleaseAssetChecklist
    private val V = VersionIdentitySourceOfTruth

    @Test fun `ten keyword families are data`() {
        assertEquals(10, S.KEYWORD_FAMILIES)
        assertEquals(10, S.KEYWORDS.size)
        assertEquals(10, DistributionResidueScan.Family.values().size)
        assertTrue(S.KEYWORDS.values.all { it.isNotEmpty() })
    }

    @Test fun `an empty scan is a noop with an empty removal list`() {
        val r = S.scan(emptyMap())
        assertEquals(DistributionResidueScan.Verdict.NOOP, r.verdict)
        assertEquals(0, r.blockingHits)
        assertEquals(0, r.files)
        assertTrue(r.hits.isEmpty())
        assertTrue(r.removalListEmpty)
    }

    @Test fun `injecting an updater class into main source regresses`() {
        val r = S.scan(mapOf("app/src/main/java/X.kt" to "class UpdateChecker {}"))
        assertEquals(DistributionResidueScan.Verdict.REGRESSED, r.verdict)
        assertEquals(1, r.blockingHits)
        assertFalse(r.removalListEmpty)
        assertTrue(r.hits.any { it.family == DistributionResidueScan.Family.UPDATER_CLASS &&
            it.quadrant == DistributionResidueScan.Quadrant.LIVE_UNREFERENCED })
    }

    @Test fun `a documentation hit is history not a blocker`() {
        val r = S.scan(mapOf("docs/history.md" to "检查更新 已删除 上架"))
        assertEquals(0, r.blockingHits)
        assertTrue(r.documentedHistory > 0)
        assertTrue(r.hits.none { it.blocking })
    }

    @Test fun `a test denylist hit is preserved not deleted`() {
        val r = S.scan(mapOf(
            "app/src/test/java/com/openminis/app/distribution/DistributionSurfaceTest.kt"
                to "UpdateChecker RELEASE_REPO"))
        assertEquals(0, r.blockingHits)
        assertTrue(r.hits.any {
            it.quadrant == DistributionResidueScan.Quadrant.TEST_DENYLIST })
    }

    @Test fun `a board18 whitelist hit is never blocked`() {
        val r = S.scan(mapOf(
            "app/src/main/res/xml/data_extraction_rules.xml"
                to "board18-1 UpdateChecker"))
        assertEquals(0, r.blockingHits)
        assertTrue(r.whitelistedHits > 0)
    }

    @Test fun `contract evidence hits are preserved`() {
        val r = S.scan(mapOf(
            "app/src/main/java/com/openminis/app/distribution/contract/X.kt"
                to "no in-app updater AppUpdateManager"))
        assertEquals(0, r.blockingHits)
        assertTrue(r.hits.any {
            it.quadrant == DistributionResidueScan.Quadrant.CONTRACT_EVIDENCE })
    }

    @Test fun `version identity is in use never a residue`() {
        val r = S.scan(mapOf("app/build.gradle.kts" to "versionCode = 254\nversionName = \"2.2.23\""))
        assertEquals(0, r.blockingHits)
        assertEquals(DistributionResidueScan.Verdict.CLEAN_WITH_PRESERVED, r.verdict)
        assertTrue(r.hits.any {
            it.quadrant == DistributionResidueScan.Quadrant.IN_USE_IDENTITY })
    }

    @Test fun `the thousand case injection replay is clean`() {
        val r = S.injectionReplay()
        assertEquals(1000, r.cases)
        assertEquals(334, r.regressions)
        assertEquals(0, r.whiteMissed)
        assertEquals(0, r.liveMissed)
        assertTrue(r.clean)
    }

    @Test fun `the scan line and audit are bounded NDJSON`() {
        val j = JSONObject(S.line())
        assertEquals("distribution-residue-scan", j.getString("event"))
        assertEquals("board19-2", j.getString("policy_version"))
        assertEquals(10, j.getInt("keyword_families"))
        assertEquals(0, j.getInt("blocking_hits"))
        assertEquals(0, j.getInt("removal_list_size"))
        assertFalse(j.getBoolean("path_in_audit"))
        assertTrue(j.getBoolean("no_updater_implemented"))
        assertFalse(j.getBoolean("security_boundary"))
        val a = JSONObject(S.audit())
        assertEquals("distribution-residue-scan-audit", a.getString("event"))
        assertEquals(1000, a.getInt("injection_cases"))
        assertEquals(334, a.getInt("regression_injections"))
        assertEquals(0, a.getInt("whitelist_false_positives"))
        assertEquals(0, a.getInt("live_missed"))
        assertTrue(a.getBoolean("clean"))
        assertEquals(0, a.getInt("removal_list_size"))
        assertFalse(a.getBoolean("security_boundary"))
        assertTrue(a.toString().length <= 460)
    }

    @Test fun `seven drift rows split into six snapshot and one semantic`() {
        assertEquals(7, K.ROWS.size)
        assertEquals(7, K.ROWS.map { it.item }.toSet().size)
        assertEquals(6 to 1, K.kinds())
        assertTrue(K.ROWS.any {
            it.item == DistributionAuditCalibration.Item.CHANGELOG_VERSION_CONSISTENCY &&
                it.kind == DistributionAuditCalibration.Kind.SEMANTIC_DRIFT })
    }

    @Test fun `the shipped 28 row contract is self consistent`() {
        assertTrue(K.contractSelfConsistent())
        assertEquals("board19-1", DistributionSurfaceContract.POLICY_VERSION)
        assertEquals(28, DistributionSurfaceContract.Gap.values().size)
        assertEquals(28, DistributionSurfaceContract.GAPS.size)
        assertEquals(50, DistributionSurfaceContract.requiredGates().size)
        assertEquals(Triple(20, 2, 6), DistributionSurfaceContract.counts())
    }

    @Test fun `the drift numbers are reproducible`() {
        assertEquals(4, K.VERSION_CODE_DELTA)
        assertEquals(250, K.VERSION_CODE_DECLARED)
        assertEquals(254, K.VERSION_CODE_MEASURED)
        assertEquals(64, K.SURFACE_TEST_LINES_DECLARED)
        assertEquals(143, K.SURFACE_TEST_LINES_MEASURED)
        assertEquals(459, K.CHANGELOG_LINES_DECLARED)
        assertEquals(811, K.CHANGELOG_LINES_MEASURED)
        assertEquals(42, K.DISTRIBUTION_DOC_LINES_DECLARED)
        assertEquals(114, K.DISTRIBUTION_DOC_LINES_MEASURED)
        assertEquals(91, K.ROADMAP_DOC_LINES_DECLARED)
        assertEquals(60, K.ROADMAP_DOC_LINES_MEASURED)
    }

    @Test fun `the fifty gates are derived from thirty four plus two eights`() {
        assertEquals(34, K.derivedGateCount(0))
        assertEquals(42, K.derivedGateCount(1))
        assertEquals(50, K.derivedGateCount(2))
        assertEquals(50, K.derivedGateCount())
        assertEquals(50, K.derivedGateCount(9))
    }

    @Test fun `the identity mirror and snapshot guards both stay false`() {
        assertFalse(K.releaseIdentityMirrorMatchesGradle())
        assertFalse(K.snapshotConstantsCurrent())
        assertEquals(250, ReleaseIdentityGuard.VERSION_CODE)
        assertEquals("2.2.19-security-2026-12-07", ReleaseIdentityGuard.VERSION_NAME)
    }

    @Test fun `the calibration line keeps the shipped version`() {
        val j = JSONObject(K.line())
        assertEquals("distribution-audit-calibration", j.getString("event"))
        assertEquals("board19-1", j.getString("shipped_policy"))
        assertEquals(7, j.getInt("drift_rows"))
        assertEquals(6, j.getInt("snapshot_drifts"))
        assertEquals(1, j.getInt("semantic_drifts"))
        assertEquals(4, j.getInt("version_code_delta"))
        assertEquals(28, j.getInt("gaps_rows"))
        assertEquals(50, j.getInt("required_gates"))
        assertEquals(50, j.getInt("derived_gates"))
        assertTrue(j.getBoolean("contract_self_consistent"))
        assertFalse(j.getBoolean("identity_mirror_matches_gradle"))
        assertFalse(j.getBoolean("snapshot_constants_current"))
        assertFalse(j.getBoolean("shipped_contract_rewritten"))
        assertFalse(j.getBoolean("shipped_version_rewritten"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `seven dead keys are already absent`() {
        assertEquals(7, C.DEAD_KEY_COUNT)
        val d = C.shippedDecisions()
        assertEquals(9, d.size)
        assertTrue(d.subList(0, 7).all {
            it.disposition == ResidueReferenceCounter.Disposition.ALREADY_ABSENT })
        assertEquals(0, d.count { it.deletable })
    }

    @Test fun `about version format needs review and filepreview must be kept`() {
        val d = C.shippedDecisions()
        assertEquals(ResidueReferenceCounter.Disposition.REVIEW, d[7].disposition)
        assertEquals(ResidueReferenceCounter.Disposition.KEEP, d[8].disposition)
        assertEquals(1, d[8].counts.rStringRefs)
        assertEquals(23, d[8].counts.declarations)
    }

    @Test fun `reference counting dispositions are conservative`() {
        assertEquals(ResidueReferenceCounter.Disposition.KEEP,
            C.decide("x", ResidueReferenceCounter.Counts(rStringRefs = 1)).disposition)
        assertEquals(ResidueReferenceCounter.Disposition.REVIEW,
            C.decide("x", ResidueReferenceCounter.Counts(configReadableMappings = 1)).disposition)
        assertEquals(ResidueReferenceCounter.Disposition.REVIEW,
            C.decide("x", ResidueReferenceCounter.Counts(declarations = 1)).disposition)
        assertEquals(ResidueReferenceCounter.Disposition.ALREADY_ABSENT,
            C.decide("x", ResidueReferenceCounter.Counts()).disposition)
    }

    @Test fun `the counter invariants and line are clean`() {
        assertTrue(C.invariants().isEmpty())
        val j = JSONObject(C.line())
        assertEquals("residue-reference-counter", j.getString("event"))
        assertEquals(9, j.getInt("checked_keys"))
        assertEquals(7, j.getInt("already_absent"))
        assertEquals(1, j.getInt("review"))
        assertEquals(1, j.getInt("keep"))
        assertEquals(0, j.getInt("delete_candidates"))
        assertEquals(31, j.getInt("resource_xml_files"))
        assertEquals(0, j.getInt("invariant_violations"))
        assertFalse(j.getBoolean("key_in_audit"))
        assertTrue(j.getBoolean("no_deletion_performed"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the mutation harness covers both directions`() {
        val r = M.run()
        assertEquals(1000, r.cases)
        assertEquals(334, r.forbiddenInjected)
        assertEquals(333, r.legitimateRemoved)
        assertEquals(333, r.whitelistInjected)
        assertEquals(0, r.missed)
        assertEquals(0, r.falseRed)
        assertTrue(r.clean)
    }

    @Test fun `all six forbidden surfaces turn the harness red`() {
        val base = M.LEGITIMATE.joinToString(" ")
        for (f in M.FORBIDDEN) {
            assertEquals(InstallSurfaceMutationHarness.Outcome.RED,
                M.evaluate("$base $f"))
        }
    }

    @Test fun `removing a legitimate surface also turns red`() {
        for (l in M.LEGITIMATE) {
            assertEquals(InstallSurfaceMutationHarness.Outcome.RED,
                M.evaluate(M.LEGITIMATE.joinToString(" ").replace(l, "")))
        }
        assertEquals(InstallSurfaceMutationHarness.Outcome.GREEN,
            M.evaluate(M.LEGITIMATE.joinToString(" ") + " github no-updater"))
    }

    @Test fun `the mutation line is parseable NDJSON`() {
        val j = JSONObject(M.line())
        assertEquals("install-surface-mutation-harness", j.getString("event"))
        assertEquals(6, j.getInt("forbidden_surfaces"))
        assertEquals(2, j.getInt("legitimate_surfaces"))
        assertEquals(1000, j.getInt("cases"))
        assertEquals(0, j.getInt("missed"))
        assertEquals(0, j.getInt("false_red"))
        assertTrue(j.getBoolean("clean"))
        assertFalse(j.getBoolean("path_in_audit"))
        assertTrue(j.getBoolean("no_updater_implemented"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the shipped release checklist is noop not ready`() {
        val d = A.shipped()
        assertEquals(ReleaseAssetChecklist.Verdict.NOOP, d.verdict)
        assertFalse(d.ready)
        assertEquals(0, d.assetsInManifest)
        assertEquals("no-release-asset-verification-requested", d.reason)
        assertEquals(ReleaseAssetChecklist.Strategy.UNDECIDED, A.versionMirrorStrategy())
    }

    @Test fun `a missing manifest or a bad sha blocks`() {
        assertEquals(ReleaseAssetChecklist.Verdict.MISSING_MANIFEST,
            A.evaluate(emptyList(), true, false, false).verdict)
        assertEquals(ReleaseAssetChecklist.Verdict.BLOCKED,
            A.evaluate(listOf(ReleaseAssetChecklist.Asset("x", "bad")),
                true, true, true).verdict)
        val four = (0 until 4).map {
            ReleaseAssetChecklist.Asset("a", "a".repeat(64))
        }
        assertEquals(ReleaseAssetChecklist.Verdict.BLOCKED,
            A.evaluate(four, false, true, true).verdict)
        assertEquals(ReleaseAssetChecklist.Verdict.BLOCKED,
            A.evaluate(four, true, true, false).verdict)
        assertEquals(ReleaseAssetChecklist.Verdict.READY,
            A.evaluate(four, true, true, true).verdict)
        assertEquals(ReleaseAssetChecklist.Verdict.BLOCKED,
            A.evaluate((0 until 4).map { ReleaseAssetChecklist.Asset("a", "a".repeat(64)) },
                true, false, true).verdict)
    }

    @Test fun `the ready model is only a decision not an installation`() {
        val d = A.readyModel()
        assertEquals(ReleaseAssetChecklist.Verdict.READY, d.verdict)
        assertEquals(4, d.assetsInManifest)
        assertTrue(d.ready)
        assertFalse(JSONObject(A.line()).getBoolean("installed_in_release_flow"))
    }

    @Test fun `the release checklist line and audit are parseable`() {
        val j = JSONObject(A.line())
        assertEquals("release-asset-checklist", j.getString("event"))
        assertEquals("noop", j.getString("verdict"))
        assertEquals("undecided", j.getString("version_mirror_strategy"))
        assertFalse(j.getBoolean("sha_in_audit"))
        assertFalse(j.getBoolean("asset_names_in_audit"))
        assertFalse(j.getBoolean("installed_in_release_flow"))
        assertTrue(j.getBoolean("no_updater_implemented"))
        assertFalse(j.getBoolean("security_boundary"))
        val a = JSONObject(A.audit())
        assertEquals("noop", a.getString("shipped_verdict"))
        assertEquals("ready", a.getString("ready_model_verdict"))
        assertEquals(4, a.getInt("reference_assets"))
        assertEquals(64, a.getInt("sha256_hex_length"))
        assertTrue(a.getBoolean("bad_sha_rejected"))
        assertTrue(a.getBoolean("manifest_missing_rejected"))
        assertFalse(a.getBoolean("installed_in_release_flow"))
        assertFalse(a.getBoolean("security_boundary"))
    }

    @Test fun `the version mirror reports a four code drift and chooses nothing`() {
        val d = V.shipped()
        assertEquals(VersionIdentitySourceOfTruth.Verdict.MIRROR_DRIFT, d.verdict)
        assertEquals(250, d.guardCode)
        assertEquals(254, d.gradleCode)
        assertEquals(4, d.delta)
        assertFalse(d.nameMatches)
        assertEquals(VersionIdentitySourceOfTruth.Strategy.UNDECIDED,
            d.chosenStrategy)
        assertEquals(4, V.DELTA)
    }

    @Test fun `the two strategies are pure projections`() {
        assertEquals(254, V.wouldEmit(
            VersionIdentitySourceOfTruth.Strategy.INJECT_FROM_BUILDCONFIG))
        assertEquals(250, V.wouldEmit(
            VersionIdentitySourceOfTruth.Strategy.RENAME_TO_AT_BOARD19))
        assertEquals(VersionIdentitySourceOfTruth.Verdict.MIRROR_MATCH,
            V.compare(254, "2.2.23").verdict)
    }

    @Test fun `the version identity line is parseable NDJSON`() {
        val j = JSONObject(V.line())
        assertEquals("version-identity-source-of-truth", j.getString("event"))
        assertEquals("mirror_drift", j.getString("verdict"))
        assertEquals(4, j.getInt("delta"))
        assertEquals("undecided", j.getString("chosen_strategy"))
        assertEquals("final-delivery-step", j.getString("strategy_owner"))
        assertFalse(j.getBoolean("shipped_guard_rewritten"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }
}
