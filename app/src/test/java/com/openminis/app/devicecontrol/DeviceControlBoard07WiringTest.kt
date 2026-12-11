package com.openminis.app.devicecontrol

import com.openminis.app.ProductionSources
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The board-07 objects must sit on the shipped paths, not only in tests. */
class DeviceControlBoard07WiringTest {

    @Test
    fun `the restricted settings gate starts at android 13`() {
        val s = ProductionSources.read("accessibility/RestrictedSettingsManager.kt")
        assertTrue(s.contains("Build.VERSION_CODES.TIRAMISU"))
        assertTrue(s.contains("MIN_RESTRICTED_SDK"))
        assertFalse("API 34 missed Android 13 side-loaded installs", s.contains("UPSIDE_DOWN_CAKE"))
    }

    @Test
    fun `the accessibility service reports health liveness and a whole-tree fingerprint`() {
        val s = ProductionSources.read("accessibility/MinisAccessibilityService.kt")
        for (marker in listOf(
            "A11yHealthMonitor.onServiceConnected()",
            "A11yHealthMonitor.onServiceLost()",
            "A11yHealthMonitor.onTransientUnbind()",
            "override fun onUnbind(intent: Intent?): Boolean",
            "fun uiChangeSequence(): Long",
            "fun isDeviceInteractive(): Boolean",
            "fun treeFingerprint(): String",
            "fun windowForest(): List<Map<String, Any?>>",
            "DEVICE_NOT_INTERACTIVE",
            "TreeFingerprint.of(refs)",
        )) assertTrue("service missing $marker", s.contains(marker))
    }

    @Test
    fun `service metadata observes click text and scroll events`() {
        val f = File("src/main/res/xml/minis_accessibility_service.xml")
        assertTrue("missing ${f.absolutePath}", f.exists())
        val s = f.readText()
        for (marker in listOf(
            "typeViewClicked", "typeViewScrolled", "typeViewTextChanged",
            "typeWindowStateChanged", "canPerformGestures=\"true\"",
            "android:notificationTimeout=\"100\"",
        )) assertTrue("service config missing $marker", s.contains(marker))
    }

    @Test
    fun `the a11y cli puts the new objects on its execution path`() {
        val s = ProductionSources.read("sandbox/offload/AccessibilityOffloadHandler.kt")
        for (marker in listOf(
            "A11yHealthMonitor.evaluate(",
            "A11yHealthMonitor.snapshot()",
            "ObservationSanitizer.redact(",
            "interactiveIndex.publish(",
            "TreeFingerprint.of(refs)",
            "WaitPolicy.settle(",
            "journal.record(",
            "UiActionRisk.decide(",
            "GoalVerifier.verify(",
            "goalSub(args)",
            "journalSub(args)",
            "\"frameId\"",
            "\"treeFingerprint\"",
            "\"actionCode\"",
            "\"beforeFingerprint\"",
            "\"hitVerified\"",
            "\"visualFallback\"",
            "DENIED_BY_POLICY",
            "svc.uiChangeSequence()",
            "private fun treeSignature(svc: MinisAccessibilityService): String",
        )) assertTrue("a11y cli missing $marker", s.contains(marker))
    }

    @Test
    fun `device control core stays pure jvm`() {
        for (f in ProductionSources.allKotlinFiles().filter { it.path.contains("/devicecontrol/") }) {
            assertFalse("${f.name} imports Android", f.readText().contains("import android."))
        }
    }
}
