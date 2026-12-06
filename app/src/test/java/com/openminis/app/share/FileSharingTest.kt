package com.openminis.app.share

import android.content.Context
import org.robolectric.RuntimeEnvironment
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class FileSharingTest {

    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    @Test
    fun `files inside the provider roots keep their own uri`() {
        val file = File(ctx.cacheDir, "shared/note.txt").apply {
            parentFile?.mkdirs()
            writeText("hello")
        }
        val uri = FileSharing.uriFor(ctx, file)
        assertTrue(uri.toString().startsWith("content://"))
        assertTrue(uri.toString().contains("note.txt"))
    }

    @Test
    fun `files outside the provider roots are copied into the share cache`() {
        // Still app-private, but outside every <paths> entry, so the provider refuses it.
        val outside = File(ctx.filesDir.parentFile, "outside/secret.bin").apply {
            parentFile?.mkdirs()
            writeText("payload")
        }
        val uri = FileSharing.uriFor(ctx, outside)
        val text = uri.toString()
        assertTrue(text.startsWith("content://"))
        assertFalse("must not fall back to file://", text.startsWith("file://"))
        assertTrue("copy must live in cache/share", text.contains("share"))
    }
}
