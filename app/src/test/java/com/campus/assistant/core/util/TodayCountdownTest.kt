package com.campus.assistant.core.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalTime

class TodayCountdownTest {

    @Test
    fun nowSeconds_convertsClockToSeconds() {
        assertEquals(8 * 3600 + 45 * 60, TodayCountdown.nowSeconds(LocalTime.of(8, 45, 0)))
        assertEquals(0, TodayCountdown.nowSeconds(LocalTime.MIDNIGHT))
    }

    @Test
    fun upcomingCourse_countsDownToStart() {
        // 08:00 上课，07:56:01 时还有 239 秒 → 向上取整 4 分钟
        val c = TodayCountdown.status(8 * 60, 8 * 60 + 45, TodayCountdown.nowSeconds(LocalTime.of(7, 56, 1)))
        assertEquals(CoursePhase.UPCOMING, c?.phase)
        assertEquals(4L, c?.remainingMinutes)
        assertEquals("还有 4 分钟上课", c?.text)
    }

    @Test
    fun ongoingCourse_countsDownToEnd() {
        val c = TodayCountdown.status(8 * 60, 8 * 60 + 45, TodayCountdown.nowSeconds(LocalTime.of(8, 10, 0)))
        assertEquals(CoursePhase.ONGOING, c?.phase)
        assertEquals(35L, c?.remainingMinutes)
        assertEquals("正在上课 · 还有 35 分钟下课", c?.text)
    }

    @Test
    fun exactStart_isOngoing_withFullDuration() {
        val c = TodayCountdown.status(8 * 60, 8 * 60 + 45, 8 * 3600)
        assertEquals(CoursePhase.ONGOING, c?.phase)
        assertEquals(45L, c?.remainingMinutes)
    }

    @Test
    fun exactEnd_isFinished() {
        val c = TodayCountdown.status(8 * 60, 8 * 60 + 45, (8 * 60 + 45) * 60)
        assertEquals(CoursePhase.FINISHED, c?.phase)
        assertEquals(0L, c?.remainingMinutes)
        assertEquals("已下课", c?.text)
    }

    @Test
    fun longDuration_formatsHoursAndMinutes() {
        assertEquals("1 小时", TodayCountdown.durationText(60))
        assertEquals("1 小时 5 分钟", TodayCountdown.durationText(65))
        assertEquals("2 小时", TodayCountdown.durationText(120))
        assertEquals("1 分钟", TodayCountdown.durationText(1))
    }

    @Test
    fun twoHourCourse_remainsOnGoingAndFormatIncludesHours() {
        // 两个连堂：08:00–09:45，09:00 时还有 45 分钟；08:05 时还有 1 小时 40 分钟。
        val atStart = TodayCountdown.status("08:00", "09:45", TodayCountdown.nowSeconds(LocalTime.of(8, 5, 0)))
        assertEquals("正在上课 · 还有 1 小时 40 分钟下课", atStart?.text)
        val twoHoursBefore = TodayCountdown.status("08:00", "10:00", TodayCountdown.nowSeconds(LocalTime.of(7, 0, 0)))
        assertEquals("还有 1 小时上课", twoHoursBefore?.text)
    }

    @Test
    fun hhmmOverload_acceptsSingleDigitHour_andRejectsInvalid() {
        val c = TodayCountdown.status("8:00", "8：45", TodayCountdown.nowSeconds(LocalTime.of(7, 30, 0)))
        assertEquals(CoursePhase.UPCOMING, c?.phase)
        assertEquals(30L, c?.remainingMinutes)
        assertNull(TodayCountdown.status(null, "08:45", 0))
        assertNull(TodayCountdown.status("08:45", "08:00", 0))
        assertNull(TodayCountdown.status("25:00", "26:00", 0))
        assertNull(TodayCountdown.status("abc", "def", 0))
    }
}
