package com.openminis.app.ui.settings

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「管理」标签页只保留名称 + 模型数两列信息，且不再有加号、导入入口和分组标题。
 * 这些是产品约束，用源码形态守住，避免后续又被加回去。
 */
class ProviderListDividerTest {

    private val src = ProductionSources.read("ui/settings/ProviderListScreen.kt")

    @Test
    fun `manage tab renders one compact row per provider`() {
        assertTrue(src.contains("private fun ManageTab("))
        assertTrue(src.contains("CompactProviderRow("))
        assertTrue(src.contains("个模型"))
    }

    @Test
    fun `compact row only carries the name and the model count`() {
        val row = src.substringAfter("private fun CompactProviderRow(")
            .substringBefore("@Composable")
        assertFalse("row must not echo the credential", row.contains("apiKey"))
        assertFalse("row must not show the provider type", row.contains("providerType"))
        assertFalse("row must not render a status dot", row.contains("CircleShape"))
        assertTrue(row.contains("label"))
    }

    @Test
    fun `the plus button and the import entry are gone from the page`() {
        assertFalse(src.contains("R.string.provider_list_add_provider"))
        assertFalse(src.contains("导入配置文件"))
        assertFalse(src.contains("importLauncher"))
    }

    @Test
    fun `swipe still edits and deletes a provider`() {
        assertTrue(src.contains("SwipeRowActions("))
        assertTrue(src.contains("onDeleteRequest(instance)"))
        assertTrue(src.contains("onProviderClick(instance.id)"))
    }
}
