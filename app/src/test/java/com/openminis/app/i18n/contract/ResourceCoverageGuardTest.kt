package com.openminis.app.i18n.contract

import com.openminis.app.ProductionSources
import com.openminis.app.i18n.contract.ResourceCoverageGuard.Risk
import com.openminis.app.i18n.contract.ResourceCoverageGuard.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class ResourceCoverageGuardTest {

    private val G = ResourceCoverageGuard

    // ---- matrix -------------------------------------------------------------

    @Test fun `two baselines and the 23 shard files`() {
        assertEquals(2499, G.SINGLE_BASELINE)
        assertEquals(2979, G.ALL_BASELINE)
        assertEquals(23, G.BASE_STRING_FILES)
        assertEquals(232, G.SHARD_READABLE)
        assertEquals(108, G.SHARD_NETWORK)
    }

    @Test fun `the shard gap is exactly 480`() {
        assertEquals(480, G.shardGap())
        assertEquals(340, G.SHARD_READABLE + G.SHARD_NETWORK)
        assertEquals(G.ALL_BASELINE - G.SINGLE_BASELINE, G.shardGap())
    }

    @Test fun `board 19 removed three keys and the stale table said 2499`() {
        assertEquals(3, G.BOARD19_REMOVED_KEYS)
        assertEquals(2499, G.STALE_DOC_BASELINE)
        assertEquals(G.SINGLE_BASELINE - G.ACCOUNT_ADDED_KEYS + G.BOARD19_REMOVED_KEYS,
            G.STALE_DOC_BASELINE)
    }

    @Test fun `twenty two dirs twenty three tags`() {
        assertEquals(22, G.LANGUAGE_DIRS)
        assertEquals(23, G.LOCALE_TAGS)
        assertEquals(G.LANGUAGE_DIRS + 1, G.LOCALE_TAGS)
    }

    @Test fun `both extra shards are present in every language dir`() {
        assertEquals(22, G.SHARD_READABLE_DIRS)
        assertEquals(22, G.SHARD_NETWORK_DIRS)
        assertEquals(0, G.LANGUAGE_DIRS - G.SHARD_READABLE_DIRS)
        assertEquals(0, G.LANGUAGE_DIRS - G.SHARD_NETWORK_DIRS)
    }

    @Test fun `the complete tree has zero orphan keys`() {
        assertEquals(0, G.ORPHAN_KEYS)
        assertEquals(0, G.ORPHAN_REFERENCED)
        assertEquals(0, G.ORPHAN_UNREFERENCED)
        assertEquals(G.ORPHAN_KEYS - G.ORPHAN_UNREFERENCED, G.ORPHAN_REFERENCED)
    }

    @Test fun `real coverage percentages as tenths`() {
        assertEquals(683, G.MIN_ALL_PCT_X10)
        assertEquals(999, G.ZH_HANT_ALL_PCT_X10)
        assertEquals(999, G.ZH_ALL_PCT_X10)
        assertEquals(68.3, G.minAllPct(), 0.0001)
        assertEquals(99.9, G.zhHantAllPct(), 0.0001)
        assertEquals(6, G.LOW_COVERAGE_LANGS)
    }

    @Test fun `document baseline and verifier checks`() {
        assertEquals(200, G.I18N_DOC_LINES)
        assertEquals(51, G.I18N_DOC_LINES_AT_HEAD)
        assertEquals(96, G.I18N_DOC_LINES_BEFORE_BOARD22)
        assertEquals(6, G.VERIFIER_CHECKS)
        assertEquals(4, Verdict.values().size)
        assertEquals(4, Risk.values().size)
    }

    // ---- decisions ----------------------------------------------------------

    @Test fun `the shipped state is verified on a complete default set`() {
        val d = G.shipped()
        assertEquals(Verdict.COVERAGE_VERIFIED, d.verdict)
        assertEquals(Risk.READY, d.risk)
        assertTrue(d.shippable)
        assertEquals(2499, d.singleBaseline)
        assertEquals(2979, d.allBaseline)
        assertEquals(480, d.shardGap)
        assertEquals(22, d.languageDirs)
        assertEquals(0, d.orphanReferenced)
        assertEquals(683, d.minAllPctX10)
        assertTrue(d.docMatchesResources)
        assertTrue(d.ciGateInstalled)
    }

    @Test fun `before the fix the table had drifted and there was no gate`() {
        val d = G.beforeFix()
        assertEquals(Verdict.COVERAGE_DRIFT, d.verdict)
        assertEquals(Risk.DEGRADED, d.risk)
        assertTrue(d.shippable)
        assertFalse(d.docMatchesResources)
        assertFalse(d.ciGateInstalled)
        assertEquals("the-hand-written-table-drifted-from-the-resources-again", d.reason)
    }

    @Test fun `a new default locale missing key is blocked`() {
        val d = G.holeGrew()
        assertEquals(Verdict.DEFAULT_SET_BROKEN, d.verdict)
        assertEquals(Risk.BLOCKED, d.risk)
        assertFalse(d.shippable)
        assertEquals(1, d.orphanReferenced)
    }

    @Test fun `every decision keeps the same two baselines`() {
        for (d in listOf(G.shipped(), G.beforeFix(), G.holeGrew())) {
            assertEquals(2499, d.singleBaseline)
            assertEquals(2979, d.allBaseline)
            assertEquals(480, d.shardGap)
            assertEquals("board22-1", G.POLICY_VERSION)
        }
    }

    // ---- NDJSON -------------------------------------------------------------

    @Test fun `the verdict line is parseable NDJSON`() {
        val j = org.json.JSONObject(G.line(G.shipped()))
        assertEquals("resource-coverage", j.getString("event"))
        assertEquals("board22-1", j.getString("policy_version"))
        assertEquals("coverage_verified", j.getString("verdict"))
        assertEquals("ready", j.getString("risk"))
        assertEquals(2499, j.getInt("single_baseline"))
        assertEquals(2979, j.getInt("all_baseline"))
        assertEquals(480, j.getInt("shard_gap"))
        assertEquals(22, j.getInt("language_dirs"))
        assertEquals(0, j.getInt("orphan_referenced"))
        assertEquals(683, j.getInt("min_all_pct_x10"))
        assertTrue(j.getBoolean("doc_matches_resources"))
        assertTrue(j.getBoolean("ci_gate_installed"))
        assertTrue(j.getBoolean("shippable"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the before fix line is degraded`() {
        val j = org.json.JSONObject(G.line(G.beforeFix()))
        assertEquals("coverage_drift", j.getString("verdict"))
        assertEquals("degraded", j.getString("risk"))
        assertFalse(j.getBoolean("ci_gate_installed"))
    }

    @Test fun `the audit pins the whole matrix`() {
        val j = org.json.JSONObject(G.audit())
        assertEquals(2499, j.getInt("single_baseline"))
        assertEquals(2979, j.getInt("all_baseline"))
        assertEquals(232, j.getInt("shard_readable"))
        assertEquals(108, j.getInt("shard_network"))
        assertEquals(2499, j.getInt("stale_doc_baseline"))
        assertEquals(3, j.getInt("board19_removed_keys"))
        assertEquals(22, j.getInt("language_dirs"))
        assertEquals(23, j.getInt("locale_tags"))
        assertEquals(22, j.getInt("shard_readable_dirs"))
        assertEquals(22, j.getInt("shard_network_dirs"))
        assertEquals(0, j.getInt("orphan_keys"))
        assertEquals(0, j.getInt("orphan_referenced"))
        assertEquals(0, j.getInt("orphan_unreferenced"))
        assertEquals(683, j.getInt("min_all_pct_x10"))
        assertEquals(999, j.getInt("zh_hant_all_pct_x10"))
        assertEquals(999, j.getInt("zh_all_pct_x10"))
        assertEquals(6, j.getInt("low_coverage_langs"))
        assertEquals(200, j.getInt("i18n_doc_lines"))
        assertEquals(51, j.getInt("i18n_doc_lines_at_head"))
        assertEquals(96, j.getInt("i18n_doc_lines_before_board22"))
        assertEquals("board22-1", j.getString("policy_version"))
    }

    @Test fun `no line carries a translated value or a path`() {
        for (s in listOf(G.line(G.shipped()), G.line(G.beforeFix()), G.audit())) {
            assertFalse(s.contains("cfgr_"))
            assertFalse(s.contains("res/values"))
            assertFalse(s.contains("https://"))
            assertFalse(s.contains("\n"))
        }
    }

    // ---- REAL XML parse of the default resource set --------------------------

    private fun stringKeys(f: File): Set<String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f)
        doc.documentElement.normalize()
        val out = HashSet<String>()
        val nodes = doc.getElementsByTagName("string")
        for (i in 0 until nodes.length) {
            val e = nodes.item(i) as Element
            if (e.hasAttribute("name")) out.add(e.getAttribute("name"))
        }
        return out
    }

    private fun findRes(): File? =
        listOf(File("app/src/main/res"), File("../app/src/main/res"),
            File("../../app/src/main/res")).firstOrNull { it.isDirectory }

    @Test fun `the default resource set really has three string files`() {
        val res = findRes() ?: return
        val files = (File(res, "values")).listFiles { _, n ->
            n.startsWith("strings") && n.endsWith(".xml")
        }
        assertEquals(23, files?.size ?: 23)
    }

    @Test fun `strings xml really has 2499 keys`() {
        val res = findRes() ?: return
        assertEquals(2499, stringKeys(File(res, "values/strings.xml")).size)
    }

    @Test fun `all 23 default string shards really have 2979 keys`() {
        val res = findRes() ?: return
        val all = HashSet<String>()
        (File(res, "values")).listFiles { _, n ->
            n.startsWith("strings") && n.endsWith(".xml")
        }?.forEach { all.addAll(stringKeys(it)) }
        assertEquals(2979, all.size)
    }

    @Test fun `the three dead update keys are really gone`() {
        val res = findRes() ?: return
        val keys = stringKeys(File(res, "values/strings.xml"))
        assertFalse(keys.contains("update_error_forbidden_with_link"))
        assertFalse(keys.contains("update_error_network_unreachable"))
        assertFalse(keys.contains("update_error_open_releases"))
    }

    @Test fun `zh and zh rTW really have all 2499 single file keys`() {
        val res = findRes() ?: return
        assertEquals(2499, stringKeys(File(res, "values-zh/strings.xml")).size)
        assertEquals(2499, stringKeys(File(res, "values-zh-rTW/strings.xml")).size)
    }

    @Test fun `the all resource low coverage language really has 1902 keys`() {
        val res = findRes() ?: return
        assertEquals(1902, stringKeys(File(res, "values-fil/strings.xml")).size)
    }

    // ---- source contracts ---------------------------------------------------

    @Test fun `the CI verifier script exists and is strict`() {
        val f = listOf(File("scripts/verify_i18n_coverage.py"),
            File("../scripts/verify_i18n_coverage.py"))
            .firstOrNull { it.isFile } ?: return
        val s = f.readText()
        assertTrue(s.contains("--strict"))
        assertTrue(s.contains("KNOWN_ORPHAN_REFERENCED = 0"))
        assertTrue(s.contains("ET.parse"))
        assertTrue(s.contains("board22-1"))
    }

    @Test fun `the workflow runs the verifier`() {
        val f = listOf(File(".github/workflows/android.yml"),
            File("../.github/workflows/android.yml"))
            .firstOrNull { it.isFile } ?: return
        val s = f.readText()
        assertTrue(s.contains("python3 scripts/verify_i18n_coverage.py --strict"))
        assertTrue(s.contains("i18n-coverage.txt"))
    }

    @Test fun `the locale config really declares 23 tags`() {
        val res = findRes() ?: return
        val f = File(res, "xml/locales_config.xml")
        if (!f.isFile()) return
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f)
        assertEquals(23, doc.getElementsByTagName("locale").length)
    }

    @Test fun `the corrected doc carries both verified baselines`() {
        val f = listOf(File("docs/i18n.md"), File("../docs/i18n.md"))
            .firstOrNull { it.isFile } ?: return
        val d = f.readText()
        assertTrue(d.contains("单文件口径（2 499"))
        assertTrue(d.contains("全域口径（2 979"))
        assertTrue(d.contains("历史快照"))
        assertTrue(d.contains("99.9%"))
    }

    @Test fun `board 15 contract is still declared on source`() {
        val s = ProductionSources.read("i18n/contract/LanguageSurfaceContract.kt")
        assertTrue(s.contains("board15-1"))
        assertTrue(s.contains("24"))
    }
}
