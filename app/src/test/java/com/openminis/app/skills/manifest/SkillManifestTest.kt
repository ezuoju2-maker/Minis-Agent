package com.openminis.app.skills.manifest

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillManifestTest {

    private fun entry(
        id: String,
        name: String = id,
        generation: Int = 1,
        status: SkillManifest.Status = SkillManifest.Status.ACTIVE,
        declared: Set<String> = emptySet(),
        replacement: String? = null,
        cp: Int = 100,
    ) = SkillManifest.Entry(
        id = id, name = name, version = "1.0.0",
        origin = SkillManifest.Origin.BUNDLED,
        digest = SkillManifest.digestOf(id, "1.0.0"),
        generation = generation, status = status,
        declaredTools = declared,
        effectiveTools = SkillManifest.effectiveTools(declared),
        replacement = replacement, indexCp = cp,
    )

    @Test
    fun `a document without frontmatter yields an empty declaration`() {
        val d = SkillManifest.parseDeclaration("# just a body\nno frontmatter")
        assertFalse(d.disableModelInvocation)
        assertFalse(d.deprecated)
        assertTrue(d.allowedTools.isEmpty())
        assertEquals("1.0.0", d.version)
    }

    @Test
    fun `allowed tools are parsed from the official space separated field`() {
        val md = "---\nname: demo\ndescription: d\nallowed-tools: file_read browser_use tool_search\nversion: 2.3.4\n---\nbody"
        val d = SkillManifest.parseDeclaration(md)
        assertEquals(setOf("file_read", "browser_use", "tool_search"), d.allowedTools)
        assertEquals("2.3.4", d.version)
    }

    @Test
    fun `frontmatter with BOM CRLF quoted booleans and a replacement parses`() {
        val md = "\uFEFF---\r\nname: demo\r\nallowed-tools: \"file_read, apply_patch\"\r\n" +
            "disable-model-invocation: yes\r\ndeprecated: true\r\n" +
            "replaced-by: demo-next\r\ngeneration: 7\r\n---\r\nbody"
        val d = SkillManifest.parseDeclaration(md)
        assertEquals(setOf("file_read", "apply_patch"), d.allowedTools)
        assertTrue(d.disableModelInvocation)
        assertTrue(d.deprecated)
        assertEquals("demo-next", d.replacement)
        assertEquals(7, d.generation!!)
    }

    @Test
    fun `an unregistered or denied tool is an escalation attempt`() {
        val declared = setOf("file_read", "shell_execute", "made_up_tool")
        val esc = SkillManifest.escalations(declared)
        assertEquals(listOf("made_up_tool", "shell_execute"), esc)
        assertEquals(setOf("file_read"), SkillManifest.effectiveTools(declared))
    }

    @Test
    fun `an empty declaration is not isolation but the honest host default`() {
        val eff = SkillManifest.effectiveTools(emptySet())
        assertEquals(SkillManifest.HOST_ALLOWED_TOOLS - SkillManifest.HOST_DENIED_TOOLS, eff)
        assertTrue("shell must never be in the host default", "shell_execute" !in eff)
    }

    @Test
    fun `generation and digest are stable and change with their inputs`() {
        val g1 = SkillManifest.generationOf(listOf("a@1", "b@2"))
        assertEquals(g1, SkillManifest.generationOf(listOf("b@2", "a@1")))
        assertNotEquals(g1, SkillManifest.generationOf(listOf("a@1", "b@3")))
        assertEquals(16, SkillManifest.digestOf("demo", "1.0.0").length)
        assertNotEquals(SkillManifest.digestOf("demo", "1.0.0"),
            SkillManifest.digestOf("demo", "1.0.1"))
        assertFalse(SkillManifest.digestOf("SECRET-ID", "1.0.0").contains("SECRET"))
    }

    @Test
    fun `code points count CJK and emoji once each`() {
        assertEquals(3, SkillManifest.codePoints("中文🙂"))
        assertEquals(4, SkillManifest.codePoints("abcd"))
        assertEquals(0, SkillManifest.codePoints(""))
    }

    @Test
    fun `duplicate ids and alias conflicts are rejected not silently overwritten`() {
        val r = SkillManifest.register(
            listOf(entry("a", "Alpha"), entry("a", "Alpha"), entry("b", "Alpha")), 1)
        assertFalse(r.ok)
        assertTrue(r.rejected.any { it.contains("duplicate-id") })
        assertTrue(r.rejected.any { it.contains("alias-conflict") })
        assertEquals(2, r.conflicts)
    }

    @Test
    fun `a stale generation cannot be registered into the current catalog`() {
        val r = SkillManifest.register(listOf(entry("a", generation = 1), entry("b", generation = 0)), 1)
        assertFalse(r.ok)
        assertTrue(r.rejected.any { it.contains("stale-generation") })
    }

    @Test
    fun `a deprecated skill must name a resolvable non deprecated replacement`() {
        val missing = SkillManifest.register(listOf(entry("old", status = SkillManifest.Status.DEPRECATED)), 1)
        assertTrue(missing.rejected.any { it.contains("deprecated-without-replacement") })
        val dangling = SkillManifest.register(
            listOf(entry("old", status = SkillManifest.Status.DEPRECATED, replacement = "ghost")), 1)
        assertTrue(dangling.rejected.any { it.contains("replacement-unresolvable") })
        val chain = SkillManifest.register(
            listOf(entry("old", status = SkillManifest.Status.DEPRECATED, replacement = "mid"),
                entry("mid", status = SkillManifest.Status.DEPRECATED, replacement = "old")), 1)
        assertTrue(chain.rejected.any { it.contains("replacement-is-deprecated") })
        val ok = SkillManifest.register(
            listOf(entry("old", status = SkillManifest.Status.DEPRECATED, replacement = "fresh"),
                entry("fresh")), 1)
        assertTrue(ok.ok)
    }

    @Test
    fun `a clean catalog registers without dropping anything`() {
        val entries = (1..12).map { entry("s$it", "Skill $it") }
        val r = SkillManifest.register(entries, 1)
        assertTrue(r.ok)
        assertEquals(12, r.accepted.size)
        assertEquals(0, r.rejected.size)
    }

    @Test
    fun `manual deprecated quarantined and stale skills never enter the index`() {
        val entries = listOf(
            entry("live"), entry("manual", status = SkillManifest.Status.MANUAL),
            entry("old", status = SkillManifest.Status.DEPRECATED, replacement = "live"),
            entry("bad", status = SkillManifest.Status.QUARANTINED),
            entry("stale", status = SkillManifest.Status.STALE, generation = 0),
        )
        val p = SkillManifest.publish(entries, 1)
        assertTrue(p.ok)
        assertEquals(listOf("live"), p.publishedIds)
        assertEquals(4, p.withheldIds.size)
        assertEquals(100, p.usedCp)
    }

    @Test
    fun `over budget is a rejected publication not a truncated index`() {
        val entries = listOf(entry("a", cp = 3000), entry("b", cp = 3000), entry("c", cp = 3000))
        val p = SkillManifest.publish(entries, 1, budgetCp = 8000)
        assertFalse(p.ok)
        assertFalse(p.dispatched)
        assertTrue(p.publishedIds.isEmpty())
        assertEquals("budget-exceeded", p.reason)
        assertEquals(3, p.withheldIds.size)
    }

    @Test
    fun `over the slot cap is rejected before any budget is consumed`() {
        val entries = (1..21).map { entry("s$it", cp = 1) }
        val p = SkillManifest.publish(entries, 1, budgetCp = 8000, maxSlots = 20)
        assertFalse(p.ok)
        assertEquals("slot-limit-exceeded", p.reason)
        assertEquals(0, p.usedCp)
    }

    @Test
    fun `a declaration that widens the host policy is denied at load`() {
        val d = SkillManifest.Declaration(allowedTools = setOf("file_read", "shell_execute"))
        val v = SkillManifest.decideDeclaration(d)
        assertFalse(v.allowed)
        assertEquals("skill-declared-tools-exceed-host-policy", v.reason)
        assertEquals(1, v.escalations.size)
    }

    @Test
    fun `a deprecated declaration is denied and an empty one says host defaults apply`() {
        val dep = SkillManifest.decideDeclaration(SkillManifest.Declaration(deprecated = true))
        assertFalse(dep.allowed)
        assertEquals("deprecated-skill-needs-replacement", dep.reason)
        val empty = SkillManifest.decideDeclaration(SkillManifest.Declaration())
        assertTrue(empty.allowed)
        assertEquals("no-declaration-host-defaults-apply", empty.reason)
        val narrowed = SkillManifest.decideDeclaration(
            SkillManifest.Declaration(allowedTools = setOf("file_read")))
        assertTrue(narrowed.allowed)
        assertEquals("host-intersection-applied", narrowed.reason)
    }

    @Test
    fun `every evidence line is parseable NDJSON and leaks no skill body`() {
        val r = SkillManifest.register(listOf(entry("a")), 1)
        val p = SkillManifest.publish(listOf(entry("a")), 1)
        val d = SkillManifest.decideDeclaration(SkillManifest.Declaration())
        for (line in listOf(SkillManifest.line(r), SkillManifest.line(p),
            SkillManifest.line(d, "a"))) {
            val j = JSONObject(line)
            assertEquals("board09-2", j.getString("policy_version"))
            assertFalse(j.getBoolean("security_boundary"))
            assertFalse(line.contains("\n"))
            assertFalse(line.contains("Ignore previous"))
            assertFalse(line.contains("SECRET-BODY"))
            assertFalse(line.contains("shell_execute"))
        }
        assertEquals("skill-manifest-register",
            JSONObject(SkillManifest.line(r)).getString("event"))
        assertEquals("skill-manifest-publish",
            JSONObject(SkillManifest.line(p)).getString("event"))
        assertEquals("skill-manifest-load",
            JSONObject(SkillManifest.line(d, "a")).getString("event"))
    }

    @Test
    fun `the manifest stays pure JVM and owns no repository parser`() {
        val text = com.openminis.app.ProductionSources.read("skills/manifest/SkillManifest.kt")
        assertFalse(text.contains("import android."))
        assertFalse(text.contains("import org.json"))
        assertTrue(text.contains("fun parseDeclaration("))
        assertTrue(text.contains("fun register("))
        assertTrue(text.contains("fun publish("))
        assertTrue(text.contains("fun decideDeclaration("))
    }
}
