package com.openminis.app.sandbox

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 无障碍服务的第一条提示就是"去设置里打开某某"。名字写错的时候，用户在设置里根本找不到
 * 那一项，只能看到"服务未运行"。这几处文案曾经还写着改名前的应用名。
 */
class AccessibilityBrandCopyTest {

    @Test
    fun `accessibility help text names this app`() {
        val src = ProductionSources.read("sandbox/offload/AccessibilityOffloadHandler.kt")
        assertFalse("help text still names a previous product", src.contains("DeepSeek"))
        assertTrue(src.contains("Settings → Accessibility"))
    }

    @Test
    fun `the offload stub and the documents root use the same product name`() {
        assertFalse(ProductionSources.read("sandbox/HandlerStub.kt").contains("DeepSeek"))
        assertFalse(ProductionSources.read("providers/MinisDocumentsProvider.kt").contains("DeepSeek"))
    }

    @Test
    fun `vendor names are untouched`() {
        // DeepSeek 是一个模型厂商，这里只清应用自己的品牌残留，不能顺手把厂商名改掉。
        assertTrue(ProductionSources.read("data/model/LLMModel.kt").contains("DeepSeek"))
    }
}
