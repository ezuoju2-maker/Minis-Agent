package com.openminis.app.ui.settings

import com.openminis.app.R

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.openminis.app.data.db.ChatDao
import com.openminis.app.data.model.ProviderConfig
import com.openminis.app.data.model.ProviderType
import com.openminis.app.logging.AppLogger
import com.openminis.app.usage.LiveInstance
import com.openminis.app.usage.LiveModel
import com.openminis.app.usage.Tokens
import com.openminis.app.usage.UsageBucket
import com.openminis.app.usage.UsageDisplay
import com.openminis.app.usage.UsageGranularity
import com.openminis.app.usage.UsageGroup
import com.openminis.app.usage.UsageGroupBy
import com.openminis.app.usage.UsageQuery
import com.openminis.app.usage.UsageRange
import com.openminis.app.usage.UsageReport
import com.openminis.app.usage.UsageReportBuilder
import com.openminis.app.usage.UsageReportLoader
import kotlinx.coroutines.CancellationException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.WeekFields
import java.util.Locale

internal enum class Attribution {
    MEASURED,

    ESTIMATED,

    UNKNOWN_SESSION,

    MEASURED_REMOVED,
}

internal fun providerDisplayName(rawValue: String): String =
    runCatching { ProviderType.valueOf(rawValue).displayName }.getOrDefault(rawValue)

internal fun classifyAttribution(
    modelId: String?,
    hasSnapshot: Boolean,
    resolvesInConfig: Boolean,
): Attribution = when {
    modelId == null -> Attribution.UNKNOWN_SESSION
    !hasSnapshot -> Attribution.ESTIMATED
    !resolvesInConfig -> Attribution.MEASURED_REMOVED
    else -> Attribution.MEASURED
}

private const val TAG = "UsageStats"

private data class SegmentColors(val input: Color, val cacheWrite: Color, val cacheRead: Color, val output: Color)

@Composable
private fun segmentColors(): SegmentColors {
    val cs = MaterialTheme.colorScheme
    return SegmentColors(
        input = cs.primary,
        cacheWrite = cs.tertiary,
        cacheRead = cs.primary.copy(alpha = 0.35f),
        output = Color(0xFFF29A2E),
    )
}

