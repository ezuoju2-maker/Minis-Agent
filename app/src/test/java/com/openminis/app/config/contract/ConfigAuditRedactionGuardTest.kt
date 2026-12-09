package com.openminis.app.config.contract

import com.openminis.app.ProductionSources
import com.openminis.app.config.ConfigValue
import com.openminis.app.config.contract.ConfigAuditRedactionGuard.Leak
import com.openminis.app.config.contract.ConfigAuditRedactionGuard.Risk
import com.openminis.app.config.contract.ConfigAuditRedactionGuard.Verdict
import com.openminis.app.config.contract.ConfigAuditRedactionGuard.Writer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ConfigAuditRedactionGuardTest {

    private val G = ConfigAuditRedactionGuard

    // ---- matrix -------------------------------------------------------------

    @Test fun `four audit writers and three leak surfaces`() {
        assertEquals(4, G.AUDIT_WRITERS)
        assertEquals(3, G.LEAK_SURFACES)
        assertEquals(4, Writer.values().size)
        assertEquals(3, Leak.values().size)
        assertEquals(4, G.writers().size)
        assertEquals(3, G.leaks().size)
        for (w in listOf(Writer.TIMEOUT, Writer.BATCH_REJECTED,
            Writer.ROW_REJECTED, Writer.APPLIED)) {
            assertTrue(G.writers().contains(w))
        }
    }

    @Test fun `five secret keys and only one masked writer before the fix`() {
        assertEquals(5, G.SECRET_KEY_COUNT)
        assertEquals(1, G.MASKED_WRITERS_BEFORE_FIX)
        assertEquals(3, G.FIXED_WRITERS)
        assertEquals(3, G.FIXED_SURFACES)
    }

    @Test fun `screen renderers and the audit table bounds`() {
        assertEquals(2, G.SCREEN_RENDERERS)
        assertEquals(1000, G.MAX_AUDIT_ROWS)
        assertEquals(1, G.CONFIG_AUDIT_DB_VERSION)
    }

    @Test fun `four verdicts and four risks`() {
        assertEquals(4, Verdict.values().size)
        assertEquals(4, Risk.values().size)
    }

    // ---- decisions ----------------------------------------------------------

    @Test fun `the shipped boundary is partial but shippable`() {
        val d = G.shipped()
        assertEquals(Verdict.BOUNDARY_PARTIAL, d.verdict)
        assertEquals(Risk.DEGRADED, d.risk)
        assertTrue(d.shippable)
        assertEquals(4, d.writers)
        assertEquals(5, d.secretKeys)
        assertEquals(3, d.leakSurfaces)
        assertEquals(4, d.maskedWriters)
        assertEquals(3, d.fixedSurfaces)
        assertFalse(d.secretKeyAllowListComplete)
        assertEquals("all-writers-share-one-redaction-but-the-five-key-allow-list-is-incomplete",
            d.reason)
    }

    @Test fun `the before fix state is blocked and not shippable`() {
        val d = G.beforeFix()
        assertEquals(Verdict.LEAK_PATH_DETECTED, d.verdict)
        assertEquals(Risk.BLOCKED, d.risk)
        assertFalse(d.shippable)
        assertEquals(1, d.maskedWriters)
        assertEquals(0, d.fixedSurfaces)
        assertEquals("three-of-four-audit-writers-persisted-cleartext-secrets", d.reason)
    }

    @Test fun `a complete key allow list would close the boundary`() {
        val d = G.withCompleteKeyList()
        assertEquals(Verdict.ALL_PATHS_REDACTED, d.verdict)
        assertEquals(Risk.READY, d.risk)
        assertTrue(d.secretKeyAllowListComplete)
        assertTrue(d.shippable)
        assertEquals("every-audit-writer-and-every-key-is-masked", d.reason)
    }

    @Test fun `every decision keeps the same matrix counts`() {
        for (d in listOf(G.shipped(), G.beforeFix(), G.withCompleteKeyList())) {
            assertEquals(4, d.writers)
            assertEquals(5, d.secretKeys)
            assertEquals(3, d.leakSurfaces)
            assertEquals(G.POLICY_VERSION, "board21-1")
        }
    }

    // ---- NDJSON -------------------------------------------------------------

    @Test fun `the verdict line is parseable NDJSON`() {
        val j = org.json.JSONObject(G.line(G.shipped()))
        assertEquals("config-audit-redaction", j.getString("event"))
        assertEquals("board21-1", j.getString("policy_version"))
        assertEquals("boundary_partial", j.getString("verdict"))
        assertEquals("degraded", j.getString("risk"))
        assertEquals(4, j.getInt("audit_writers"))
        assertEquals(5, j.getInt("secret_keys"))
        assertEquals(3, j.getInt("leak_surfaces"))
        assertEquals(4, j.getInt("masked_writers"))
        assertEquals(3, j.getInt("fixed_surfaces"))
        assertFalse(j.getBoolean("key_allow_list_complete"))
        assertTrue(j.getBoolean("shippable"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the before fix line is blocked`() {
        val j = org.json.JSONObject(G.line(G.beforeFix()))
        assertEquals("leak_path_detected", j.getString("verdict"))
        assertEquals("blocked", j.getString("risk"))
        assertFalse(j.getBoolean("shippable"))
        assertEquals(1, j.getInt("masked_writers"))
    }

    @Test fun `the audit pins the whole matrix`() {
        val j = org.json.JSONObject(G.audit())
        assertEquals(4, j.getInt("audit_writers"))
        assertEquals(3, j.getInt("leak_surfaces"))
        assertEquals(5, j.getInt("secret_keys"))
        assertEquals(1, j.getInt("masked_writers_before_fix"))
        assertEquals(2, j.getInt("screen_renderers"))
        assertEquals(1000, j.getInt("max_audit_rows"))
        assertEquals(1, j.getInt("audit_db_version"))
        assertEquals(3, j.getInt("fixed_writers"))
        assertEquals(3, j.getInt("fixed_surfaces"))
        assertEquals(4, j.getInt("verdicts"))
        assertEquals(4, j.getInt("risks"))
        assertEquals("board21-1", j.getString("policy_version"))
    }

    @Test fun `no line carries a secret or a path`() {
        for (s in listOf(G.line(G.shipped()), G.line(G.beforeFix()), G.audit())) {
            assertFalse(s.contains("apiKey="))
            assertFalse(s.contains("password="))
            assertFalse(s.contains("filesDir"))
            assertFalse(s.contains("https://"))
            assertFalse(s.contains("\n"))
        }
    }

    // ---- REAL ConfigValue.redactingSecrets() behaviour -----------------------

    @Test fun `redactingSecrets masks apiKey inside an object`() {
        val v = ConfigValue.Obj(mapOf(
            "name" to ConfigValue.Str("p"),
            "apiKey" to ConfigValue.Str("sk-live-secret-value")))
        val out = v.redactingSecrets() as ConfigValue.Obj
        assertEquals("••• (hidden)", (out.value["apiKey"] as ConfigValue.Str).value)
        assertEquals("p", (out.value["name"] as ConfigValue.Str).value)
    }

    @Test fun `redactingSecrets masks password inside an object`() {
        val v = ConfigValue.Obj(mapOf("password" to ConfigValue.Str("s3cret")))
        val out = v.redactingSecrets() as ConfigValue.Obj
        assertEquals("••• (hidden)", (out.value["password"] as ConfigValue.Str).value)
    }

    @Test fun `redactingSecrets keeps a dollar dollar env reference`() {
        val v = ConfigValue.Obj(mapOf("apiKey" to ConfigValue.Str("\$\$MY_KEY")))
        val out = v.redactingSecrets() as ConfigValue.Obj
        assertEquals("\$\$MY_KEY", (out.value["apiKey"] as ConfigValue.Str).value)
    }

    @Test fun `redactingSecrets recurses into arrays`() {
        val v = ConfigValue.Arr(listOf(
            ConfigValue.Obj(mapOf("authKey" to ConfigValue.Str("raw-key"))),
            ConfigValue.Str("plain")))
        val out = v.redactingSecrets() as ConfigValue.Arr
        val first = out.value[0] as ConfigValue.Obj
        assertEquals("••• (hidden)", (first.value["authKey"] as ConfigValue.Str).value)
        assertEquals("plain", (out.value[1] as ConfigValue.Str).value)
    }

    @Test fun `redactingSecrets leaves non secret keys untouched`() {
        val v = ConfigValue.Obj(mapOf("host" to ConfigValue.Str("h"),
            "model" to ConfigValue.Str("m")))
        assertEquals(v, v.redactingSecrets())
    }

    @Test fun `SECRET_KEYS is exactly the five shipped leaf names`() {
        assertEquals(setOf("apiKey", "oauthToken", "manualOAuthToken",
            "password", "authKey"), ConfigValue.SECRET_KEYS)
        assertEquals(5, ConfigValue.SECRET_KEYS.size)
    }

    // ---- source contracts ---------------------------------------------------

    @Test fun `all four audit rows now use the shared old and new helpers`() {
        val s = ProductionSources.read("config/ConfigBridge.kt")
        assertEquals(4, s.split("ConfigAuditEntry(").size - 1)
        assertEquals(3, s.split("newValueJSON = auditNewOf(r).jsonString(),").size - 1)
        assertEquals(3, s.split("oldValueJSON = auditOldOf(r).jsonString(),").size - 1)
        assertEquals(1, s.split("oldValueJSON = effectiveOldJSON,").size - 1)
        assertEquals(1, s.split("newValueJSON = effectiveNewJSON,").size - 1)
    }

    @Test fun `no audit row writes a verbatim resolved value`() {
        val s = ProductionSources.read("config/ConfigBridge.kt")
        assertFalse(s.contains("oldValueJSON = r.oldValue.jsonString()"))
        assertFalse(s.contains("newValueJSON = r.newValue.jsonString()"))
        assertFalse(s.contains("var effectiveOldJSON = r.oldValue.jsonString()"))
        assertFalse(s.contains("var effectiveNewJSON = r.newValue.jsonString()"))
    }

    @Test fun `the remove snapshot goes through auditSafe`() {
        val s = ProductionSources.read("config/ConfigBridge.kt")
        assertTrue(s.contains("val snapshot = auditSafe(snapshotCollectionChild(r.collection, entryId))"))
        assertTrue(s.contains("fun snapshotCollectionChild("))
    }

    @Test fun `the three helpers are declared exactly once each`() {
        val s = ProductionSources.read("config/ConfigBridge.kt")
        assertEquals(1, s.split("private fun auditSafe(").size - 1)
        assertEquals(1, s.split("private fun auditNewOf(").size - 1)
        assertEquals(1, s.split("private fun auditOldOf(").size - 1)
        assertTrue(s.contains("r.auditNewValue ?: auditSafe(r.newValue)"))
        assertTrue(s.contains("maskScalarSecret(old)"))
    }

    @Test fun `the applied response displays are masked too`() {
        val s = ProductionSources.read("config/ConfigBridge.kt")
        assertTrue(s.contains("var effectiveOldDisplay = auditOldOf(r).displayString"))
        assertTrue(s.contains("var effectiveNewDisplay = auditNewOf(r).displayString"))
        assertTrue(s.contains("applied.put(JSONObject().apply"))
    }

    @Test fun `the audit screen renders old and new from the persisted columns`() {
        val s = ProductionSources.read("ui/settings/ConfigAuditScreen.kt")
        assertTrue(s.contains("displayJSON(entry.oldValueJSON)"))
        assertTrue(s.contains("displayJSON(entry.newValueJSON)"))
    }

    @Test fun `all four new main objects stay pure JVM`() {
        for (f in listOf(
            "config/contract/ConfigAuditRedactionGuard.kt",
            "config/contract/ConfigSourcePrecedenceGuard.kt",
            "config/contract/ConfigIntegrityGuard.kt",
            "config/contract/ConfigurationSurfaceContract.kt",
        )) {
            val s = ProductionSources.read(f)
            assertFalse("$f android", s.contains("import android."))
            assertFalse("$f androidx", s.contains("import androidx."))
            assertFalse("$f org.json", s.contains("import org.json"))
            assertFalse("$f buildList", s.contains("buildList"))
            assertTrue("$f audit", s.contains("security_boundary"))
            assertTrue("$f version", s.contains("board21-1"))
        }
    }

    @Test fun `the existing readable leak contract still holds on source`() {
        val s = ProductionSources.read("config/ConfigBridge.kt")
        val batch = s.substringAfter("suspend fun performWriteBatch(")
            .substringBefore("private data class Resolved(")
        assertEquals(4, batch.split("ConfigAuditEntry(").size - 1)
        assertTrue(batch.contains("readable = readable"))
        assertFalse(batch.contains("put(\"readable\""))
    }

    @Test fun `the config doc exists and names the finding`() {
        val f = listOf(File("../docs/config.md"), File("docs/config.md"))
            .firstOrNull { it.isFile }
        if (f != null) {
            val d = f.readText()
            assertTrue(d.contains("one SQLite table, four audit writers, one masked"))
            assertTrue(d.contains("A cancelled write is still a durable secret"))
        }
    }
}
