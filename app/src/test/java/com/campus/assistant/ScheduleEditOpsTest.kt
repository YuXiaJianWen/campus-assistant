package com.campus.assistant

import com.campus.assistant.core.util.PeriodTime
import com.campus.assistant.core.util.PeriodTimes
import com.campus.assistant.data.edu.Course
import com.campus.assistant.data.edu.ScheduleEditOps
import com.campus.assistant.data.edu.ScheduleEdits
import com.campus.assistant.data.edu.TimetableFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 课表手动修改（隐藏/覆盖/新增）与作息时间校验的纯 JVM 测试，数据均为合成样例。 */
class ScheduleEditOpsTest {

    private fun course(key: String, name: String, day: Int = 1, start: Int = 1, end: Int = 2, weeks: List<Int> = (1..16).toList()) =
        Course(key = key, name = name, day = day, sections = (start..end).toList(), weeks = weeks, weekText = "1-16周")

    @Test
    fun effective_noEdits_returnsRawCourses() {
        val raw = listOf(course("a", "高等数学"), course("b", "大学英语"))
        assertEquals(raw, ScheduleEditOps.effective(raw, ScheduleEdits()))
    }

    @Test
    fun effective_deletedRawCourseIsHidden() {
        val raw = listOf(course("a", "高等数学"), course("b", "大学英语"))
        val edits = ScheduleEdits(hidden = listOf("a"))
        val result = ScheduleEditOps.effective(raw, edits)
        assertEquals(listOf("b"), result.map { it.key })
    }

    @Test
    fun effective_overriddenRawCourseReplacesOriginal() {
        val raw = listOf(course("a", "高等数学"), course("b", "大学英语"))
        val edited = course("a", "高等数学（改）", day = 3, start = 3, end = 4)
        val edits = ScheduleEdits(overrides = listOf(edited))
        val result = ScheduleEditOps.effective(raw, edits)
        assertEquals(2, result.size)
        assertEquals("高等数学（改）", result.first { it.key == "a" }.name)
        assertEquals(3, result.first { it.key == "a" }.day)
    }

    @Test
    fun effective_manualCoursesAreAppended() {
        val raw = listOf(course("a", "高等数学"))
        val manual = course("manual-1", "晚自习", day = 5, start = 9, end = 10)
        val result = ScheduleEditOps.effective(raw, ScheduleEdits(manual = listOf(manual)))
        assertEquals(listOf("a", "manual-1"), result.map { it.key })
    }

    @Test
    fun save_onRawKey_becomesOverrideNotManual() {
        val rawKeys = setOf("a", "b")
        val edited = course("a", "高等数学（改）")
        val edits = ScheduleEditOps.save(rawKeys, ScheduleEdits(), edited)
        assertTrue(edits.manual.isEmpty())
        assertEquals(listOf(edited), edits.overrides)
    }

    @Test
    fun save_onManualKey_replacesExistingManualCourse() {
        val rawKeys = setOf("a")
        val manual = course("manual-1", "晚自习")
        val edits1 = ScheduleEditOps.save(rawKeys, ScheduleEdits(), manual)
        val updated = manual.copy(name = "自习（新）", day = 6)
        val edits2 = ScheduleEditOps.save(rawKeys, edits1, updated)
        assertEquals(1, edits2.manual.size)
        assertEquals("自习（新）", edits2.manual.first().name)
        assertTrue(edits2.overrides.isEmpty())
    }

    @Test
    fun save_manualKeyGeneratedHasPrefix() {
        val key = ScheduleEditOps.manualKey()
        assertTrue(key.startsWith(ScheduleEditOps.MANUAL_PREFIX))
        assertTrue(key.length > ScheduleEditOps.MANUAL_PREFIX.length + 4)
    }

