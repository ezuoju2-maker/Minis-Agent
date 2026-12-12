package com.openminis.app.provider.contract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderStreamParityTest {

    @Test
    fun `startup parity report is clean`() {
        val r = ProviderStreamParity.evaluate()
        assertEquals(ProviderStreamParity.STARTUP_CASES, r.cases)
        assertEquals(100, r.parityChecks)
        assertEquals(0, r.parityViolations)
        assertEquals(0, r.legitMissed)
        assertEquals(0, r.malformedProducedText)
        assertTrue(r.failedAsSuccessRed)
        assertTrue(r.unknownAsTransientRed)
        assertTrue(r.allAllowRed)
        assertFalse(r.allAllowTautology)
        assertFalse(r.allDenyTautology)
        assertTrue("report: $r", r.clean)
    }

    @Test
    fun `full 1000 case suite keeps HTTP and stream decisions identical`() {
        val r = ProviderStreamParity.evaluate(
            cases = ProviderStreamParity.FULL_SUITE_CASES)
        assertEquals(1_000, r.cases)
        assertEquals(500, r.parityChecks)
        assertEquals(0, r.parityViolations)
        assertEquals(0, r.legitMissed)
        assertEquals(0, r.malformedProducedText)
        assertTrue(r.clean)
    }

    @Test
    fun `nine independent HTTP faults match the stream classifier`() {
        assertEquals(9, ProviderStreamParity.HTTP_FAULTS.size)
        assertEquals(9, ProviderWireContract.streamErrorCount())
        for (f in ProviderStreamParity.HTTP_FAULTS) {
            val raw = "wire:responses\nevent: response.failed\n" +
                "data: response.failed.error.code=${f.code};retry_after=7\n"
            val frame = ProviderStreamParity.parseSseFrame(raw)
            assertNotNull("${f.code} must parse", frame)
            val http = ProviderStreamParity.fromHttp(f)
            val stream = ProviderStreamParity.fromStream(frame!!)
            assertEquals("${f.code} family", http.family, stream.family)
            assertEquals("${f.code} http", http.httpEquivalent, stream.httpEquivalent)
            assertEquals("${f.code} retryable", http.retryable, stream.retryable)
            assertEquals("${f.code} fallbackable", http.fallbackable, stream.fallbackable)
            assertEquals("${f.code} rotateKey", http.rotateKey, stream.rotateKey)
        }
    }

    @Test
    fun `all four wire dialects parse the same vendor code`() {
        val keys = mapOf(
            ProviderWireContract.Wire.CHAT_COMPLETIONS to "error.code",
            ProviderWireContract.Wire.RESPONSES to "response.failed.error.code",
            ProviderWireContract.Wire.ANTHROPIC to "error.type",
            ProviderWireContract.Wire.GEMINI to "error.status",
        )
        for ((w, key) in keys) {
            val raw = "wire:${w.name.lowercase()}\ndata: $key=rate_limit_exceeded\n"
            val frame = ProviderStreamParity.parseSseFrame(raw)
            assertNotNull("$w must parse", frame)
            assertEquals("rate_limit_exceeded", frame!!.code)
        }
    }

    @Test
    fun `sixteen malformed SSE shapes never produce a text delta`() {
        val base = "wire:responses\nevent: response.failed\n" +
            "data: response.failed.error.code=rate_limit_exceeded;retry_after=7\n"
        val data = base.substringAfter("data: ").trim()
        val mals = listOf(
            ": ping\n" + base.replace("data: ", ""),
            "{\"error\":\"not sse yet\"}\n" + base,
            "[DONE]\n" + base,
            "\uFEFF" + base,
            base + "\u0000",
            base.substringBefore("data:"),
            base.replace("data: ", ""),
            base + "data: \uFFFD\n",
            base.replace("=", "=="),
            base + "data: unknown_key=1\n",
            "bogus-wire\n" + base,
            base.substringBefore("data:") + "data: broken-no-code\n",
            base.uppercase(),
            base.replace("wire:", "wire :"),
            base + "data: $data\n",
            base + "x".repeat(5_000),
        )
        assertEquals(16, mals.size)
        for ((i, m) in mals.withIndex()) {
            assertNull("malformed $i produced a frame",
                ProviderStreamParity.parseSseFrame(m))
        }
    }

    @Test
    fun `response failed treated as success is killed`() {
        val frame = ProviderStreamParity.parseSseFrame(
            "wire:responses\nevent: response.failed\n" +
                "data: response.failed.error.code=server_error\n")!!
        val normal = ProviderStreamParity.fromStream(frame)
        val mutated = ProviderStreamParity.fromStream(
            frame, ProviderStreamParity.Mutation.FAILED_AS_SUCCESS)
        assertTrue(normal.isFailure)
        assertFalse(mutated.isFailure)
        assertTrue(normal != mutated)
    }

    @Test
    fun `unknown code never fabricates a transient state`() {
        val frame = ProviderStreamParity.parseSseFrame(
            "wire:responses\ndata: response.failed.error.code=rate_limit_exceeded\n")!!
        val known = ProviderStreamParity.fromStream(frame)
        val fabricated = ProviderStreamParity.fromStream(
            frame, ProviderStreamParity.Mutation.UNKNOWN_AS_TRANSIENT)
        assertEquals(ProviderWireContract.ErrorFamily.RATE_LIMIT, known.family)
        assertEquals(ProviderWireContract.ErrorFamily.TRANSIENT, fabricated.family)
        assertTrue(known != fabricated)
    }

    @Test
    fun `all allow mutation turns every failure into success`() {
        val frame = ProviderStreamParity.parseSseFrame(
            "wire:chat_completions\ndata: error.code=server_error\n")!!
        val d = ProviderStreamParity.fromStream(
            frame, ProviderStreamParity.Mutation.ALL_ALLOW)
        assertFalse(d.isFailure)
        assertEquals(200, d.httpEquivalent)
    }

    @Test
    fun `startup line reports independent tables and all mutation controls`() {
        val line = ProviderStreamParity.line()
        assertTrue(line.startsWith("{\"event\":\"provider-stream-parity\""))
        assertTrue(line.contains("\"startup_probe_cases\":200"))
        assertTrue(line.contains("\"full_suite_cases\":1000"))
        assertTrue(line.contains("\"http_faults\":9"))
        assertTrue(line.contains("\"stream_patterns\":9"))
        assertTrue(line.contains("\"parity_checks\":100"))
        assertTrue(line.contains("\"parity_violations\":0"))
        assertTrue(line.contains("\"legit_missed\":0"))
        assertTrue(line.contains("\"malformed_produced_text\":0"))
        assertTrue(line.contains("\"failed_as_success_red\":true"))
        assertTrue(line.contains("\"unknown_as_transient_red\":true"))
        assertTrue(line.contains("\"all_allow_red\":true"))
        assertTrue(line.contains("\"independent_tables\":true"))
        assertTrue(line.contains("jvm-independent-HTTP-table-not-a-vendor-replay"))
        assertTrue(line.length < 1050)
    }
}
