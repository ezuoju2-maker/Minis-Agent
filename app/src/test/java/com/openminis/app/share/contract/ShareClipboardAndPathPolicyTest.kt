package com.openminis.app.share.contract

import com.openminis.app.ProductionSources
import com.openminis.app.share.contract.ShareClipboardPolicy.ApiBranch
import com.openminis.app.share.contract.ShareClipboardPolicy.Family
import com.openminis.app.share.contract.ShareClipboardPolicy.Verdict as ClipVerdict
import com.openminis.app.share.contract.SharePathPolicy.Risk as PathRisk
import com.openminis.app.share.contract.SharePathPolicy.Verdict as PathVerdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ShareClipboardAndPathPolicyTest {

    private val C = ShareClipboardPolicy
    private val P = SharePathPolicy

    // ---- clipboard matrix ---------------------------------------------------

    @Test fun `clipboard surface constants`() {
        assertEquals(3, C.COPY_METHODS)
        assertEquals(20, C.CLIPDATA_NEWPLAINTEXT_HITS)
        assertEquals(16, C.CLIPDATA_NEWPLAINTEXT_FILES)
        assertEquals(0, C.SENSITIVE_FLAG_HITS_BEFORE_FIX)
        assertEquals(5, C.CREDENTIAL_FAMILIES)
        assertEquals(33, C.API_33)
        assertEquals(200_000, C.MAX_CLASSIFIED_CHARS)
    }

    @Test fun `both api branches use the same official extra key`() {
        // ClipDescription.EXTRA_IS_SENSITIVE resolves to this literal on
        // API 33+; on older compile SDKs only the literal is available.
        assertEquals("android.content.extra.IS_SENSITIVE", C.EXTRA_NAME_API_33)
        assertEquals(C.EXTRA_NAME_API_33, C.EXTRA_NAME_LEGACY)
    }

    @Test fun `five credential families`() {
        assertEquals(5, Family.values().size)
        assertEquals(5, C.rules().size)
        assertEquals(3, ClipVerdict.values().size)
        assertEquals(2, ApiBranch.values().size)
    }

    @Test fun `clean text keeps the plain clipboard`() {
        val d = C.plainSample()
        assertEquals(ClipVerdict.PLAIN, d.verdict)
        assertEquals(ApiBranch.API_33_PLUS, d.apiBranch)
        assertFalse(d.maskPreview)
        assertTrue(d.families.isEmpty())
        assertEquals("no-credential-shape-keep-plain-clipboard", d.reason)
    }

    @Test fun `credential text is masked`() {
        val d = C.sensitiveSample()
        assertEquals(ClipVerdict.SENSITIVE, d.verdict)
        assertTrue(d.maskPreview)
        assertTrue(d.families.isNotEmpty())
        assertEquals(C.EXTRA_NAME_API_33, d.extraName)
    }

    @Test fun `legacy sdk masks with the same key`() {
        val d = C.legacySample()
        assertEquals(ApiBranch.LEGACY, d.apiBranch)
        assertEquals(ClipVerdict.SENSITIVE, d.verdict)
        assertTrue(d.maskPreview)
    }

    @Test fun `oversize content is unclassified and not masked`() {
        val d = C.unclassifiedSample()
        assertEquals(ClipVerdict.UNCLASSIFIED, d.verdict)
        assertFalse(d.maskPreview)
    }

    @Test fun `each of the five families is detected`() {
        val samples = mapOf(
            Family.API_KEY to "sk-ant-abcdefghijklmnop0123456789",
            Family.OAUTH_TOKEN to "github_pat_11CKXDKQA0Nzxfh5Z0DbgF_abcdefghij",
            Family.PRIVATE_KEY to "-----BEGIN EC PRIVATE KEY-----",
            Family.OTP_CODE to "one-time password: 918273",
            Family.CREDENTIAL_ASSIGNMENT to "secret=abcdefghijklmnop",
        )
        for ((family, text) in samples) {
            val d = C.decide(text)
            assertEquals("family=$family", ClipVerdict.SENSITIVE, d.verdict)
            assertTrue("family=$family", d.families.contains(family))
        }
    }

    @Test fun `ordinary chat text is not over classified`() {
        for (t in listOf("Thanks, that looks good.", "The meeting is at 3pm.",
            "Here is the Markdown table you asked for.", "请帮我总结这段文字")) {
            assertEquals(ClipVerdict.PLAIN, C.decide(t).verdict)
        }
    }

    @Test fun `the clipboard line is parseable NDJSON`() {
        val j = org.json.JSONObject(C.line(C.sensitiveSample()))
        assertEquals("share-clipboard", j.getString("event"))
        assertEquals("board23-1", j.getString("policy_version"))
        assertEquals("sensitive", j.getString("verdict"))
        assertEquals("api_33_plus", j.getString("api_branch"))
        assertTrue(j.getBoolean("mask_preview"))
        assertFalse(j.getBoolean("content_logged"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `no clipboard line carries content`() {
        for (d in listOf(C.plainSample(), C.sensitiveSample(), C.legacySample())) {
            assertFalse(C.line(d).contains("sk-ant-"))
            assertFalse(C.line(d).contains("\n"))
        }
    }

    @Test fun `the clipboard audit pins the matrix`() {
        val j = org.json.JSONObject(C.audit())
        assertEquals(3, j.getInt("copy_methods"))
        assertEquals(20, j.getInt("clipdata_newplaintext_hits"))
        assertEquals(16, j.getInt("clipdata_newplaintext_files"))
        assertEquals(0, j.getInt("sensitive_flag_hits_before_fix"))
        assertEquals(5, j.getInt("credential_families"))
        assertEquals("board23-1", j.getString("policy_version"))
    }

    @Test fun `MarkdownClipboard applies the flag only on a hit`() {
        val s = ProductionSources.read("ui/chat/MarkdownClipboard.kt")
        assertTrue(s.contains("private fun setClip("))
        assertTrue(s.contains("if (decision.maskPreview)"))
        assertTrue(s.contains("PersistableBundle"))
        assertTrue(s.contains("ShareClipboardPolicy"))
        assertEquals(3, Regex("setClip\\(context, ClipData").findAll(s).count())
    }

    @Test fun `MarkdownClipboard keeps its three public converters`() {
        val s = ProductionSources.read("ui/chat/MarkdownClipboard.kt")
        assertTrue(s.contains("fun copyPlain("))
        assertTrue(s.contains("fun copyMarkdown("))
        assertTrue(s.contains("fun copyRichText("))
        assertTrue(s.contains("fun markdownToPlainText("))
        assertTrue(s.contains("fun markdownToHtml("))
    }

    // ---- path matrix --------------------------------------------------------

    @Test fun `provider path matrix`() {
        assertEquals(11, P.PATH_ELEMENTS)
        assertEquals(1, P.ROOT_PATH_ELEMENTS)
        assertEquals(7, P.FILES_PATH_ELEMENTS)
        assertEquals(3, P.CACHE_PATH_ELEMENTS)
        assertEquals(6, P.SENSITIVE_FILES_DIRS)
        assertEquals(1, P.SENSITIVE_CACHE_DIRS)
        assertEquals(7, P.SENSITIVE_DIRS_TOTAL)
        assertEquals(2, P.SAFE_CACHE_DIRS)
    }

    @Test fun `clipdata coverage matrix`() {
        assertEquals(13, P.CHOOSER_STREAM_SITES)
        assertEquals(1, P.CLIPDATA_COVERED_BEFORE)
        assertEquals(12, P.CLIPDATA_MISSING_BEFORE)
        assertEquals(1, P.CLIPDATA_WIRED_BY_BOARD23)
        assertEquals(11, P.CLIPDATA_MISSING_AFTER)
    }

    @Test fun `path constants`() {
        assertEquals(1L * 1024 * 1024 * 1024, P.MAX_COPY_BYTES)
        assertEquals(80, P.SAFE_NAME_MAX)
        assertEquals("share_extension", P.STAGING_SEGMENT)
        assertEquals("storage", P.MOUNTED_ROOT_SEGMENT)
        assertEquals(3, PathVerdict.values().size)
        assertEquals(4, PathRisk.values().size)
    }

    @Test fun `the seven sensitive segments are exactly the xml entries`() {
        assertEquals(6, P.SENSITIVE_FILES_SEGMENTS.size)
        assertEquals(setOf("logs", "minis-sessions", "minis-global",
            "Backups", "updates", "ubuntu-rootfs"), P.SENSITIVE_FILES_SEGMENTS)
        assertEquals(setOf("rpc-attachments"), P.SENSITIVE_CACHE_SEGMENTS)
        assertEquals(7, P.SENSITIVE_FILES_SEGMENTS.size + P.SENSITIVE_CACHE_SEGMENTS.size)
    }

    @Test fun `an already sanitised share copy is allowed`() {
        val d = P.shipped()
        assertEquals(PathVerdict.ALLOW, d.verdict)
        assertEquals(PathRisk.READY, d.risk)
        assertFalse(d.copyToShareCache)
        assertTrue(d.shippable)
    }

    @Test fun `logs are copied before a uri is granted`() {
        val d = P.sensitiveLogs()
        assertEquals(PathVerdict.COPY_TO_CACHE, d.verdict)
        assertEquals(PathRisk.DEGRADED, d.risk)
        assertTrue(d.copyToShareCache)
        assertEquals(SharePathPolicy.Family.SENSITIVE_FILES_DIR, d.family)
    }

    @Test fun `mounted storage stays shareable`() {
        val d = P.mounted()
        assertEquals(PathVerdict.ALLOW, d.verdict)
        assertEquals(SharePathPolicy.Family.MOUNTED_STORAGE, d.family)
        assertFalse(d.copyToShareCache)
    }

    @Test fun `traversal is denied`() {
        val d = P.traversal()
        assertEquals(PathVerdict.DENY, d.verdict)
        assertEquals(PathRisk.BLOCKED, d.risk)
        assertFalse(d.shippable)
    }

    @Test fun `staging and rpc attachment caches are copied`() {
        val files = "/data/user/0/app/files"
        val cache = "/data/user/0/app/cache"
        assertEquals(SharePathPolicy.Family.INBOUND_STAGING,
            P.decide("$files/share_extension/shared-text-a.txt", files, cache).family)
        assertEquals(SharePathPolicy.Family.SENSITIVE_CACHE_DIR,
            P.decide("$cache/rpc-attachments/a.png", files, cache).family)
    }

    @Test fun `the path line is parseable NDJSON`() {
        val j = org.json.JSONObject(P.line(P.sensitiveLogs()))
        assertEquals("share-path", j.getString("event"))
        assertEquals("board23-1", j.getString("policy_version"))
        assertEquals("copy_to_cache", j.getString("verdict"))
        assertEquals("degraded", j.getString("risk"))
        assertTrue(j.getBoolean("copy_to_share_cache"))
        assertFalse(j.getBoolean("path_logged"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the path audit pins the matrix`() {
        val j = org.json.JSONObject(P.audit())
        assertEquals(11, j.getInt("path_elements"))
        assertEquals(1, j.getInt("root_path_elements"))
        assertEquals(7, j.getInt("files_path_elements"))
        assertEquals(3, j.getInt("cache_path_elements"))
        assertEquals(7, j.getInt("sensitive_dirs_total"))
        assertEquals(13, j.getInt("chooser_stream_sites"))
        assertEquals(12, j.getInt("clipdata_missing_before"))
        assertEquals(11, j.getInt("clipdata_missing_after"))
        assertEquals("board23-1", j.getString("policy_version"))
    }

    @Test fun `FileSharing consults the path policy`() {
        val s = ProductionSources.read("share/FileSharing.kt")
        assertTrue(s.contains("SharePathPolicy"))
        assertTrue(s.contains("policy.decide("))
        assertTrue(s.contains("decision.copyToShareCache"))
        assertTrue(s.contains("fun attachStream("))
        assertTrue(s.contains("intent.clipData = ClipData.newRawUri"))
        assertTrue(s.contains("putExtra(Intent.EXTRA_STREAM, uri)"))
        assertTrue(s.contains("FLAG_GRANT_READ_URI_PERMISSION"))
        assertFalse(s.contains("FLAG_GRANT_WRITE_URI_PERMISSION"))
    }

    @Test fun `ChatSharePreviewScreen uses the shared helper`() {
        val s = ProductionSources.read("ui/chat/share/ChatSharePreviewScreen.kt")
        assertTrue(s.contains("FileSharing"))
        assertTrue(s.contains("sharing.uriFor(context, file)"))
        assertTrue(s.contains("sharing.attachStream(intent, uri"))
        assertFalse(s.contains("import androidx.core.content.FileProvider"))
    }

    @Test fun `the provider xml is unchanged and still has 11 elements`() {
        val f = listOf(File("app/src/main/res/xml/file_provider_paths.xml"),
            File("../app/src/main/res/xml/file_provider_paths.xml"))
            .firstOrNull { it.isFile } ?: return
        val s = f.readText()
        assertEquals(11, Regex("<(?:root|files|cache|external)-path").findAll(s).count())
        assertEquals(1, Regex("<root-path").findAll(s).count())
        assertTrue(s.contains("path=\"storage/\""))
        assertTrue(s.contains("path=\"logs/\""))
        assertTrue(s.contains("MountedFileProviderRootTest"))
    }
}
