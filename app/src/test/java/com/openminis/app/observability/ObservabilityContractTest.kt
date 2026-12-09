package com.openminis.app.observability

import com.openminis.app.ProductionSources
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ObservabilityContractTest {

    @Test
    fun `the span tree owns retry semantics and bounds`() {
        val s = ProductionSources.read("observability/RunTrace.kt")
        assertTrue(s.contains("enum class SpanKind"))
        assertTrue(s.contains("fun retry("))
        assertTrue(s.contains("SpanStatus.ERROR"))
        assertTrue(s.contains("maxSpans"))
        assertTrue(s.contains("fun toNdjson()"))
        assertTrue(s.contains("inner class SpanHandle"))
    }

    @Test
    fun `W3C propagation and redaction are separate pure objects`() {
        val c = ProductionSources.read("observability/TraceContext.kt")
        assertTrue(c.contains("parseTraceparent"))
        assertTrue(c.contains("toTraceparent"))
        val r = ProductionSources.read("observability/TraceRedaction.kt")
        assertTrue(r.contains("SENSITIVE_KEYS"))
        assertTrue(r.contains("SAFE_KEYS"))
        assertTrue(r.contains("MAX_ATTRIBUTES"))
        assertTrue(r.contains("fun redact("))
    }

    @Test
    fun `the OTLP exporter gained a parent aware overload without losing the legacy one`() {
        val s = ProductionSources.read("observability/otlp/OtlpTrace.kt")
        assertTrue(s.contains("fun toOtlpJson(spans: List<RunSpan>"))
        assertTrue(s.contains("fun toOtlpJson(\n        events: List<TraceEvent>") || s.contains("fun toOtlpJson(events: List<TraceEvent>"))
        assertTrue(s.contains("parentSpanId"))
        assertTrue(s.contains("error.type"))
    }

    @Test
    fun `TraceLog keeps every original method and adds the migration bridge`() {
        val s = ProductionSources.read("observability/TraceLog.kt")
        for (marker in listOf(
            "fun emit(", "fun since(", "fun ofTurn(", "fun failures()",
            "fun toNdjson()", "fun clear()", "fun setSink(",
            "fun toRunTrace(", "fun exportOtlpRunJson(", "buildLegacySpans(",
        )) {
            assertTrue("TraceLog missing $marker", s.contains(marker))
        }
    }

    @Test
    fun `the docs describe the model the wiring matrix and the known gaps`() {
        val f = listOf(File("../docs/observability.md"), File("docs/observability.md"))
            .firstOrNull { it.isFile } ?: return
        val d = f.readText()
        for (marker in listOf(
            "## The model", "## W3C context and GenAI attributes",
            "## Redaction and bounds", "## The migration bridge",
            "## Wiring matrix (boards 1", "## Known gaps",
            "retry", "traceparent", "SENSITIVE_KEYS", "toRunTrace",
        )) {
            assertTrue("docs/observability.md missing $marker", d.contains(marker))
        }
    }

    @Test
    fun `architecture and roadmap point at the run trace`() {
        val a = listOf(File("../docs/architecture.md"), File("docs/architecture.md"))
            .firstOrNull { it.isFile }?.readText().orEmpty()
        if (a.isNotEmpty()) {
            assertTrue(a.contains("docs/observability.md"))
            assertTrue(a.contains("RunTrace"))
        }
        val r = listOf(File("../docs/roadmap.md"), File("docs/roadmap.md"))
            .firstOrNull { it.isFile }?.readText().orEmpty()
        if (r.isNotEmpty()) {
            assertTrue(r.contains("docs/observability.md"))
            assertTrue(r.contains("partly done"))
        }
    }
}
