package com.campus.assistant.data.edu

/** 学年学期（教务取值：学期 3=第1学期、12=第2学期、16=第3学期）。 */
data class Term(val xnm: String, val xqm: String, val label: String) {
    val key: String get() = "${xnm}_$xqm"
}

data class Course(
    val key: String = "",
    val name: String = "",
    val teacher: String = "",
    val room: String = "",
    val campus: String = "",
    val building: String = "",
    val day: Int = 1,
    val sections: List<Int> = emptyList(),
    val weeks: List<Int> = emptyList(),
    val weekText: String = "",
    val sectionText: String = "",
    val credits: String = "",
    val hours: String = "",
    val teachingClass: String = ""
) {
    val startSection: Int get() = sections.minOrNull() ?: 1
    val endSection: Int get() = sections.maxOrNull() ?: startSection
    val sectionRangeText: String get() = if (startSection == endSection) "$startSection" else "$startSection-$endSection"
}

data class TimetableData(
    val xnm: String = "",
    val xqm: String = "",
    val yearName: String = "",
    val termName: String = "",
    val entryYear: Int? = null,
    val fetchedAt: Long = 0L,
    val courses: List<Course> = emptyList()
)

object TimetableFilter {
    fun activeOn(courses: List<Course>, week: Int, day: Int): List<Course> =
        courses.filter { it.day == day && it.weeks.contains(week) }
            .sortedWith(compareBy({ it.startSection }, { it.endSection }, { it.name }))

    fun maxWeek(courses: List<Course>): Int =
        maxOf(20, courses.flatMap { it.weeks }.maxOrNull() ?: 0)
}

sealed interface EduLoginResult {
    data object Success : EduLoginResult
    data class CaptchaRequired(val image: ByteArray?) : EduLoginResult
    data class Failure(
        val message: String,
        val captchaRequired: Boolean = false,
        val image: ByteArray? = null
    ) : EduLoginResult
}

open class EduException(message: String) : Exception(message)
class EduNetworkException(message: String) : EduException(message)
class EduSessionExpiredException : EduException("登录状态已过期，请重新登录")
class EduAuthException(message: String) : EduException(message)
class EduDataException(message: String) : EduException(message)
