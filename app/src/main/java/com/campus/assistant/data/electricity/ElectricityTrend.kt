package com.campus.assistant.data.electricity

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 电费余额趋势的视图模式与聚合方式。
 * - 日：选某一天，展示当天全部记录（横轴为时:分）；
 * - 月：选某年某月，按天聚合，每天取当天最后一条记录的余额；
 * - 年：选某一年，按月聚合，每月取该月最后一条记录的余额。
 */
enum class TrendMode(val label: String, val aggregation: String) {
    DAY("日", "当天每次记录"),
    MONTH("月", "每天最后一次记录"),
    YEAR("年", "每月最后一次记录")
}

/** 一条用于绘图的余额采样（timestamp 毫秒 + 余额元）。 */
data class TrendSample(val capturedAt: Long, val balance: Double) {
    fun date(zone: ZoneId = ZoneId.systemDefault()): LocalDate =
        Instant.ofEpochMilli(capturedAt).atZone(zone).toLocalDate()
}

/**
 * 曲线图上的一个槽位：balance 为 null 表示该天/该月没有记录（留空、不连线、不补值）。
 * capturedAt 仅在有记录时存在，用于悬停/选中时展示具体时间。
 */
data class TrendBucket(val label: String, val balance: Double?, val capturedAt: Long? = null)

/** 某个视图（日/月/年 + 选定时间范围）下的完整曲线数据。 */
data class TrendSeries(
    val mode: TrendMode,
    val subtitle: String,
    val buckets: List<TrendBucket>
) {
    val dataCount: Int get() = buckets.count { it.balance != null }

    /** 当前视图最高点所在槽位（并列时取最早一个）。 */
    val maxIndex: Int? get() = buckets.indices
        .filter { buckets[it].balance != null }
        .maxByOrNull { buckets[it].balance!! }

    /** 当前视图最低点所在槽位（并列时取最早一个）。 */
    val minIndex: Int? get() = buckets.indices
        .filter { buckets[it].balance != null }
        .minByOrNull { buckets[it].balance!! }

    val maxBalance: Double? get() = maxIndex?.let { buckets[it].balance }
    val minBalance: Double? get() = minIndex?.let { buckets[it].balance }
}

/** 电费记录与图表相关规则（纯函数，便于单元测试）。 */
object ElecTrendRules {
    /** 两次记录至少间隔 60 秒；不足 60 秒的打开/刷新忽略，不新增记录。 */
    const val MIN_RECORD_INTERVAL_MS = 60_000L

    /** 余额预警线：50 元。低于该值的点标红，其余标蓝。 */
    const val WARNING_BALANCE = 50.0

    /** 自适应纵轴时，上下各留数据跨度的 25% 作为 padding。 */
    const val Y_PADDING_RATIO = 0.25

    /** 纵轴最小跨度（元）：数据波动很小或完全相等时避免纵轴过窄、曲线锯齿失真。 */
    const val MIN_Y_SPAN = 1.0

    /** 自适应/固定纵轴的目标刻度段数（用于计算“好看”的刻度步长）。 */
    private const val Y_TICK_TARGET = 5.0

    /** 上一次记录时间不存在，或与新记录时间间隔 ≥ 60 秒时才记录。 */
    fun shouldRecord(latestCapturedAt: Long?, newCapturedAt: Long): Boolean {
        if (latestCapturedAt == null) return true
        return newCapturedAt - latestCapturedAt >= MIN_RECORD_INTERVAL_MS
    }

