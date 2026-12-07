package com.openminis.app.provider

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ProviderWireContractTest {

    private val adapters = listOf(
        "provider/openai/OpenAIProvider.kt",
        "provider/anthropic/AnthropicProvider.kt",
        "provider/gemini/GeminiProvider.kt",
    )

    @Test
    fun `all three adapters delegate HTTP classification`() {
        for (p in adapters) {
            val src = ProductionSources.read(p)
            assertTrue("$p must call the shared classifier", src.contains("HttpErrorClassifier.classify("))
            assertTrue("$p still has mapHttpError", src.contains("private fun mapHttpError("))
            assertTrue("$p must not keep a private transient table", !src.contains("transientCodes"))
        }
    }

    @Test
    fun `the classifier is the single taxonomy and uses the loop policy`() {
        val src = ProductionSources.read("provider/HttpErrorClassifier.kt")
        assertTrue(src.contains("RetryPolicy.isRetryableStatus(status)"))
        assertTrue(src.contains("OPENAI_PERMANENT_503_MARKERS"))
        assertTrue(src.contains("fun category("))
        assertTrue(src.contains("fun line("))
        assertTrue(src.contains("enum class Wire"))
    }

    @Test
    fun `wire-specific error message shapes are preserved`() {
        // ContextOverflowGuard and the UI read the leading [code] prefix.
        val openai = ProductionSources.read("provider/openai/OpenAIProvider.kt")
        assertTrue(openai.contains("\"[\$statusCode] \$errorMessage\""))
        val anthropic = ProductionSources.read("provider/anthropic/AnthropicProvider.kt")
        assertTrue(anthropic.contains("\"[\$errorType] \$errorMessage\""))
        val gemini = ProductionSources.read("provider/gemini/GeminiProvider.kt")
        assertTrue(gemini.contains("Gemini API error \$statusCode"))
    }

    @Test
    fun `qoder keeps its business-code mapping and is documented as the exception`() {
        val qoder = ProductionSources.read("provider/QoderChatProvider.kt")
        assertTrue(qoder.contains("\"105\""))
        assertTrue(qoder.contains("LLMError.RateLimited()") || qoder.contains("LLMError.RateLimited"))
        val docs = listOf(File("../docs/providers.md"), File("docs/providers.md"))
            .firstOrNull { it.isFile }?.readText().orEmpty()
        if (docs.isEmpty()) return
        assertTrue(docs.contains("Qoder is deliberately not routed through the classifier"))
    }

    @Test
    fun `the protocol matrix documents all four dialects and the known gaps`() {
        val docs = listOf(File("../docs/providers.md"), File("docs/providers.md"))
            .firstOrNull { it.isFile }?.readText().orEmpty()
        if (docs.isEmpty()) return
        for (marker in listOf(
            "## The four dialects", "## Thinking / reasoning passback",
            "## Prompt caching and usage", "## HTTP error taxonomy", "## Known gaps",
            "thoughtSignature", "cache_control", "include_usage", "ProviderUsage.kt",
        )) {
            assertTrue("docs/providers.md missing $marker", docs.contains(marker))
        }
        assertTrue(docs.contains("response.failed"))
    }

    @Test
    fun `architecture points at the provider map`() {
        val docs = listOf(File("../docs/architecture.md"), File("docs/architecture.md"))
            .firstOrNull { it.isFile }?.readText().orEmpty()
        if (docs.isEmpty()) return
        assertTrue(docs.contains("docs/providers.md"))
        assertTrue(docs.contains("HttpErrorClassifier"))
    }

    @Test
    fun `the adapter set matches the classifier wire enum`() {
        assertEquals(3, HttpErrorClassifier.Wire.values().size)
        assertEquals(
            setOf("openai", "anthropic", "gemini"),
            HttpErrorClassifier.Wire.values().map { it.label }.toSet(),
        )
    }
}
