package com.openminis.app.tools

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class ToolSystemTopTierAcceptanceTest {

    // -------------------------------------------------------------- manifest

    @Test
    fun `the inventory is a clean shipping matrix`() {
        val a = CliAssetManifest.audit()
        assertTrue("problems: ${a.problems}", a.clean)
        assertTrue("need at least 50 rows, got ${a.rows}", a.rows >= 50)
        assertEquals(16, a.domains)
        assertTrue(a.ready >= 20)
        assertTrue(a.degraded >= 15)
        assertTrue(a.unavailable >= 8)
        assertEquals(a.rows, a.ready + a.degraded + a.unavailable)
    }

    @Test
    fun `unavailable tools always name a concrete alternative`() {
        for (x in CliAssetManifest.ALL) {
            if (x.tier == CliAssetManifest.Tier.C_UNAVAILABLE) {
                assertTrue("${x.name} has no alternative", x.alternative.isNotBlank())
                assertTrue("${x.name} must not advertise a command", x.command.isBlank())
                assertFalse("${x.name} must not claim arm64", x.arm64)
            }
            if (!x.arm64 && x.tier != CliAssetManifest.Tier.C_UNAVAILABLE) {
                assertTrue("${x.name} needs an alternative", x.alternative.isNotBlank())
            }
        }
    }

    @Test
    fun `exploit-scope tools are never passive and never SAFE`() {
        val exploit = CliAssetManifest.ALL.filter { it.scope == CliAssetManifest.Scope.EXPLOIT }
        assertTrue(exploit.size >= 8)
        for (x in exploit) assertEquals("${x.name} risk", "exploit", x.risk)
        assertFalse(CliAssetManifest.ALL.any {
            it.scope == CliAssetManifest.Scope.PASSIVE && it.risk == "exploit"
        })
    }

    @Test
    fun `names are unique and the matrix is sorted by name`() {
        val names = CliAssetManifest.ALL.map { it.name }
        assertEquals(names.toSet().size, names.size)
        assertEquals(names.sorted(), names)
        assertEquals("ffuf", CliAssetManifest.byName("FFUF")?.name)
        assertEquals(CliAssetManifest.Tier.C_UNAVAILABLE, CliAssetManifest.byName("masscan")?.tier)
    }

    @Test
    fun `every manifest row is parseable NDJSON`() {
        val lines = CliAssetManifest.toJsonl().lines()
        assertEquals(CliAssetManifest.ALL.size, lines.size)
        for (l in lines) {
            val o = JSONObject(l)
            assertTrue(o.getString("tool").isNotBlank())
            assertTrue(o.getString("scope") in setOf("passive", "active", "exploit"))
            assertTrue(o.getString("tier") in setOf("a_ready", "b_degraded", "c_unavailable"))
        }
        val o = JSONObject(CliAssetManifest.line())
        assertEquals("cli-manifest", o.getString("event"))
        assertEquals("board03-1", o.getString("policy_version"))
        assertTrue(o.getBoolean("clean"))
    }

    // --------------------------------------------------------------- routing

    @Test
    fun `the golden set covers every domain and has confusion pairs`() {
        val set = ToolRoutePlanner.goldenSet()
        val domains = ToolRoutePlanner.Domain.values().size
        assertEquals(domains * ToolRoutePlanner.GOLDEN_PER_DOMAIN + ToolRoutePlanner.CONFUSION_PAIRS, set.size)
        val covered = set.map { it.second }.toSet()
        assertEquals(domains, covered.size)
    }

    @Test
    fun `recall at five is one over the deterministic golden set`() {
        val recall = ToolRoutePlanner.recallAtK()
        assertEquals("recall@5", 1.0, recall, 0.0001)
    }

    @Test
    fun `the leading term decides a confusion pair`() {
        for ((q, expected) in ToolRoutePlanner.goldenSet().takeLast(ToolRoutePlanner.CONFUSION_PAIRS)) {
            val top = ToolRoutePlanner.rankDomains(q, 5).firstOrNull()?.domain
            assertEquals("query=$q", expected, top)
        }
    }

    @Test
    fun `10000 random queries are deterministic and never reorder the tool set`() {
        val before = ToolCatalog.BUILT_IN.map { it.name }
        val rnd = Random(3031L)
        val vocab = listOf("nmap", "csv", "pdf", "sha256", "browser", "sqlite", "zip",
            "math", "curl", "patch", "ocr", "nuclei", "unknownword", "device")
        for (i in 0 until 10_000) {
            val q = List(1 + rnd.nextInt(6)) { vocab[rnd.nextInt(vocab.size)] }.joinToString(" ")
            assertTrue("case $i: $q", ToolRoutePlanner.deterministic(q))
            ToolRoutePlanner.route(q)
        }
        assertEquals("routing must not mutate the registry", before, ToolCatalog.BUILT_IN.map { it.name })
    }

    @Test
    fun `an unknown query falls back to tool_search, never a guessed shell command`() {
        val r = ToolRoutePlanner.route("zzzz qqqq wwww")
        assertTrue(r.fallback)
        assertTrue(r.command.contains("tool_search"))
        assertFalse(r.command.contains("shell_execute"))
        assertTrue(ToolRoutePlanner.recommendation("zzzz qqqq").contains("do not guess"))
    }

    @Test
    fun `a security query resolves to a concrete callable recommendation`() {
        val r = ToolRoutePlanner.route("nmap scan ports")
        assertEquals(ToolRoutePlanner.Domain.SECURITY, r.domain)
        assertTrue(r.command.contains("sec_catalog") || r.command.contains("minis-sandbox"))
        val o = JSONObject(ToolRoutePlanner.line("nmap scan ports"))
        assertEquals("tool-route", o.getString("event"))
        assertEquals("security", o.getString("domain"))
        assertFalse(o.getBoolean("fallback"))
    }

    // ------------------------------------------------------------ write lease

    private fun call(i: Int, target: String, write: Boolean) =
        TargetWriteLease.Call("c$i", if (write) "file_write" else "file_read", target, write)

    @Test
    fun `same target writes are serialised into distinct waves`() {
        val p = TargetWriteLease.plan(listOf(call(0, "/a.txt", true), call(1, "/a.txt", true)))
        assertEquals(2, p.waves.size)
        assertEquals(0, p.interleavings)
        assertTrue(p.clean)
        assertEquals(listOf(0), TargetWriteLease.predecessors(listOf(call(0, "/a.txt", true), call(1, "/a.txt", true)), 1))
    }

    @Test
    fun `different targets stay in one wave`() {
        val p = TargetWriteLease.plan(listOf(
            call(0, "/a.txt", true), call(1, "/b.txt", true), call(2, "/c.txt", false)))
        assertEquals(1, p.waves.size)
        assertEquals(3, p.waves[0].size)
        assertEquals(0, p.interleavings)
    }

    @Test
    fun `a read never shares a wave with a write to the same target`() {
        val calls = listOf(call(0, "/a.txt", false), call(1, "/a.txt", true), call(2, "/a.txt", false))
        val p = TargetWriteLease.plan(calls)
        assertEquals(3, p.waves.size)
        assertEquals(0, p.interleavings)
        assertEquals(listOf(0), TargetWriteLease.predecessors(calls, 1))
        assertEquals(listOf(1), TargetWriteLease.predecessors(calls, 2))
    }

    @Test
    fun `1000 random batches have zero same-target interleavings`() {
        val rnd = Random(9090L)
        val targets = arrayOf("/a", "/b", "/c", "", "/a")
        var bad = 0
        for (run in 0 until 1_000) {
            val calls = List(1 + rnd.nextInt(8)) { i ->
                call(i, targets[rnd.nextInt(targets.size)], rnd.nextBoolean())
            }
            val p = TargetWriteLease.plan(calls)
            if (!p.clean || p.waves.flatten().sorted() != calls.indices.toList()) bad++
        }
        assertEquals("no wave may interleave conflicting calls", 0, bad)
    }

    @Test
    fun `the lease line is parseable NDJSON`() {
        val p = TargetWriteLease.plan(listOf(call(0, "/a", true), call(1, "/a", false)))
        val o = JSONObject(TargetWriteLease.line(p))
        assertEquals("tool-lease", o.getString("event"))
        assertEquals(2, o.getInt("waves"))
        assertEquals(0, o.getInt("interleavings"))
        assertTrue(o.getBoolean("clean"))
    }

    // ---------------------------------------------------------- audit replay

    private fun events(n: Int): List<ToolAuditReplay.Event> = (1..n).map { i ->
        ToolAuditReplay.Event(
            seq = i.toLong(), turn = i / 8, tool = listOf("file_read", "shell_execute", "minis-cap")[i % 3],
            tier = listOf("auto", "ask", "refuse")[i % 3],
            domain = listOf("file_text", "system", "crypto_hash")[i % 3],
            outcome = listOf("sealed", "unknown")[i % 2],
            idempotencyKey = "call-$i",
        )
    }

    @Test
    fun `100 audit events replay at full consistency`() {
        val lines = events(100).map { ToolAuditReplay.line(it) }
        val r = ToolAuditReplay.replay(lines)
        assertEquals(100, r.events)
        assertEquals(100, r.consistent)
        assertEquals(1.0, r.consistencyRate, 0.0001)
        assertTrue(r.clean)
    }

    @Test
    fun `a corrupt line is counted and never silently repaired`() {
        val lines = events(3).map { ToolAuditReplay.line(it) } + "not-json"
        val r = ToolAuditReplay.replay(lines)
        assertEquals(3, r.events)
        assertEquals(1, r.corruptLines)
        assertFalse(r.clean)
    }

    @Test
    fun `a forged digest is detected`() {
        val lines = events(4).map { ToolAuditReplay.line(it) }.toMutableList()
        lines[2] = lines[2].replace(Regex("\"digest\":\"[0-9a-f]+\""), "\"digest\":\"deadbeef\"")
        val r = ToolAuditReplay.replay(lines)
        assertEquals(1, r.digestMismatches)
        assertEquals(3, r.consistent)
        assertFalse(r.clean)
    }

    @Test
    fun `an out of order sequence is detected`() {
        val lines = events(3).map { ToolAuditReplay.line(it) }
        val r = ToolAuditReplay.replay(listOf(lines[0], lines[2], lines[1]))
        assertEquals(1, r.outOfOrder)
        assertFalse(r.clean)
    }

    @Test
    fun `the audit and replay lines are parseable NDJSON`() {
        val o = JSONObject(ToolAuditReplay.line(events(1).first()))
        assertEquals("tool-audit", o.getString("event"))
        assertEquals(1L, o.getLong("seq"))
        assertEquals(16, o.getString("digest").length)
        val r = JSONObject(ToolAuditReplay.line(ToolAuditReplay.replay(events(2).map { ToolAuditReplay.line(it) })))
        assertEquals("tool-audit-replay", r.getString("event"))
        assertEquals(2, r.getInt("events"))
        assertTrue(r.getBoolean("clean"))
    }
}
