package com.openminis.app.ui.settings

import com.openminis.app.data.repository.ProviderRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ProviderDetailHiddenModelsTest {

    private val src = File("src/main/java/com/openminis/app/ui/settings/ProviderDetailScreen.kt").readText()
    private val models = src
        .substringAfter("DetailLabel(\"模型")
        .substringBefore("Spacer(Modifier.height(18.dp))")

    @Test
    fun `models come straight from the repository, grouped by brand and collapsed first`() {
        assertTrue(src.contains("val entries = providerRepository.entriesFor(instance.id)"))
        assertTrue(models.contains("modelEntries.groupBy"))
        assertTrue("one collapsible header per brand", models.contains("BrandGroupRow("))
        assertTrue("models render under the expanded brand", models.contains("ModelLeafRow("))
        assertTrue("groups start collapsed", src.contains("mutableStateOf(emptySet<String>())"))
        assertTrue("header carries the model count", src.contains("\"\$count 个模型\""))
    }

    @Test
    fun `mode presets live in their own group after the model brands`() {
        assertTrue("modes are split out before grouping", models.contains("ModelBrands.modeLabel("))
        assertTrue(models.contains("ModelBrands.modeBrand()"))
        assertTrue("mode group counts modes, not models", models.contains("\"\$count 个模式\""))
    }

    @Test
    fun `logos fall back to the brand initial when no artwork exists`() {
        val brand = File("src/main/java/com/openminis/app/ui/settings/ModelBrand.kt").readText()
        assertTrue(brand.contains("fun ModelLogo("))
        assertTrue("letter fallback", brand.contains("brand.initial"))
        assertTrue("known brands carry drawable logos", brand.contains("R.drawable.mlogo_deepseek"))
        assertTrue(
            "duplicate model names get a distinguishing tag",
            src.contains("fun modelBadge(") && src.contains("duplicateNames"),
        )
    }

    @Test
    fun `hidden models stay listed but dimmed instead of disappearing`() {
        assertTrue(models.contains("alpha(if (entry.isHidden) 0.45f else 1f)"))
        assertFalse("no separate hidden sub-group any more", src.contains("hiddenExpanded"))
    }

    @Test
    fun `long press offers hide and delete for every model`() {
        assertTrue(
            Regex("""providerRepository\.updateEntry\(\s*entry\.copy\(isHidden = !entry\.isHidden\),?\s*\)""")
                .containsMatchIn(src),
        )
        assertTrue(
            "delete is not custom-only",
            Regex("""onClick = \{\s*menuEntryId = null\s*entryToDelete = entry""").containsMatchIn(models),
        )
        assertTrue(src.contains("providerRepository.removeEntry(e.id)"))
    }

    @Test
    fun `removeEntry deletes any entry and the absence grace is unchanged`() {
        assertEquals(7L * 24 * 60 * 60 * 1000, ProviderRepository.MODEL_ABSENCE_GRACE_MS)
        val repo = File("src/main/java/com/openminis/app/data/repository/ProviderRepository.kt").readText()
        val remove = repo.substringAfter("fun removeEntry(entryId: String)")
            .substringBefore("// --- Model Group management")
        assertFalse("removeEntry deletes any entry", remove.contains("isCustom"))
    }

    @Test
    fun `the new strings exist in every locale folder and no existing strings xml carries them`() {
        val folders = File("src/main/res").listFiles()!!.filter { File(it, "strings.xml").exists() }
        assertTrue(folders.size >= 23)
        folders.forEach { d ->
            val f = File(d, "strings_hidden_models.xml")
            assertTrue("missing ${f.path}", f.exists())
            val text = f.readText()
            assertTrue(text.contains("name=\"provider_detail_hidden_models_group\">"))
            assertTrue(text.contains("%1\$d"))
            assertTrue(text.contains("name=\"provider_detail_delete_api_model_confirm\">"))
            assertTrue(text.contains("%1\$s"))
            assertFalse(File(d, "strings.xml").readText().contains("provider_detail_hidden_models_group"))
        }
    }
}
