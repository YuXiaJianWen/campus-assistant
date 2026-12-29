package com.campus.assistant.ui.electricity

import android.app.DatePickerDialog
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.campus.assistant.data.electricity.ElecReading
import com.campus.assistant.data.electricity.ElecTrendRules
import com.campus.assistant.data.electricity.ElectricityTrend
import com.campus.assistant.data.electricity.TrendMode
import com.campus.assistant.data.electricity.TrendSeries
import com.campus.assistant.data.electricity.TrendYAxisMode
import com.campus.assistant.ui.components.GlassCard
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 电费余额趋势卡片（增量新增，不重写原有电费页面）：
 * - 年 / 月 / 日 三种视图 + 日期选择器，默认显示最新一天/月/年；
 * - 月视图按天取当天最后一条、年视图按月取该月最后一条，缺记录的槽位留空不连线；
 * - 自绘平滑曲线（不引入第三方图表库）：默认按当前数据动态缩放纵轴（上下留 25% padding、
 *   最小跨度 1 元、下限不低于 0），也可切换为“固定 0 起含 50 元预警线”的旧刻度；
 * - 50 元红色虚线预警线仅在落在纵轴显示范围内时绘制（低于预警线的点标红，其余标蓝）；
 * - 浅色水平网格、曲线下渐变填充、最高/最低点标注、时间标签旋转 45°；
 * - 数据点太密时不静态标数值，点击/拖动图表查看具体时间和余额。
 */
