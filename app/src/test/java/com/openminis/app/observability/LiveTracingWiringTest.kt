package com.openminis.app.observability

import com.openminis.app.ProductionSources
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LiveTracingWiringTest {

    private fun doc(name: String): File? = listOf(
        File("../docs/$name"),
        File("docs/$name"),
    ).firstOrNull { it.isFile }

    @Test
    fun `ChatViewModel installs the collector without evicting the JSONL sink`() {
        val src = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(src.contains("TraceLog.installLiveCollector("))
        assertTrue(src.contains("RunTraceCollector.forSession(sessionId)"))
        assertTrue(src.contains("TraceLog.shared.setSink"))
        // The install must come after setSink, in the same runCatching block.
        val sinkAt = src.indexOf("TraceLog.shared.setSink")
        val installAt = src.indexOf("TraceLog.installLiveCollector(")
        assertTrue(installAt > sinkAt)
    }

    @Test
    fun `streamed usage is attributed to a MODEL span`() {
        val src = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(src.contains("TraceLog.noteLiveUsage("))
        assertTrue(src.contains("CostAttribution.from(attemptUsage)"))
        assertTrue(src.contains("is LLMStreamChunk.Usage ->"))
    }

    @Test
    fun `TraceLog supports observers and the opt-in export`() {
        val src = ProductionSources.read("observability/TraceLog.kt")
        for (marker in listOf(
            "fun addSink(", "private fun dispatch(", "observers", "installLiveCollector(",
            "noteLiveUsage(", "exportLiveOtlpJson(",
        )) {
            assertTrue("TraceLog.kt missing $marker", src.contains(marker))
        }
    }

    @Test
    fun `the collector is a pure JVM object`() {
        for (rel in listOf(
            "observability/RunTraceCollector.kt",
            "observability/SamplingPolicy.kt",
            "observability/CostAttribution.kt",
        )) {
            val src = ProductionSources.read(rel)
            assertTrue(rel, !src.contains("import android."))
            assertTrue(rel, src.startsWith("package com.openminis.app.observability"))
        }
    }

    @Test
    fun `docs record live instrumentation and the remaining gaps`() {
        val f = doc("observability.md")
        if (f == null) return
        val src = f.readText()
        for (marker in listOf(
            "Live instrumentation", "addSink", "Cost attribution",
            "Known gaps", "opt-in",
        )) {
            assertTrue("docs/observability.md missing $marker", src.contains(marker))
        }
    }

    @Test
    fun `roadmap no longer calls live instrumentation missing`() {
        val f = doc("roadmap.md")
        if (f == null) return
        val src = f.readText()
        assertTrue(src.contains("live instrumentation"))
        assertTrue(src.contains("docs/observability.md"))
    }
}
