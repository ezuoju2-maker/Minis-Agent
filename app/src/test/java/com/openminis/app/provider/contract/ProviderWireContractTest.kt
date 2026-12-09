package com.openminis.app.provider.contract

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.openminis.app.provider.contract.ProviderWireContract.Capability as C
import com.openminis.app.provider.contract.ProviderWireContract.DeclaredSource as S

class ProviderWireContractTest {

    private val W = ProviderWireContract

    private fun endpoint(
        modalities: List<String>? = listOf("text", "image"),
        window: Int? = 200_000,
        source: S = S.ENDPOINT_REPORTED,
    ) = W.matrix("m1", "Acme", modalities, true, window, source)

    // ---- capability matrix --------------------------------------------------

    @Test fun `only endpoint reported modalities produce declared certainty`() {
        val m = endpoint(listOf("text", "image"))
        assertEquals(W.Certainty.DECLARED_TRUE, m.of(C.VISION).certainty)
        assertEquals(S.ENDPOINT_REPORTED, m.of(C.VISION).source)
        assertEquals(W.Certainty.DECLARED_FALSE, m.of(C.AUDIO).certainty)
    }

    @Test fun `a provider wide default stays UNKNOWN instead of being coerced to true`() {
        // LLMModel.effectiveInputModalities returns VISION_INPUT for Anthropic /
        // OpenAI. That is a guess, not a declaration; a text-only custom model
        // must NOT inherit it as "supports vision".
        val m = W.matrix("custom-llm", "Acme", null, null, null, S.ABSENT,
            providerDefaultModalities = listOf("text", "image", "pdf"))
        assertEquals(W.Certainty.UNKNOWN, m.of(C.VISION).certainty)
        assertEquals(S.PROVIDER_DEFAULT, m.of(C.VISION).source)
        assertTrue(m.of(C.VISION).note.contains("guess"))
        assertEquals(W.Certainty.UNKNOWN, m.of(C.AUDIO).certainty)
    }

    @Test fun `no modality data at all is UNKNOWN with ABSENT source`() {
        val m = W.matrix("x", "UnknownVendor", null, null, null, S.ABSENT)
        assertEquals(W.Certainty.UNKNOWN, m.of(C.VISION).certainty)
        assertEquals(S.ABSENT, m.of(C.VISION).source)
        assertEquals(S.ABSENT, m.contextSource)
        assertEquals(128_000, m.contextWindowTokens)
    }

    @Test fun `context source trust ladder is ordered`() {
        assertTrue(S.USER_OVERRIDE.trust > S.ENDPOINT_REPORTED.trust)
        assertTrue(S.ENDPOINT_REPORTED.trust > S.CATALOG.trust)
        assertTrue(S.CATALOG.trust > S.PROVIDER_DEFAULT.trust)
        assertTrue(S.PROVIDER_DEFAULT.trust > S.HEURISTIC.trust)
        assertTrue(S.HEURISTIC.trust > S.ABSENT.trust)
    }

    @Test fun `tool capability is honestly UNKNOWN because there is no single field`() {
        val m = endpoint()
        assertEquals(W.Certainty.UNKNOWN, m.of(C.TOOLS).certainty)
        assertTrue(m.of(C.TOOLS).note.contains("no single"))
    }

    @Test fun `a nullable reasoning flag maps to all three states`() {
        assertEquals(W.Certainty.DECLARED_TRUE,
            W.matrix("a", "P", null, true, null, S.ABSENT).of(C.REASONING).certainty)
        assertEquals(W.Certainty.DECLARED_FALSE,
            W.matrix("b", "P", null, false, null, S.ABSENT).of(C.REASONING).certainty)
        assertEquals(W.Certainty.UNKNOWN,
            W.matrix("c", "P", null, null, null, S.ABSENT).of(C.REASONING).certainty)
    }

    // ---- preflight ----------------------------------------------------------

    @Test fun `a declared false required capability BLOCKs`() {
        val m = endpoint(listOf("text"))
        val a = W.preflight(m, W.RequestShape(needsVision = true))
        assertEquals(W.AdmissionStatus.BLOCK, a.status)
        assertFalse(a.admitted)
        assertEquals(1, a.blockedCount)
        assertTrue(a.reasons.any { it.code == "capability-declared-false" })
    }

