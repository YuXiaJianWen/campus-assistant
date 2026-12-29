package com.campus.assistant.core.util

import java.util.Locale

/** 某一节课的上课时间（HH:mm）。 */
data class PeriodTime(val start: String, val end: String)

/** 保存在用户本地的作息时间配置。 */
data class PeriodTimesConfig(val times: List<PeriodTime> = PeriodTimes.defaults)

/**
 * 节次对应的上课时间。
 *
 * 默认值参考湖北师范大学教务处公开作息时间表（1-10 节）；用户可在课表页“调整作息时间”
 * 里自行修改，修改结果按用户保存在本机，退出登录时随用户数据一起清除。
 */
object PeriodTimes {
    val defaults: List<PeriodTime> = listOf(
        PeriodTime("08:00", "08:45"), // 第1节
        PeriodTime("08:50", "09:35"), // 第2节
        PeriodTime("10:00", "10:45"), // 第3节
        PeriodTime("10:50", "11:35"), // 第4节
        PeriodTime("14:20", "15:05"), // 第5节
        PeriodTime("15:10", "15:55"), // 第6节
        PeriodTime("16:20", "17:05"), // 第7节
        PeriodTime("17:10", "17:55"), // 第8节
        PeriodTime("19:00", "19:45"), // 第9节
        PeriodTime("19:50", "20:35")  // 第10节
    )

    /** 默认显示的节次数（10 节）。 */
    val defaultSections: Int get() = defaults.size

    fun start(times: List<PeriodTime>, section: Int): String? = times.getOrNull(section - 1)?.start

    fun end(times: List<PeriodTime>, section: Int): String? = times.getOrNull(section - 1)?.end

    /** 返回某节课（或连续多节）的起止时间，如 "08:00-09:35"；未知节次返回 null。 */
    fun range(times: List<PeriodTime>, sections: List<Int>): String? {
        if (sections.isEmpty()) return null
        val first = sections.min()
        val last = sections.max()
        val s = start(times, first) ?: return null
        val e = end(times, last) ?: return null
        return "$s-$e"
    }

    // 兼容旧调用：使用默认作息表
    fun start(section: Int): String? = start(defaults, section)
    fun end(section: Int): String? = end(defaults, section)
    fun range(sections: List<Int>): String? = range(defaults, sections)

    private val CLOCK = Regex("^(\\d{1,2})[:：.](\\d{2})$")

    /** 把 "8:00" / "8：00" 规范成 "08:00"；格式或数值不合法返回 null。 */
    fun normalize(raw: String): String? {
        val m = CLOCK.matchEntire(raw.trim()) ?: return null
        val h = m.groupValues[1].toIntOrNull() ?: return null
        val min = m.groupValues[2].toIntOrNull() ?: return null
        if (h !in 0..23 || min !in 0..59) return null
        return String.format(Locale.US, "%02d:%02d", h, min)
    }

    private fun minutes(hhmm: String): Int? {
        val n = normalize(hhmm) ?: return null
        val (h, m) = n.split(":")
        return h.toInt() * 60 + m.toInt()
    }

    /** 校验整张作息表；返回中文错误提示，null 表示通过。 */
    fun validate(times: List<PeriodTime>): String? {
        if (times.isEmpty()) return "至少需要保留 1 节课的作息时间"
        var prevEnd = -1
        times.forEachIndexed { i, t ->
            val s = normalize(t.start) ?: return "第 ${i + 1} 节开始时间格式不正确，请按 08:00 的格式输入"
            val e = normalize(t.end) ?: return "第 ${i + 1} 节结束时间格式不正确，请按 08:45 的格式输入"
            val sm = minutes(s)!!
            val em = minutes(e)!!
            if (em <= sm) return "第 ${i + 1} 节的结束时间要晚于开始时间"
            if (prevEnd >= 0 && sm < prevEnd) return "第 ${i + 1} 节的开始时间早于上一节的结束时间"
            prevEnd = em
        }
        return null
    }

    /** 校验通过后用于保存的规范化列表。 */
    fun normalized(times: List<PeriodTime>): List<PeriodTime> =
        times.map { PeriodTime(normalize(it.start) ?: it.start, normalize(it.end) ?: it.end) }
}