@Composable
fun ElectricityTrendCard(
    readings: List<ElecReading>,
    modifier: Modifier = Modifier,
    warning: Double = ElecTrendRules.WARNING_BALANCE,
    onChangeWarning: (Double) -> Unit = {}
) {
    val samples = remember(readings) { ElectricityTrend.samples(readings) }
    val zone = remember { ZoneId.systemDefault() }
    val latest = remember(samples) { samples.maxByOrNull { it.capturedAt } }
    val baseDate = latest?.date(zone) ?: LocalDate.now()

    var mode by rememberSaveable { mutableStateOf(TrendMode.DAY) }
    // null 表示“跟随最新记录”，一旦用户手动选择就固定为所选日期/月份/年份
    var daySel by rememberSaveable { mutableStateOf<String?>(null) }
    var monthSel by rememberSaveable { mutableStateOf<String?>(null) }
    var yearSel by rememberSaveable { mutableStateOf<Int?>(null) }
    var showMonthPicker by remember { mutableStateOf(false) }
    var showYearPicker by remember { mutableStateOf(false) }
    var showWarningDialog by remember { mutableStateOf(false) }
    var selectedIndex by remember(mode) { mutableStateOf<Int?>(null) }
    // 默认自适应纵轴；可切换为固定刻度（0 起、包含 50 元预警线）
    var axisMode by rememberSaveable { mutableStateOf(TrendYAxisMode.ADAPTIVE) }

    val effDay = daySel?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: baseDate
    val effMonth = monthSel?.let { runCatching { YearMonth.parse(it) }.getOrNull() } ?: YearMonth.from(baseDate)
    val effYear = yearSel ?: baseDate.year

    val series = remember(samples, mode, effDay, effMonth, effYear) {
        when (mode) {
            TrendMode.DAY -> ElectricityTrend.daySeries(samples, effDay, zone)
            TrendMode.MONTH -> ElectricityTrend.monthSeries(samples, effMonth, zone)
            TrendMode.YEAR -> ElectricityTrend.yearSeries(samples, effYear, zone)
        }
    }

    // 当前视图对应的纵轴配置（用于图表绘制与预警状态文案）
    val axis = remember(series, axisMode) {
        val values = series.buckets.mapNotNull { it.balance }
        if (values.isEmpty()) null
        else if (axisMode == TrendYAxisMode.FIXED) ElecTrendRules.fixedYAxis(values.max(), warning)
        else ElecTrendRules.adaptiveYAxis(values.min(), values.max(), warning = warning)
    }

    // 年份选择器的候选范围：从最早记录年份到今年/最新记录年份
    val yearOptions = remember(samples, latest) {
        val currentYear = LocalDate.now().year
        val earliest = samples.minOfOrNull { Instant.ofEpochMilli(it.capturedAt).atZone(zone).year } ?: currentYear
        val latestYear = latest?.let { Instant.ofEpochMilli(it.capturedAt).atZone(zone).year } ?: currentYear
        (minOf(earliest, currentYear)..maxOf(currentYear, latestYear)).toList().sortedDescending()
    }

    fun shift(delta: Int) {
        selectedIndex = null
        when (mode) {
            TrendMode.DAY -> daySel = effDay.plusDays(delta.toLong()).toString()
            TrendMode.MONTH -> monthSel = effMonth.plusMonths(delta.toLong()).toString()
            TrendMode.YEAR -> yearSel = effYear + delta
        }
    }

    val context = LocalContext.current
    val periodText = when (mode) {
        TrendMode.DAY -> "${effDay.year}年${effDay.monthValue}月${effDay.dayOfMonth}日"
        TrendMode.MONTH -> "${effMonth.year}年${effMonth.monthValue}月"
        TrendMode.YEAR -> "${effYear}年"
    }
    val openPeriodPicker: () -> Unit = {
        when (mode) {
            TrendMode.DAY -> DatePickerDialog(
                context,
                { _, y, m, d -> daySel = LocalDate.of(y, m + 1, d).toString(); selectedIndex = null },
                effDay.year,
                effDay.monthValue - 1,
                effDay.dayOfMonth
            ).show()
            TrendMode.MONTH -> showMonthPicker = true
            TrendMode.YEAR -> showYearPicker = true
        }
    }

    GlassCard(modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "电费余额变化趋势",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable {
                            axisMode = if (axisMode == TrendYAxisMode.ADAPTIVE) TrendYAxisMode.FIXED
                            else TrendYAxisMode.ADAPTIVE
                        }
                ) {
                    Text(
                        "Y轴·${axisMode.label}",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    series.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                // 用户可自行设置的电费预警线（默认 50 元），点此修改
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.75f),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { showWarningDialog = true }
                ) {
                    Text(
                        "预警线 ¥${formatAxis(warning)}",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
            Spacer(Modifier.height(10.dp))

            // 日 / 月 / 年 视图切换
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TrendMode.entries.forEach { m ->
                    val selected = m == mode
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { mode = m; selectedIndex = null }
                    ) {
                        Text(
                            m.label,
                            modifier = Modifier.padding(vertical = 7.dp),
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))

            // 日期选择器：左右切换上一段/下一段，点中间日期打开选择器
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { shift(-1) }) {
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, contentDescription = "上一段")
                }
                Text(
                    periodText,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { openPeriodPicker() }
                        .padding(vertical = 8.dp),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                IconButton(onClick = { shift(1) }) {
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = "下一段")
                }
            }

            if (series.dataCount == 0) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(170.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "该时间段暂无电费记录。\n打开 App 或点击右上角刷新会记录一次余额（两次记录至少间隔 60 秒）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )
                }
            } else {
                val chartColors = TrendChartColors(
                    axis = MaterialTheme.colorScheme.onSurfaceVariant,
                    grid = MaterialTheme.colorScheme.outlineVariant,
                    line = MaterialTheme.colorScheme.primary,
                    danger = Color(0xFFDC2626),
                    surface = MaterialTheme.colorScheme.surface
                )
                axis?.let { a ->
                    val below = (series.maxBalance ?: 0.0) < warning
                    val note: String
                    val noteColor: Color
                    when {
                        axisMode == TrendYAxisMode.FIXED -> {
                            note = "固定刻度：0–${formatAxis(a.max)} 元（包含 ${formatAxis(warning)} 元预警线）"
                            noteColor = MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        a.warningVisible -> {
                            note = "红色虚线为 ${formatAxis(warning)} 元预警线，低于预警线的点标红"
                            noteColor = MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        below -> {
                            note = "当前余额均低于 ${formatAxis(warning)} 元预警线（Y 轴自适应，预警线已隐藏）"
                            noteColor = chartColors.danger
                        }
                        else -> {
                            note = "当前余额均高于 ${formatAxis(warning)} 元预警线（Y 轴自适应，预警线已隐藏）"
                            noteColor = MaterialTheme.colorScheme.primary
                        }
                    }
                    Text(
                        note,
                        style = MaterialTheme.typography.bodySmall,
                        color = noteColor,
                        modifier = Modifier.padding(bottom = 2.dp)
                    )
                }
                ElectricityTrendChart(
                    series = series,
                    selectedIndex = selectedIndex,
                    onSelect = { selectedIndex = it },
                    colors = chartColors,
                    axisMode = axisMode,
                    warning = warning,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp)
                )

                val selected = selectedIndex?.let { series.buckets.getOrNull(it) }
                if (selected?.capturedAt != null && selected.balance != null) {
                    Text(
                        "选中：${formatMinuteTime(selected.capturedAt)} · ¥${formatBalance(selected.balance)}" +
                            if (selected.balance < warning) "（低于预警线）" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (selected.balance < warning)
                            chartColors.danger else MaterialTheme.colorScheme.primary
                    )
                } else if (series.dataCount > 10) {
                    Text(
                        "点击或拖动图表查看具体数值",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (showMonthPicker) {
        MonthPickerDialog(
            initial = effMonth,
            onDismiss = { showMonthPicker = false },
            onConfirm = { monthSel = it.toString(); selectedIndex = null; showMonthPicker = false }
        )
    }
    if (showYearPicker) {
        YearPickerDialog(
            initialYear = effYear,
            years = yearOptions,
            onDismiss = { showYearPicker = false },
            onPick = { yearSel = it; selectedIndex = null; showYearPicker = false }
        )
    }
    if (showWarningDialog) {
        WarningLineDialog(
            initial = warning,
            onDismiss = { showWarningDialog = false },
            onConfirm = {
                onChangeWarning(it)
                showWarningDialog = false
            }
        )
    }
}

private data class TrendChartColors(
    val axis: Color,
    val grid: Color,
    val line: Color,
    val danger: Color,
    val surface: Color
)

@OptIn(ExperimentalTextApi::class)
@Composable
private fun ElectricityTrendChart(
    series: TrendSeries,
    selectedIndex: Int?,
    onSelect: (Int?) -> Unit,
    colors: TrendChartColors,
    axisMode: TrendYAxisMode,
    warning: Double,
    modifier: Modifier = Modifier
) {
    val textMeasurer = rememberTextMeasurer()
    val axisStyle = TextStyle(fontSize = 10.sp, color = colors.axis)
    val valueStyle = TextStyle(fontSize = 9.sp, color = colors.axis)
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    // pointerInput 的挂起块不是 Density 作用域，先把左右边距换算成像素再传入
    val density = LocalDensity.current
    val plotLeftPx = with(density) { 44.dp.toPx() }
    val plotRightPx = with(density) { 10.dp.toPx() }

    Canvas(
        modifier = modifier
            .onSizeChanged { canvasSize = it }
            .pointerInput(series, canvasSize) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    fun nearest(pos: Offset): Int? {
                        val w = canvasSize.width
                        val n = series.buckets.size
                        if (w <= 0 || n == 0) return null
                        val plotW = w - plotLeftPx - plotRightPx
                        if (plotW <= 0f) return null
                        val nonNull = series.buckets.indices.filter { series.buckets[it].balance != null }
                        if (nonNull.isEmpty()) return null
                        val touchIdx = if (n <= 1) 0.0 else (((pos.x - plotLeftPx) / plotW) * (n - 1)).toDouble()
                        return nonNull.minByOrNull { abs(it - touchIdx) }
                    }
                    nearest(down.position)?.let(onSelect)
                    drag(down.id) { change ->
                        nearest(change.position)?.let(onSelect)
                        change.consume()
                    }
                }
            }
    ) {
        drawTrendChart(series, selectedIndex, textMeasurer, axisStyle, valueStyle, colors, axisMode, warning)
    }
}

@OptIn(ExperimentalTextApi::class)
private fun DrawScope.drawTrendChart(
    series: TrendSeries,
    selectedIndex: Int?,
    textMeasurer: TextMeasurer,
    axisStyle: TextStyle,
    valueStyle: TextStyle,
    colors: TrendChartColors,
    axisMode: TrendYAxisMode,
    warning: Double
) {
    val left = 44.dp.toPx()
    val right = 10.dp.toPx()
    val top = 26.dp.toPx()
    val bottom = 70.dp.toPx() // 给旋转 45° 的时间标签留足空间，避免与纵轴 “0” 刻度重叠
    val plotW = size.width - left - right
    val plotH = size.height - top - bottom
    if (plotW <= 4f || plotH <= 4f) return

    val buckets = series.buckets
    val n = buckets.size
    val values = buckets.mapNotNull { it.balance }
    if (values.isEmpty()) return

    // ── 纵轴：默认按当前视图数据的 min/max 自适应；固定模式保留 0 起并包含 50 元预警线 ──
    val dataMin = values.min()
    val dataMax = values.max()
    val axis = if (axisMode == TrendYAxisMode.FIXED) {
        ElecTrendRules.fixedYAxis(dataMax, warning)
    } else {
        ElecTrendRules.adaptiveYAxis(dataMin, dataMax, warning = warning)
    }
    val baseline = top + plotH

    fun yOf(v: Double): Float =
        top + ((1.0 - (v - axis.min) / axis.span).toFloat() * plotH)
    // 日视图横轴按记录的真实时间排布（时间间隔越大，点间距越大）；
    // 月/年视图按天/月槽位等距排布，没有记录的槽位留空不连线。
    val dayTimes = if (series.mode == TrendMode.DAY) buckets.map { it.capturedAt } else null
    val dayStamps = dayTimes?.filterNotNull().orEmpty()
    val dayRange = if (dayStamps.size >= 2) {
        val first = dayStamps.min()
        val last = dayStamps.max()
        first to (last - first)
    } else null
    fun xOf(i: Int): Float {
        if (dayTimes != null && dayRange != null) {
            val (t0, span) = dayRange
            if (span <= 0L) return left + plotW / 2f
            val t = dayTimes[i] ?: return left + plotW / 2f
            return left + plotW * ((t - t0).toFloat() / span.toFloat())
        }
        if (dayTimes != null) return left + plotW / 2f
        return if (n <= 1) left + plotW / 2f else left + plotW * i / (n - 1).toFloat()
    }

    // ── 浅色水平网格与纵轴刻度 ──
    for (v in axis.ticks()) {
        val y = yOf(v)
        drawLine(
            colors.grid.copy(alpha = 0.55f),
            Offset(left, y),
            Offset(left + plotW, y),
            strokeWidth = 1.dp.toPx()
        )
        val tl = textMeasurer.measure(formatAxis(v), axisStyle)
        drawText(tl, topLeft = Offset(left - tl.size.width - 6.dp.toPx(), y - tl.size.height / 2f))
    }

    // ── 红色虚线预警线（用户可自设，默认 50 元）：仅当落在当前纵轴范围内时绘制 ──
    if (axis.warningVisible) {
        val warnY = yOf(warning)
        drawLine(
            colors.danger.copy(alpha = 0.85f),
            Offset(left, warnY),
            Offset(left + plotW, warnY),
            strokeWidth = 1.2.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(
                floatArrayOf(8.dp.toPx(), 5.dp.toPx()),
                0f
            )
        )
        val warnText = textMeasurer.measure(
            "${formatAxis(warning)}元预警线",
            TextStyle(fontSize = 9.sp, color = colors.danger, fontWeight = FontWeight.Medium)
        )
        drawText(
            warnText,
            topLeft = Offset(left + plotW - warnText.size.width, warnY - warnText.size.height - 2.dp.toPx())
        )
    }

    // ── 曲线：按连续有记录的槽位分段；空槽位断开，不连线、不补值 ──
    val run = mutableListOf<Offset>()
    fun flushRun() {
        if (run.isEmpty()) return
        if (run.size >= 2) {
            val points = run.toList()
            val linePath = smoothCurve(points)
            val fillPath = Path().apply {
                addPath(linePath)
                lineTo(points.last().x, baseline)
                lineTo(points.first().x, baseline)
                close()
            }
            drawPath(
                fillPath,
                Brush.verticalGradient(
                    colors = listOf(colors.line.copy(alpha = 0.26f), colors.line.copy(alpha = 0.02f)),
                    startY = top,
                    endY = baseline
                )
            )
            drawPath(
                linePath,
                colors.line,
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
        run.clear()
    }
    for (i in 0 until n) {
        val b = buckets[i].balance
        if (b == null) {
            flushRun()
        } else {
            run.add(Offset(xOf(i), yOf(b)))
        }
    }
    flushRun()

    // ── 数据点小圆点：数据稀疏时每个点都画；数据较多时只画最高/最低/选中点，避免满屏圆点 ──
    val sparse = series.dataCount <= 8
    for (i in 0 until n) {
        val b = buckets[i].balance ?: continue
        val point = Offset(xOf(i), yOf(b))
        val color = if (b < warning) colors.danger else colors.line
        val isSelected = selectedIndex == i
        val isExtreme = i == series.maxIndex || i == series.minIndex
        if (sparse || isSelected || isExtreme) {
            if (isSelected) {
                drawCircle(color.copy(alpha = 0.22f), radius = 9.dp.toPx(), center = point)
            }
            drawCircle(color, radius = if (isSelected) 4.dp.toPx() else 2.8.dp.toPx(), center = point)
            // 最高/最低点已有胶囊标签，选中点在图表下方显示数值，这里不再重复画数值避免重叠
            if (sparse && !isExtreme && !isSelected) {
                val text = formatBalance(b)
                val tl = textMeasurer.measure(text, valueStyle.copy(color = color))
                val tx = (point.x - tl.size.width / 2f).coerceIn(left, left + plotW - tl.size.width)
                var ty = point.y - tl.size.height - 5.dp.toPx()
                if (ty < top) ty = point.y + 5.dp.toPx()
                drawText(tl, topLeft = Offset(tx, ty))
            }
        }
    }

    // ── 标注当前视图最高点与最低点 ──
    series.maxIndex?.let { idx ->
        buckets[idx].balance?.let { v ->
            drawPillLabel(
                text = "最高 ¥${formatBalance(v)}",
                anchor = Offset(xOf(idx), yOf(v)),
                above = true,
                textColor = colors.line,
                bgColor = colors.line.copy(alpha = 0.10f),
                textMeasurer = textMeasurer,
                left = left,
                plotRight = left + plotW,
                top = top,
                bottom = baseline,
                surface = colors.surface
            )
        }
    }
    series.minIndex?.let { idx ->
        buckets[idx].balance?.let { v ->
            val sameAsMax = idx == series.maxIndex
            drawPillLabel(
                text = "最低 ¥${formatBalance(v)}",
                anchor = Offset(xOf(idx), yOf(v)),
                above = !sameAsMax, // 最高最低同一点时，最低标注放到点下方，避免与最高标签重叠
                textColor = colors.danger.copy(alpha = 0.9f),
                bgColor = colors.danger.copy(alpha = 0.10f),
                textMeasurer = textMeasurer,
                left = left,
                plotRight = left + plotW,
                top = top,
                bottom = baseline,
                surface = colors.surface,
                extraShiftY = 0f
            )
        }
    }

    // ── 横轴时间标签：旋转 45° 防重叠，并按像素间距抽稀；限制在绘图区内不侵入纵轴刻度 ──
    if (n > 0) {
        val gapPx = 62.dp.toPx()
        val indices = mutableListOf<Int>()
        for (i in 0 until n) {
            if (buckets[i].balance == null) continue
            if (indices.isEmpty() || xOf(i) - xOf(indices.last()) >= gapPx) indices.add(i)
        }
        val lastValid = buckets.indices.lastOrNull { buckets[it].balance != null }
        if (lastValid != null && indices.lastOrNull() != lastValid) {
            if (indices.isNotEmpty() && xOf(lastValid) - xOf(indices.last()) < gapPx) {
                indices[indices.size - 1] = lastValid
            } else {
                indices.add(lastValid)
            }
        }
        val anchorY = baseline + 20.dp.toPx()
        indices.forEach { idx ->
            val text = buckets[idx].label
            val tl = textMeasurer.measure(text, axisStyle)
            // 旋转后文字会向左上方延伸，先计算旋转后的左边界，保证不越过纵轴刻度文字
            val extentLeft = ((tl.size.width + tl.size.height) * 0.7071f) + 2.dp.toPx()
            val anchorX = xOf(idx).coerceIn(
                left + extentLeft,
                (size.width - 2.dp.toPx()).coerceAtLeast(left + extentLeft)
            )
            rotate(degrees = -45f, pivot = Offset(anchorX, anchorY)) {
                drawText(tl, topLeft = Offset(anchorX - tl.size.width, anchorY - tl.size.height))
            }
        }
    }
}

/**
 * 平滑曲线：使用单调三次 Hermite 插值（Fritsch–Carlson）转三次贝塞尔。
 * 每段曲线都限制在相邻两个数据点之间，不会在数据点之外过冲回勾、产生假拐弯。
 */
private fun smoothCurve(points: List<Offset>): Path {
    val path = Path()
    if (points.isEmpty()) return path
    path.moveTo(points.first().x, points.first().y)
    if (points.size == 1) return path
    val segments = MonotoneCurve.segments(
        points.map { it.x },
        points.map { it.y }
    )
    segments.forEach { s ->
        path.cubicTo(s.c1x, s.c1y, s.c2x, s.c2y, s.endX, s.endY)
    }
    return path
}

/** 最高/最低点的小标签（圆角底色 + 文字），自动限制在绘图区内部。 */
@OptIn(ExperimentalTextApi::class)
private fun DrawScope.drawPillLabel(
    text: String,
    anchor: Offset,
    above: Boolean,
    textColor: Color,
    bgColor: Color,
    textMeasurer: TextMeasurer,
    left: Float,
    plotRight: Float,
    top: Float,
    bottom: Float,
    surface: Color,
    extraShiftY: Float = 0f
) {
    val style = TextStyle(fontSize = 9.sp, color = textColor, fontWeight = FontWeight.SemiBold)
    val tl = textMeasurer.measure(text, style)
    val padH = 5.dp.toPx()
    val padV = 2.5.dp.toPx()
    val w = tl.size.width + padH * 2
    val h = tl.size.height + padV * 2
    val x = (anchor.x - w / 2f).coerceIn(left, (plotRight - w).coerceAtLeast(left))
    var y = if (above) anchor.y - h - 9.dp.toPx() else anchor.y + 7.dp.toPx()
    y = (y + extraShiftY).coerceIn(top, (bottom - h).coerceAtLeast(top))
    drawRoundRect(
        color = surface.copy(alpha = 0.86f),
        topLeft = Offset(x, y),
        size = Size(w, h),
        cornerRadius = CornerRadius(4.dp.toPx())
    )
    drawRoundRect(
        color = bgColor,
        topLeft = Offset(x, y),
        size = Size(w, h),
        cornerRadius = CornerRadius(4.dp.toPx())
    )
    drawText(tl, topLeft = Offset(x + padH, y + padV))
}

@Composable
private fun MonthPickerDialog(
    initial: YearMonth,
    onDismiss: () -> Unit,
    onConfirm: (YearMonth) -> Unit
) {
    var ym by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择月份") },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = { ym = ym.minusYears(1) }) {
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, contentDescription = "上一年")
                    }
                    Text("${ym.year}年", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    IconButton(onClick = { ym = ym.plusYears(1) }) {
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = "下一年")
                    }
                }
                Spacer(Modifier.height(8.dp))
                for (row in 0 until 3) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        for (col in 0 until 4) {
                            val month = row * 4 + col + 1
                            val selected = ym.monthValue == month
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(vertical = 3.dp)
                                    .clickable { ym = ym.withMonth(month) }
                            ) {
                                Text(
                                    "${month}月",
                                    modifier = Modifier.padding(vertical = 9.dp),
                                    textAlign = TextAlign.Center,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(ym) }) { Text("确定") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun YearPickerDialog(
    initialYear: Int,
    years: List<Int>,
    onDismiss: () -> Unit,
    onPick: (Int) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择年份") },
        text = {
            LazyColumn(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(years) { year ->
                    val selected = year == initialYear
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
                            )
                            .clickable { onPick(year) }
                            .padding(horizontal = 12.dp, vertical = 12.dp)
                    ) {
                        Text(
                            "${year}年",
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}

/** 纵轴刻度值格式：整数不带小数，小数最多两位且去掉多余的 0。 */
private fun formatAxis(v: Double): String =
    if (abs(v - v.roundToInt()) < 1e-6) v.roundToInt().toString()
    else String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')

/** 余额格式：固定两位小数，例如 7.11。 */
private fun formatBalance(v: Double): String = String.format(Locale.US, "%.2f", v)

private fun formatMinuteTime(ts: Long): String =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").format(
        Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault())
    )

/** 设置电费预警线（元）：默认 50 元，可自行修改，保存后同步用于余额卡片警示和曲线标红。 */
@Composable
private fun WarningLineDialog(
    initial: Double,
    onDismiss: () -> Unit,
    onConfirm: (Double) -> Unit
) {
    var text by remember { mutableStateOf(formatAxis(initial)) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("设置电费预警线") },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    "余额低于预警线时，电费卡片会显示“余额不足”，曲线中低于预警线的点会标红。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        error = null
                    },
                    label = { Text("预警线（元）") },
                    singleLine = true,
                    isError = error != null,
                    supportingText = { error?.let { Text(it) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val value = text.trim().toDoubleOrNull()
                when {
                    value == null || !value.isFinite() || value < 0.0 || value > 100000.0 ->
                        error = "请输入 0–100000 之间的金额，例如 50"
                    else -> onConfirm(value)
                }
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
