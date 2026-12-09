package com.openminis.app.backup.contract

import com.openminis.app.ProductionSources
import com.openminis.app.backup.contract.BackupExtractionPolicy.Channel
import com.openminis.app.backup.contract.BackupExtractionPolicy.Domain
import com.openminis.app.backup.contract.BackupExtractionPolicy.ExclusionClass
import com.openminis.app.backup.contract.BackupExtractionPolicy.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BackupExtractionPolicyTest {

    private val P = BackupExtractionPolicy

    // ---- platform constants -------------------------------------------------

    @Test fun `the two rule-format API boundaries are 23 and 31`() {
        assertEquals(23, P.API_FULL_BACKUP_CONTENT)
        assertEquals(31, P.API_DATA_EXTRACTION_RULES)
    }

    @Test fun `the three size constants are 25 MB 2 MB and 2 GB`() {
        assertEquals(25, P.AUTO_BACKUP_QUOTA_MB)
        assertEquals(2, P.TEST_CLOUD_BACKUP_LIMIT_MB)
        assertEquals(2, P.TEST_D2D_LIMIT_GB)
    }

    @Test fun `eighteen sharedpref and three database excludes`() {
        assertEquals(18, P.EXCLUDED_SHAREDPREFS.size)
        assertEquals(3, P.DATABASE_EXCLUDES.size)
        assertEquals(18, P.EXCLUDED_SHAREDPREF_COUNT)
        assertEquals(3, P.DATABASE_EXCLUDE_COUNT)
        assertTrue(P.DATABASE_EXCLUDES.containsAll(
            listOf("minis.db", "minis.db-wal", "minis.db-shm")))
    }

    @Test fun `the fallback twins are all present`() {
        for (name in P.EXCLUDED_SHAREDPREFS.filter { it.endsWith(".xml") && !it.contains("_plain_fallback") }) {
            assertTrue(name, P.EXCLUDED_SHAREDPREFS.contains(
                name.removeSuffix(".xml") + "_plain_fallback.xml"))
        }
        assertEquals(9, P.EXCLUDED_SHAREDPREFS.count { !it.contains("_plain_fallback") })
    }

    @Test fun `five domains two live channels four verdicts nine exclusion classes`() {
        assertEquals(5, Domain.values().size)
        assertEquals(3, Channel.values().size)
        assertEquals(4, Verdict.values().size)
        assertEquals(9, ExclusionClass.values().size)
        assertEquals(5, P.domains().size)
        assertEquals(2, P.channels().size)
        assertEquals(9, P.exclusionClasses().size)
    }

    @Test fun `domains cover the five official values`() {
        for (d in listOf(Domain.ROOT, Domain.FILE, Domain.DATABASE,
            Domain.SHAREDPREF, Domain.EXTERNAL)) {
            assertTrue(d.name, P.domains().contains(d))
        }
    }

    // ---- evaluate -----------------------------------------------------------

    @Test fun `the shipped manifest is defence in depth not live config`() {
        val d = P.shipped()
        assertEquals(Verdict.DEFENCE_ONLY, d.verdict)
        assertFalse(d.allowBackup)
        assertFalse(d.rulesAreLive)
        assertTrue(d.defenceInDepth)
        assertEquals("app-minisbak-package", d.migrationPath)
        assertEquals("auto-backup-disabled-app-backup-is-the-only-migration-path",
            d.reason)
    }

    @Test fun `shipped decision covers sharedpref and database domains`() {
        val d = P.shipped()
        assertEquals(2, d.domainsCovered.size)
        assertTrue(Domain.SHAREDPREF in d.domainsCovered)
        assertTrue(Domain.DATABASE in d.domainsCovered)
        assertEquals(18, d.excludedSharedPrefs)
        assertEquals(3, d.excludedDatabases)
        assertTrue(d.encryptionRequired)
        assertEquals(8, d.gaps.size)
    }

    @Test fun `a hypothetical flip with encryption extracts`() {
        val d = P.hypotheticalFlip(Channel.CLOUD_BACKUP, true)
        assertEquals(Verdict.EXTRACT, d.verdict)
        assertTrue(d.allowBackup)
        assertTrue(d.rulesAreLive)
        assertFalse(d.defenceInDepth)
        assertEquals("platform-auto-backup", d.migrationPath)
    }

    @Test fun `cloud backup without encryption capabilities is blocked`() {
        val d = P.hypotheticalFlip(Channel.CLOUD_BACKUP, false)
        assertEquals(Verdict.BLOCKED, d.verdict)
        assertEquals("cloud-backup-requires-end-to-end-encryption", d.reason)
    }

    @Test fun `D2D is not subject to the cloud encryption flag`() {
        val d = P.hypotheticalFlip(Channel.DEVICE_TRANSFER, false)
        assertEquals(Verdict.EXTRACT, d.verdict)
        assertEquals(Channel.DEVICE_TRANSFER, d.channel)
    }

    @Test fun `a live app with no channel is a noop`() {
        assertEquals(Verdict.NOOP,
            P.evaluate(allowBackup = true, channel = Channel.NONE).verdict)
    }

    @Test fun `a missing database exclude drops that domain from coverage`() {
        val d = P.evaluate(databaseDomainExcluded = false)
        assertEquals(1, d.domainsCovered.size)
        assertEquals(0, d.excludedDatabases)
    }

    @Test fun `every decision names all eight structural gaps`() {
        for (d in listOf(P.shipped(),
            P.hypotheticalFlip(Channel.CLOUD_BACKUP, true),
            P.hypotheticalFlip(Channel.CLOUD_BACKUP, false))) {
            assertEquals(8, d.gaps.size)
            assertTrue("include_whitelist_absent" in d.gaps)
            assertTrue("bmgr_d2d_device_test_absent" in d.gaps)
        }
    }

    // ---- audit lines --------------------------------------------------------

    @Test fun `the verdict line is parseable NDJSON`() {
        val j = org.json.JSONObject(P.line(P.shipped()))
        assertEquals("backup-extraction-policy", j.getString("event"))
        assertEquals("board18-1", j.getString("policy_version"))
        assertEquals("defence_only", j.getString("verdict"))
        assertFalse(j.getBoolean("allow_backup"))
        assertEquals("none", j.getString("channel"))
        assertEquals(2, j.getInt("domains_covered"))
        assertEquals(18, j.getInt("excluded_sharedprefs"))
        assertEquals(3, j.getInt("excluded_databases"))
        assertTrue(j.getBoolean("encryption_required"))
        assertFalse(j.getBoolean("rules_are_live"))
        assertTrue(j.getBoolean("defence_in_depth"))
        assertEquals("app-minisbak-package", j.getString("migration_path"))
        assertEquals(8, j.getInt("gaps"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the verdict line carries no credential or backup content`() {
        val s = P.line(P.shipped())
        assertFalse(s.contains("passphrase"))
        assertFalse(s.contains("provider_secrets"))
        assertFalse(s.contains("https://"))
        assertFalse(s.contains("\n"))
    }

    @Test fun `audit reports the matrix sizes`() {
        val j = org.json.JSONObject(P.audit())
        assertEquals(23, j.getInt("api_full_backup_content"))
        assertEquals(31, j.getInt("api_data_extraction_rules"))
        assertEquals(25, j.getInt("auto_backup_quota_mb"))
        assertEquals(2, j.getInt("test_cloud_backup_limit_mb"))
        assertEquals(2, j.getInt("test_d2d_limit_gb"))
        assertEquals(5, j.getInt("domains"))
        assertEquals(3, j.getInt("channels"))
        assertEquals(4, j.getInt("verdicts"))
        assertEquals(9, j.getInt("exclusion_classes"))
        assertEquals(18, j.getInt("excluded_sharedprefs"))
        assertEquals(3, j.getInt("database_excludes"))
        assertEquals("board18-1", j.getString("policy_version"))
    }

    // ---- pure JVM / wiring --------------------------------------------------

    @Test fun `the policy stays pure JVM`() {
        val s = ProductionSources.read("backup/contract/BackupExtractionPolicy.kt")
        assertFalse(s.contains("import android."))
        assertFalse(s.contains("import androidx."))
        assertFalse(s.contains("import org.json"))
        assertTrue(s.contains("fun evaluate("))
        assertTrue(s.contains("fun shipped("))
        assertTrue(s.contains("security_boundary"))
    }

    @Test fun `the manifest keeps the allowBackup false decision and both mounts`() {
        val s = manifest()
        assertTrue(s.contains("android:allowBackup=\"false\""))
        assertTrue(s.contains("android:fullBackupContent=\"@xml/backup_rules\""))
        assertTrue(s.contains("android:dataExtractionRules=\"@xml/data_extraction_rules\""))
    }

    @Test fun `both rule files are real parseable XML`() {
        for (f in listOf("backup_rules.xml", "data_extraction_rules.xml")) {
            val doc = xml(f)
            assertTrue("$f root", doc.documentElement.tagName.isNotEmpty())
            assertTrue("$f has excludes",
                doc.getElementsByTagName("exclude").length > 0)
        }
    }

    @Test fun `backup_rules has 21 excludes including all three database files`() {
        val s = xmlText("backup_rules.xml")
        assertEquals(21, countOf(s, "<exclude "))
        assertEquals(3, countOf(s, "domain=\"database\""))
        for (f in P.DATABASE_EXCLUDES) assertTrue(f, s.contains("path=\"$f\""))
        assertTrue(s.contains("defence-in-depth"))
    }

    @Test fun `data_extraction_rules has 42 excludes and requires cloud encryption`() {
        val s = xmlText("data_extraction_rules.xml")
        assertEquals(42, countOf(s, "<exclude "))
        assertEquals(6, countOf(s, "domain=\"database\""))
        assertTrue(s.contains("<cloud-backup disableIfNoEncryptionCapabilities=\"true\">"))
        assertTrue(s.contains("<device-transfer>"))
        assertEquals(2, countOf(s, "domain=\"database\" path=\"minis.db\""))
    }

    @Test fun `the four column zero exclude lines are reindented`() {
        val s = xmlText("data_extraction_rules.xml")
        val broken = s.lines().filter { it.startsWith("<exclude ") }
        assertTrue("no exclude may start at column 0", broken.isEmpty())
        val all = s.lines().filter { it.contains("<exclude ") }
        assertTrue(all.size >= 42)
        for (l in all) assertTrue(l, l.startsWith("        <exclude "))
    }

    @Test fun `all eighteen original sharedpref exclusions survive in both files`() {
        for (f in listOf("backup_rules.xml", "data_extraction_rules.xml")) {
            val s = xmlText(f)
            for (name in P.EXCLUDED_SHAREDPREFS) {
                assertTrue("$f $name", s.contains("path=\"$name\""))
            }
        }
    }

    @Test fun `the rule files are mounted from HEAD only files now on disk`() {
        for (f in listOf("backup_rules.xml", "data_extraction_rules.xml")) {
            assertTrue(f, ruleFile(f).isFile)
        }
    }

    @Test fun `ChatViewModel emits the board 18 verdicts`() {
        val s = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(s.contains("BackupExtractionPolicy"))
        assertTrue(s.contains("extract.line(extract.shipped())"))
        assertTrue(s.contains("extract.audit()"))
        assertTrue(s.contains("BackupSurfaceContract.line("))
    }

    private fun manifest(): String {
        for (p in listOf("../app/src/main/AndroidManifest.xml",
            "app/src/main/AndroidManifest.xml")) {
            val f = File(p)
            if (f.isFile) return f.readText()
        }
        return ""
    }

    private fun ruleFile(name: String): File {
        for (p in listOf("../app/src/main/res/xml/" + name,
            "app/src/main/res/xml/" + name)) {
            val f = File(p)
            if (f.isFile) return f
        }
        return File("/nonexistent/" + name)
    }

    private fun xmlText(name: String): String = ruleFile(name).readText()

    private fun xml(name: String): org.w3c.dom.Document {
        val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance()
        return factory.newDocumentBuilder().parse(
            java.io.ByteArrayInputStream(xmlText(name).toByteArray()))
    }

    private fun countOf(s: String, needle: String): Int {
        var n = 0; var i = 0
        while (true) {
            i = s.indexOf(needle, i)
            if (i < 0) return n
            n++; i += needle.length
        }
    }
}
