package com.openminis.app.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EnvironmentCheckTest {

    private val gb = 1024L * 1024L * 1024L

    private fun snapshot(
        sdk: Int = 33,
        abis: List<String> = listOf("arm64-v8a", "armeabi-v7a"),
        freeBytes: Long = 10 * gb,
        notifications: Boolean = true,
        postGranted: Boolean = true,
        batteryExempt: Boolean = true,
        webView: String? = "com.google.android.webview 120",
        rootfs: Boolean = true,
        shell: Boolean = true,
        lowRam: Boolean = false,
        ramMb: Long = 8192,
    ) = Snapshot(
        sdkInt = sdk,
        abis = abis,
        freeBytes = freeBytes,
        totalBytes = 64 * gb,
        notificationsEnabled = notifications,
        postNotificationsGranted = postGranted,
        ignoringBatteryOptimizations = batteryExempt,
        webViewPackage = webView,
        rootfsPresent = rootfs,
        rootfsHasShell = shell,
        isLowRamDevice = lowRam,
        deviceRamMb = ramMb,
    )

    private fun List<CheckItem>.state(id: String) = first { it.id == id }.state

    @Test
    fun `a healthy arm64 phone has no blockers`() {
        val items = EnvironmentCheck.evaluate(snapshot())
        assertTrue(items.none { it.state == CheckState.FAIL })
        assertTrue(items.none { it.state == CheckState.WARN })
        assertEquals("全部 ${items.size} 项通过", EnvironmentCheck.summary(items))
    }

    @Test
    fun `32-bit only devices are reported as blockers before the sandbox tries to load`() {
        val items = EnvironmentCheck.evaluate(snapshot(abis = listOf("armeabi-v7a", "armeabi")))
        assertEquals(CheckState.FAIL, items.state("abi"))
        assertTrue(EnvironmentCheck.summary(items).contains("项不满足"))
    }

    @Test
    fun `low storage blocks first boot`() {
        val items = EnvironmentCheck.evaluate(snapshot(freeBytes = 1 * gb))
        assertEquals(CheckState.FAIL, items.state("storage"))
        assertEquals(CheckAction.STORAGE, items.first { it.id == "storage" }.action)
    }

    @Test
    fun `notification permission missing on 13+ is a blocker`() {
        val items = EnvironmentCheck.evaluate(snapshot(sdk = 33, postGranted = false))
        assertEquals(CheckState.FAIL, items.state("notifications"))
        assertEquals(CheckAction.NOTIFICATIONS, items.first { it.id == "notifications" }.action)
    }

    @Test
    fun `notification permission is not asked for on android 12`() {
        val items = EnvironmentCheck.evaluate(snapshot(sdk = 31, postGranted = false))
        assertEquals(CheckState.OK, items.state("notifications"))
    }

    @Test
    fun `battery optimization is a suggestion, not a blocker`() {
        val items = EnvironmentCheck.evaluate(snapshot(batteryExempt = false))
        assertEquals(CheckState.WARN, items.state("battery"))
    }

    @Test
    fun `a missing rootfs is advisory because first boot installs it`() {
        val items = EnvironmentCheck.evaluate(snapshot(rootfs = false, shell = false))
        assertEquals(CheckState.WARN, items.state("rootfs"))
    }

    @Test
    fun `an extracted but shell-less rootfs is called out`() {
        val items = EnvironmentCheck.evaluate(snapshot(rootfs = true, shell = false))
        assertEquals(CheckState.WARN, items.state("rootfs"))
    }

    @Test
    fun `missing webview is a blocker for the built-in browser`() {
        val items = EnvironmentCheck.evaluate(snapshot(webView = null))
        assertEquals(CheckState.FAIL, items.state("webview"))
    }

    @Test
    fun `low ram devices get a warning with the real number`() {
        val items = EnvironmentCheck.evaluate(snapshot(lowRam = true, ramMb = 2048))
        val memory = items.first { it.id == "memory" }
        assertEquals(CheckState.WARN, memory.state)
        assertTrue(memory.detail.contains("2048"))
    }

    @Test
    fun `the accessibility switch is named instead of failing silently`() {
        val off = EnvironmentCheck.evaluate(snapshot().copy(accessibilityEnabled = false))
        val item = off.first { it.id == "accessibility" }
        assertEquals(CheckState.WARN, item.state)
        assertEquals(CheckAction.ACCESSIBILITY, item.action)

        val on = EnvironmentCheck.evaluate(snapshot())
        assertEquals(CheckState.OK, on.first { it.id == "accessibility" }.state)
    }

    @Test
    fun `a missing overlay permission is advisory, not a blocker`() {
        val items = EnvironmentCheck.evaluate(snapshot().copy(overlayGranted = false))
        val item = items.first { it.id == "overlay" }
        assertEquals(CheckState.WARN, item.state)
        assertEquals(CheckAction.OVERLAY, item.action)
        assertTrue(items.none { it.state == CheckState.FAIL })
    }
}
