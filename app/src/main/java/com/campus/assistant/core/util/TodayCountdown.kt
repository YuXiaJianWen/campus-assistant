package com.campus.assistant.core.util

import java.time.LocalTime

enum class CoursePhase { UPCOMING, ONGOING, FINISHED }

/** 今日课程的倒计时状态：phase 为当前阶段，remainingMinutes 为距上课/下课还剩的分钟数。 */
data class CourseCountdown(val phase: CoursePhase, val remainingMinutes: Long, val text: String)

/**
 * 今日课表倒计时：未上课显示“还有 X 分钟上课”，上课中显示“正在上课 · 还有 X 分钟下课”，
 * 下课后显示“已下课”。只依赖传入的时间（秒级），便于单元测试。
 */
object TodayCountdown {

    fun nowSeconds(now: LocalTime = LocalTime.now()): Int =
        now.hour * 3600 + now.minute * 60 + now.second

    fun minutesOf(hhmm: String?): Int? {
        val n = PeriodTimes.normalize(hhmm ?: return null) ?: return null
        return n.substring(0, 2).toInt() * 60 + n.substring(3, 5).toInt()
    }

    fun status(startHhmm: String?, endHhmm: String?, nowSeconds: Int): CourseCountdown? {
        val start = minutesOf(startHhmm) ?: return null
        val end = minutesOf(endHhmm) ?: return null
        return status(start, end, nowSeconds)
    }

    fun status(startMinute: Int, endMinute: Int, nowSeconds: Int): CourseCountdown? {
        if (endMinute <= startMinute) return null
        val startSec = startMinute * 60
        val endSec = endMinute * 60
        return when {
            nowSeconds < startSec -> {
                val mins = ceilMinutes(startSec - nowSeconds)
                CourseCountdown(CoursePhase.UPCOMING, mins, "还有 ${durationText(mins)}上课")
            }
            nowSeconds < endSec -> {
                val mins = ceilMinutes(endSec - nowSeconds)
                CourseCountdown(CoursePhase.ONGOING, mins, "正在上课 · 还有 ${durationText(mins)}下课")
            }
            else -> CourseCountdown(CoursePhase.FINISHED, 0, "已下课")
        }
    }

    /** 向上取整到分钟：剩 1 秒也算 1 分钟。 */
    private fun ceilMinutes(seconds: Int): Long = ((seconds + 59) / 60).toLong()

    fun durationText(minutes: Long): String {
        if (minutes < 60) return "$minutes 分钟"
        val h = minutes / 60
        val m = minutes % 60
        return if (m == 0L) "$h 小时" else "$h 小时 $m 分钟"
    }
}
