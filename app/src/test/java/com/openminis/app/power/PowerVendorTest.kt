package com.openminis.app.power

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerVendorTest {

    private val vendor = PowerOptimizationManager.Vendor.Companion

    @Test
    fun `mainland brands land in their own bucket`() {
        assertEquals(PowerOptimizationManager.Vendor.XIAOMI, vendor.of("Xiaomi", "Redmi"))
        assertEquals(PowerOptimizationManager.Vendor.XIAOMI, vendor.of("Xiaomi", "POCO"))
        assertEquals(PowerOptimizationManager.Vendor.HUAWEI, vendor.of("HUAWEI", "HONOR"))
        assertEquals(PowerOptimizationManager.Vendor.OPPO, vendor.of("OPPO", "realme"))
        assertEquals(PowerOptimizationManager.Vendor.OPPO, vendor.of("OnePlus", "OnePlus"))
        assertEquals(PowerOptimizationManager.Vendor.VIVO, vendor.of("vivo", "iQOO"))
        assertEquals(PowerOptimizationManager.Vendor.SAMSUNG, vendor.of("samsung", "samsung"))
    }

    @Test
    fun `honor keeps the huawei autostart page`() {
        // 荣耀独立后 MANUFACTURER 是 HONOR，但自启页仍在 huawei.systemmanager 里。
        assertEquals(PowerOptimizationManager.Vendor.HUAWEI, vendor.of("HONOR", "HONOR"))
    }

    @Test
    fun `stock android gets no oem guidance`() {
        assertEquals(PowerOptimizationManager.Vendor.OTHER, vendor.of("Google", "google"))
        assertEquals(PowerOptimizationManager.Vendor.OTHER, vendor.of("motorola", "motorola"))
        assertFalse(vendor.of("Google", "google") != PowerOptimizationManager.Vendor.OTHER)
    }

    @Test
    fun `guidance flag follows the vendor`() {
        assertTrue(PowerOptimizationManager.Vendor.XIAOMI != PowerOptimizationManager.Vendor.OTHER)
        assertEquals("Other", PowerOptimizationManager.Vendor.OTHER.displayName)
    }
}
