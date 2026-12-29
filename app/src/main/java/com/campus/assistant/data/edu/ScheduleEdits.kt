package com.campus.assistant.data.edu

import java.util.UUID

/**
 * 用户对本学期课表的手动修改，按学期保存在用户本地目录：
 *  - hidden：被删除的教务课程 key；
 *  - overrides：被修改过的教务课程（按原 key 覆盖）；
 *  - manual：手动新增的课程。
 * 刷新教务课表只更新原始缓存，这些修改始终叠加显示，不会被覆盖。
 */
data class ScheduleEdits(
    val hidden: List<String> = emptyList(),
    val overrides: List<Course> = emptyList(),
    val manual: List<Course> = emptyList()
) {
    val isEmpty: Boolean get() = hidden.isEmpty() && overrides.isEmpty() && manual.isEmpty()
}

object ScheduleEditOps {
    const val MANUAL_PREFIX = "manual-"

    fun manualKey(): String = MANUAL_PREFIX + UUID.randomUUID().toString().take(8)

    /** 把用户修改叠加到教务原始课程列表上。 */
    fun effective(raw: List<Course>, edits: ScheduleEdits): List<Course> {
        val hidden = edits.hidden.toSet()
        val overrideKeys = edits.overrides.map { it.key }.toSet()
        val kept = raw.filter { it.key !in hidden && it.key !in overrideKeys }
        return kept + edits.overrides + edits.manual
    }

    /** 新增或保存修改：key 属于教务原始课程则记为覆盖，否则记入手动课程。 */
    fun save(rawKeys: Set<String>, edits: ScheduleEdits, course: Course): ScheduleEdits =
        if (course.key in rawKeys) {
            edits.copy(
                overrides = edits.overrides.filter { it.key != course.key } + course,
                hidden = edits.hidden.filter { it != course.key }
            )
        } else {
            edits.copy(manual = edits.manual.filter { it.key != course.key } + course)
        }

    /** 删除课程：教务课程记为隐藏（清除其覆盖），手动课程直接移除。 */
    fun delete(rawKeys: Set<String>, edits: ScheduleEdits, course: Course): ScheduleEdits =
        if (course.key in rawKeys) {
            edits.copy(
                overrides = edits.overrides.filter { it.key != course.key },
                hidden = (edits.hidden + course.key).distinct()
            )
        } else {
            edits.copy(manual = edits.manual.filter { it.key != course.key })
        }
}
