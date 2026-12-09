package com.openminis.app.distribution.contract

import com.openminis.app.ProductionSources
import com.openminis.app.distribution.contract.DistributionResiduePolicy.PreservedClass
import com.openminis.app.distribution.contract.DistributionResiduePolicy.ResidueClass
import com.openminis.app.distribution.contract.DistributionResiduePolicy.Risk
import com.openminis.app.distribution.contract.DistributionResiduePolicy.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DistributionResiduePolicyTest {

    private val P = DistributionResiduePolicy

    // ---- residue arithmetic -------------------------------------------------

    @Test fun `six cleaned and four preserved classes`() {
        assertEquals(6, P.CLEANED_CLASSES)
        assertEquals(4, P.PRESERVED_CLASSES)
        assertEquals(6, ResidueClass.values().size)
        assertEquals(4, PreservedClass.values().size)
        assertEquals(6, P.cleaned().size)
        assertEquals(4, P.preserved().size)
    }

    @Test fun `twenty three strings locales and eight config readable locales`() {
        assertEquals(23, P.STRINGS_LOCALES)
        assertEquals(8, P.CONFIG_READABLE_LOCALES)
        assertEquals(31, P.TOUCHED_XML_FILES)
    }

    @Test fun `dead resource arithmetic is three by twenty three plus four by eight`() {
        assertEquals(3, P.DEAD_UPDATE_ERROR_KEYS)
        assertEquals(4, P.DEAD_CONFIG_LABEL_KEYS)
        assertEquals(3 * 23 + 4 * 8, P.REMOVED_RESOURCE_LINES)
        assertEquals(101, P.REMOVED_RESOURCE_LINES)
        assertEquals(23 + 8, P.TOUCHED_XML_FILES)
    }

    @Test fun `one build config field and three rewritten text sites`() {
        assertEquals(1, P.REMOVED_BUILD_CONFIG_FIELDS)
        assertEquals(3, P.REWRITTEN_TEXT_SITES)
    }

    @Test fun `four verdicts and four risks`() {
        assertEquals(4, Verdict.values().size)
        assertEquals(4, Risk.values().size)
    }

    // ---- decisions ----------------------------------------------------------

    @Test fun `the shipped state is clean with four preserved classes`() {
        val d = P.shipped()
        assertEquals(Verdict.CLEAN_WITH_PRESERVED, d.verdict)
        assertEquals(Risk.DEGRADED, d.risk)
        assertTrue(d.shippable)
        assertFalse(d.regressionDetected)
        assertEquals(6, d.cleanedClasses)
        assertEquals(4, d.preservedClasses)
        assertEquals(101, d.removedResourceLines)
        assertEquals(31, d.touchedXmlFiles)
        assertEquals(1, d.removedBuildConfigFields)
        assertEquals(3, d.rewrittenTextSites)
        assertEquals("six-residue-classes-removed-four-classes-intentionally-preserved",
            d.reason)
    }

    @Test fun `a regression is blocked and not shippable`() {
        val d = P.regressed()
        assertEquals(Verdict.REGRESSED, d.verdict)
        assertEquals(Risk.BLOCKED, d.risk)
        assertFalse(d.shippable)
        assertTrue(d.regressionDetected)
        assertEquals("forbidden-updater-or-installer-identifier-returned", d.reason)
    }

    @Test fun `evaluate true is the same as regressed`() {
        assertEquals(P.regressed().verdict, P.evaluate(true).verdict)
        assertEquals(P.shipped().verdict, P.evaluate(false).verdict)
    }

    @Test fun `every decision keeps the same cleanup counts`() {
        for (d in listOf(P.shipped(), P.regressed())) {
            assertEquals(6, d.cleanedClasses)
            assertEquals(4, d.preservedClasses)
            assertEquals(101, d.removedResourceLines)
            assertEquals(31, d.touchedXmlFiles)
        }
    }

    // ---- audit lines --------------------------------------------------------

    @Test fun `the verdict line is parseable NDJSON`() {
        val j = org.json.JSONObject(P.line(P.shipped()))
        assertEquals("distribution-residue", j.getString("event"))
        assertEquals("board19-1", j.getString("policy_version"))
        assertEquals("clean_with_preserved", j.getString("verdict"))
        assertEquals("degraded", j.getString("risk"))
        assertEquals(6, j.getInt("cleaned_classes"))
        assertEquals(4, j.getInt("preserved_classes"))
        assertEquals(101, j.getInt("removed_resource_lines"))
        assertEquals(31, j.getInt("touched_xml_files"))
        assertEquals(1, j.getInt("removed_build_config_fields"))
        assertEquals(3, j.getInt("rewritten_text_sites"))
        assertFalse(j.getBoolean("regression_detected"))
        assertTrue(j.getBoolean("shippable"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the regressed line is blocked`() {
        val j = org.json.JSONObject(P.line(P.regressed()))
        assertEquals("regressed", j.getString("verdict"))
        assertEquals("blocked", j.getString("risk"))
        assertTrue(j.getBoolean("regression_detected"))
        assertFalse(j.getBoolean("shippable"))
    }

    @Test fun `the verdict line carries no credential or url`() {
        val s = P.line(P.shipped())
        assertFalse(s.contains("MINIS_STORE_PASSWORD"))
        assertFalse(s.contains("https://"))
        assertFalse(s.contains("keystore"))
        assertFalse(s.contains("\n"))
    }

    @Test fun `audit reports the full residue matrix`() {
        val j = org.json.JSONObject(P.audit())
        assertEquals(6, j.getInt("cleaned_classes"))
        assertEquals(4, j.getInt("preserved_classes"))
        assertEquals(4, j.getInt("verdicts"))
        assertEquals(4, j.getInt("risks"))
        assertEquals(23, j.getInt("strings_locales"))
        assertEquals(8, j.getInt("config_readable_locales"))
        assertEquals(3, j.getInt("dead_update_error_keys"))
        assertEquals(4, j.getInt("dead_config_label_keys"))
        assertEquals(101, j.getInt("removed_resource_lines"))
        assertEquals(31, j.getInt("touched_xml_files"))
        assertEquals("board19-1", j.getString("policy_version"))
    }

    // ---- pure JVM / source boundary -----------------------------------------

    @Test fun `the policy stays pure JVM`() {
        val s = ProductionSources.read(
            "distribution/contract/DistributionResiduePolicy.kt")
        assertFalse(s.contains("import android."))
        assertFalse(s.contains("import androidx."))
        assertFalse(s.contains("import org.json"))
        assertTrue(s.contains("fun evaluate("))
        assertTrue(s.contains("fun shipped("))
        assertTrue(s.contains("fun regressed("))
        assertTrue(s.contains("security_boundary"))
    }

    @Test fun `the main sources never spell out a forbidden updater identifier`() {
        // The existing DistributionSurfaceTest walks all main .kt as raw text.
        // Our four new objects must not reintroduce any of those identifiers.
        val files = listOf(
            "distribution/contract/DistributionResiduePolicy.kt",
            "distribution/contract/ReleaseIdentityGuard.kt",
            "distribution/contract/InstallSurfaceGuard.kt",
            "distribution/contract/DistributionSurfaceContract.kt",
        )
        val forbidden = listOf("Update" + "Checker", "Update" + "Policy",
            "Update" + "StateStore", "Update" + "AutoChecker",
            "Pending" + "UpdateStore", "RELEASE" + "_REPO",
            "updates." + "channel", "updates." + "autoCheck",
            "PackageInstaller." + "Session", "ACTION_" + "INSTALL_PACKAGE",
            "ACTION_MANAGE_UNKNOWN_APP_SOURCES", "canRequestPackageInstalls")
        for (f in files) {
            val s = ProductionSources.read(f)
            for (x in forbidden) {
                assertFalse("$f must not contain $x", s.contains(x))
            }
        }
    }

    @Test fun `the object uses board19-1`() {
        assertEquals("board19-1", P.POLICY_VERSION)
        assertTrue(ProductionSources.read(
            "distribution/contract/DistributionResiduePolicy.kt")
            .contains("board19-1"))
    }
}