    @Test fun `an UNKNOWN required capability warns but does NOT block`() {
        val m = W.matrix("custom", "UnknownVendor", null, null, null, S.ABSENT)
        val a = W.preflight(m, W.RequestShape(needsVision = true, needsTools = true))
        assertEquals(W.AdmissionStatus.ALLOW_WITH_WARNING, a.status)
        assertTrue(a.admitted)
        assertEquals(2, a.unknownCount)
        assertTrue(a.reasons.all { it.code == "capability-unknown" })
        assertTrue(a.reasons.any { it.suggestion.contains("model_overrides") })
    }

    @Test fun `UNKNOWN is never silently treated as available`() {
        val m = W.matrix("custom", "Acme", null, null, null, S.ABSENT,
            providerDefaultModalities = listOf("text", "image"))
        val a = W.preflight(m, W.RequestShape(needsVision = true))
        assertEquals(W.AdmissionStatus.ALLOW_WITH_WARNING, a.status)
        assertEquals(1, a.unknownCount)
        assertTrue(a.reasons.first().suggestion.contains("UNKNOWN"))
    }

    @Test fun `a fully declared capable request is ALLOW`() {
        val m = endpoint(listOf("text", "image", "pdf"))
        val a = W.preflight(m, W.RequestShape(needsVision = true, needsPdf = true))
        assertEquals(W.AdmissionStatus.ALLOW, a.status)
        assertTrue(a.reasons.isEmpty())
        assertTrue(a.admitted)
    }

    @Test fun `estimated tokens beyond the declared window BLOCKs`() {
        val m = endpoint(listOf("text"), window = 8_000)
        val a = W.preflight(m, W.RequestShape(estimatedInputTokens = 7_500, maxOutputTokens = 2_000))
        assertEquals(W.AdmissionStatus.BLOCK, a.status)
        assertTrue(a.reasons.any { it.code == "context-window-exceeded" })
    }

    @Test fun `a guessed context window near its limit is called out`() {
        val m = W.matrix("x", "Acme", null, null, null, S.ABSENT)
        val a = W.preflight(m, W.RequestShape(estimatedInputTokens = 120_000, maxOutputTokens = 4_000))
        assertEquals(W.AdmissionStatus.ALLOW_WITH_WARNING, a.status)
        assertTrue(a.reasons.any { it.code == "context-window-guessed" })
    }

    @Test fun `an endpoint reported window near its limit is not flagged as a guess`() {
        val m = endpoint(listOf("text"), window = 200_000)
        val a = W.preflight(m, W.RequestShape(estimatedInputTokens = 180_000, maxOutputTokens = 4_000))
        assertTrue(a.reasons.none { it.code == "context-window-guessed" })
    }

    @Test fun `a request needing nothing is ALLOW even with no metadata`() {
        val m = W.matrix("x", "Unknown", null, null, null, S.ABSENT)
        assertEquals(W.AdmissionStatus.ALLOW, W.preflight(m, W.RequestShape()).status)
    }

    @Test fun `a declared false audio capability blocks an audio request`() {
        val m = endpoint(listOf("text", "image", "pdf"))
        assertEquals(W.AdmissionStatus.BLOCK,
            W.preflight(m, W.RequestShape(needsAudio = true)).status)
    }

    // ---- response contract --------------------------------------------------

    @Test fun `finish reasons from four wires map into one enum`() {
        assertEquals(W.FinishReason.STOP, W.normalizeFinish("stop"))
        assertEquals(W.FinishReason.STOP, W.normalizeFinish("end_turn"))
        assertEquals(W.FinishReason.STOP, W.normalizeFinish("STOP"))
        assertEquals(W.FinishReason.LENGTH, W.normalizeFinish("length"))
        assertEquals(W.FinishReason.LENGTH, W.normalizeFinish("max_tokens"))
        assertEquals(W.FinishReason.LENGTH, W.normalizeFinish("MAX_TOKENS"))
        assertEquals(W.FinishReason.TOOL_CALLS, W.normalizeFinish("tool_calls"))
        assertEquals(W.FinishReason.TOOL_CALLS, W.normalizeFinish("tool_use"))
        assertEquals(W.FinishReason.CONTENT_FILTER, W.normalizeFinish("SAFETY"))
        assertEquals(W.FinishReason.REFUSAL, W.normalizeFinish("refusal"))
        assertEquals(W.FinishReason.ERROR, W.normalizeFinish("incomplete"))
        assertEquals(W.FinishReason.UNKNOWN, W.normalizeFinish(null))
        assertEquals(W.FinishReason.UNKNOWN, W.normalizeFinish("brand_new_reason"))
    }

