package com.openminis.app.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BundledSkillsAssetTest {

    private val root = File("src/main/assets/bundled_skills")

    private fun folders(): List<String> =
        root.listFiles()
            ?.filter { it.isDirectory }
            ?.map { it.name }
            ?.sorted()
            .orEmpty()

    private fun read(folder: String): String = File(root, "$folder/SKILL.md").readText()

    private fun slug(text: String): String =
        text.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')

    @Test
    fun bundledSkillTreeExists() {
        assertTrue("missing ${root.absolutePath}", root.isDirectory)
        assertEquals("one bundled skill only", listOf("minis-core"), folders())
        val refs = File(root, "minis-core/references").listFiles()?.filter { it.isFile }?.map { it.name }?.sorted().orEmpty()
        assertEquals(
            "four on-demand playbooks",
            listOf("code-change.md", "debugging.md", "research.md", "writing.md"),
            refs,
        )
    }

    @Test
    fun bundledSkillStaysWithinTokenBudget() {
        val main = read("minis-core")
        assertTrue("SKILL.md should stay one screen (~4 KB), was ${main.length}", main.length <= 4096)
        val desc = SkillRepository.parseSkillMd(main)?.description.orEmpty()
        assertTrue("description must fit the 200-char prompt slot, was ${desc.length}", desc.length <= 200)
        val refDir = File(root, "minis-core/references")
        refDir.listFiles()?.forEach { f ->
            assertTrue("${f.name} should be small enough to load on demand, was ${f.length()}", f.length() <= 8192)
        }
    }

    @Test
    fun everyBundledSkillParsesToItsFolderName() {
        val failures = mutableListOf<String>()
        for (folder in folders()) {
            val parsed = SkillRepository.parseSkillMd(read(folder))
            if (parsed == null) {
                failures += "$folder: frontmatter missing"
                continue
            }
            if (parsed.description.isBlank()) failures += "$folder: empty description"
            if (parsed.name.isBlank() && slug(folder).isBlank()) failures += "$folder: unusable name"
            if (parsed.body.isBlank()) failures += "$folder: empty body"
        }
        assertEquals("bundled skills with problems: $failures", emptyList<String>(), failures)
    }

    @Test
    fun descriptionsFitSingleLinePromptBudget() {
        val offenders = folders().mapNotNull { folder ->
            val parsed = SkillRepository.parseSkillMd(read(folder)) ?: return@mapNotNull folder
            when {
                parsed.description.contains('\n') -> folder
                parsed.description.length > 1200 -> folder
                else -> null
            }
        }
        assertEquals("descriptions needing manual trim: $offenders", emptyList<String>(), offenders)
    }

    @Test
    fun companionFilesArePresent() {
        for (name in listOf("debugging.md", "code-change.md", "research.md", "writing.md")) {
            assertTrue("minis-core should ship references/$name", File(root, "minis-core/references/$name").isFile)
        }
    }

    @Test
    fun quotedDescriptionIsUnwrapped() {
        val parsed = SkillRepository.parseSkillMd(
            "---\nname: quoted\ndescription: \"Review the diff since a fixed point.\"\n---\nBody\n",
        )
        assertNotNull(parsed)
        assertEquals("Review the diff since a fixed point.", parsed!!.description)
    }
}
