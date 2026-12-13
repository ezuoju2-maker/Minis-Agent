package com.openminis.app.i18n.contract

import com.openminis.app.ProductionSources
import com.openminis.app.i18n.contract.LiteralTextGuard.Kind
import com.openminis.app.i18n.contract.LiteralTextGuard.Risk as LRisk
import com.openminis.app.i18n.contract.LiteralTextGuard.Verdict as LVerdict
import com.openminis.app.i18n.contract.LocaleConfigGuard.Gap
import com.openminis.app.i18n.contract.LocaleConfigGuard.Mapping
import com.openminis.app.i18n.contract.LocaleConfigGuard.Risk as CRisk
import com.openminis.app.i18n.contract.LocaleConfigGuard.Verdict as CVerdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LiteralAndLocaleGuardTest {

    private val L = LiteralTextGuard
    private val C = LocaleConfigGuard

    // ---- literal matrix -----------------------------------------------------

    @Test fun `doc says 84 wide regex says 102`() {
        assertEquals(84, L.DOC_CLAIM)
        assertEquals(102, L.WIDE_COUNT)
    }

    @Test fun `the five way split adds up to 102`() {
        assertEquals(17, L.NUMBER_OR_SYMBOL)
        assertEquals(27, L.TEMPLATE_ONLY)
        assertEquals(2, L.BRAND_OR_CODE)
        assertEquals(43, L.OTHER_FRAGMENT)
        assertEquals(13, L.NATURAL_LANGUAGE)
        assertEquals(102, L.classifiedTotal())
        assertEquals(5, Kind.values().size)
    }

    @Test fun `only 13 are real migration candidates and 89 are preserved`() {
        assertEquals(13, L.NATURAL_LANGUAGE)
        assertEquals(89, L.PRESERVED)
        assertEquals(L.WIDE_COUNT - L.NATURAL_LANGUAGE, L.PRESERVED)
    }

    @Test fun `the resource layer is already substantial`() {
        assertEquals(128, L.STRING_RESOURCE_FILES)
        assertEquals(16, L.PLURAL_RESOURCE_FILES)
        assertEquals(498, L.PLURAL_HITS)
    }

    @Test fun `three literal verdicts and three risks`() {
        assertEquals(4, LVerdict.values().size)
        assertEquals(3, LRisk.values().size)
    }

    // ---- literal decisions --------------------------------------------------

    @Test fun `shipped literals are classified but migration is pending`() {
        val d = L.shipped()
        assertEquals(LVerdict.MIGRATION_PENDING, d.verdict)
        assertEquals(LRisk.DEGRADED, d.risk)
        assertTrue(d.shippable)
        assertEquals(102, d.wideCount)
        assertEquals(13, d.naturalLanguage)
        assertEquals(89, d.preserved)
        assertEquals(0, d.migrated)
        assertTrue(d.classificationComplete)
    }

    @Test fun `full migration would make the split exact`() {
        val d = L.withFullMigration()
        assertEquals(LVerdict.SPLIT_EXACT, d.verdict)
        assertEquals(LRisk.READY, d.risk)
        assertEquals(13, d.migrated)
    }

    @Test fun `an unclassified literal set is unknown`() {
        val d = L.unclassified()
        assertEquals(LVerdict.UNCLASSIFIED, d.verdict)
        assertEquals(LRisk.UNKNOWN, d.risk)
        assertFalse(d.classificationComplete)
    }

    @Test fun `the literal line is parseable NDJSON`() {
        val j = org.json.JSONObject(L.line(L.shipped()))
        assertEquals("literal-text", j.getString("event"))
        assertEquals("board22-1", j.getString("policy_version"))
        assertEquals("migration_pending", j.getString("verdict"))
        assertEquals("degraded", j.getString("risk"))
        assertEquals(84, j.getInt("doc_claim"))
        assertEquals(102, j.getInt("wide_count"))
        assertEquals(13, j.getInt("natural_language"))
        assertEquals(89, j.getInt("preserved"))
        assertEquals(0, j.getInt("migrated"))
        assertTrue(j.getBoolean("classification_complete"))
        assertTrue(j.getBoolean("shippable"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the literal audit pins the split`() {
        val j = org.json.JSONObject(L.audit())
        assertEquals(84, j.getInt("doc_claim"))
        assertEquals(102, j.getInt("wide_count"))
        assertEquals(102, j.getInt("classified_total"))
        assertEquals(17, j.getInt("number_or_symbol"))
        assertEquals(27, j.getInt("template_only"))
        assertEquals(2, j.getInt("brand_or_code"))
        assertEquals(43, j.getInt("other_fragment"))
        assertEquals(13, j.getInt("natural_language"))
        assertEquals(89, j.getInt("preserved"))
        assertEquals(128, j.getInt("string_resource_files"))
        assertEquals(16, j.getInt("plural_resource_files"))
        assertEquals(498, j.getInt("plural_hits"))
        assertEquals("board22-1", j.getString("policy_version"))
    }

    @Test fun `no literal line carries a literal`() {
        for (s in listOf(L.line(L.shipped()), L.audit())) {
            assertFalse(s.contains("Tailscale"))
            assertFalse(s.contains("Text("))
            assertFalse(s.contains("\n"))
        }
    }

    // ---- locale matrix ------------------------------------------------------

    @Test fun `twenty three tags twenty two dirs one default`() {
        assertEquals(23, C.LOCALE_TAGS)
        assertEquals(22, C.LANGUAGE_DIRS)
        assertEquals(1, C.DEFAULT_LOCALE_IN_BASE)
        assertEquals(C.LANGUAGE_DIRS + C.DEFAULT_LOCALE_IN_BASE, C.LOCALE_TAGS)
    }

    @Test fun `three special mappings`() {
        assertEquals(3, C.SPECIAL_MAPPINGS)
        assertEquals(3, Mapping.values().size)
        assertEquals(3, C.mappings().size)
        for (m in listOf(Mapping.INDONESIAN, Mapping.TRADITIONAL_CHINESE,
            Mapping.BRAZILIAN_PORTUGUESE)) {
            assertTrue(C.mappings().contains(m))
        }
        assertEquals("id", Mapping.INDONESIAN.tag)
        assertEquals("in", Mapping.INDONESIAN.dir)
        assertEquals("zh-Hant", Mapping.TRADITIONAL_CHINESE.tag)
        assertEquals("zh-rTW", Mapping.TRADITIONAL_CHINESE.dir)
        assertEquals("pt-BR", Mapping.BRAZILIAN_PORTUGUESE.tag)
        assertEquals("pt-rBR", Mapping.BRAZILIAN_PORTUGUESE.dir)
    }

    @Test fun `ten missing official capabilities`() {
        assertEquals(10, C.MISSING_OFFICIAL_CAPABILITIES)
        assertEquals(10, Gap.values().size)
        assertEquals(10, C.gaps().size)
    }

    @Test fun `config constants`() {
        assertEquals(25, C.LOCALE_CONFIG_LINES)
        assertEquals(8, C.RTL_LANGUAGE_TAGS)
        assertEquals(1, C.FORCE_LTR_SITES)
        assertEquals(4, CVerdict.values().size)
        assertEquals(4, CRisk.values().size)
    }

    // ---- locale decisions ---------------------------------------------------

    @Test fun `shipped locale config is aligned but degraded`() {
        val d = C.shipped()
        assertEquals(CVerdict.BACKPORT_MISSING, d.verdict)
        assertEquals(CRisk.DEGRADED, d.risk)
        assertTrue(d.shippable)
        assertEquals(23, d.tags)
        assertEquals(22, d.dirs)
        assertEquals(3, d.specialMappings)
        assertEquals(10, d.missingCapabilities)
        assertTrue(d.rtlForcedLtr)
    }

    @Test fun `a lost values directory is blocked`() {
        val d = C.tagsDrifted()
        assertEquals(CVerdict.TAGS_DRIFTED, d.verdict)
        assertEquals(CRisk.BLOCKED, d.risk)
        assertFalse(d.shippable)
    }

    @Test fun `honouring rtl would make the config ready`() {
        val d = C.withRtl()
        assertEquals(CVerdict.CONFIG_ALIGNED, d.verdict)
        assertEquals(CRisk.READY, d.risk)
        assertFalse(d.rtlForcedLtr)
    }

    @Test fun `the locale line is parseable NDJSON`() {
        val j = org.json.JSONObject(C.line(C.shipped()))
        assertEquals("locale-config", j.getString("event"))
        assertEquals("board22-1", j.getString("policy_version"))
        assertEquals("backport_missing", j.getString("verdict"))
        assertEquals("degraded", j.getString("risk"))
        assertEquals(23, j.getInt("locale_tags"))
        assertEquals(22, j.getInt("language_dirs"))
        assertEquals(3, j.getInt("special_mappings"))
        assertEquals(10, j.getInt("missing_capabilities"))
        assertTrue(j.getBoolean("rtl_forced_ltr"))
        assertTrue(j.getBoolean("shippable"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the locale audit pins the matrix`() {
        val j = org.json.JSONObject(C.audit())
        assertEquals(23, j.getInt("locale_tags"))
        assertEquals(22, j.getInt("language_dirs"))
        assertEquals(1, j.getInt("default_locale_in_base"))
        assertEquals(3, j.getInt("special_mappings"))
        assertEquals(25, j.getInt("locale_config_lines"))
        assertEquals(8, j.getInt("rtl_language_tags"))
        assertEquals(10, j.getInt("missing_capabilities"))
        assertEquals(1, j.getInt("force_ltr_sites"))
        assertEquals("board22-1", j.getString("policy_version"))
    }

    // ---- source contracts ---------------------------------------------------

    @Test fun `the manifest declares localeConfig and supportsRtl`() {
        val f = listOf(File("app/src/main/AndroidManifest.xml"),
            File("../app/src/main/AndroidManifest.xml")).firstOrNull { it.isFile } ?: return
        val s = f.readText()
        assertTrue(s.contains("android:localeConfig=\"@xml/locales_config\""))
        assertTrue(s.contains("android:supportsRtl=\"true\""))
    }

    @Test fun `the locale config lists all 23 tags`() {
        val f = listOf(File("app/src/main/res/xml/locales_config.xml"),
            File("../app/src/main/res/xml/locales_config.xml")).firstOrNull { it.isFile } ?: return
        val s = f.readText()
        assertEquals(23, Regex("""<locale android:name=""").findAll(s).count())
        for (t in listOf("en", "id", "zh-Hant", "pt-BR", "fa")) {
            assertTrue(s.contains("android:name=\"$t\""))
        }
    }

    @Test fun `the official backport is genuinely absent from build config`() {
        val f = listOf(File("app/build.gradle.kts"),
            File("../app/build.gradle.kts")).firstOrNull { it.isFile } ?: return
        val s = f.readText()
        assertFalse(s.contains("resConfigs"))
        assertFalse(s.contains("generateLocaleConfig"))
        assertFalse(s.contains("unqualifiedResLocale"))
    }

    @Test fun `forceLtr is still present in LocaleWrap`() {
        val s = ProductionSources.read("i18n/LocaleWrap.kt")
        assertTrue(s.contains("private fun forceLtr("))
        assertTrue(s.contains("setLayoutDirection(Locale.ENGLISH)"))
    }

    @Test fun `stringResource is still widely used`() {
        val root = listOf(File("app/src/main/java"), File("../app/src/main/java"))
            .firstOrNull { it.isDirectory } ?: return
        val n = root.walkTopDown().filter { it.isFile && it.extension == "kt" }
            .count { "stringResource(" in it.readText() }
        assertTrue("stringResource files = $n", n >= 100)
    }

    @Test fun `no hardcoded literal was rewritten by board 22`() {
        val root = listOf(File("app/src/main/java"), File("../app/src/main/java"))
            .firstOrNull { it.isDirectory } ?: return
        val n = root.walkTopDown().filter { it.isFile && it.extension == "kt" }
            .sumOf { it.readText().split("Text(\"").size - 1 }
        // Six of the original 84 Text("...") sites were migrated to
        // stringResource; wrap-up B then removed the dead Composable
        // ThinkingRulesSection.kt, which held one more Text("...") site.
        // Pin the current count so no literal is silently rewritten.
        assertEquals(77, n)
    }
}