@Composable
fun UsageStatsScreen(
    chatDao: ChatDao,
    providerConfig: ProviderConfig? = null,
    onBack: () -> Unit,
) {
    var range by rememberSaveable { mutableStateOf(UsageRange.LAST_7_DAYS) }
    var groupBy by rememberSaveable { mutableStateOf(UsageGroupBy.PROVIDER) }
    var mergeModels by rememberSaveable { mutableStateOf(true) }
    var reloadKey by rememberSaveable { mutableIntStateOf(0) }
    var readForReload by rememberSaveable { mutableIntStateOf(-1) }
    var report by remember { mutableStateOf<UsageReport?>(null) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var loadedDay by remember { mutableStateOf<LocalDate?>(null) }
    val live = remember(providerConfig) { liveConfig(providerConfig) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && loadedDay != null && loadedDay != LocalDate.now()) reloadKey++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(range, groupBy, mergeModels, reloadKey, live) {
        loading = true
        failed = false
        val zone = ZoneId.systemDefault()
        val query = UsageQuery(
            range = range,
            zone = zone,
            nowMs = System.currentTimeMillis(),
            groupBy = groupBy,
            exactModelId = !mergeModels,
            firstWeekday = WeekFields.of(Locale.getDefault()).firstDayOfWeek,
            liveInstances = live.first,
            liveModels = live.second,
        )
        try {
            val fresh = readForReload != reloadKey
            report = UsageReportLoader.load(chatDao, query, fresh = fresh)
            readForReload = reloadKey
            loadedDay = LocalDate.now(zone)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.error(TAG, "usage report failed range=$range groupBy=$groupBy: ${e.javaClass.simpleName}: ${e.message}")
            failed = true
        }
        loading = false
    }

    SettingsScaffold(title = stringResource(R.string.usage_title), onBack = onBack) {
        RangeTabs(range) { range = it }
        Box(Modifier.fillMaxWidth().height(2.dp).padding(horizontal = 16.dp)) {
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        val r = report
        when {
            failed && r == null -> ErrorState { reloadKey++ }
            r == null -> Unit
            r.totals.tokens.total == 0L && (r.rangeStartMs == null || r.query.range == UsageRange.ALL) ->
                EmptyState(stringResource(R.string.usage_empty_all), null)
            r.totals.tokens.total == 0L -> {
                RangeCaption(r)
                EmptyState(stringResource(R.string.usage_empty_range)) { range = UsageRange.ALL }
            }
            else -> {
                RangeCaption(r)
                OverviewCard(r)
                TrendCard(r)
                DimensionBar(groupBy, mergeModels, onGroupBy = { groupBy = it }, onMerge = { mergeModels = it })
                GroupList(r)
                Footer()
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

private fun liveConfig(config: ProviderConfig?): Pair<List<LiveInstance>, List<LiveModel>> {
    if (config == null) return emptyList<LiveInstance>() to emptyList()
    val instances = config.instances.map { LiveInstance(it.id, it.providerType.name, it.label) }
    val typeById = instances.associate { it.id to it.providerType }
    val models = config.modelEntries.mapNotNull { e -> typeById[e.providerInstanceId]?.let { LiveModel(e.model.id, it) } }
    return instances to models
}



// ───────────────────────────── 视图层 ─────────────────────────────

private val AVATAR_COLORS = listOf(
    0xFF3B82F6,
    0xFF8B5CF6,
    0xFF10B981,
    0xFFF59E0B,
    0xFF06B6D4,
    0xFFEF4444,
)

@Composable
private fun usageSurface() = MaterialTheme.colorScheme.surface
@Composable
private fun usageOnSurface() = MaterialTheme.colorScheme.onSurface
@Composable
private fun usageMuted() = MaterialTheme.colorScheme.onSurfaceVariant
@Composable
private fun usageHairline() = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)

@Composable
private fun UsagePill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) usageSurface() else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) usageOnSurface() else usageMuted(),
            maxLines = 1,
        )
    }
}

@Composable
private fun PillTrack(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
private fun RangeTabs(selected: UsageRange, onSelect: (UsageRange) -> Unit) {
    val ranges = listOf(
        UsageRange.TODAY to R.string.usage_range_today,
        UsageRange.LAST_7_DAYS to R.string.usage_range_7d,
        UsageRange.LAST_30_DAYS to R.string.usage_range_30d,
        UsageRange.ALL to R.string.usage_range_all,
    )
    PillTrack(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        ranges.forEach { (r, label) ->
            UsagePill(
                text = stringResource(label),
                selected = r == selected,
                onClick = { onSelect(r) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun RangeCaption(r: UsageReport) {
    val start = r.rangeStartMs ?: return
    val end = r.rangeEndMs ?: return
    val zone = r.query.zone
    val fmt = dayFormatter()
    val first = Instant.ofEpochMilli(start).atZone(zone).toLocalDate()
    val last = Instant.ofEpochMilli(end - 1).atZone(zone).toLocalDate()
    val dates = if (first == last) first.format(fmt) else "${first.format(fmt)} – ${last.format(fmt)}"
    Text(
        stringResource(R.string.usage_range_caption_fmt, dates),
        fontSize = 11.sp,
        color = usageMuted().copy(alpha = 0.85f),
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 2.dp),
    )
}

@Composable
private fun dayFormatter(): DateTimeFormatter {
    val locale = Locale.getDefault()
    return remember(locale) {
        DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale, "Md"), locale)
    }
}

@Composable
private fun OverviewCard(r: UsageReport) {
    val t = r.totals
    val colors = segmentColors()
    val rate = t.hitRate?.takeIf { (t.cacheBasis ?: 0.0) >= 0.05 }
    SettingsSection {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 18.dp)) {
            Text(
                stringResource(R.string.usage_total_tokens),
                fontSize = 11.sp,
                letterSpacing = 0.4.sp,
                color = usageMuted(),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                UsageDisplay.tokens(t.tokens.total),
                fontSize = 34.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.8).sp,
                color = usageOnSurface(),
                maxLines = 1,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.usage_non_cached_fmt, UsageDisplay.tokens(t.tokens.nonCached)),
                fontSize = 11.sp,
                color = usageMuted(),
            )

            Spacer(Modifier.height(16.dp))
            SplitBar(t.tokens, colors)
            Spacer(Modifier.height(14.dp))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SegmentCell(colors.input, stringResource(R.string.usage_seg_input), t.tokens.input, Modifier.weight(1f))
                SegmentCell(colors.output, stringResource(R.string.usage_seg_output), t.tokens.output, Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SegmentCell(colors.cacheRead, stringResource(R.string.usage_seg_cache_read), t.tokens.cacheRead, Modifier.weight(1f))
                SegmentCell(colors.cacheWrite, stringResource(R.string.usage_seg_cache_write), t.tokens.cacheWrite, Modifier.weight(1f))
            }

            Spacer(Modifier.height(16.dp))
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(usageHairline()))
            Spacer(Modifier.height(14.dp))

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SmallStat(
                    label = stringResource(R.string.usage_detail_daily_avg),
                    value = r.dailyAvg?.let { UsageDisplay.tokens(it.toLong()) } ?: "—",
                    modifier = Modifier.weight(1f),
                )
                VRule()
                SmallStat(
                    label = stringResource(R.string.usage_detail_active_days),
                    value = "${r.activeDays}/${r.calendarDays}",
                    modifier = Modifier.weight(1f),
                )
                VRule()
                SmallStat(
                    label = stringResource(R.string.usage_cache_hit),
                    value = UsageDisplay.percent(rate),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun SegmentCell(color: Color, label: String, value: Long, modifier: Modifier = Modifier) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(6.dp))
            Text(label, fontSize = 11.sp, color = usageMuted(), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            UsageDisplay.tokens(value),
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = usageOnSurface(),
            maxLines = 1,
        )
    }
}

