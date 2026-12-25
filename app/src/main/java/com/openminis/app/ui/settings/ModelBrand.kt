package com.openminis.app.ui.settings

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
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
 * 模型品牌：模型列表按品牌分组、折叠，组头与每一行都带官方 logo。
 * logo 全部取自 LobeHub 官方图标集（lobehub/lobe-icons），缺失品牌退化为首字母色块。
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

    /** 模式档位单独成组时用的虚拟品牌 key。 */
    const val MODE_KEY = "mode"

    /** 模式分组的组头，图标由 ModelLogo 特殊绘制。 */
    fun modeBrand(): ModelBrand = ModelBrand(MODE_KEY, "模式", null, 0xFF8E8E93)

    private val deepseek = ModelBrand("deepseek", "DeepSeek", R.drawable.mlogo_deepseek)
    private val qwen = ModelBrand("qwen", "通义千问", R.drawable.mlogo_qwen)
    private val kimi = ModelBrand("kimi", "Kimi", R.drawable.mlogo_kimi)
    private val zhipu = ModelBrand("zhipu", "智谱 GLM", R.drawable.mlogo_zhipu)
    private val minimax = ModelBrand("minimax", "MiniMax", R.drawable.mlogo_minimax)
    private val doubao = ModelBrand("doubao", "豆包", R.drawable.mlogo_doubao)
    private val openai = ModelBrand("openai", "OpenAI", R.drawable.mlogo_openai)
    private val claude = ModelBrand("claude", "Claude", R.drawable.mlogo_claude)
    private val gemini = ModelBrand("gemini", "Gemini", R.drawable.mlogo_gemini)
    private val gemma = ModelBrand("gemma", "Gemma", R.drawable.mlogo_gemma)
    private val grok = ModelBrand("grok", "Grok", R.drawable.mlogo_grok)
    private val xai = ModelBrand("xai", "xAI", R.drawable.mlogo_xai)
    private val hunyuan = ModelBrand("hunyuan", "混元", R.drawable.mlogo_hunyuan)
    private val wenxin = ModelBrand("wenxin", "文心一言", R.drawable.mlogo_wenxin)
    private val spark = ModelBrand("spark", "讯飞星火", R.drawable.mlogo_spark)
    private val stepfun = ModelBrand("stepfun", "阶跃星辰", R.drawable.mlogo_stepfun)
    private val yi = ModelBrand("yi", "零一万物", R.drawable.mlogo_yi)
    private val baichuan = ModelBrand("baichuan", "百川", R.drawable.mlogo_baichuan)
    private val mistral = ModelBrand("mistral", "Mistral", R.drawable.mlogo_mistral)
    private val llama = ModelBrand("meta", "Llama", R.drawable.mlogo_meta)
    private val copilot = ModelBrand("copilot", "GitHub Copilot", R.drawable.mlogo_copilot)
    private val qoder = ModelBrand("qoder", "Qoder", R.drawable.mlogo_qoder)
    private val kling = ModelBrand("kling", "可灵", R.drawable.mlogo_kling)
    private val hailuo = ModelBrand("hailuo", "海螺", R.drawable.mlogo_hailuo)
    private val volcengine = ModelBrand("volcengine", "火山引擎", R.drawable.mlogo_volcengine)
    private val bytedance = ModelBrand("bytedance", "字节跳动", R.drawable.mlogo_bytedance)
    private val sensenova = ModelBrand("sensenova", "商汤日日新", R.drawable.mlogo_sensenova)
    private val internlm = ModelBrand("internlm", "书生", R.drawable.mlogo_internlm)
    private val cohere = ModelBrand("cohere", "Cohere", R.drawable.mlogo_cohere)
    private val perplexity = ModelBrand("perplexity", "Perplexity", R.drawable.mlogo_perplexity)
    private val upstage = ModelBrand("upstage", "Upstage", R.drawable.mlogo_upstage)
    private val together = ModelBrand("together", "Together", R.drawable.mlogo_together)
    private val openrouter = ModelBrand("openrouter", "OpenRouter", R.drawable.mlogo_openrouter)
    private val siliconcloud = ModelBrand("siliconcloud", "硅基流动", R.drawable.mlogo_siliconcloud)
    private val nvidia = ModelBrand("nvidia", "NVIDIA", R.drawable.mlogo_nvidia)
    private val tencent = ModelBrand("tencent", "腾讯", R.drawable.mlogo_tencent)
    private val baidu = ModelBrand("baidu", "百度", R.drawable.mlogo_baidu)
    private val ai21 = ModelBrand("ai21", "AI21", R.drawable.mlogo_ai21)
    private val mimo = ModelBrand("mimo", "小米 MiMo", R.drawable.mlogo_mimo)
    private val zhinao = ModelBrand("zhinao", "360 智脑", R.drawable.mlogo_zhinao)
    private val pangu = ModelBrand("pangu", "华为盘古", R.drawable.mlogo_pangu)
    private val tiangong = ModelBrand("tiangong", "昆仑天工", R.drawable.mlogo_tiangong)
    private val bluelm = ModelBrand("bluelm", "vivo 蓝心", R.drawable.mlogo_bluelm)
    private val longcat = ModelBrand("longcat", "美团龙猫", R.drawable.mlogo_longcat)
    private val ling = ModelBrand("ling", "蚂蚁百灵", R.drawable.mlogo_ling)
    private val workbuddy = ModelBrand("workbuddy", "WorkBuddy", R.drawable.mlogo_workbuddy)
    private val other = ModelBrand("other", "其他", null, 0xFF6E6E73)

    private val all = listOf(
        deepseek, qwen, kimi, zhipu, minimax, doubao, openai, claude, gemini, gemma,
        grok, xai, hunyuan, wenxin, spark, stepfun, yi, baichuan, mistral, llama,
        copilot, qoder, kling, hailuo, volcengine, bytedance, sensenova, internlm,
        cohere, perplexity, upstage, together, openrouter, siliconcloud, nvidia,
        tencent, baidu, ai21, mimo, zhinao, pangu, tiangong, bluelm, longcat, ling, workbuddy,
    )

    private val byKey: Map<String, ModelBrand> = all.associateBy { it.key }

    /** 关键字 → 品牌；顺序即优先级，越具体的越靠前。 */
    private val rules: List<Pair<ModelBrand, List<String>>> = listOf(
        deepseek to listOf("deepseek", "deep-seek"),
        qwen to listOf("qwen", "qwq", "tongyi", "通义"),
        kimi to listOf("kimi", "moonshot", "月之暗面"),
        zhipu to listOf("glm", "chatglm", "zhipu", "bigmodel", "智谱", "codegeex"),
        minimax to listOf("minimax", "abab"),
        doubao to listOf("doubao", "豆包", "seedream", "seedance", "seed-", "seededit"),
        hunyuan to listOf("hunyuan", "混元", "hy4", "hy3", "hy2"),
        wenxin to listOf("wenxin", "ernie", "文心"),
        spark to listOf("spark", "星火", "iflytek", "xinghuo"),
        stepfun to listOf("stepfun", "step-", "step1", "step2", "step3", "阶跃"),
        yi to listOf("yi-", "yi_", "01-ai", "零一"),
        baichuan to listOf("baichuan", "百川"),
        mistral to listOf("mistral", "mixtral", "codestral", "devstral", "magistral"),
        llama to listOf("llama"),
        copilot to listOf("copilot"),
        qoder to listOf("qoder"),
        kling to listOf("kling", "可灵"),
        hailuo to listOf("hailuo", "海螺"),
        volcengine to listOf("volcengine", "ark-", "火山"),
        bytedance to listOf("bytedance", "字节"),
        sensenova to listOf("sensenova", "商汤", "nosee"),
        internlm to listOf("internlm", "书生"),
        cohere to listOf("cohere", "command-r"),
        perplexity to listOf("perplexity", "sonar"),
        upstage to listOf("upstage", "solar-"),
        together to listOf("together"),
        openrouter to listOf("openrouter"),
        siliconcloud to listOf("siliconcloud", "siliconflow", "硅基流动"),
        nvidia to listOf("nvidia", "nemotron"),
        tencent to listOf("tencent", "腾讯"),
        baidu to listOf("baidu", "百度", "qianfan"),
        ai21 to listOf("ai21", "jamba"),
        mimo to listOf("mimo"),
        zhinao to listOf("zhinao", "智脑", "360-"),
        pangu to listOf("pangu", "盘古"),
        tiangong to listOf("tiangong", "天工"),
        bluelm to listOf("bluelm", "蓝心"),
        longcat to listOf("longcat", "龙猫"),
        ling to listOf("ant-ling", "百灵"),
        workbuddy to listOf("workbuddy", "work-buddy"),
        gemma to listOf("gemma"),
        gemini to listOf("gemini"),
        grok to listOf("grok"),
        xai to listOf("xai", "x-ai"),
        openai to listOf("openai", "chatgpt", "gpt-", "gpt4", "gpt5", "gpt3", "o1-", "o3-", "o4-"),
        claude to listOf("claude", "sonnet", "opus", "haiku", "anthropic"),
    )

    /**
     * 快速 / 均衡 / 极致这类不是模型，而是服务商给的模式档位：
     * 整名精确匹配（"Fast Model" 是模式，"Hy4 flash" 是模型），且只显示中文。
     */
    private val modeByName: Map<String, String> = mapOf(
        "auto" to "自动",
        "自动" to "自动",
        "smart" to "智能",
        "智能" to "智能",
        "fast" to "快速",
        "快速" to "快速",
        "极速" to "快速",
        "balanced" to "均衡",
        "均衡" to "均衡",
        "平衡" to "均衡",
        "deep" to "极致",
        "极致" to "极致",
        "深度" to "极致",
        "default" to "默认",
        "默认" to "默认",
        "standard" to "标准",
        "标准" to "标准",
        "basic" to "基础",
        "基础" to "基础",
        "eco" to "经济",
        "经济" to "经济",
        "turbo" to "加速",
        "thinking" to "思考",
        "思考" to "思考",
    )

    /** 模式的中文名；不是模式返回 null。 */
    fun modeLabel(displayName: String): String? {
        val key = displayName.trim().lowercase()
            .removeSuffix(" model")
            .replace('_', ' ')
            .replace('-', ' ')
            .trim()
            .replace(Regex("\\s+"), " ")
        return modeByName[key]
    }

    fun isMode(displayName: String): Boolean = modeLabel(displayName) != null

    fun byKeyOrNull(key: String?): ModelBrand? = key?.let { byKey[it] }

    /**
     * 推断品牌：
     * 1. 模型 id / 名称命中品牌关键字 → 该品牌
     * 2. 服务商标签本身是品牌 → 该品牌
     * 3. 都不是 → 用服务商标签当组名（同一服务商的杂项模型聚成一组，不再一个个散开）
     */
    fun of(modelId: String, displayName: String, providerLabel: String): ModelBrand {
        val hay = "$modelId $displayName".lowercase()
        rules.firstOrNull { (_, keys) -> keys.any { hay.contains(it) } }?.let { return it.first }
        providerBrand(providerLabel)?.let { return it }
        val label = providerLabel.trim()
        if (label.isNotEmpty()) {
            return ModelBrand("label:${label.lowercase()}", label, null, 0xFF6E6E73)
        }
        return other
    }

    /** 服务商标签 → 品牌。 */
    fun providerBrand(label: String): ModelBrand? {
        if (label.isBlank()) return null
        val hay = label.lowercase()
        rules.firstOrNull { (_, keys) -> keys.any { hay.contains(it) } }?.let { return it.first }
        return all.firstOrNull { hay.contains(it.key) || hay.contains(it.displayName.lowercase()) }
    }
}

/** 品牌图标：官方 logo 原样显示（透明底），没有 logo 时用首字母色块。 */
@Composable
fun ModelLogo(brand: ModelBrand, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    if (brand.key == ModelBrands.MODE_KEY) {
        Box(
            modifier = modifier
                .size(size)
                .clip(RoundedCornerShape(size * 0.28f))
                .background(Color(0xFF8E8E93).copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Tune,
                contentDescription = null,
                tint = Color(0xFF8E8E93),
                modifier = Modifier.size(size * 0.6f),
            )
        }
        return
    }
    if (brand.logoRes != null) {
        Image(
            painter = painterResource(brand.logoRes),
            contentDescription = null,
            modifier = modifier.size(size),
        )
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(RoundedCornerShape(size * 0.28f))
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

/** 成本倍率显示：0.05 -> "0.05×"，1 -> "1×"；null 表示上游没有标注。 */
fun costLabel(value: Double?): String? {
    if (value == null || !value.isFinite() || value < 0) return null
    if (value == 0.0) return null
    val text = if (value == value.toLong().toDouble()) {
        value.toLong().toString()
    } else {
        String.format(java.util.Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
    }
    return text + "×"
}
