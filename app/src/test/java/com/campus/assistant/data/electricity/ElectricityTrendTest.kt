package com.campus.assistant.data.electricity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

class ElectricityTrendTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun ts(y: Int, m: Int, d: Int, h: Int = 0, min: Int = 0): Long =
        LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()

    private fun sample(y: Int, m: Int, d: Int, h: Int, min: Int, balance: Double) =
        TrendSample(ts(y, m, d, h, min), balance)

    // ───────────── 60 秒去重规则 ─────────────

    @Test
    fun `shouldRecord allows first record then requires 60 seconds`() {
        val base = 1_800_000_000_000L
        assertTrue(ElecTrendRules.shouldRecord(null, base))
        assertFalse(ElecTrendRules.shouldRecord(base, base))
        assertFalse(ElecTrendRules.shouldRecord(base, base + 59_999L))
        assertTrue(ElecTrendRules.shouldRecord(base, base + 60_000L))
        assertTrue(ElecTrendRules.shouldRecord(base, base + 120_000L))
        // 系统时间被往回调时，不新增记录，避免时间乱序
        assertFalse(ElecTrendRules.shouldRecord(base, base - 10_000L))
    }

    // ───────────── 采样解析 ─────────────

    @Test
    fun `samples prefer balance and fall back to value`() {
        val list = listOf(
            ElecReading(value = "3", balance = "7.11", capturedAt = ts(2026, 12, 29, 3, 43)),
            ElecReading(value = "5.5", balance = null, capturedAt = ts(2026, 12, 29, 2, 0)),
            ElecReading(value = "6.2", balance = "", capturedAt = ts(2026, 12, 29, 1, 0)),
            ElecReading(value = "abc", balance = null, capturedAt = ts(2026, 12, 29, 0, 30)),
            ElecReading(value = "1", balance = "1", capturedAt = 0L)
        )
        val samples = ElectricityTrend.samples(list)
        assertEquals(listOf(6.2, 5.5, 7.11), samples.map { it.balance })
        assertEquals(ts(2026, 12, 29, 1, 0), samples[0].capturedAt)

        assertNull(ElectricityTrend.latestDate(emptyList(), zone))
        assertEquals(
            LocalDate.of(2026, 12, 29),
            ElectricityTrend.latestDate(samples, zone)
        )
    }

    // ───────────── 日视图 ─────────────

    @Test
    fun `daySeries keeps all records of that day in time order with hour minute labels`() {
        val samples = listOf(
            sample(2026, 12, 29, 9, 5, 8.0),
            sample(2026, 12, 29, 7, 30, 7.5),
            sample(2026, 12, 29, 18, 0, 4.2),
            sample(2026, 12, 28, 23, 59, 9.9)
        )
        val s = ElectricityTrend.daySeries(samples, LocalDate.of(2026, 12, 29), zone)
        assertEquals(TrendMode.DAY, s.mode)
        assertEquals(listOf("07:30", "09:05", "18:00"), s.buckets.map { it.label })
        assertEquals(listOf(7.5, 8.0, 4.2), s.buckets.map { it.balance })
        assertEquals(3, s.dataCount)
        assertEquals(1, s.maxIndex)
        assertEquals(8.0, s.maxBalance!!, 1e-9)
        assertEquals(2, s.minIndex)
        assertEquals(4.2, s.minBalance!!, 1e-9)
        assertTrue(s.subtitle.contains("2026年12月29日"))

        val empty = ElectricityTrend.daySeries(samples, LocalDate.of(2026, 12, 27), zone)
        assertEquals(0, empty.dataCount)
        assertNull(empty.maxIndex)
        assertNull(empty.minIndex)
    }

    @Test
    fun `daySeries merges records within 60 seconds keeping the last one`() {
        val base = ts(2026, 12, 29, 9, 0)
        val samples = listOf(
            TrendSample(base, 8.0),
            TrendSample(base + 30_000, 7.9),
            TrendSample(base + 60_000, 7.8),
            TrendSample(base + 90_000, 7.7),
            TrendSample(base + 120_000, 7.6)
        )
        val s = ElectricityTrend.daySeries(samples, LocalDate.of(2026, 12, 29), zone)
        // 09:00:00 → 09:00:30 → 09:01:00 → 09:01:30 相邻间隔均 < 60s，合并为 09:01:30 一条；
        // 09:02:00 与 09:01:30 相距 30s 也并入 → 只剩 09:02 一条
        assertEquals(1, s.dataCount)
        assertEquals(7.6, s.buckets[0].balance!!, 1e-9)
        assertEquals("09:02", s.buckets[0].label)

        val spaced = listOf(
            TrendSample(base, 8.0),
            TrendSample(base + 30_000, 7.9),
            TrendSample(base + 120_000, 7.6)
        )
        val s2 = ElectricityTrend.daySeries(spaced, LocalDate.of(2026, 12, 29), zone)
        assertEquals(2, s2.dataCount)
        assertEquals(listOf("09:00", "09:02"), s2.buckets.map { it.label })
        assertEquals(listOf(7.9, 7.6), s2.buckets.map { it.balance })
        // 真实时间戳保留，供日视图横轴按真实时间排布
        assertEquals(base + 30_000, s2.buckets[0].capturedAt)
        assertEquals(ts(2026, 12, 29, 9, 2), s2.buckets[1].capturedAt)
    }

    // ───────────── 月视图 ─────────────

    @Test
    fun `monthSeries aggregates per day taking the last record and leaves gaps null`() {
        val samples = listOf(
            sample(2026, 12, 1, 8, 0, 10.0),
            sample(2026, 12, 1, 21, 0, 9.5),
            sample(2026, 12, 4, 12, 0, 8.0),
            sample(2026, 12, 4, 13, 0, 7.25),
            sample(2026, 12, 15, 6, 0, 3.0),
            sample(2026, 11, 30, 23, 0, 99.0),
            sample(2027, 1, 1, 0, 1, 88.0)
        )
        val s = ElectricityTrend.monthSeries(samples, YearMonth.of(2026, 12), zone)
        assertEquals(TrendMode.MONTH, s.mode)
        assertEquals(31, s.buckets.size) // 2026 年 12 月有 31 天
        assertEquals("1日", s.buckets[0].label)
        assertEquals("31日", s.buckets[30].label)

        // 每天取当天最后一条
        assertEquals(9.5, s.buckets[0].balance!!, 1e-9)
        assertEquals(7.25, s.buckets[3].balance!!, 1e-9)
        assertEquals(3.0, s.buckets[14].balance!!, 1e-9)
        // 没有记录的天留空，不补值
        assertNull(s.buckets[1].balance)
        assertNull(s.buckets[2].balance)
        assertNull(s.buckets[30].balance)
        assertEquals(3, s.dataCount)

        // 最高/最低与月份过滤
        assertEquals(0, s.maxIndex)
        assertEquals(14, s.minIndex)
        assertEquals(9.5, s.maxBalance!!, 1e-9)
        assertEquals(3.0, s.minBalance!!, 1e-9)
        assertTrue(s.subtitle.contains("2026年12月"))

        val leap = ElectricityTrend.monthSeries(samples, YearMonth.of(2024, 2), zone)
        assertEquals(29, leap.buckets.size)
        assertEquals(0, leap.dataCount)
    }

    // ───────────── 年视图 ─────────────

    @Test
    fun `yearSeries aggregates per month taking the last record and leaves gaps null`() {
        val samples = listOf(
            sample(2026, 1, 5, 8, 0, 12.0),
            sample(2026, 1, 31, 23, 0, 11.0),
            sample(2026, 3, 10, 10, 0, 6.0),
            sample(2026, 3, 20, 10, 0, 5.5),
            sample(2026, 12, 29, 3, 45, 2.0),
            sample(2025, 12, 31, 23, 59, 77.0),
            sample(2027, 1, 1, 0, 5, 66.0)
        )
        val s = ElectricityTrend.yearSeries(samples, 2026, zone)
        assertEquals(TrendMode.YEAR, s.mode)
        assertEquals(12, s.buckets.size)
        assertEquals("1月", s.buckets[0].label)
        assertEquals("12月", s.buckets[11].label)

        assertEquals(11.0, s.buckets[0].balance!!, 1e-9)
        assertEquals(5.5, s.buckets[2].balance!!, 1e-9)
        assertEquals(2.0, s.buckets[11].balance!!, 1e-9)
        // 没有记录的月份留空
        assertNull(s.buckets[1].balance)
        assertNull(s.buckets[10].balance)
        assertEquals(3, s.dataCount)
        assertEquals(0, s.maxIndex)
        assertEquals(11, s.minIndex)
        assertTrue(s.subtitle.contains("2026年"))

        val empty = ElectricityTrend.yearSeries(samples, 2024, zone)
        assertEquals(0, empty.dataCount)
        assertNotNull(empty.buckets)
    }

    // ───────────── 自适应纵轴（v0.7.1） ─────────────

    @Test
    fun `adaptiveYAxis expands tiny fluctuations and hides warning line when 50 is out of range`() {
        val axis = ElecTrendRules.adaptiveYAxis(6.97, 7.19)
        assertTrue(axis.min >= 0.0)
        assertTrue(axis.min <= 6.97)
        assertTrue(axis.max >= 7.19)
        assertTrue(axis.span >= ElecTrendRules.MIN_Y_SPAN - 1e-9)
        // 0.22 元的波动应占据纵轴至少 10% 的高度，不再被压成直线
        assertTrue((7.19 - 6.97) / axis.span >= 0.10)
        assertFalse(axis.warningVisible)
        // 刻度应覆盖完整纵轴范围
        assertEquals(axis.min, axis.ticks().first(), 1e-9)
        assertEquals(axis.max, axis.ticks().last(), 1e-9)
    }

    @Test
    fun `adaptiveYAxis uses minimum span when all values are equal`() {
        val axis = ElecTrendRules.adaptiveYAxis(7.0, 7.0)
        assertTrue(axis.span >= ElecTrendRules.MIN_Y_SPAN - 1e-9)
        assertTrue(axis.min <= 7.0 && axis.max >= 7.0)
        assertFalse(axis.warningVisible)

        val single = ElecTrendRules.adaptiveYAxis(7.05, 7.05)
        assertTrue(single.span >= ElecTrendRules.MIN_Y_SPAN - 1e-9)
        assertTrue(single.min <= 7.05 && single.max >= 7.05)
    }

    @Test
    fun `adaptiveYAxis never goes below zero`() {
        val axis = ElecTrendRules.adaptiveYAxis(0.0, 0.2)
        assertEquals(0.0, axis.min, 1e-9)
        assertTrue(axis.max >= 0.2)
        assertTrue(axis.span >= ElecTrendRules.MIN_Y_SPAN - 1e-9)

        val equalZero = ElecTrendRules.adaptiveYAxis(0.0, 0.0)
        assertEquals(0.0, equalZero.min, 1e-9)
        assertTrue(equalZero.span >= ElecTrendRules.MIN_Y_SPAN - 1e-9)
    }

    @Test
    fun `adaptiveYAxis shows warning line only when 50 is inside visible range`() {
        val around = ElecTrendRules.adaptiveYAxis(48.0, 52.0)
        assertTrue(around.min <= 50.0 && around.max >= 50.0)
        assertTrue(around.warningVisible)

        val high = ElecTrendRules.adaptiveYAxis(100.0, 120.0)
        assertFalse(high.warningVisible)

        val low = ElecTrendRules.adaptiveYAxis(2.0, 9.0)
        assertFalse(low.warningVisible)
    }

    @Test
    fun `adaptiveYAxis pads data span and is not stretched by warning line`() {
        val axis = ElecTrendRules.adaptiveYAxis(100.0, 120.0)
        assertTrue(axis.min <= 100.0)
        assertTrue(axis.max >= 120.0)
        assertTrue(axis.max < 200.0)
    }

    @Test
    fun `fixedYAxis keeps zero based scale containing warning line`() {
        val axis = ElecTrendRules.fixedYAxis(7.19)
        assertEquals(0.0, axis.min, 1e-9)
        assertTrue(axis.max >= 50.0)
        assertTrue(axis.warningVisible)
        assertEquals(0.0, axis.ticks().first(), 1e-9)
        assertTrue(axis.ticks().last() >= 50.0)
    }
}