@Composable
private fun SmallStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = usageOnSurface(), maxLines = 1)
        Spacer(Modifier.height(3.dp))
        Text(label, fontSize = 11.sp, color = usageMuted(), maxLines = 1)
    }
}

@Composable
private fun VRule() {
    Box(Modifier.width(0.5.dp).height(22.dp).background(usageHairline()))
}

@Composable
private fun SplitBar(t: Tokens, c: SegmentColors) {
    val total = t.total.toFloat()
    Canvas(
        Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        if (total <= 0f) return@Canvas
        var x = 0f
        for ((value, color) in listOf(t.input to c.input, t.cacheWrite to c.cacheWrite, t.cacheRead to c.cacheRead, t.output to c.output)) {
            val w = size.width * value / total
            if (w > 0f) {
                drawRect(color, Offset(x, 0f), Size(w, size.height))
                x += w
            }
        }
    }
}

@Composable
private fun TrendCard(r: UsageReport) {
    val series = r.series
    if (series.isEmpty()) return
    val colors = segmentColors()
    var selected by remember(r) { mutableStateOf<Int?>(null) }
    val peak = series.maxOf { it.tokens.total }
    val zone = r.query.zone
    val granularity = r.granularity ?: UsageGranularity.DAY
    val dayFmt = dayFormatter()
    val todayLabel = stringResource(R.string.usage_today_short)
    val today = Instant.ofEpochMilli(r.query.nowMs).atZone(zone).toLocalDate()
    fun label(b: UsageBucket): String {
        val start = Instant.ofEpochMilli(b.startMs).atZone(zone)
        return when (granularity) {
            UsageGranularity.HOUR -> start.hour.toString()
            UsageGranularity.DAY -> if (start.toLocalDate() == today) todayLabel else start.dayOfMonth.toString()
            UsageGranularity.WEEK -> start.toLocalDate().format(dayFmt)
            UsageGranularity.MONTH -> start.month.getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault())
        }
    }
    fun fullLabel(b: UsageBucket): String {
        val start = Instant.ofEpochMilli(b.startMs).atZone(zone)
        return when (granularity) {
            UsageGranularity.HOUR -> "%02d:00".format(start.hour)
            UsageGranularity.MONTH -> label(b)
            else -> start.toLocalDate().format(dayFmt)
        }
    }
    val a11y = stringResource(
        R.string.usage_a11y_chart_fmt,
        UsageDisplay.tokens(r.totals.tokens.total),
        UsageDisplay.tokens(peak),
        series.maxBy { it.tokens.total }.let(::fullLabel),
    )
    SettingsSection {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.usage_trend),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = usageOnSurface(),
                )
                Spacer(Modifier.weight(1f))
                val sel = selected?.let { series.getOrNull(it) }
                Text(
                    if (sel != null) "${fullLabel(sel)} · ${UsageDisplay.tokens(sel.tokens.total)}"
                    else stringResource(R.string.usage_trend_peak_fmt, UsageDisplay.tokens(peak)),
                    fontSize = 11.sp,
                    color = usageMuted(),
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(12.dp))
            val placeholder = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            val highlight = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f)
            val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.04f)
            Canvas(
                Modifier.fillMaxWidth().height(120.dp)
                    .semantics { contentDescription = a11y }
                    .pointerInput(series) {
                        detectTapGestures { pos ->
                            val i = (pos.x / (size.width.toFloat() / series.size)).toInt().coerceIn(0, series.lastIndex)
                            selected = if (selected == i) null else i
                        }
                    },
            ) {
                val slot = size.width / series.size
                val barW = (slot * 0.56f).coerceAtLeast(1f)
                val corner = CornerRadius(barW / 2f, barW / 2f)
                val dash = PathEffect.dashPathEffect(floatArrayOf(5f, 5f))
                series.forEachIndexed { i, b ->
                    val left = i * slot + (slot - barW) / 2
                    if (i == selected) {
                        drawRoundRect(highlight, Offset(i * slot, 0f), Size(slot, size.height), CornerRadius(6f, 6f))
                    }
                    val total = b.tokens.total
                    val path = Path().apply {
                        addRoundRect(RoundRect(left, 0f, left + barW, size.height, corner, corner))
                    }
                    if (total == 0L) {
                        if (granularity != UsageGranularity.HOUR && barW >= 4f) {
                            drawPath(path, placeholder, style = Stroke(1f, pathEffect = dash))
                        }
                        return@forEachIndexed
                    }
                    clipPath(path) {
                        drawRect(track)
                        var top = size.height
                        val scale = if (peak > 0) size.height / peak.toFloat() else 0f
                        for ((value, color) in listOf(b.tokens.input to colors.input, b.tokens.cacheWrite to colors.cacheWrite, b.tokens.cacheRead to colors.cacheRead, b.tokens.output to colors.output)) {
                            val h = value * scale
                            if (h <= 0f) continue
                            drawRect(color, Offset(left, top - h), Size(barW, h))
                            top -= h
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            val step = ((series.size + 6) / 7).coerceAtLeast(1)
            Row(Modifier.fillMaxWidth()) {
                series.forEachIndexed { i, b ->
                    val show = (series.lastIndex - i) % step == 0
                    Text(
                        if (show) label(b) else "",
                        fontSize = 10.sp,
                        color = usageMuted(),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Visible,
                        modifier = Modifier.weight(1f),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun DimensionBar(groupBy: UsageGroupBy, merge: Boolean, onGroupBy: (UsageGroupBy) -> Unit, onMerge: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PillTrack {
            UsagePill(
                text = stringResource(R.string.usage_dim_provider),
                selected = groupBy == UsageGroupBy.PROVIDER,
                onClick = { onGroupBy(UsageGroupBy.PROVIDER) },
            )
            UsagePill(
                text = stringResource(R.string.usage_dim_model),
                selected = groupBy == UsageGroupBy.MODEL,
                onClick = { onGroupBy(UsageGroupBy.MODEL) },
            )
        }
        Spacer(Modifier.weight(1f))
        if (groupBy == UsageGroupBy.MODEL) {
            val accent = MaterialTheme.colorScheme.primary
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (merge) accent.copy(alpha = 0.10f) else Color.Transparent)
                    .clickable { onMerge(!merge) }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text(
                    stringResource(R.string.usage_merge_models),
                    fontSize = 11.sp,
                    fontWeight = if (merge) FontWeight.Medium else FontWeight.Normal,
                    color = if (merge) accent else usageMuted(),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun GroupList(r: UsageReport) {
    val total = r.totals.tokens.total
    val folded = remember(r) { UsageDisplay.fold(r.groups) }
    val byModel = r.query.groupBy == UsageGroupBy.MODEL
    var otherOpen by remember(r) { mutableStateOf(false) }
    SettingsSection(modifier = Modifier.padding(top = 8.dp)) {
        Column(Modifier.padding(top = 4.dp, bottom = 6.dp)) {
            folded.top.forEachIndexed { i, g ->
                GroupRow(g, total, byModel, merged = !r.query.exactModelId, index = i)
            }
            if (folded.rest.isNotEmpty()) {
                OtherRow(folded.rest.size, folded.restTotal, total, otherOpen) { otherOpen = !otherOpen }
                if (otherOpen) {
                    folded.rest.forEachIndexed { i, g ->
                        GroupRow(g, total, byModel, merged = !r.query.exactModelId, index = folded.top.size + i)
                    }
                }
            }
            folded.unknown?.let { g ->
                GroupRow(g, total, byModel, merged = !r.query.exactModelId, index = 0)
            }
        }
    }
}

@Composable
private fun groupTitle(g: UsageGroup, byModel: Boolean): String = when {
    byModel && g.key == UsageReportBuilder.UNKNOWN_MODEL -> stringResource(R.string.usage_unknown_model)
    byModel -> g.label ?: g.key
    g.key == UsageReportBuilder.UNKNOWN_PROVIDER -> stringResource(R.string.usage_unknown_provider)
    else -> providerDisplayName(g.key)
}

@Composable
private fun GroupAvatar(name: String, index: Int) {
    val tint = Color(AVATAR_COLORS[((name.hashCode() + index) % AVATAR_COLORS.size + AVATAR_COLORS.size) % AVATAR_COLORS.size])
    Box(
        Modifier.size(28.dp).clip(RoundedCornerShape(9.dp)).background(tint.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.trim().take(1).uppercase(),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = tint,
            maxLines = 1,
        )
    }
}

@Composable
private fun GroupRow(
    g: UsageGroup,
    reportTotal: Long,
    byModel: Boolean,
    merged: Boolean,
    index: Int = 0,
) {
    var expanded by remember(g.key) { mutableStateOf(false) }
    val share = UsageDisplay.share(g.tokens.total, reportTotal)
    val subtitle = if (byModel) {
        pluralStringResource(R.plurals.usage_n_providers, g.providerCount, g.providerCount)
    } else {
        pluralStringResource(R.plurals.usage_n_models, g.modelCount, g.modelCount)
    }
    val title = groupTitle(g, byModel)
    Column(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GroupAvatar(title, index)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = usageOnSurface(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        subtitle,
                        fontSize = 11.sp,
                        color = usageMuted().copy(alpha = 0.85f),
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        UsageDisplay.tokens(g.tokens.total),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = usageOnSurface(),
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        UsageDisplay.percent(share),
                        fontSize = 11.sp,
                        color = usageMuted(),
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.width(4.dp))
                Icon(
                    if (expanded) Icons.Default.ExpandMore else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = usageMuted().copy(alpha = 0.55f),
                )
            }
            Spacer(Modifier.height(8.dp))
            ShareBar(share ?: 0.0)
            if (byModel && g.key == UsageReportBuilder.UNKNOWN_MODEL) {
                Text(
                    stringResource(R.string.usage_attr_unknown_session),
                    fontSize = 10.5.sp,
                    color = usageMuted(),
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
        AnimatedVisibility(visible = expanded) {
            Column(Modifier.padding(start = 54.dp, end = 16.dp).padding(bottom = 12.dp)) {
                for (c in g.children) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            childTitle(c, byModel),
                            fontSize = 12.sp,
                            color = usageMuted(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(UsageDisplay.tokens(c.tokens.total), fontSize = 12.sp, color = usageOnSurface(), maxLines = 1)
                    }
                }
                if (byModel && merged && g.rawIds.isNotEmpty()) {
                    Text(
                        stringResource(R.string.usage_raw_ids_fmt, g.rawIds.joinToString(" · ")),
                        fontSize = 10.sp,
                        color = usageMuted().copy(alpha = 0.7f),
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                }
                if (g.children.isNotEmpty()) Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    DetailCell(stringResource(R.string.usage_detail_fresh_input), UsageDisplay.tokens(g.tokens.input), Modifier.weight(1f))
                    DetailCell(stringResource(R.string.usage_detail_output), UsageDisplay.tokens(g.tokens.output), Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    DetailCell(stringResource(R.string.usage_detail_cache_read), UsageDisplay.tokens(g.tokens.cacheRead), Modifier.weight(1f))
                    DetailCell(stringResource(R.string.usage_detail_cache_creation), UsageDisplay.tokens(g.tokens.cacheWrite), Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                DetailCell(stringResource(R.string.usage_detail_cache_hit_rate), UsageDisplay.percent(g.hitRate), Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun DetailCell(label: String, value: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 11.sp, color = usageMuted(), maxLines = 1, modifier = Modifier.weight(1f))
        Text(value, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = usageOnSurface(), maxLines = 1)
    }
}

@Composable
private fun childTitle(c: UsageGroup, byModel: Boolean): String = when {
    byModel && c.key == UsageReportBuilder.UNKNOWN_PROVIDER -> stringResource(R.string.usage_unknown_provider)
    byModel -> providerDisplayName(c.key)
    c.key == UsageReportBuilder.REMOVED_INSTANCE -> stringResource(R.string.usage_removed_instances)
    c.key == UsageReportBuilder.UNRECORDED_INSTANCE -> stringResource(R.string.usage_instance_unknown)
    else -> c.label ?: c.key
}

@Composable
private fun OtherRow(count: Int, value: Long, reportTotal: Long, open: Boolean, onToggle: () -> Unit) {
    val share = UsageDisplay.share(value, reportTotal)
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(28.dp).clip(RoundedCornerShape(9.dp))
                        .background(usageMuted().copy(alpha = 0.10f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = usageMuted(),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(R.string.usage_other_fmt, count),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = usageOnSurface(),
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                )
                Column(horizontalAlignment = Alignment.End) {
                    Text(UsageDisplay.tokens(value), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = usageOnSurface(), maxLines = 1)
                    Spacer(Modifier.height(2.dp))
                    Text(UsageDisplay.percent(share), fontSize = 11.sp, color = usageMuted(), maxLines = 1)
                }
                Spacer(Modifier.width(4.dp))
                Icon(
                    if (open) Icons.Default.ExpandMore else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = usageMuted().copy(alpha = 0.55f),
                )
            }
            Spacer(Modifier.height(8.dp))
            ShareBar(share ?: 0.0)
        }
    }
}

@Composable
private fun ShareBar(share: Double) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val accent = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp))) {
        drawRect(track)
        val w = if (share > 0) (size.width * share.toFloat()).coerceAtLeast(2f) else 0f
        if (w > 0f) drawRect(accent.copy(alpha = 0.75f), size = Size(w, size.height))
    }
}

@Composable
private fun ColumnScope.EmptyState(message: String, onShowAll: (() -> Unit)?) {
    SettingsSection {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Outlined.BarChart,
                contentDescription = null,
                modifier = Modifier.size(28.dp),
                tint = usageMuted().copy(alpha = 0.6f),
            )
            Spacer(Modifier.height(10.dp))
            Text(message, fontSize = 13.sp, color = usageMuted(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            if (onShowAll != null) {
                Spacer(Modifier.height(12.dp))
                MinisPillButton(text = stringResource(R.string.usage_show_all), onClick = onShowAll)
            }
        }
    }
}

@Composable
private fun ErrorState(onRetry: () -> Unit) {
    SettingsSection {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.usage_error), fontSize = 13.sp, color = usageMuted())
            Spacer(Modifier.height(12.dp))
            MinisPillButton(text = stringResource(R.string.usage_retry), onClick = onRetry)
        }
    }
}

@Composable
private fun MinisPillButton(text: String, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(accent.copy(alpha = 0.10f))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 7.dp),
    ) {
        Text(text, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = accent, maxLines = 1)
    }
}
