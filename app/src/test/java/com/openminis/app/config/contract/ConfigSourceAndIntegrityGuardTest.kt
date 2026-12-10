package com.openminis.app.config.contract

import com.openminis.app.ProductionSources
import com.openminis.app.config.contract.ConfigIntegrityGuard.Surface
import com.openminis.app.config.contract.ConfigIntegrityGuard.Risk as IRisk
import com.openminis.app.config.contract.ConfigIntegrityGuard.Verdict as IVerdict
import com.openminis.app.config.contract.ConfigSourcePrecedenceGuard.Risk as SRisk
import com.openminis.app.config.contract.ConfigSourcePrecedenceGuard.Source
import com.openminis.app.config.contract.ConfigSourcePrecedenceGuard.Verdict as SVerdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigSourceAndIntegrityGuardTest {

    private val S = ConfigSourcePrecedenceGuard
    private val I = ConfigIntegrityGuard

    // ---- source matrix ------------------------------------------------------

    @Test fun `five config sources`() {
        assertEquals(5, S.SOURCE_COUNT)
        assertEquals(5, Source.values().size)
        assertEquals(5, S.sources().size)
        for (s in listOf(Source.BUILTIN_DEFAULT, Source.SHARED_PREFS,
            Source.ROOM_DB, Source.ENV_VAR_REFERENCE, Source.CLI_WRITE)) {
            assertTrue(S.sources().contains(s))
        }
    }

    @Test fun `nine schema kinds three access levels three risk levels`() {
        assertEquals(9, S.SCHEMA_KIND_COUNT)
        assertEquals(3, S.ACCESS_LEVELS)
        assertEquals(3, S.RISK_LEVELS)
    }

    @Test fun `fifty eight registered items and seven collections`() {
        assertEquals(58, S.REGISTERED_ITEMS)
        assertEquals(17, S.PREFS_BOOL_FIELDS)
        assertEquals(7, S.COLLECTION_COUNT)
    }

    @Test fun `fourteen config test files and three validation steps`() {
        assertEquals(14, S.CONFIG_TEST_FILES)
        assertEquals(3, S.VALIDATION_STEPS)
        assertTrue(S.UNKNOWN_PATH_STRICT)
        assertTrue(S.VALIDATION_FAIL_CLOSED)
        assertEquals(0, S.ATOMIC_WRITES)
    }

    @Test fun `four source verdicts and four risks`() {
        assertEquals(4, SVerdict.values().size)
        assertEquals(4, SRisk.values().size)
    }

    // ---- source decisions ---------------------------------------------------

    @Test fun `the shipped state is implicit precedence but shippable`() {
        val d = S.shipped()
        assertEquals(SVerdict.PRECEDENCE_IMPLICIT, d.verdict)
        assertEquals(SRisk.DEGRADED, d.risk)
        assertTrue(d.shippable)
        assertEquals(5, d.sources)
        assertEquals(9, d.schemaKinds)
        assertEquals(58, d.registeredItems)
        assertTrue(d.unknownPathStrict)
        assertTrue(d.validationFailClosed)
        assertFalse(d.precedencePublished)
        assertEquals(0, d.atomicWrites)
    }

    @Test fun `the before fix state is blocked because validation was fail open`() {
        val d = S.beforeFix()
        assertEquals(SVerdict.SOURCE_LOST, d.verdict)
        assertEquals(SRisk.BLOCKED, d.risk)
        assertFalse(d.shippable)
        assertFalse(d.validationFailClosed)
    }

    @Test fun `publishing precedence makes the signals ready`() {
        val d = S.withExplicitPrecedence()
        assertEquals(SVerdict.PRECEDENCE_EXPLICIT, d.verdict)
        assertEquals(SRisk.READY, d.risk)
        assertTrue(d.precedencePublished)
        assertEquals("every-source-has-a-published-priority", d.reason)
    }

    @Test fun `losing strict unknown paths is blocked`() {
        val d = S.sourceLost()
        assertEquals(SVerdict.SOURCE_LOST, d.verdict)
        assertEquals(SRisk.BLOCKED, d.risk)
        assertFalse(d.shippable)
    }

    @Test fun `the source line is parseable NDJSON`() {
        val j = org.json.JSONObject(S.line(S.shipped()))
        assertEquals("config-source-precedence", j.getString("event"))
        assertEquals("board21-1", j.getString("policy_version"))
        assertEquals("precedence_implicit", j.getString("verdict"))
        assertEquals("degraded", j.getString("risk"))
        assertEquals(5, j.getInt("sources"))
        assertEquals(9, j.getInt("schema_kinds"))
        assertEquals(58, j.getInt("registered_items"))
        assertTrue(j.getBoolean("unknown_path_strict"))
        assertTrue(j.getBoolean("validation_fail_closed"))
        assertFalse(j.getBoolean("precedence_published"))
        assertEquals(0, j.getInt("atomic_writes"))
        assertTrue(j.getBoolean("shippable"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the source audit pins the baseline`() {
        val j = org.json.JSONObject(S.audit())
        assertEquals(5, j.getInt("sources"))
        assertEquals(9, j.getInt("schema_kinds"))
        assertEquals(3, j.getInt("access_levels"))
        assertEquals(3, j.getInt("risk_levels"))
        assertEquals(58, j.getInt("registered_items"))
        assertEquals(17, j.getInt("prefs_bool_fields"))
        assertEquals(7, j.getInt("collections"))
        assertEquals(14, j.getInt("config_test_files"))
        assertEquals(3, j.getInt("validation_steps"))
        assertTrue(j.getBoolean("unknown_path_strict"))
        assertTrue(j.getBoolean("validation_fail_closed"))
        assertEquals(0, j.getInt("atomic_writes"))
        assertEquals(4, j.getInt("verdicts"))
        assertEquals(4, j.getInt("risks"))
        assertEquals("board21-1", j.getString("policy_version"))
    }

    @Test fun `no source or integrity line carries a secret`() {
        for (s in listOf(S.line(S.shipped()), S.audit(),
            I.line(I.shipped()), I.audit())) {
            assertFalse(s.contains("password="))
            assertFalse(s.contains("https://"))
            assertFalse(s.contains("\n"))
        }
    }

    // ---- fail-closed fix ----------------------------------------------------

    @Test fun `ConfigSchema no longer has the fail open regex branch`() {
        val s = ProductionSources.read("config/ConfigSchema.kt")
        assertFalse("the null-on-compile-failure branch must be gone",
            s.contains("catch (_: Throwable) { null }"))
        assertFalse("the guarded check must be gone", s.contains("re != null"))
    }

    @Test fun `ConfigSchema now fails closed with a typed error`() {
        val s = ProductionSources.read("config/ConfigSchema.kt")
        assertTrue(s.contains("catch (t: Throwable)"))
        assertTrue(s.contains("ConfigError.InvalidValue"))
        assertTrue(s.contains("invalid regex in schema"))
    }

    @Test fun `a valid regex still produces RegexMismatch`() {
        val s = ProductionSources.read("config/ConfigSchema.kt")
        assertTrue(s.contains("val re = try"))
        assertTrue(s.contains("if (!re.matches(s)) throw ConfigError.RegexMismatch(regex)"))
    }

    @Test fun `all nine schema branches are still present`() {
        val s = ProductionSources.read("config/ConfigSchema.kt")
        for (b in listOf("Bool ->", "is Int ->", "is Double ->", "is Str ->",
            "is StrEnum ->", "Path ->", "is Optional ->", "is Array ->",
            "Json -> Unit")) {
            assertTrue("missing $b", s.contains(b))
        }
    }

    @Test fun `the three step validation order is preserved`() {
        val s = ProductionSources.read("config/ConfigBridge.kt")
        val n = s.indexOf("field.normalize(parsedValue)")
        val v = s.indexOf("field.valueSchema.validate(it)", n)
        val f = s.indexOf("field.validate(it)", v)
        assertTrue(n >= 0 && v > n && f > v)
    }

    @Test fun `unknown paths are still strictly rejected`() {
        val r = ProductionSources.read("config/ConfigRegistry.kt")
        assertTrue(r.contains("fun explainUnknownPath("))
        assertTrue(r.contains("No topic"))
        assertTrue(r.contains("Unknown field"))
        val e = ProductionSources.read("config/ConfigError.kt")
        assertTrue(e.contains("class UnknownPath"))
    }

    @Test fun `ConfigBuiltins still registers into the registry`() {
        val b = ProductionSources.read("config/ConfigBuiltins.kt")
        assertTrue(b.contains("fun registerInto("))
        assertEquals(58, b.split("r.register(").size - 1)
    }

    @Test fun `config writes still use apply and have no fsync`() {
        val p = ProductionSources.read("config/fields/PrefsFields.kt")
        assertTrue(p.contains("prefs.edit().putString(key, s).apply()"))
        assertFalse(p.contains("fsync"))
        assertFalse(p.contains("FileChannel.force"))
        val m = ProductionSources.read("config/MinisConfigPermissionStore.kt")
        assertTrue(m.contains(".apply()"))
    }

    // ---- integrity matrix ---------------------------------------------------

    @Test fun `six mutable surfaces`() {
        assertEquals(6, I.MUTABLE_SURFACES)
        assertEquals(6, Surface.values().size)
        assertEquals(6, I.surfaces().size)
    }

    @Test fun `the config audit table constants`() {
        assertEquals(13, I.AUDIT_COLUMNS)
        assertEquals(1000, I.MAX_AUDIT_ROWS)
        assertEquals(3, I.AUDIT_INDEXES)
        assertEquals(4, I.AUDIT_STATUSES)
        assertEquals(1, I.DB_VERSION)
        assertEquals(1, I.CHAINED_SINKS)
        assertEquals(0, I.CONFIG_CHAINED_SINKS)
        assertEquals(5, I.VERIFIER_CHECKS)
    }

    @Test fun `the shipped audit is mutable but still shippable`() {
        val d = I.shipped()
        assertEquals(IVerdict.MUTABLE_AUDIT, d.verdict)
        assertEquals(IRisk.DEGRADED, d.risk)
        assertTrue(d.shippable)
        assertEquals(6, d.mutableSurfaces)
        assertEquals(0, d.configChainedSinks)
        assertEquals(1, d.chainedSinks)
    }

    @Test fun `with a chain the audit becomes ready`() {
        val d = I.withChain()
        assertEquals(IVerdict.CHAINED_AUDIT, d.verdict)
        assertEquals(IRisk.READY, d.risk)
        assertEquals(0, d.mutableSurfaces)
        assertEquals(1, d.configChainedSinks)
    }

    @Test fun `the integrity line is parseable NDJSON`() {
        val j = org.json.JSONObject(I.line(I.shipped()))
        assertEquals("config-audit-integrity", j.getString("event"))
        assertEquals("board21-1", j.getString("policy_version"))
        assertEquals("mutable_audit", j.getString("verdict"))
        assertEquals("degraded", j.getString("risk"))
        assertEquals(6, j.getInt("mutable_surfaces"))
        assertEquals(13, j.getInt("audit_columns"))
        assertEquals(1000, j.getInt("max_rows"))
        assertEquals(1, j.getInt("board04_chained_sinks"))
        assertEquals(0, j.getInt("config_chained_sinks"))
        assertEquals(5, j.getInt("verifier_checks"))
        assertTrue(j.getBoolean("shippable"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the integrity audit pins all six surfaces`() {
        val j = org.json.JSONObject(I.audit())
        assertEquals(6, j.getInt("mutable_surfaces"))
        assertEquals(13, j.getInt("audit_columns"))
        assertEquals(1000, j.getInt("max_audit_rows"))
        assertEquals(3, j.getInt("audit_indexes"))
        assertEquals(4, j.getInt("audit_statuses"))
        assertEquals(1, j.getInt("audit_db_version"))
        assertEquals(1, j.getInt("board04_chained_sinks"))
        assertEquals(0, j.getInt("config_chained_sinks"))
        assertEquals(5, j.getInt("verifier_checks"))
        assertEquals(3, j.getInt("verdicts"))
        assertEquals(3, j.getInt("risks"))
        assertEquals("board21-1", j.getString("policy_version"))
    }

    @Test fun `all six mutable surfaces are real on source`() {
        val s = ProductionSources.read("config/audit/ConfigAuditLog.kt")
        for (x in listOf("fun clearAll()", "fun markReverted(",
            "SQLiteDatabase.CONFLICT_REPLACE", "DELETE FROM \$TABLE WHERE",
            "override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {\n        }")) {
            assertTrue("missing $x", s.contains(x))
        }
        assertFalse("no hash chain on config_audit", s.contains("prev_hash"))
    }

    @Test fun `the board04 chain exists but is not wired to config audit`() {
        val a = ProductionSources.read("observability/AuditChain.kt")
        assertTrue(a.contains("prev_hash"))
        assertTrue(a.contains("fun verify("))
        val c = ProductionSources.read("config/audit/ConfigAuditLog.kt")
        assertFalse(c.contains("AuditChain"))
        assertFalse(c.contains("prev_hash"))
    }
}
