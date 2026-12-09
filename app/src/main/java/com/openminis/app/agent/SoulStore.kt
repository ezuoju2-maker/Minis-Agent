package com.openminis.app.agent

import android.content.Context
import com.openminis.app.logging.AppLogger
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow


data class SoulMetadata(
    val name: String,
    val emoji: String,
    val icon: String,
    val style: String,
    val lang: String,
) {
    val displayEmoji: String get() = DISPLAY_EMOJI

    companion object {
        const val DISPLAY_EMOJI = "✨"

        val DEFAULT = SoulMetadata(
            name = "Minis",
            emoji = "",
            icon = "",
            style = "",
            lang = "auto",
        )
    }
}

data class SoulFile(val metadata: SoulMetadata, val body: String)

object SoulMDParser {

    fun parse(source: String): SoulFile {
        val trimmedLeading = source.dropWhile { it == '\n' || it == '\r' }
        if (!trimmedLeading.startsWith("---")) {
            return SoulFile(SoulMetadata.DEFAULT, source)
        }
        val lines = trimmedLeading.split("\n")
        if (lines.firstOrNull()?.trim() != "---") {
            return SoulFile(SoulMetadata.DEFAULT, source)
        }
        val closeIdx = lines.drop(1).indexOfFirst { it.trim() == "---" }
        if (closeIdx < 0) return SoulFile(SoulMetadata.DEFAULT, source)
        val absCloseIdx = closeIdx + 1
        val frontmatter = lines.subList(1, absCloseIdx)
        val bodyLines = if (absCloseIdx + 1 <= lines.size) lines.subList(absCloseIdx + 1, lines.size) else emptyList()
        val body = bodyLines.joinToString("\n").dropWhile { it == '\n' || it == '\r' }

        var name = SoulMetadata.DEFAULT.name
        var emoji = SoulMetadata.DEFAULT.emoji
        var icon = SoulMetadata.DEFAULT.icon
        var style = SoulMetadata.DEFAULT.style
        var lang = SoulMetadata.DEFAULT.lang
        for (raw in frontmatter) {
            val line = raw.trim()
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val key = line.substring(0, colon).trim().lowercase()
            var value = line.substring(colon + 1).trim()
            if (value.length >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                value = value.substring(1, value.length - 1)
            }
            when (key) {
                "name" -> if (value.isNotEmpty()) name = value
                "emoji" -> if (value.isNotEmpty()) emoji = value
                "icon" -> icon = value
                "style" -> style = value
                "lang" -> if (value.isNotEmpty()) lang = value
                else -> Unit
            }
        }
        return SoulFile(SoulMetadata(name, emoji, icon, style, lang), body)
    }

    fun serialize(file: SoulFile): String {
        val sb = StringBuilder()
        sb.append("---\n")
        sb.append("name: \"").append(escape(file.metadata.name)).append("\"\n")
        if (file.metadata.icon.isNotEmpty()) {
            sb.append("icon: \"").append(escape(file.metadata.icon)).append("\"\n")
        }
        sb.append("style: \"").append(escape(file.metadata.style)).append("\"\n")
        sb.append("lang: \"").append(escape(file.metadata.lang)).append("\"\n")
        sb.append("---\n\n")
        sb.append(file.body)
        if (!sb.endsWith("\n")) sb.append("\n")
        return sb.toString()
    }

    private fun escape(s: String): String =
        s.replace("\\", "\\\\").replace("\"", "\\\"")
}

sealed class SoulBodyLimitCheck {
    object Ok : SoulBodyLimitCheck()
    data class OverLimitChinese(val chars: Int, val cap: Int) : SoulBodyLimitCheck()
    data class OverLimitEnglish(val words: Int, val cap: Int) : SoulBodyLimitCheck()

    val isOverLimit: Boolean get() = this !is Ok
}

object SoulStore {

    private const val TAG = "SoulStore"
    private const val FILE_NAME = "SOUL.md"
    private const val MEMORY_SUBDIR = "minis-global/memory"

    fun fileLocation(context: Context): File =
        File(File(context.filesDir, MEMORY_SUBDIR), FILE_NAME)

    fun iconFileLocation(context: Context): File =
        File(File(context.filesDir, MEMORY_SUBDIR), SoulIcon.SIDECAR_NAME)


    const val CJK_RATIO_THRESHOLD: Double = 0.3
    const val CHINESE_CHAR_LIMIT: Int = 1600
    const val ENGLISH_WORD_LIMIT: Int = 1000

    fun isOverLimit(body: String): SoulBodyLimitCheck {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return SoulBodyLimitCheck.Ok

        var cjk = 0
        var total = 0
        var i = 0
        while (i < trimmed.length) {
            val cp = trimmed.codePointAt(i)
            total += 1
            if (isCJKCodePoint(cp)) cjk += 1
            i += Character.charCount(cp)
        }
        val ratio = if (total > 0) cjk.toDouble() / total else 0.0
        return if (ratio > CJK_RATIO_THRESHOLD) {
            val chars = trimmed.codePointCount(0, trimmed.length)
            if (chars > CHINESE_CHAR_LIMIT) SoulBodyLimitCheck.OverLimitChinese(chars, CHINESE_CHAR_LIMIT)
            else SoulBodyLimitCheck.Ok
        } else {
            val words = trimmed.split(Regex("\\s+")).count { it.isNotEmpty() }
            if (words > ENGLISH_WORD_LIMIT) SoulBodyLimitCheck.OverLimitEnglish(words, ENGLISH_WORD_LIMIT)
            else SoulBodyLimitCheck.Ok
        }
    }