    @Test
    fun delete_onRawKey_hidesAndDropsOverride() {
        val rawKeys = setOf("a")
        val edits = ScheduleEdits(overrides = listOf(course("a", "改过的课")))
        val after = ScheduleEditOps.delete(rawKeys, edits, course("a", "改过的课"))
        assertEquals(listOf("a"), after.hidden)
        assertTrue(after.overrides.isEmpty())
        assertTrue(ScheduleEditOps.effective(listOf(course("a", "高等数学")), after).isEmpty())
    }

    @Test
    fun delete_onManualKey_removesManualCourse() {
        val rawKeys = setOf("a")
        val manual = course("manual-1", "晚自习")
        val edits = ScheduleEdits(manual = listOf(manual))
        val after = ScheduleEditOps.delete(rawKeys, edits, manual)
        assertTrue(after.manual.isEmpty())
    }

    @Test
    fun saveAfterDelete_restoresRawCourseByClearingHidden() {
        val rawKeys = setOf("a")
        val edits = ScheduleEdits(hidden = listOf("a"))
        val after = ScheduleEditOps.save(rawKeys, edits, course("a", "高等数学（恢复）"))
        assertTrue(after.hidden.isEmpty())
        val result = ScheduleEditOps.effective(listOf(course("a", "高等数学")), after)
        assertEquals(listOf("高等数学（恢复）"), result.map { it.name })
    }

    @Test
    fun editedCourse_weeksAreAppliedByFilter() {
        val edited = course("a", "高数", day = 2, start = 3, end = 4, weeks = listOf(1, 3, 5))
        val all = ScheduleEditOps.effective(emptyList(), ScheduleEdits(manual = listOf(edited)))
        assertTrue(TimetableFilter.activeOn(all, 1, 2).isNotEmpty())
        assertTrue(TimetableFilter.activeOn(all, 2, 2).isEmpty())
        assertTrue(TimetableFilter.activeOn(all, 3, 2).isNotEmpty())
    }

    // ───────────── 作息时间 ─────────────

    @Test
    fun periodTimes_defaultsAreValidAndHaveTenSections() {
        assertEquals(10, PeriodTimes.defaultSections)
        assertNull(PeriodTimes.validate(PeriodTimes.defaults))
        assertEquals("08:00-09:35", PeriodTimes.range(PeriodTimes.defaults, listOf(1, 2)))
    }

    @Test
    fun periodTimes_normalizeAcceptsSingleDigitHour() {
        assertEquals("08:05", PeriodTimes.normalize("8:05"))
        assertEquals("19:00", PeriodTimes.normalize("19：00"))
        assertNull(PeriodTimes.normalize("25:00"))
        assertNull(PeriodTimes.normalize("abc"))
    }

    @Test
    fun periodTimes_validateRejectsBadFormatAndOrder() {
        val badFormat = PeriodTimes.defaults.toMutableList().also { it[0] = PeriodTime("8点", "08:45") }
        assertNotNull(PeriodTimes.validate(badFormat))
        assertTrue(PeriodTimes.validate(badFormat)!!.contains("第 1 节"))

        val reversed = PeriodTimes.defaults.toMutableList().also { it[1] = PeriodTime("09:40", "09:00") }
        assertNotNull(PeriodTimes.validate(reversed))

        val overlap = PeriodTimes.defaults.toMutableList().also { it[2] = PeriodTime("09:30", "10:15") }
        assertNotNull(PeriodTimes.validate(overlap))
        assertTrue(PeriodTimes.validate(overlap)!!.contains("第 3 节"))
    }

    @Test
    fun periodTimes_customTimesDriveRangeAndDisplay() {
        val custom = listOf(
            PeriodTime("08:10", "08:55"),
            PeriodTime("09:00", "09:45"),
            PeriodTime("10:00", "10:45")
        )
        assertNull(PeriodTimes.validate(custom))
        assertEquals("08:10-09:45", PeriodTimes.range(custom, listOf(1, 2)))
        assertEquals("10:00", PeriodTimes.start(custom, 3))
        assertNull(PeriodTimes.start(custom, 4))
    }
}
