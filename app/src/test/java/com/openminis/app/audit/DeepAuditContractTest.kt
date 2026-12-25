package com.openminis.app.audit

import com.openminis.app.ProductionSources
import com.openminis.app.util.TextFiles
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Source-level contracts for the whole-tree audit of 2026-12-05.
 *
 * Each assertion corresponds to a defect found by reading the sources (not by a crash report),
 * so the point is that it cannot silently come back.
 */
class DeepAuditContractTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun src(rel: String) = ProductionSources.read(rel)

    @Test
    fun streamingProvidersNeverDereferenceANullBody() {
        for (file in listOf(
            "provider/anthropic/AnthropicProvider.kt",
            "provider/openai/OpenAIProvider.kt",
            "provider/gemini/GeminiProvider.kt",
        )) {
            val text = src(file)
            assertFalse("$file still forces response.body!!", text.contains("response.body!!"))
            assertTrue("$file must explain an empty body", text.contains("empty body"))
        }
    }

    @Test
    fun blobDownloadsAreArmedPerRequest() {
        val browser = src("browser/BrowserUseManager.kt")
        assertTrue(browser.contains("blobArmed.compareAndSet(true, false)"))
        assertTrue("the data: branch arms the bridge", browser.contains("jsBridge.armBlob()"))
        assertTrue(browser.contains("fun armBlob()"))
    }

    @Test
    fun subprocessProbesKeepTheSignalMask() {
        val net = src("network/ShellTransparentNet.kt")
        assertFalse("a probe must not call ProcessBuilder.start() directly", net.contains(".start()"))
        assertTrue(net.contains("SpawnSignalMask.start("))
    }

    @Test
    fun machineFacingNumbersUseAnExplicitLocale() {
        for (file in listOf(
            "sandbox/offload/DeviceOffloadHandler.kt",
            "sandbox/offload/PhotosOffloadHandler.kt",
        )) {
            val text = src(file)
            assertFalse("$file formats a decimal with the device locale",
                Regex("String\\.format\\(\"%\\.\\d+f").containsMatchIn(text))
        }
    }

    @Test
    fun largeTextReadsStopAtTheCap() {
        val logScreen = src("ui/settings/LogManagementScreen.kt")
        assertFalse("the log viewer must not read the whole file first",
            logScreen.contains("file.readText().take(100_000)"))
        assertTrue(logScreen.contains("TextFiles.readHeadChars"))
        assertTrue(src("logging/AppLogger.kt").contains("TextFiles.readHead"))
    }

    @Test
    fun boundedReaderNeverReturnsMoreThanAsked() {
        val file = temp.newFile("big.log").apply {
            writeText("x".repeat(5_000))
        }
        assertEquals(100, TextFiles.readHead(file, 100)!!.length)
        assertEquals(300, TextFiles.readHeadChars(file, 300)!!.length)
        assertEquals("", TextFiles.readHead(temp.newFile("empty.log"), 10))
        assertEquals(null, TextFiles.readHead(File(temp.root, "missing.log"), 10))
    }
}
