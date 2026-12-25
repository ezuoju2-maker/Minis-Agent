package com.openminis.app.accessibility

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * How Android records "this accessibility service is on" differs by OEM:
 * `pkg/.Class`, `pkg/full.Class`, sometimes both, sometimes with stray spaces.
 * The permission screen used to compare a single spelling, so on devices that
 * write the other one it reported "off" while the service was actually running —
 * users then see a feature that "suddenly stopped working".
 */
class AccessibilityServiceEnabledTest {

    private val pkg = "com.openminis.app"
    private val cls = "com.openminis.app.accessibility.MinisAccessibilityService"

    @Test
    fun `full component form is recognised`() {
        assertTrue(AccessibilityRecoveryManager.isServiceEnabled("$pkg/$cls", pkg, cls))
    }

    @Test
    fun `short component form is recognised`() {
        assertTrue(
            AccessibilityRecoveryManager.isServiceEnabled(
                "$pkg/.accessibility.MinisAccessibilityService", pkg, cls,
            ),
        )
    }

    @Test
    fun `our service is found among other services and stray spaces`() {
        val value = "com.android.talkback/com.android.talkback.TalkBackService : $pkg/$cls"
        assertTrue(AccessibilityRecoveryManager.isServiceEnabled(value, pkg, cls))
    }

    @Test
    fun `another app's service never counts as ours`() {
        assertFalse(
            AccessibilityRecoveryManager.isServiceEnabled(
                "com.other.app/com.other.app.accessibility.MinisAccessibilityService", pkg, cls,
            ),
        )
    }

    @Test
    fun `a missing or empty setting means not enabled`() {
        assertFalse(AccessibilityRecoveryManager.isServiceEnabled(null, pkg, cls))
        assertFalse(AccessibilityRecoveryManager.isServiceEnabled("", pkg, cls))
        assertFalse(AccessibilityRecoveryManager.isServiceEnabled("com.other/com.other.Svc", pkg, cls))
    }
}
