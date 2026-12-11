package com.openminis.app.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PreinstalledToolDirectoryTest {

    @Test
    fun `the security matrix has the researched rows`() {
        // 58 research rows expanded into 63 concrete rows: combined entries
        // (grype/syft, sherlock/holehe/maigret) split, plus Falco and sslscan.
        assertEquals(63, PreinstalledToolDirectory.SECURITY_MATRIX.size)
        assertEquals(PreinstalledToolDirectory.SECURITY_MATRIX_ROWS,
            PreinstalledToolDirectory.SECURITY_MATRIX.size)
    }

    @Test
    fun `the directory audit is clean`() {
        val a = PreinstalledToolDirectory.audit()
        assertTrue("problems: ${a.problems}", a.clean)
        assertTrue(a.rows > 58)
    }

    @Test
    fun `all 13 security subdomains are present`() {
        val d = PreinstalledToolDirectory.securitySubdomains()
        assertTrue("got $d", d.size >= 13)
        for (name in listOf("recon", "web", "exploit", "password", "traffic", "forensics",
            "reverse", "wireless", "cloud", "osint", "defense", "ctf", "tls")) {
            assertTrue("missing $name", d.contains(name))
        }
    }

    @Test
    fun `declared readiness and device verification are separate numbers`() {
        val a = PreinstalledToolDirectory.availability()
        assertTrue(a.declaredReadyRate > 0.0)
        assertEquals(0.0, a.verifiedRate, 0.0)
        assertEquals(0, a.verifiedOnDevice)
        assertFalse("names are not evidence of a working tool", a.evidenceComplete)
        assertTrue(PreinstalledToolDirectory.line().contains("\"verification_status\":\"unverified\""))
        assertTrue(PreinstalledToolDirectory.line().contains("\"verified_rate\":0.000"))
    }

    @Test
    fun `an unavailable engine is routed remote instead of being left as a working name`() {
        val m = PreinstalledToolDirectory.byName("masscan")!!
        assertEquals(PreinstalledToolDirectory.Verdict.UNAVAILABLE, m.verdict)
        assertTrue(m.remoteOffload)
        assertTrue(m.command.isEmpty())
        assertTrue(m.describe().contains("REMOTE-ONLY"))
        assertTrue(m.describe().contains("do not try locally"))
        for (r in PreinstalledToolDirectory.ALL.filter {
            it.verdict == PreinstalledToolDirectory.Verdict.UNAVAILABLE
        }) {
            assertTrue("${r.name} has no route",
                r.remoteOffload || r.alternative.isNotBlank())
        }
    }

    @Test
    fun `no tool that needs a raw socket is claimed runnable`() {
        // If one were added as RUNNABLE, audit() would report
        // raw-socket-tool-claimed-runnable and the whole directory is untrustworthy.
        assertFalse(PreinstalledToolDirectory.ALL.any {
            it.verdict == PreinstalledToolDirectory.Verdict.RUNNABLE &&
                it.capability == PreinstalledToolDirectory.Capability.RAW_SOCKET
        })
    }

    @Test
    fun `nmap is connect-only, never a SYN scan`() {
        val n = PreinstalledToolDirectory.byName("nmap")!!
        assertEquals(PreinstalledToolDirectory.Verdict.DEGRADED, n.verdict)
        assertTrue(n.command.contains("-sT"))
        assertTrue(n.command.contains("--unprivileged"))
        assertFalse(n.command.contains("-sS"))
        assertEquals(PreinstalledToolDirectory.Capability.RAW_SOCKET, n.capability)
    }

    @Test
    fun `unverified arm64 supply is honestly labelled`() {
        for (name in listOf("Ghidra", "YARA", "kube-bench", "SageMath", "Zeek", "rustscan")) {
            val r = PreinstalledToolDirectory.byName(name)!!
            assertEquals("$name verdict", PreinstalledToolDirectory.Verdict.UNVERIFIED, r.verdict)
            assertTrue("$name supply must say unverified, got ${r.supply}",
                r.supply.contains("unverified", ignoreCase = true))
        }
    }

    @Test
    fun `the high-value cloud and supply-chain tools are present`() {
        for (name in listOf("grype", "syft", "osv-scanner", "checkov", "prowler", "trivy")) {
            val r = PreinstalledToolDirectory.byName(name)
            assertTrue("$name missing", r != null)
            assertEquals("$name should be runnable", PreinstalledToolDirectory.Verdict.RUNNABLE,
                r!!.verdict)
        }
    }

    @Test
    fun `a deprecated standalone tool is not silently shipped`() {
        val t = PreinstalledToolDirectory.byName("tfsec")!!
        assertEquals(PreinstalledToolDirectory.Verdict.UNAVAILABLE, t.verdict)
        assertTrue(t.alternative.contains("checkov"))
    }

    @Test
    fun `search is deterministic and name-case-insensitive`() {
        val a = PreinstalledToolDirectory.search("grype sbom vulnerability", 6)
        val b = PreinstalledToolDirectory.search("grype sbom vulnerability", 6)
        assertEquals(a.map { it.row.name to it.score }, b.map { it.row.name to it.score })
        assertTrue(a.any { it.row.name == "grype" })
        assertEquals("grype", PreinstalledToolDirectory.byName("GRYPE")?.name)
        assertTrue(PreinstalledToolDirectory.search("zzzznotatool", 6).isEmpty())
        assertTrue(PreinstalledToolDirectory.search("tool", 6).isEmpty())
    }

    @Test
    fun `a security query finds a concrete runnable command`() {
        val hits = PreinstalledToolDirectory.search("nuclei template scan", 6)
        assertTrue(hits.isNotEmpty())
        val n = hits.first { it.row.name == "nuclei" }
        assertTrue(n.row.describe().contains("nuclei -u"))
    }

    @Test
    fun `the NDJSON export is one bounded line per row`() {
        val lines = PreinstalledToolDirectory.toJsonl().lines()
        assertEquals(PreinstalledToolDirectory.ALL.size, lines.size)
        for (l in lines) {
            assertFalse(l.contains("\n"))
            assertTrue(l.startsWith("{\"tool\":\""))
            assertTrue(l.contains("\"verified_on_device\":false"))
        }
        assertTrue(PreinstalledToolDirectory.line().contains("\"security_subdomains\":13"))
    }

    @Test
    fun `the shipping inventory is merged, not duplicated`() {
        val names = PreinstalledToolDirectory.ALL.map { it.name.lowercase() }
        assertEquals(names.size, names.distinct().size)
        assertTrue(PreinstalledToolDirectory.byName("ffuf") != null)
        assertTrue(PreinstalledToolDirectory.byName("duckdb") != null)
        assertTrue(PreinstalledToolDirectory.byName("tesseract") != null)
        assertTrue(PreinstalledToolDirectory.availability().remoteOffload > 0)
    }
}