    @Test fun `postflight retains the raw vendor reason and its path`() {
        val e = W.postflight(W.Wire.ANTHROPIC, "max_tokens", "stop_reason")
        assertEquals(W.FinishReason.LENGTH, e.reason)
        assertEquals("max_tokens", e.providerReason)
        assertEquals("stop_reason", e.providerPath)
        assertEquals(W.UsageDialect.ANTHROPIC, e.dialect)
        assertFalse(e.dialect.inputIncludesCache)
    }

    @Test fun `rawRef is stable content free and never the body`() {
        val e = W.postflight(W.Wire.GEMINI, "SAFETY", "candidates[0].finishReason")
        assertEquals(16, e.rawRef.length)
        assertEquals(e.rawRef, W.postflight(W.Wire.GEMINI, "SAFETY",
            "candidates[0].finishReason").rawRef)
        assertNotEquals(e.rawRef, W.postflight(W.Wire.GEMINI, "STOP",
            "candidates[0].finishReason").rawRef)
        assertFalse(e.rawRef.contains("SAFETY"))
    }

    @Test fun `OpenAI and Gemini dialects include cache in input`() {
        assertTrue(W.UsageDialect.OPENAI_CHAT.inputIncludesCache)
        assertTrue(W.UsageDialect.OPENAI_RESPONSES.inputIncludesCache)
        assertTrue(W.UsageDialect.GEMINI.inputIncludesCache)
        assertFalse(W.UsageDialect.ANTHROPIC.inputIncludesCache)
    }

    @Test fun `a caller that forgot cache subtraction is flagged double count risk`() {
        val risky = W.postflight(W.Wire.CHAT_COMPLETIONS, "stop",
            "choices[0].finish_reason", inputIncludesCacheAlreadySubtracted = false)
        assertTrue(risky.doubleCountRisk)
        val safe = W.postflight(W.Wire.CHAT_COMPLETIONS, "stop",
            "choices[0].finish_reason")
        assertFalse(safe.doubleCountRisk)
        assertFalse(W.postflight(W.Wire.ANTHROPIC, "end_turn", "stop_reason",
            inputIncludesCacheAlreadySubtracted = false).doubleCountRisk)
    }

    @Test fun `wireOf infers dialect without inventing a capability`() {
        assertEquals(W.Wire.ANTHROPIC, W.wireOf("Anthropic", "claude-sonnet-5-5"))
        assertEquals(W.Wire.GEMINI, W.wireOf("Google", "gemini-3-pro"))
        assertEquals(W.Wire.CHAT_COMPLETIONS, W.wireOf("DeepSeek", "deepseek-v4"))
    }

    // ---- stream error parity ------------------------------------------------

    @Test fun `rate limit SSE events map to 429 and are retryable`() {
        val e = W.classifyStreamError("error", "rate_limit_error")!!
        assertEquals(W.ErrorFamily.RATE_LIMIT, e.family)
        assertEquals(429, e.httpEquivalent)
        assertTrue(e.retryable); assertTrue(e.fallbackable)
    }

    @Test fun `anthropic overloaded is a correlated capacity event`() {
        val e = W.classifyStreamError("error", "overloaded_error")!!
        assertEquals(W.ErrorFamily.CAPACITY, e.family)
        assertEquals(503, e.httpEquivalent)
        assertTrue(e.fallbackable)
    }

    @Test fun `responses server_error gets an HTTP equivalent status`() {
        val e = W.classifyStreamError("response.failed", "server_error")!!
        assertEquals(W.ErrorFamily.TRANSIENT, e.family)
        assertEquals(500, e.httpEquivalent)
    }

    @Test fun `rate_limit_exceeded is not misread as a generic transient`() {
        assertEquals(W.ErrorFamily.RATE_LIMIT,
            W.classifyStreamError("response.failed", "rate_limit_exceeded")!!.family)
    }

    @Test fun `gemini RESOURCE_EXHAUSTED is a rate limit`() {
        assertEquals(W.ErrorFamily.RATE_LIMIT,
            W.classifyStreamError("error", "RESOURCE_EXHAUSTED")!!.family)
    }

    @Test fun `terminal quota is not retryable`() {
        val e = W.classifyStreamError("error", "insufficient_quota")!!
        assertEquals(W.ErrorFamily.QUOTA, e.family)
        assertFalse(e.retryable)
    }

    @Test fun `context overflow is not fallbackable`() {
        val e = W.classifyStreamError("error", "context_length_exceeded")!!
        assertEquals(W.ErrorFamily.OVERFLOW, e.family)
        assertFalse(e.fallbackable)
    }

    @Test fun `auth and model not found families`() {
        assertEquals(W.ErrorFamily.AUTH,
            W.classifyStreamError("error", "invalid_api_key")!!.family)
        assertEquals(W.ErrorFamily.PERMANENT,
            W.classifyStreamError("error", "model_not_found")!!.family)
    }

