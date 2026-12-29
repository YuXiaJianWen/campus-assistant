package com.campus.assistant

import com.campus.assistant.core.util.Hashing
import com.campus.assistant.core.util.ScheduleLanes
import com.campus.assistant.core.util.SectionParser
import com.campus.assistant.core.util.WeekParser
import com.campus.assistant.data.edu.Course
import com.campus.assistant.data.edu.TimetableFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 纯 JVM 单元测试：周次/节次解析、重叠课程分栏、按周过滤。
 * 所有样例均为合成测试数据。
 */
class ScheduleParsingTest {

    @Test
    fun week_fullTermWithChineseCharacters() {
        assertEquals((1..16).toList(), WeekParser.parse("第1-16周"))
    }

    @Test
    fun week_singleWeekOnly() {
        assertEquals(listOf(10), WeekParser.parse("10周"))
    }

    @Test
    fun week_evenSegmentPlusContinuousSegment() {
        assertEquals(
            listOf(4, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17),
            WeekParser.parse("4-6周(双),7-17周")
        )
    }

    @Test
    fun week_separatedRanges() {
        assertEquals(
            listOf(4, 5, 6, 9, 10, 11, 12, 13, 14, 15),
            WeekParser.parse("4-6周,9-15周")
        )
    }

    @Test
    fun week_oddWeeks() {
        assertEquals((1..16 step 2).toList(), WeekParser.parse("1-16周(单)"))
    }

    @Test
    fun week_mergedOverlappingRanges() {
        assertEquals((3..9).toList(), WeekParser.parse("3-7周,5-9周"))
    }

    @Test
    fun week_blankAndGarbage() {
        assertTrue(WeekParser.parse("").isEmpty())
        assertTrue(WeekParser.parse("周").isEmpty())
        assertTrue(WeekParser.parse("abc").isEmpty())
    }

    @Test
    fun section_ranges() {
        assertEquals(listOf(1, 2), SectionParser.parse("1-2节"))
        assertEquals(listOf(1, 2, 3), SectionParser.parse("1-3"))
        assertEquals(listOf(1, 3, 5), SectionParser.parse("1,3,5"))
        assertEquals(listOf(1, 2, 5, 6), SectionParser.parse("1-2节,5-6节"))
        assertTrue(SectionParser.parse("").isEmpty())
    }

    @Test
    fun lanes_splitOverlappingCourses() {
        val p = ScheduleLanes.place(listOf(1..2, 1..2, 3..4))
        assertEquals(0, p[0].lane)
        assertEquals(2, p[0].laneCount)
        assertEquals(1, p[1].lane)
        assertEquals(2, p[1].laneCount)
        assertEquals(0, p[2].lane)
        assertEquals(1, p[2].laneCount)
    }

    @Test
    fun lanes_touchingSectionsConflict() {
        val p = ScheduleLanes.place(listOf(1..2, 2..3))
        assertEquals(2, p[0].laneCount)
        assertEquals(2, p[1].laneCount)
        assertEquals(setOf(0, 1), setOf(p[0].lane, p[1].lane))
    }

    @Test
    fun lanes_nonOverlappingBothFullWidth() {
        val p = ScheduleLanes.place(listOf(1..2, 3..4))
        assertEquals(0, p[0].lane)
        assertEquals(1, p[0].laneCount)
        assertEquals(0, p[1].lane)
        assertEquals(1, p[1].laneCount)
    }

    @Test
    fun lanes_threeWayOverlap() {
        val p = ScheduleLanes.place(listOf(1..4, 2..3, 1..2))
        assertEquals(listOf(3, 3, 3), p.map { it.laneCount })
        assertEquals(3, p.map { it.lane }.toSet().size)
    }

    @Test
    fun timetable_filterByWeekAndDay() {
        val a = Course(key = "a", name = "高等数学", day = 1, sections = listOf(1, 2), weeks = listOf(1, 2, 3))
        val b = Course(key = "b", name = "大学英语", day = 1, sections = listOf(1, 2), weeks = listOf(2, 4))
        val c = Course(key = "c", name = "体育", day = 2, sections = listOf(3, 4), weeks = listOf(2))
        val courses = listOf(a, b, c)

        // 同一时段多门课：按 开始节次 → 结束节次 → 课程名 排序
        assertEquals(listOf("大学英语", "高等数学"), TimetableFilter.activeOn(courses, 2, 1).map { it.name })
        assertEquals(listOf("大学英语"), TimetableFilter.activeOn(courses, 4, 1).map { it.name })
        assertEquals(listOf("体育"), TimetableFilter.activeOn(courses, 2, 2).map { it.name })
        assertTrue(TimetableFilter.activeOn(courses, 5, 1).isEmpty())
    }

    @Test
    fun timetable_maxWeekGrowsWithData() {
        val normal = Course(key = "a", name = "课程", day = 1, sections = listOf(1), weeks = listOf(1, 16))
        assertEquals(20, TimetableFilter.maxWeek(listOf(normal)))
        val late = Course(key = "b", name = "实验", day = 3, sections = listOf(5), weeks = listOf(24))
        assertEquals(24, TimetableFilter.maxWeek(listOf(normal, late)))
        assertEquals(20, TimetableFilter.maxWeek(emptyList()))
    }

    @Test
    fun hashing_isStableAndSeparatesProviders() {
        assertEquals(16, Hashing.userKey("edu", "synthetic-0001").length)
        assertEquals(Hashing.userKey("edu", "synthetic-0001"), Hashing.userKey("edu", " synthetic-0001 "))
        assertTrue(Hashing.userKey("edu", "synthetic-0001") != Hashing.userKey("qzxy", "synthetic-0001"))
        // 仅使用合成学号，不出现任何真实学号
        assertEquals("202****001", Hashing.maskAccount("20250101001"))
        assertEquals("ab", Hashing.maskAccount("ab"))
    }
}
