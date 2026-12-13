package com.openminis.app.config.contract

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The full-rewalk components must be wired into the run, not just shipped. */
class Board21FullRewalkWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }

    private val wired = listOf(
        "com.openminis.app.config.contract.ConfigContractScorecard.line()",
        "com.openminis.app.config.contract.TaskBudgetPolicy.line()",
        "com.openminis.app.config.contract.ConfigSourcePrecedenceTable.line()",
        "com.openminis.app.config.contract.ConfigEpochStore.line()",
        "com.openminis.app.config.contract.ConfigDriftVerifier.line()",
        "com.openminis.app.config.contract.SecretKeyClassifier.line()",
        "com.openminis.app.config.contract.ConfigIntegrityVerifier.line()",
        "com.openminis.app.config.contract.ConfigWriteDurabilityPolicy.line()",
        "com.openminis.app.config.contract.ConfigDocsTruth.line()",
        "com.openminis.app.config.contract.ConfigAuditBridge.line()",
        "com.openminis.app.config.contract.ConfigCapabilityProbe.line()",
    )

    private val newObjects = listOf(
        "config/contract/ConfigContractScorecard.kt",
        "config/contract/TaskBudgetPolicy.kt",
        "config/contract/ConfigSourcePrecedenceTable.kt",
        "config/contract/ConfigEpochStore.kt",
        "config/contract/ConfigDriftVerifier.kt",
        "config/contract/SecretKeyClassifier.kt",
        "config/contract/ConfigIntegrityVerifier.kt",
        "config/contract/ConfigWriteDurabilityPolicy.kt",
        "config/contract/ConfigDocsTruth.kt",
        "config/contract/ConfigAuditBridge.kt",
        "config/contract/ConfigCapabilityProbe.kt",
    )

    @Test fun `the loop emits all eleven board21 evidence lines`() {
        for (fq in wired) assertTrue("$fq not wired into ChatViewModel", vm.contains(fq))
        val anchor = vm.indexOf(
            "com.openminis.app.config.contract.ConfigurationSurfaceContract.line(")
        val before = vm.indexOf(
            "com.openminis.app.i18n.contract.I18nSurfaceContract.line(", anchor)
        assertTrue(anchor > 0)
        assertTrue(before > anchor)
        for (fq in wired) {
            val at = vm.indexOf(fq)
            assertTrue("$fq must follow the board21 surface line", at > anchor)
            assertTrue("$fq must precede the board22 i18n line", at < before)
        }
    }

    @Test fun `boards 20 to 22 evidence lines are untouched`() {
        for (fq in listOf(
            "com.openminis.app.diagnostics.contract.DiagnosticsScorecard.line()",
            "com.openminis.app.config.contract.ConfigurationSurfaceContract.line(",
            "com.openminis.app.config.contract.ConfigAuditRedactionGuard",
            "com.openminis.app.config.contract.ConfigSourcePrecedenceGuard",
            "com.openminis.app.config.contract.ConfigIntegrityGuard",
            "com.openminis.app.i18n.contract.I18nSurfaceContract.line(",
        )) assertTrue(fq, vm.contains(fq))
    }

    @Test fun `the eleven new objects are pure JVM with board21-2 version`() {
        for (rel in newObjects) {
            val s = ProductionSources.read(rel)
            assertFalse("$rel imports android", s.contains("import android."))
            assertFalse("$rel imports androidx", s.contains("import androidx."))
            assertFalse("$rel imports org.json", s.contains("import org.json"))
            assertTrue("$rel has board21-2 version",
                s.contains("POLICY_VERSION = \"board21-2\""))
        }
    }

    /**
     * Independent recheck: the research draft claimed the enum had 30
     * entries while GAPS had only 29 (missing ACCUMULATED_BOARD20_CONTRACT)
     * and counts() returned 21/2/6. A single-line regex miscounted the
     * multi-entry enum; the shipped truth is 30/30, 22/2/6, 52 gates and
     * four board21-1 versions. No shipped constant was rewritten.
     */
    @Test fun `the shipped 30 row contract is aligned and was not rewritten`() {
        val s = ProductionSources.read(
            "config/contract/ConfigurationSurfaceContract.kt")
        assertTrue(s.contains("POLICY_VERSION = \"board21-1\""))
        assertTrue(s.contains("const val PROVIDED_COUNT = 22"))
        assertTrue(s.contains("const val PARTIAL_COUNT = 2"))
        assertTrue(s.contains("const val ABSENT_COUNT = 6"))
        assertEquals(30, ConfigurationSurfaceContract.Gap.values().size)
        assertEquals(30, ConfigurationSurfaceContract.GAPS.size)
        assertEquals(52, ConfigurationSurfaceContract.requiredGates().size)
        assertEquals(Triple(22, 2, 6), ConfigurationSurfaceContract.counts())
        assertEquals(ConfigurationSurfaceContract.Gap.values().toList(),
            ConfigurationSurfaceContract.GAPS.map { it.gap })
        for (g in ConfigurationSurfaceContract.Gap.values()) {
            assertTrue("BY_GAP missing $g",
                ConfigurationSurfaceContract.BY_GAP.getValue(g).evidence.isNotEmpty())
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

    @Test fun `no receiver uploader exporter or cloud config sdk was added`() {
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

    @Test fun `no configuration content enters the security boundary`() {
        for (line in ConfigAuditBridge.shippedEvidenceLines()) {
            assertFalse(ConfigAuditBridge.hasValue(line, "trace_id"))
            assertTrue(line.contains("\"security_boundary\":false"))
            // The 1024 limit belongs to the audit-budget model, not to the
            // main-loop scorecard line; evidence lines stay bounded at 1600.
            assertTrue(line.length <= 1600)
        }
    }
}
