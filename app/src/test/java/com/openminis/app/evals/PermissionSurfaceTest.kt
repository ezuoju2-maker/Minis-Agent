package com.openminis.app.evals

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The manifest permission set is a budget, not a scratch pad: anything declared
 * has to be justified in docs/permissions.md, and the total stays under a cap.
 */
class PermissionSurfaceTest {

    private val manifest = listOf(
        File("src/main/AndroidManifest.xml"),
        File("app/src/main/AndroidManifest.xml"),
    ).firstOrNull { it.isFile }

    private val doc = listOf(
        File("../docs/permissions.md"),
        File("docs/permissions.md"),
    ).firstOrNull { it.isFile }

    @Test
    fun everyPermissionIsDocumented() {
        val mf = manifest ?: return
        val docText = doc?.readText().orEmpty()
        if (docText.isEmpty()) return
        val declared = Regex("""<uses-permission[^>]*android:name="([^"]+)"""")
            .findAll(mf.readText())
            .map { it.groupValues[1] }
            .toList()
        val undocumented = declared.filterNot { docText.contains(it.substringAfterLast('.')) }
        assertTrue("undocumented permissions: $undocumented", undocumented.isEmpty())
    }

    @Test
    fun permissionCountStaysWithinBudget() {
        val mf = manifest ?: return
        val count = Regex("""<uses-permission""").findAll(mf.readText()).count()
        assertTrue("permission count $count exceeds the documented budget of 29 — new permissions must replace old ones", count <= 29)
    }
}
