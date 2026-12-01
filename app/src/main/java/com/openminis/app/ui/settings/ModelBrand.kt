package com.openminis.app.ui.settings

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openminis.app.R

/**
 * 模型品牌：模型列表按品牌分组、折叠，组头与每一行显示品牌 logo。
 * logo 资源缺失时退化为「品牌首字母」色块，保证任何品牌都能显示。
 */
data class ModelBrand(
    val key: String,
    val displayName: String,
    @DrawableRes val logoRes: Int? = null,
    val color: Long = 0xFF6E6E73,
) {
    val initial: String
        get() = displayName.trim().take(1).uppercase().ifBlank { "?" }
}

object ModelBrands {

    private val deepseek = ModelBrand("deepseek", "DeepSeek", R.drawable.mlogo_deepseek, 0xFF4D6BFE)
    private val qwen = ModelBrand("qwen", "通义千问", R.drawable.mlogo_qwen, 0xFF615CED)
    private val kimi = ModelBrand("kimi", "Kimi", R.drawable.mlogo_kimi, 0xFF16171A)
    private val glm = ModelBrand("glm", "智谱 GLM", R.drawable.mlogo_glm, 0xFF232323)
    private val minimax = ModelBrand("minimax", "MiniMax", R.drawable.mlogo_minimax, 0xFFE5405E)
    private val doubao = ModelBrand("doubao", "豆包", R.drawable.mlogo_doubao, 0xFF3355FF)
    private val openai = ModelBrand("openai", "OpenAI", R.drawable.mlogo_openai, 0xFF10A37F)
    private val claude = ModelBrand("claude", "Claude", R.drawable.mlogo_claude, 0xFFD97757)
    private val gemini = ModelBrand("gemini", "Gemini", R.drawable.mlogo_gemini, 0xFF4285F4)
    private val grok = ModelBrand("grok", "Grok", null, 0xFF111111)
    private val ernie = ModelBrand("ernie", "文心一言", null, 0xFF2932E1)
    private val hunyuan = ModelBrand("hunyuan", "混元", null, 0xFF0052D9)
    private val spark = ModelBrand("spark", "讯飞星火", null, 0xFF1B6EF3)
    private val step = ModelBrand("stepfun", "阶跃星辰", null, 0xFF0F52BA)
    private val yi = ModelBrand("yi", "零一万物", null, 0xFF0B0B0B)
    private val baichuan = ModelBrand("baichuan", "百川", null, 0xFF1F6FEB)
    private val mistral = ModelBrand("mistral", "Mistral", null, 0xFFFF7000)
    private val llama = ModelBrand("llama", "Llama", null, 0xFF0866FF)
    private val qoder = ModelBrand("qoder", "Qoder", null, 0xFF5B5BD6)
    private val copilot = ModelBrand("copilot", "GitHub Copilot", null, 0xFF24292F)

    private val all = listOf(
        deepseek, qwen, kimi, glm, minimax, doubao, openai, claude, gemini, grok,
        ernie, hunyuan, spark, step, yi, baichuan, mistral, llama, qoder, copilot,
    )

    private val byKey: Map<String, ModelBrand> = all.associateBy { it.key }

    /** 关键字 → 品牌，命中顺序即优先级（越具体的放前面）。 */
    private val rules: List<Pair<ModelBrand, List<String>>> = listOf(
        deepseek to listOf("deepseek", "deep-seek"),
        qwen to listOf("qwen", "qwq", "tongyi", "通义"),
        kimi to listOf("kimi", "moonshot"),
        glm to listOf("glm", "chatglm", "zhipu", "bigmodel", "智谱"),
        minimax to listOf("minimax", "abab", "hailuo"),
        doubao to listOf("doubao", "seedream", "seedance", "seed-", "豆包", "volc"),
        openai to listOf("openai", "chatgpt", "gpt-", "gpt4", "gpt5", "gpt-4", "gpt-5"),
        claude to listOf("claude", "sonnet", "opus", "haiku", "anthropic"),
        gemini to listOf("gemini", "gemma"),
        grok to listOf("grok", "xai"),
        ernie to listOf("ernie", "文心"),
        hunyuan to listOf("hunyuan", "混元"),
        spark to listOf("spark", "星火", "iflytek"),
        step to listOf("stepfun", "step-", "阶跃"),
        yi to listOf("yi-", "yi_", "01-ai", "零一"),
        baichuan to listOf("baichuan", "百川"),
        mistral to listOf("mistral", "mixtral"),
        llama to listOf("llama"),
        copilot to listOf("copilot"),
    )

    fun byKeyOrNull(key: String?): ModelBrand? = key?.let { byKey[it] }

    /**
     * 从模型 id / 名称推断品牌；推断不出时回退到服务商品牌，
     * 服务商也识别不出就用 id 首段造一个字面品牌（无 logo，显示首字母）。
     */
    fun of(modelId: String, displayName: String, providerKey: String? = null): ModelBrand {
        val hay = "$modelId $displayName".lowercase()
        rules.firstOrNull { (_, keys) -> keys.any { hay.contains(it) } }?.let { return it.first }
        byKeyOrNull(providerKey)?.let { return it }
        // 服务商标签常常就是品牌名，再兜一次
        byKeyOrNull(providerKeyFromLabel(providerKey ?: ""))?.let { return it }
        val head = modelId.substringBefore('/').substringBefore(':').trim()
        val label = head.replace('-', ' ').replace('_', ' ')
            .split(' ').filter { it.isNotBlank() }.joinToString(" ") { w ->
                w.replaceFirstChar { c -> c.uppercase() }
            }.ifBlank { "其他" }
        return ModelBrand("other:$head", label, null, 0xFF6E6E73)
    }

    /** 服务商标签 → 品牌（用于品牌识别不出时的组归属）。 */
    fun providerBrand(label: String): ModelBrand? {
        val hay = label.lowercase()
        rules.firstOrNull { (_, keys) -> keys.any { hay.contains(it) } }?.let { return it.first }
        return byKeyOrNull(providerKeyFromLabel(label))
    }

    private fun providerKeyFromLabel(label: String): String? {
        val hay = label.lowercase()
        return all.firstOrNull { hay.contains(it.key) || hay.contains(it.displayName.lowercase()) }?.key
    }
}

/** 品牌方块：有 logo 就贴 logo（圆角裁切），没有就用首字母色块。 */
@Composable
fun ModelLogo(brand: ModelBrand, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    val radius = RoundedCornerShape(size * 0.28f)
    if (brand.logoRes != null) {
        Image(
            painter = painterResource(brand.logoRes),
            contentDescription = null,
            modifier = modifier
                .size(size)
                .clip(radius)
                .background(Color.White),
        )
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(radius)
                .background(Color(brand.color)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = brand.initial,
                color = Color.White,
                fontSize = (size.value * 0.46f).sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