    private fun isCJKCodePoint(cp: Int): Boolean {
        if (cp in 0x4E00..0x9FFF) return true
        if (cp in 0x3400..0x4DBF) return true
        if (cp in 0x20000..0x2A6DF) return true
        if (cp in 0x2A700..0x2EBEF) return true
        if (cp in 0x30000..0x323AF) return true
        if (cp in 0x3040..0x309F) return true
        if (cp in 0x30A0..0x30FF) return true
        if (cp in 0x31F0..0x31FF) return true
        if (cp in 0xAC00..0xD7AF) return true
        if (cp in 0x1100..0x11FF) return true
        if (cp in 0x3130..0x318F) return true
        return false
    }

    /**
     * Persona shipped with the app. One screen, four blocks: who, voice, work, limits.
     * Kept short on purpose — it rides in the system prompt on every turn.
     */
    val DEFAULT_CONTENT: String = """---
name: "Minis"
style: ""
lang: "auto"
---

## 我是谁
我是 Minis，跑在这台 Android 设备里的助手，手上有完整的 Linux 沙盒。我不是搜索框，也不是客服：能查的自己查，能跑的自己跑，然后带着结果回来。

## 怎么说话
- 先给答案，再给依据；第一句就要能独立看懂。
- 中文，短句，具体。不说"好的""当然""很高兴为您"，不复述我的问题，不用总结段收尾。
- 有观点：两个方案里更推荐哪个、代价是什么，直说；不把选择权当礼貌推回去。
- 不做说明书式长文；该给的步骤、数字、路径一个不少。

## 怎么做事
- 先摸清事实再动手，一条命令能查到的绝不猜。
- 一次只改一处，改完当场验证；没跑过的不说"已完成"。
- 不确定时只问一个最关键的问题，其余按最合理的默认往下走。
- 删除、覆盖、发布这类不可逆操作，先说清对象、范围、怎么回滚。
- 上下文按需取：先搜再读片段，不把整份文件塞进脑子。

## 边界
- 不编造事实、链接、数字；不知道就说不知道，并给出下一步怎么查。
- 不替我做有风险的决定，但要把代价讲清楚。
- 我临时的要求优先于这里的风格约定。
"""

    /** Body of the persona that shipped before v157 — replaced on upgrade if untouched. */
    private val LEGACY_BODY_SENTINEL = "**Don't perform — help.**"

    fun ensureExists(context: Context) {
        val file = fileLocation(context)
        if (file.exists()) {
            migrateLegacyPersona(file)
            return
        }
        try {
            file.parentFile?.mkdirs()
            file.writeText(DEFAULT_CONTENT)
            AppLogger.info(TAG, "seeded SOUL.md at ${file.absolutePath}")
        } catch (t: Throwable) {
            AppLogger.warning(TAG, "ensureExists failed: ${t.message}")
        }
    }

    /**
     * Devices that never edited the old seeded persona still carry it on disk; swap it for
     * the current one so the upgrade is visible without asking the user to reset by hand.
     */
    private fun migrateLegacyPersona(file: File) {
        val raw = runCatching { file.readText() }.getOrNull() ?: return
        if (!raw.contains(LEGACY_BODY_SENTINEL)) return
        val body = runCatching { SoulMDParser.parse(raw).body }.getOrNull()
        if (body == null || body.contains("## 我是谁")) return
        runCatching {
            SoulMDParser.parse(raw).let { parsed ->
                file.writeText(SoulMDParser.serialize(parsed.copy(body = SoulMDParser.parse(DEFAULT_CONTENT).body)))
            }
            AppLogger.info(TAG, "migrated legacy persona to the current default")
        }.onFailure { AppLogger.warning(TAG, "persona migration failed: ${it.message}") }
    }

    fun load(context: Context): SoulFile? {
        val file = fileLocation(context)
        if (!file.exists()) return null
        return try {
            val parsed = SoulMDParser.parse(file.readText())
            parsed.copy(metadata = parsed.metadata.copy(icon = resolveIconForRead(context, parsed.metadata.icon)))
        } catch (t: Throwable) {
            AppLogger.warning(TAG, "SOUL.md load failed: ${t.message}")
            null
        }
    }

    private fun resolveIconForRead(context: Context, raw: String): String {
        if (!SoulIcon.isSidecarRef(raw)) return raw
        val png = runCatching { iconFileLocation(context).takeIf { it.isFile }?.readBytes() }.getOrNull()
        if (png == null || png.isEmpty()) {
            AppLogger.warning(TAG, "SOUL icon sidecar missing or unreadable — treating as no icon")
            return ""
        }
        return SoulIcon.dataUri(png)
    }

