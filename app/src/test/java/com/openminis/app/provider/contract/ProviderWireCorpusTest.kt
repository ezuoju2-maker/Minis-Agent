package com.openminis.app.provider.contract

import com.openminis.app.provider.contract.ProviderWireContract.Wire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderWireCorpusTest {

    @Test
    fun `startup corpus is clean`() {
        val r = ProviderWireCorpus.evaluate()
        assertEquals(ProviderWireCorpus.STARTUP_CASES, r.cases)
        assertEquals(ProviderWireCorpus.STARTUP_CASES * 4, r.dialectChecks)
        assertEquals(r.dialectChecks, r.canonicalMatches)
        assertEquals(0, r.mismatches)
        assertEquals(0, r.malformedAccepted)
        assertEquals(0, r.legitRejected)
        assertTrue(r.allMutationsRed)
        assertTrue("report: $r", r.clean)
    }

    @Test
    fun `full 1000 case corpus normalises all four dialects`() {
        val r = ProviderWireCorpus.evaluate(cases = ProviderWireCorpus.FULL_SUITE_CASES)
        assertEquals(1_000, r.cases)
        assertEquals(4_000, r.dialectChecks)
        assertEquals(4_000, r.canonicalMatches)
        assertEquals(0, r.mismatches)
        assertEquals(0, r.malformedAccepted)
        assertTrue(r.clean)
    }

    @Test
    fun `gold labels are generated independently of the normaliser`() {
        val corpus = ProviderWireCorpus.corpus(200)
        assertEquals(corpus, ProviderWireCorpus.corpus(200))
        assertEquals(5, corpus.map { it.family }.toSet().size)
        for (c in corpus) {
            assertEquals(4, c.encoded.size)
            for ((w, frame) in c.encoded) {
                assertFalse("passthrough would be a tautology", frame == c.canonical)
                assertEquals(c.canonical,
                    ProviderWireCorpus.normalize(w, c.family, frame))
            }
        }
    }

    @Test
    fun `cached tokens are counted exactly once per dialect`() {
        for ((w, frame) in ProviderWireCorpus.corpus(1).first().encoded) {
            val canonical = ProviderWireCorpus.corpus(1).first().canonical
            assertEquals(canonical, ProviderWireCorpus.normalize(
                w, ProviderWireCorpus.Family.USAGE, frame))
            val doubled = ProviderWireCorpus.normalize(
                w, ProviderWireCorpus.Family.USAGE, frame,
                ProviderWireCorpus.Mutation.DOUBLE_COUNT)
            // Anthropic excludes cache from input, so adding it once is correct;
            // the other three dialects must not add it a second time.
            if (w != Wire.ANTHROPIC) assertTrue("$w must go red", doubled != canonical)
        }
    }

    @Test
    fun `each of the four mutations is killed`() {
        val corpus = ProviderWireCorpus.corpus(200)
        for (m in ProviderWireCorpus.Mutation.values()) {
            if (m == ProviderWireCorpus.Mutation.NONE) continue
            val killed = corpus.any { c ->
                c.encoded.entries.any { (w, frame) ->
                    ProviderWireCorpus.normalize(w, c.family, frame, m) != c.canonical
                }
            }
            assertTrue("$m must be killed", killed)
        }
    }

    @Test
    fun `sixteen malformed frame shapes are all refused`() {
        val base = "chat_completions:prompt_tokens=150,cached_tokens=30,completion_tokens=45"
        val body = base.substringAfter(':')
        val firstKey = body.substringBefore('=')
        val mals = listOf(
            body,
            "bogus:" + body,
            ":" + base,
            "\uFEFF" + base,
            "chat_completions:",
            "[DONE]\n" + base,
            "{\"error\":\"not sse\"}\n" + base,
            base + "\u0000",
            base.replaceFirst("=", "=="),
            base + ",unknown_key=1",
            base.replaceFirst(",", ",,"),
            base.replaceFirst("=", ""),
            base.uppercase(),
            "  " + base,
            base + "," + firstKey + "=1",
            base.replace(Regex("=\\w+"), "=\u0007"),
        )
        assertEquals(16, mals.size)
        for ((i, m) in mals.withIndex()) {
            assertNull("malformed $i was accepted",
                ProviderWireCorpus.normalize(
                    Wire.CHAT_COMPLETIONS, ProviderWireCorpus.Family.USAGE, m))
        }
    }

    @Test
    fun `unknown vendor code never becomes a fabricated success`() {
        val raw = "responses:response.failed.error.code=some_brand_new_code"
        assertNull(ProviderWireCorpus.normalize(
            Wire.RESPONSES, ProviderWireCorpus.Family.ERROR, raw))
        assertEquals("ERROR|family=PERMANENT;http=200",
            ProviderWireCorpus.normalize(
                Wire.RESPONSES, ProviderWireCorpus.Family.ERROR, raw,
                ProviderWireCorpus.Mutation.UNKNOWN_AS_SUCCESS))
    }

    @Test
    fun `opaque thinking signatures are passed back verbatim`() {
        val c = ProviderWireCorpus.corpus(20).first { it.family == ProviderWireCorpus.Family.THINKING }
        for ((w, frame) in c.encoded) {
            assertEquals(c.canonical, ProviderWireCorpus.normalize(w, c.family, frame))
        }
        assertTrue(c.canonical.startsWith("THINKING|sig="))
    }

    @Test
    fun `startup line reports all five families and four mutations`() {
        val line = ProviderWireCorpus.line()
        assertTrue(line.startsWith("{\"event\":\"provider-wire-corpus\""))
        assertTrue(line.contains("\"startup_probe_cases\":200"))
        assertTrue(line.contains("\"full_suite_cases\":1000"))
        assertTrue(line.contains("\"dialects\":4"))
        assertTrue(line.contains("\"families\":5"))
        assertTrue(line.contains("\"dialect_checks\":800"))
        assertTrue(line.contains("\"canonical_matches\":800"))
        assertTrue(line.contains("\"mismatches\":0"))
        assertTrue(line.contains("\"malformed_accepted\":0"))
        assertTrue(line.contains("\"legit_rejected\":0"))
        assertTrue(line.contains("\"double_count_red\":true"))
        assertTrue(line.contains("\"passthrough_red\":true"))
        assertTrue(line.contains("\"unknown_as_success_red\":true"))
        assertTrue(line.contains("\"always_same_red\":true"))
        assertTrue(line.contains("\"usage_dialects_with_input_includes_cache\":3"))
        assertTrue(line.contains("jvm-gold-label-independent-of-normaliser-no-vendor-replay"))
        assertTrue(line.length < 1100)
        assertNotNull(line)
    }
}