    /**
     * 自适应纵轴范围：根据当前视图内数据的最小值与最大值动态计算。
     * - 上下各留数据跨度的 25% 作为 padding（需求要求 20%~30%）；
     * - 跨度不足 [minSpan]（默认 1 元）时，以数据中点为中心展开到最小跨度；
     * - 余额非负：下限不低于 0，触底时整体上移保持跨度不变；
     * - 50 元预警线只有落在 [min, max] 内时 warningVisible 才为 true。
     */
    fun adaptiveYAxis(
        minValue: Double,
        maxValue: Double,
        paddingRatio: Double = Y_PADDING_RATIO,
        minSpan: Double = MIN_Y_SPAN,
        warning: Double = WARNING_BALANCE
    ): TrendYAxis {
        val lo = min(minValue, maxValue)
        val hi = max(minValue, maxValue)
        val dataSpan = (hi - lo).coerceAtLeast(0.0)
        val paddedSpan = max(dataSpan * (1.0 + 2.0 * paddingRatio), minSpan)
        val mid = (lo + hi) / 2.0
        var lower = mid - paddedSpan / 2.0
        var upper = mid + paddedSpan / 2.0
        if (lower < 0.0) {
            // 下限不低于 0：触底后整体上移，保持跨度不缩小
            upper -= lower
            lower = 0.0
        }
        if (upper - lower < minSpan) upper = lower + minSpan
        return niceAxis(lower, upper, warning)
    }

    /**
     * 固定纵轴（旧行为，保留为可选项）：下限 0，上限至少包含 50 元预警线。
     */
    fun fixedYAxis(
        maxValue: Double,
        warning: Double = WARNING_BALANCE
    ): TrendYAxis {
        val upper = max(maxValue, warning) * 1.05
        val step = niceStep(upper / Y_TICK_TARGET)
        val axisMax = ceil(upper / step) * step
        return TrendYAxis(
            min = 0.0,
            max = axisMax,
            step = step,
            warningVisible = warning >= 0.0 && warning <= axisMax + 1e-9
        )
    }

    /** 把 padding 后的区间对齐到“好看”的刻度边界。 */
    private fun niceAxis(lower: Double, upper: Double, warning: Double): TrendYAxis {
        val rawStep = (upper - lower) / Y_TICK_TARGET
        val step = niceStep(rawStep)
        var axisMin = floor(lower / step) * step
        var axisMax = ceil(upper / step) * step
        if (axisMin < 0.0 || abs(axisMin) < 1e-9) axisMin = 0.0
        if (axisMax - axisMin < step) axisMax = axisMin + step
        return TrendYAxis(
            min = axisMin,
            max = axisMax,
            step = step,
            warningVisible = warning >= axisMin - 1e-9 && warning <= axisMax + 1e-9
        )
    }

    /** 取“好看”的纵轴刻度步长：1、2、2.5、5、10 × 10^n。 */
    fun niceStep(raw: Double): Double {
        if (raw <= 0.0 || raw.isNaN() || raw.isInfinite()) return 1.0
        val exponent = floor(log10(raw))
        val base = 10.0.pow(exponent)
        val fraction = raw / base
        val nice = when {
            fraction <= 1.0 -> 1.0
            fraction <= 2.0 -> 2.0
            fraction <= 2.5 -> 2.5
            fraction <= 5.0 -> 5.0
            else -> 10.0
        }
        return nice * base
    }
}

/** 纵轴缩放模式：默认自适应；固定模式保留 0 起且包含 50 元预警线的旧刻度，供用户切换。 */
enum class TrendYAxisMode(val label: String) {
    ADAPTIVE("自适应"),
    FIXED("固定")
}

/**
 * 曲线图纵轴配置（单位：元）。
 * @property min 纵轴下限（≥ 0）
 * @property max 纵轴上限（> min）
 * @property step 刻度步长
 * @property warningVisible 50 元预警线是否落在 [min, max] 内（只有可见时才绘制）
 */
data class TrendYAxis(
    val min: Double,
    val max: Double,
    val step: Double,
    val warningVisible: Boolean
) {
    val span: Double get() = max - min

    /** 纵轴刻度值列表（含上下限）。 */
    fun ticks(): List<Double> {
        if (step <= 0.0 || span <= 0.0) return listOf(min, max)
        val count = (span / step).roundToInt()
        return (0..count).map { min + step * it }
    }
}