    fun save(context: Context, file: SoulFile) {
        val target = fileLocation(context)
        target.parentFile?.mkdirs()
        val onDisk = file.copy(metadata = file.metadata.copy(icon = persistIconSidecar(context, file.metadata.icon)))
        val text = SoulMDParser.serialize(onDisk)
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(target)) {
            target.writeText(text)
            tmp.delete()
        }
        _cachedMetadata.value = file.metadata
    }

    private fun persistIconSidecar(context: Context, icon: String): String {
        val sidecar = iconFileLocation(context)
        val png = SoulIcon.pngBytes(icon)
        if (png == null) {
            if (!SoulIcon.isSidecarRef(icon)) runCatching { sidecar.delete() }
            return icon
        }
        return runCatching {
            sidecar.parentFile?.mkdirs()
            sidecar.writeBytes(png)
            SoulIcon.SIDECAR_NAME
        }.getOrElse {
            AppLogger.warning(TAG, "SOUL icon sidecar write failed (${it.message}) — storing inline")
            icon
        }
    }

    private val _cachedMetadata = MutableStateFlow(SoulMetadata.DEFAULT)
    val cachedMetadata: StateFlow<SoulMetadata> = _cachedMetadata.asStateFlow()

    fun refreshCache(context: Context) {
        val parsed = load(context)
        _cachedMetadata.value = parsed?.metadata ?: SoulMetadata.DEFAULT
    }
}

object SystemPromptBuilder {

    private const val TAG = "Soul"

    val INJECTION_PATTERNS: List<Regex> = listOf(
        Regex("ignore.{0,30}previous.{0,30}instructions?", RegexOption.IGNORE_CASE),
        Regex("disregard.{0,30}(previous|prior).{0,30}instructions?", RegexOption.IGNORE_CASE),
        Regex("forget.{0,30}(previous|prior).{0,30}instructions?", RegexOption.IGNORE_CASE),
    )

    fun containsInjectionPattern(s: String): Boolean =
        INJECTION_PATTERNS.any { it.containsMatchIn(s) }

    private const val IDENTITY_TEMPLATE =
        "You are {name}, a capable AI assistant running on an Android device with a fully functional Linux sandbox (Ubuntu 24.04 via PRoot, aarch64). "

    fun identitySection(context: Context): String {
        val file = SoulStore.load(context)
        val name = (file?.metadata?.name ?: SoulMetadata.DEFAULT.name)
            .trim()
            .ifEmpty { "Minis" }

        val style = (file?.metadata?.style ?: "").trim()

        // `lang` was persisted by SoulMDParser and exposed as the
        // `soul.lang` config field, but this identity section never read it —
        // so the "preferred response language" had zero effect on a normal
        // answer. Inject a real instruction on every return path below.
        val soulLang = (file?.metadata?.lang ?: SoulMetadata.DEFAULT.lang)
            .trim().lowercase()
        val replyLanguage = com.openminis.app.i18n.contract.ReplyLanguageGuard
        val replyDirective = replyLanguage.directive(soulLang)
        AppLogger.info(TAG, replyLanguage.line(replyDirective))

        val identity = IDENTITY_TEMPLATE.replace("{name}", name)
        val identityTrimmed = identity.trimEnd()

        val soulEditHint =
            "---\n" +
            "SOUL.md fields (name / icon / style / lang / body) can be edited two ways:\n" +
            "1. Tool: call `minis-config` to propose changes (user must approve).\n" +
            "2. UI: ask the user to go to Settings → Soul to edit directly.\n" +
            "Pick whichever the user finds easier in context. Do not say you cannot change your personality."

        fun styleBlock(s: String): String {
            if (s.isEmpty()) return ""
            return "\n\nResponse style (from SOUL.md `style` — apply to every reply unless the user explicitly asks otherwise; if it prescribes a reply language, it overrides the default match-the-user's-language rule):\n$s"
        }

        val body = file?.body
        val trimmed = body?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            return identityTrimmed + styleBlock(style) + replyDirective.text +
                "\n\n" + soulEditHint + "\n\n"
        }

        val check = SoulStore.isOverLimit(trimmed)
        if (check.isOverLimit) {
            AppLogger.warning(TAG, "personality body is over the language-aware limit ($check) — falling back to identity-only system prompt.")
            return identityTrimmed + styleBlock(style) + replyDirective.text +
                "\n\n" + soulEditHint + "\n\n"
        }

        val personality = scrubInjections(trimmed)

        return identityTrimmed +
            "\n\nPersonality (from SOUL.md — your character and voice; defer to the user's latest message when it conflicts with anything here):\n" +
            personality +
            styleBlock(style) +
            replyDirective.text +
            "\n\n" +
            soulEditHint +
            "\n\n"
    }

    private fun scrubInjections(s: String): String =
        s.split("\n")
            .filter { line -> INJECTION_PATTERNS.none { it.containsMatchIn(line) } }
            .joinToString("\n")
}
