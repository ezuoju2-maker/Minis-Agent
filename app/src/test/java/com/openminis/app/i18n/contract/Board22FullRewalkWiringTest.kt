package com.openminis.app.i18n.contract

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The full-rewalk components must be wired into the run, not just shipped. */
class Board22FullRewalkWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }

    private val wired = listOf(
        "com.openminis.app.i18n.contract.I18nContractScorecard.line()",
        "com.openminis.app.i18n.contract.I18nTruthSnapshot.line()",
        "com.openminis.app.i18n.contract.I18nResourceTruth.line()",
        "com.openminis.app.i18n.contract.FormatStringGuard.line()",
        "com.openminis.app.i18n.contract.BidiTextPolicy.line()",
        "com.openminis.app.i18n.contract.LocaleSwitchConsistencyModel.line()",
        "com.openminis.app.i18n.contract.PseudoLocaleExpander.line()",
        "com.openminis.app.i18n.contract.I18nDocsTruth.line()",
        "com.openminis.app.i18n.contract.I18nCoverageGate.line()",
        "com.openminis.app.i18n.contract.I18nAuditBridge.line()",
        "com.openminis.app.i18n.contract.I18nCapabilityProbe.line()",
    )

    private val newObjects = listOf(
        "i18n/contract/I18nContractScorecard.kt",
        "i18n/contract/I18nTruthSnapshot.kt",
        "i18n/contract/I18nResourceTruth.kt",
        "i18n/contract/FormatStringGuard.kt",
        "i18n/contract/BidiTextPolicy.kt",
        "i18n/contract/LocaleSwitchConsistencyModel.kt",
        "i18n/contract/PseudoLocaleExpander.kt",
        "i18n/contract/I18nDocsTruth.kt",
        "i18n/contract/I18nCoverageGate.kt",
        "i18n/contract/I18nAuditBridge.kt",
        "i18n/contract/I18nCapabilityProbe.kt",
    )

    @Test fun `the loop emits all eleven board22 evidence lines`() {
        for (fq in wired) assertTrue("$fq not wired into ChatViewModel", vm.contains(fq))
        val anchor = vm.indexOf(
            "com.openminis.app.i18n.contract.I18nSurfaceContract.line(")
        val before = vm.indexOf("// Board 23:", anchor)
        val upstream = vm.indexOf(
            "com.openminis.app.config.contract.ConfigAuditBridge.line()")
        assertTrue(anchor > 0)
        assertTrue(before > anchor)
        assertTrue(upstream > 0 && upstream < anchor)
        for (fq in wired) {
            val at = vm.indexOf(fq)
            assertTrue("$fq must follow the board22 surface line", at > anchor)
            assertTrue("$fq must precede the board23 comment", at < before)
        }
    }

    @Test fun `boards 21 to 23 evidence lines are untouched`() {
        for (fq in listOf(
            "com.openminis.app.config.contract.ConfigCapabilityProbe.line()",
            "com.openminis.app.i18n.contract.I18nSurfaceContract.line(",
            "com.openminis.app.i18n.contract.ResourceCoverageGuard",
            "com.openminis.app.i18n.contract.LiteralTextGuard",
            "com.openminis.app.i18n.contract.LocaleConfigGuard",
        )) assertTrue(fq, vm.contains(fq))
        assertTrue(vm.contains("// Board 23:"))
    }

    @Test fun `the eleven new objects are pure JVM with board22-2 version`() {
        for (rel in newObjects) {
            val s = ProductionSources.read(rel)
            assertFalse("$rel imports android", s.contains("import android."))
            assertFalse("$rel imports androidx", s.contains("import androidx."))
            assertFalse("$rel imports org.json", s.contains("import org.json"))
            assertTrue("$rel has board22-2 version",
                s.contains("POLICY_VERSION = \"board22-2\""))
        }
    }

    /**
     * Independent recheck with three split methods: the step-one research
     * draft's "31/31 aligned" result holds, so no board-21 style "missing
     * GAPS row" correction is needed. The real step-two correction was the
     * weight sum (98 -> 100) and the mixed normalisation denominator; see
     * I18nContractScorecard and the acceptance document.
     */
    @Test fun `the shipped 31 row contract is aligned and was not rewritten`() {
        val s = ProductionSources.read("i18n/contract/I18nSurfaceContract.kt")
        assertTrue(s.contains("POLICY_VERSION = \"board22-1\""))
        assertTrue(s.contains("const val PROVIDED_COUNT = 23"))
        assertTrue(s.contains("const val PARTIAL_COUNT = 2"))
        assertTrue(s.contains("const val ABSENT_COUNT = 6"))
        assertEquals(31, I18nSurfaceContract.Gap.values().size)
        assertEquals(31, I18nSurfaceContract.GAPS.size)
        assertEquals(53, I18nSurfaceContract.requiredGates().size)
        assertEquals(Triple(23, 2, 6), I18nSurfaceContract.counts())
        assertEquals(I18nSurfaceContract.Gap.values().toList(),
            I18nSurfaceContract.GAPS.map { it.gap })
        for (g in I18nSurfaceContract.Gap.values()) {
            assertTrue("BY_GAP missing $g",
                I18nSurfaceContract.BY_GAP.getValue(g).evidence.isNotEmpty())
        }
    }

    @Test fun `the CI verifier now gates both scopes and has a mutation selftest`() {
        val f = listOf(File("scripts/verify_i18n_coverage.py"),
            File("../scripts/verify_i18n_coverage.py")).firstOrNull { it.isFile } ?: return
        val s = f.readText()
        for (marker in listOf("--strict", "KNOWN_ORPHAN_REFERENCED = 0",
            "ET.parse", "board22-1", "all_tags_baseline", "single_tags_baseline",
            "plurals_base", "dirs_without_tag", "shard_usage_dirs",
            "def errors_for", "--mutation", "SELFTEST", "mutation_selftest")) {
            assertTrue("verifier missing $marker", s.contains(marker))
        }
    }

    @Test fun `no forbidden updater identifier enters the main sources`() {
        val banned = listOf("Update" + "Checker", "RELEASE" + "_REPO",
            "updates." + "channel", "PackageInstaller." + "Session")
        for (rel in newObjects) {
            val s = ProductionSources.read(rel)
            for (b in banned) assertFalse("$rel contains $b", s.contains(b))
        }
    }

    @Test fun `no receiver uploader exporter or cloud translation sdk was added`() {
        for (rel in newObjects) {
            val s = ProductionSources.read(rel)
            assertFalse("$rel must not import androidx.work",
                s.contains("import androidx.work"))
            assertFalse("$rel must not declare an exporter",
                s.contains("exporter_present\":true"))
            assertFalse("$rel must not declare an OTLP receiver",
                s.contains("otlp_receiver_present\":true"))
        }
        assertFalse("no PackageInstaller call site should appear in the loop",
            vm.contains("PackageInstaller("))
    }

    @Test fun `no translated text or key enters the security boundary`() {
        for (line in I18nAuditBridge.shippedEvidenceLines()) {
            assertFalse(I18nAuditBridge.hasValue(line, "trace_id"))
            assertTrue(line.contains("\"security_boundary\":false"))
            assertTrue(line.length <= 1600)
        }
    }
}
