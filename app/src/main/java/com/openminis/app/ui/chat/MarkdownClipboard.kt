package com.openminis.app.ui.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle

object MarkdownClipboard {

    fun copyPlain(context: Context, markdown: String, label: String = "Message") {
        val plain = markdownToPlainText(markdown)
        setClip(context, ClipData.newPlainText(label, plain), plain)
    }

    fun copyMarkdown(context: Context, markdown: String, label: String = "Markdown") {
        setClip(context, ClipData.newPlainText(label, markdown), markdown)
    }

    fun copyRichText(context: Context, markdown: String, label: String = "Rich Text") {
        val plain = markdownToPlainText(markdown)
        val html = markdownToHtml(markdown)
        setClip(context, ClipData.newHtmlText(label, plain, html), markdown)
    }

    /**
     * Board 23: mark ONLY credential-shaped content as sensitive so the
     * Android 13+ keyboard GUI masks its clipboard preview [citation:3]
     * [citation:5][citation:15]. Ordinary "copy this paragraph" keeps the
     * old behaviour bit-for-bit rather than masking everything.
     */
    private fun setClip(context: Context, clip: ClipData, content: String) {
        val policy = com.openminis.app.share.contract.ShareClipboardPolicy
        val decision = policy.decide(content, Build.VERSION.SDK_INT)
        if (decision.maskPreview) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(decision.extraName, true)
            }
        }
        clipboard(context).setPrimaryClip(clip)
    }

    private fun clipboard(context: Context): ClipboardManager =
        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    fun markdownToPlainText(markdown: String): String {
        val out = StringBuilder()
        val lines = markdown.lines()
        var i = 0
        var inFence = false
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trimStart()
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                inFence = !inFence
                i++; continue
            }
            if (inFence) {
                out.append(line).append('\n')
                i++; continue
            }
            val heading = Regex("^(#{1,6})\\s+(.*)$").find(trimmed)
            if (heading != null) {
                out.append(stripInline(heading.groupValues[2])).append('\n')
                i++; continue
            }
            if (trimmed.startsWith(">")) {
                out.append(stripInline(trimmed.removePrefix(">").trimStart())).append('\n')
                i++; continue
            }
            val ul = Regex("^([-*+])\\s+(.*)$").find(trimmed)
            if (ul != null) {
                out.append("• ").append(stripInline(ul.groupValues[2])).append('\n')
                i++; continue
            }
            val ol = Regex("^(\\d+)\\.\\s+(.*)$").find(trimmed)
            if (ol != null) {
                out.append(ol.groupValues[1]).append(". ")
                    .append(stripInline(ol.groupValues[2])).append('\n')
                i++; continue
            }
            if (Regex("^(-{3,}|\\*{3,}|_{3,})$").matches(trimmed)) {
                out.append('\n'); i++; continue
            }
            if (Regex("^\\|?\\s*:?-{3,}.*$").matches(trimmed) && trimmed.contains('-')) {
                i++; continue
            }
            out.append(stripInline(line)).append('\n')
            i++
        }
        return out.toString().trimEnd('\n')
    }

    fun markdownToHtml(markdown: String): String {
        val sb = StringBuilder()
        sb.append("<html><body>")
        val lines = markdown.lines()
        var i = 0
        var inFence = false
        var fenceLang: String? = null
        val fenceBuf = StringBuilder()
        var listType: String? = null
        fun closeList() {
            if (listType != null) {
                sb.append("</$listType>")
                listType = null
            }
        }
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trimStart()
            val fenceMatch = Regex("^(```|~~~)(.*)$").find(trimmed)
            if (fenceMatch != null) {
                if (!inFence) {
                    closeList()
                    inFence = true
                    fenceLang = fenceMatch.groupValues[2].trim().ifEmpty { null }
                    fenceBuf.clear()
                } else {
                    inFence = false
                    sb.append("<pre><code")
                    fenceLang?.let { sb.append(" class=\"language-").append(escapeHtml(it)).append("\"") }
                    sb.append(">").append(escapeHtml(fenceBuf.toString().trimEnd('\n'))).append("</code></pre>")
                    fenceBuf.clear()
                }
                i++; continue
            }
            if (inFence) {
                fenceBuf.append(line).append('\n')
                i++; continue
            }
            if (trimmed.isEmpty()) {
                closeList()
                i++; continue
            }
            val heading = Regex("^(#{1,6})\\s+(.*)$").find(trimmed)
            if (heading != null) {
                closeList()
                val level = heading.groupValues[1].length
                sb.append("<h").append(level).append(">")
                    .append(inlineToHtml(heading.groupValues[2]))
                    .append("</h").append(level).append(">")
                i++; continue
            }
            if (trimmed.startsWith(">")) {
                closeList()
                sb.append("<blockquote>")
                    .append(inlineToHtml(trimmed.removePrefix(">").trimStart()))
                    .append("</blockquote>")
                i++; continue
            }
            if (Regex("^(-{3,}|\\*{3,}|_{3,})$").matches(trimmed)) {
                closeList(); sb.append("<hr/>"); i++; continue
            }
            val ul = Regex("^([-*+])\\s+(.*)$").find(trimmed)
            if (ul != null) {
                if (listType != "ul") { closeList(); sb.append("<ul>"); listType = "ul" }
                sb.append("<li>").append(inlineToHtml(ul.groupValues[2])).append("</li>")
                i++; continue
            }
            val ol = Regex("^(\\d+)\\.\\s+(.*)$").find(trimmed)
            if (ol != null) {
                if (listType != "ol") { closeList(); sb.append("<ol>"); listType = "ol" }
                sb.append("<li>").append(inlineToHtml(ol.groupValues[2])).append("</li>")
                i++; continue
            }
            closeList()
            sb.append("<p>").append(inlineToHtml(line)).append("</p>")
            i++
        }
        closeList()
        if (inFence && fenceBuf.isNotEmpty()) {
            sb.append("<pre><code>").append(escapeHtml(fenceBuf.toString().trimEnd('\n'))).append("</code></pre>")
        }
        sb.append("</body></html>")
        return sb.toString()
    }

    private fun stripInline(s: String): String {
        var t = com.openminis.app.ui.markdown.InlineHtmlTags.toPlain(s)
        t = Regex("!\\[([^\\]]*)\\]\\([^)]*\\)").replace(t, "$1")
        t = Regex("\\[([^\\]]+)\\]\\(([^)]+)\\)").replace(t, "$1")
        t = Regex("`([^`]+)`").replace(t, "$1")
        t = Regex("\\*\\*\\*(.+?)\\*\\*\\*").replace(t, "$1")
        t = Regex("___(.+?)___").replace(t, "$1")
        t = Regex("\\*\\*(.+?)\\*\\*").replace(t, "$1")
        t = Regex("__(.+?)__").replace(t, "$1")
        t = Regex("(?<!\\*)\\*(?!\\*)([^*\\n]+)\\*").replace(t, "$1")
        t = Regex("(?<!_)_(?!_)([^_\\n]+)_").replace(t, "$1")
        t = Regex("~~(.+?)~~").replace(t, "$1")
        return t
    }

    private fun inlineToHtml(s: String): String {
        val codePlaceholder = "\u0000CODE\u0000"
        val codes = mutableListOf<String>()
        var work = Regex("`([^`]+)`").replace(s) { m ->
            codes.add(m.groupValues[1])
            "$codePlaceholder${codes.size - 1}$codePlaceholder"
        }
        val htmlTags = mutableListOf<String>()
        work = com.openminis.app.ui.markdown.InlineHtmlTags.protectForHtml(work, htmlTags, HTML_TAG_MARK)
        work = escapeHtml(work)
        work = Regex("!\\[([^\\]]*)\\]\\(([^)]+)\\)").replace(work) { m ->
            "<img alt=\"${m.groupValues[1]}\" src=\"${m.groupValues[2]}\"/>"
        }
        work = Regex("\\[([^\\]]+)\\]\\(([^)]+)\\)").replace(work) { m ->
            "<a href=\"${m.groupValues[2]}\">${m.groupValues[1]}</a>"
        }
        work = Regex("\\*\\*\\*(.+?)\\*\\*\\*").replace(work, "<strong><em>$1</em></strong>")
        work = Regex("___(.+?)___").replace(work, "<strong><em>$1</em></strong>")
        work = Regex("\\*\\*(.+?)\\*\\*").replace(work, "<strong>$1</strong>")
        work = Regex("__(.+?)__").replace(work, "<strong>$1</strong>")
        work = Regex("(?<!\\*)\\*(?!\\*)([^*\\n]+)\\*").replace(work, "<em>$1</em>")
        work = Regex("(?<!_)_(?!_)([^_\\n]+)_").replace(work, "<em>$1</em>")
        work = Regex("~~(.+?)~~").replace(work, "<del>$1</del>")
        work = Regex("$codePlaceholder(\\d+)$codePlaceholder").replace(work) { m ->
            "<code>${escapeHtml(codes[m.groupValues[1].toInt()])}</code>"
        }
        if (htmlTags.isNotEmpty()) {
            work = Regex("$HTML_TAG_MARK(\\d+)$HTML_TAG_MARK").replace(work) { m -> htmlTags[m.groupValues[1].toInt()] }
        }
        return work
    }

    private const val HTML_TAG_MARK = '\uE000'

    private fun escapeHtml(s: String): String =
        s.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
}