/** 把本机保存的 ElecReading 列表转换为 日/月/年 三种视图的曲线数据。 */
object ElectricityTrend {
    private val hourMinute: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    /**
     * 解析历史采样：余额优先取 balance，旧数据没有 balance 时回退到 value。
     * 时间非法或数值无法解析的记录直接丢弃。
     */
    fun samples(readings: List<ElecReading>): List<TrendSample> = readings.mapNotNull { r ->
        val value = (r.balance?.takeIf { it.isNotBlank() } ?: r.value).trim().toDoubleOrNull()
            ?: return@mapNotNull null
        if (r.capturedAt <= 0) null else TrendSample(r.capturedAt, value)
    }.sortedBy { it.capturedAt }

    /** 最新一条记录的日期（用于默认选中最新一天/月/年）。 */
    fun latestDate(samples: List<TrendSample>, zone: ZoneId = ZoneId.systemDefault()): LocalDate? =
        samples.maxByOrNull { it.capturedAt }?.date(zone)

    /** 日视图：某一天的全部记录，按时:分升序，不聚合。 */
    fun daySeries(
        samples: List<TrendSample>,
        day: LocalDate,
        zone: ZoneId = ZoneId.systemDefault()
    ): TrendSeries {
        // 合并短时间（60 秒）内的重复记录，只保留最后一条，避免同一分钟内画出许多重复点
        val merged = mutableListOf<TrendSample>()
        for (s in samples.filter { it.date(zone) == day }.sortedBy { it.capturedAt }) {
            val last = merged.lastOrNull()
            if (last != null && s.capturedAt - last.capturedAt < ElecTrendRules.MIN_RECORD_INTERVAL_MS) {
                merged[merged.size - 1] = s
            } else {
                merged.add(s)
            }
        }
        val list = merged
        val buckets = list.map { s ->
            val label = Instant.ofEpochMilli(s.capturedAt).atZone(zone).format(hourMinute)
            TrendBucket(label = label, balance = s.balance, capturedAt = s.capturedAt)
        }
        return TrendSeries(
            mode = TrendMode.DAY,
            subtitle = "${day.year}年${day.monthValue}月${day.dayOfMonth}日 · ${TrendMode.DAY.aggregation}",
            buckets = buckets
        )
    }

    /** 月视图：按天聚合，每天取当天最后一条记录；没有记录的天为 null（留空不连线）。 */
    fun monthSeries(
        samples: List<TrendSample>,
        month: YearMonth,
        zone: ZoneId = ZoneId.systemDefault()
    ): TrendSeries {
        val lastOfDay = samples
            .filter { YearMonth.from(it.date(zone)) == month }
            .groupBy { it.date(zone).dayOfMonth }
            .mapValues { (_, list) -> list.maxBy { it.capturedAt } }
        val buckets = (1..month.lengthOfMonth()).map { day ->
            val s = lastOfDay[day]
            TrendBucket(
                label = "${day}日",
                balance = s?.balance,
                capturedAt = s?.capturedAt
            )
        }
        return TrendSeries(
            mode = TrendMode.MONTH,
            subtitle = "${month.year}年${month.monthValue}月 · ${TrendMode.MONTH.aggregation}",
            buckets = buckets
        )
    }

    /** 年视图：按月聚合，每月取该月最后一条记录；没有记录的月为 null（留空不连线）。 */
    fun yearSeries(
        samples: List<TrendSample>,
        year: Int,
        zone: ZoneId = ZoneId.systemDefault()
    ): TrendSeries {
        val lastOfMonth = samples
            .filter { it.date(zone).year == year }
            .groupBy { it.date(zone).monthValue }
            .mapValues { (_, list) -> list.maxBy { it.capturedAt } }
        val buckets = (1..12).map { month ->
            val s = lastOfMonth[month]
            TrendBucket(
                label = "${month}月",
                balance = s?.balance,
                capturedAt = s?.capturedAt
            )
        }
        return TrendSeries(
            mode = TrendMode.YEAR,
            subtitle = "${year}年 · ${TrendMode.YEAR.aggregation}",
            buckets = buckets
        )
    }
}