    @Test fun `an unrecognised stream event yields null`() {
        assertEquals(null, W.classifyStreamError("message_delta", null))
        assertEquals(null, W.classifyStreamError(null, null))
    }

    @Test fun `there are nine stream error rules`() {
        assertEquals(9, W.streamErrorCount())
    }

    // ---- audit --------------------------------------------------------------

    @Test fun `admission line is parseable NDJSON and writes no prompt body`() {
        val a = W.preflight(endpoint(listOf("text")), W.RequestShape(needsVision = true))
        val j = org.json.JSONObject(W.admissionLine(a))
        assertEquals("provider-preflight", j.getString("event"))
        assertEquals("board11-1", j.getString("policy_version"))
        assertEquals("block", j.getString("status"))
        assertEquals(1, j.getInt("blocked"))
        assertEquals(200_000, j.getInt("context_window"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `response line keeps the vendor reason but no response body`() {
        val e = W.postflight(W.Wire.ANTHROPIC, "end_turn", "stop_reason")
        val j = org.json.JSONObject(W.responseLine(e))
        assertEquals("provider-postflight", j.getString("event"))
        assertEquals("end_turn", j.getString("provider_reason"))
        assertEquals("stop_reason", j.getString("provider_path"))
        assertEquals("stop", j.getString("reason"))
        assertEquals("anthropic", j.getString("usage_dialect"))
        assertFalse(j.getBoolean("double_count_risk"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `stream error line is parseable`() {
        val j = org.json.JSONObject(W.streamErrorLine(
            W.classifyStreamError("error", "overloaded_error")!!))
        assertEquals("provider-stream-error", j.getString("event"))
        assertEquals("capacity", j.getString("family"))
        assertEquals(503, j.getInt("http_equivalent"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `audit reports the vocabulary sizes`() {
        val j = org.json.JSONObject(W.audit())
        assertEquals(9, j.getInt("capabilities"))
        assertEquals(3, j.getInt("certainties"))
        assertEquals(9, j.getInt("stream_error_rules"))
        assertTrue(j.getInt("finish_values") >= 20)
        assertEquals("board11-1", j.getString("policy_version"))
    }

    @Test fun `sha256 is 64 lowercase hex`() {
        val h = W.sha256Hex("abc")
        assertEquals(64, h.length)
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", h)
    }

    @Test fun `fnv is fixed width and stable`() {
        val a = W.fnv("abc")
        assertEquals(16, a.length)
        assertEquals(a, W.fnv("abc"))
        assertNotEquals(a, W.fnv("abd"))
    }

    // ---- wiring -------------------------------------------------------------

    @Test fun `the contract stays pure JVM`() {
        val s = ProductionSources.read("provider/contract/ProviderWireContract.kt")
        assertFalse(s.contains("import android."))
        assertFalse(s.contains("import org.json"))
        assertTrue(s.contains("fun preflight("))
        assertTrue(s.contains("fun postflight("))
        assertTrue(s.contains("fun classifyStreamError("))
        assertTrue(s.contains("security_boundary"))
    }

    @Test fun `the native wiring sites are present`() {
        val vm = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(vm.contains("wireContract.preflight(candidateMatrix, requestShape)"))
        assertTrue(vm.contains("ProviderWireContract.RequestShape(needsTools = true)"))
        assertTrue(vm.contains("if (!admission.admitted) continue"))
        assertTrue(vm.contains("ModelAccessSurfaceContract.line("))
        assertTrue(vm.contains("ProviderResilience.observe("))
        assertTrue(vm.contains("resilience.decide(providerKey)"))
        assertTrue(vm.contains("breaker.mustFallback"))
        assertTrue(vm.contains("ProviderWireContract.postflight(") ||
            vm.contains("titleWire.postflight("))
        assertTrue(vm.contains("classifyStreamError(chunk.stopReason, null)"))
        assertTrue(vm.contains("import com.openminis.app.data.model.effectiveInputModalities"))
    }

    @Test fun `the provider docs gained the board 11 contract section`() {
        val doc = listOf(java.io.File("../docs/providers.md"),
            java.io.File("docs/providers.md")).firstOrNull { it.isFile } ?: return
        val s = doc.readText()
        assertTrue(s.contains("## Model access contract (board 11)"))
        assertTrue(s.contains("20 capabilities: 12 PROVIDED / 2 PARTIAL"))
        assertTrue(s.contains("UNKNOWN is never coerced to TRUE"))
    }
}
