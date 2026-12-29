package com.campus.assistant.ui.schedule

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.campus.assistant.CampusApp
import com.campus.assistant.core.util.PeriodTime
import com.campus.assistant.core.util.PeriodTimes
import com.campus.assistant.core.util.WeekParser
import com.campus.assistant.data.edu.Course
import com.campus.assistant.data.edu.EduAuthException
import com.campus.assistant.data.edu.EduLoginResult
import com.campus.assistant.data.edu.ScheduleEditOps
import com.campus.assistant.data.edu.ScheduleEdits
import com.campus.assistant.data.edu.Term
import com.campus.assistant.data.edu.TimetableData
import com.campus.assistant.data.edu.TimetableFilter
import com.campus.assistant.data.edu.TodoItem
import com.campus.assistant.data.edu.TodoOps
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

enum class ScheduleViewMode { TODAY, WEEK }

/** 课程编辑窗口：original 为空表示新增；否则为被编辑的课程（教务课程或手动课程）。 */
data class CourseEditorState(
    val original: Course? = null,
    val prefillDay: Int? = null,
    val prefillStart: Int? = null
)

data class ScheduleUiState(
    val loggedIn: Boolean = false,
    val username: String = "",
    val loggingIn: Boolean = false,
    val loginError: String? = null,
    val captchaBytes: ByteArray? = null,
    val needCaptcha: Boolean = false,

    val term: Term? = null,
    val terms: List<Term> = emptyList(),
    val data: TimetableData? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val lastSyncedAt: Long? = null,

    val semesterStart: LocalDate? = null,
    val currentWeek: Int? = null,
    val selectedWeek: Int = 1,
    val viewMode: ScheduleViewMode = ScheduleViewMode.TODAY,
    val showStartDialog: Boolean = false,
    val detailCourse: Course? = null,
    val edits: ScheduleEdits = ScheduleEdits(),
    val periodTimes: List<PeriodTime> = PeriodTimes.defaults,
    val showPeriodDialog: Boolean = false,
    val courseEditor: CourseEditorState? = null,
    val todos: List<TodoItem> = emptyList(),
    val message: String? = null
) {
    val maxWeek: Int get() = TimetableFilter.maxWeek(data?.courses.orEmpty())
}

class ScheduleViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = (app as CampusApp).container.eduRepository

    private val _state = MutableStateFlow(ScheduleUiState())
    val state: StateFlow<ScheduleUiState> = _state.asStateFlow()

    /** 教务返回的原始课表（不含手动修改）；state.data 始终是叠加手动修改后的结果。 */
    private var rawData: TimetableData? = null

    init {
        restoreSession()
    }

    // ───────────────────────── 启动恢复（离线优先） ─────────────────────────

    private fun restoreSession() {
        val user = repo.activeUser() ?: return
        val meta = repo.meta(user)
        val terms = buildTerms(meta.entryYear)
        val term = meta.lastTermKey
            ?.let { key -> terms.firstOrNull { it.key == key } ?: termFromKey(key) }
            ?: defaultTerm()
        val cached = repo.cached(user, term.xnm, term.xqm)
        rawData = cached
        val edits = repo.edits(user, term.xnm, term.xqm)
        val data = effective(cached, edits, term)
        val times = repo.periodTimes(user) ?: PeriodTimes.defaults
        val todos = repo.todos(user)
        val start = meta.semesterStartByTerm?.get(term.key)?.let { LocalDate.ofEpochDay(it) }
        val cw = weekOf(start, LocalDate.now())
        _state.value = ScheduleUiState(
            loggedIn = true,
            username = user,
            term = term,
            terms = terms,
            data = data,
            edits = edits,
            periodTimes = times,
            todos = todos,
            semesterStart = start,
            currentWeek = cw,
            selectedWeek = clampWeek(cw ?: 1, data),
            lastSyncedAt = cached?.fetchedAt
        )
        if (cached == null) refresh()
    }

    /** 把用户的手动修改叠加到教务原始课表上。 */
    private fun effective(raw: TimetableData?, edits: ScheduleEdits, term: Term?): TimetableData? {
        val base = raw ?: if (edits.manual.isEmpty()) return null else TimetableData(
            xnm = term?.xnm.orEmpty(),
            xqm = term?.xqm.orEmpty()
        )
        return base.copy(courses = ScheduleEditOps.effective(base.courses, edits))
    }

    // ───────────────────────── 登录 ─────────────────────────

    fun login(user: String, pwd: String, captcha: String) {
        val u = user.trim()
        val snapshot = _state.value
        if (snapshot.loggingIn) return
        if (u.isEmpty()) {
            _state.update { it.copy(loginError = "请输入学号") }
            return
        }
        if (pwd.isEmpty()) {
            _state.update { it.copy(loginError = "请输入密码") }
            return
        }
        if (snapshot.needCaptcha && captcha.isBlank()) {
            _state.update { it.copy(loginError = "请输入图形验证码") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(loggingIn = true, loginError = null) }
            when (val res = repo.login(u, pwd, captcha.trim().takeIf { it.isNotEmpty() })) {
                is EduLoginResult.Success -> onLoggedIn(u)
                is EduLoginResult.CaptchaRequired -> _state.update {
                    it.copy(
                        loggingIn = false,
                        captchaBytes = res.image,
                        needCaptcha = true,
                        loginError = if (res.image == null) {
                            "需要图形验证码，但验证码加载失败，请检查网络后点击重试"
                        } else {
                            "请输入图形验证码，看不清可点击图片刷新"
                        }
                    )
                }
                is EduLoginResult.Failure -> _state.update {
                    it.copy(
                        loggingIn = false,
                        captchaBytes = res.image ?: it.captchaBytes,
                        needCaptcha = res.captchaRequired || it.needCaptcha,
                        loginError = res.message
                    )
                }
            }
        }
    }

    private fun onLoggedIn(u: String) {
        val meta = repo.meta(u)
        val terms = buildTerms(meta.entryYear)
        val term = meta.lastTermKey
            ?.let { key -> terms.firstOrNull { it.key == key } ?: termFromKey(key) }
            ?: defaultTerm()
        val cached = repo.cached(u, term.xnm, term.xqm)
        rawData = cached
        val edits = repo.edits(u, term.xnm, term.xqm)
        val data = effective(cached, edits, term)
        val times = repo.periodTimes(u) ?: PeriodTimes.defaults
        val todos = repo.todos(u)
        val start = meta.semesterStartByTerm?.get(term.key)?.let { LocalDate.ofEpochDay(it) }
        val cw = weekOf(start, LocalDate.now())
        _state.update {
            it.copy(
                loggedIn = true,
                username = u,
                loggingIn = false,
                loginError = null,
                captchaBytes = null,
                needCaptcha = false,
                term = term,
                terms = terms,
                data = data,
                edits = edits,
                periodTimes = times,
                todos = todos,
                semesterStart = start,
                currentWeek = cw,
                selectedWeek = clampWeek(cw ?: 1, data),
                error = null,
                lastSyncedAt = cached?.fetchedAt
            )
        }
        refresh()
    }

    fun refreshCaptcha() {
        viewModelScope.launch {
            val img = repo.fetchCaptcha()
            _state.update {
                it.copy(
                    captchaBytes = img ?: it.captchaBytes,
                    loginError = if (img == null) "验证码获取失败，请检查网络后重试" else it.loginError
                )
            }
        }
    }

    // ───────────────────────── 课表同步 ─────────────────────────

    fun refresh() {
        val s = _state.value
        val user = s.username
        val term = s.term
        if (user.isEmpty() || term == null || s.loading) return
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val result = repo.fetchAndCache(user, term.xnm, term.xqm)
            result.fold(
                onSuccess = { data ->
                    _state.update { it.copy(loading = false) }
                    applyData(data)
                },
                onFailure = { e ->
                    if (e is EduAuthException) {
                        _state.update {
                            it.copy(
                                loading = false,
                                loggedIn = false,
                                loggingIn = false,
                                needCaptcha = false,
                                captchaBytes = null,
                                loginError = e.message ?: "登录已过期，请重新登录"
                            )
                        }
                    } else {
                        _state.update {
                            it.copy(
                                loading = false,
                                error = e.message ?: "加载课表失败，请稍后重试"
                            )
                        }
                    }
                }
            )
        }
    }

    private fun applyData(data: TimetableData) {
        rawData = data
        val s = _state.value
        val user = s.username
        val meta = repo.meta(user)
        val terms = buildTerms(data.entryYear ?: meta.entryYear)
        val effectiveData = effective(data, s.edits, s.term) ?: data
        _state.update {
            it.copy(
                data = effectiveData,
                terms = terms,
                lastSyncedAt = data.fetchedAt,
                selectedWeek = it.selectedWeek.coerceIn(1, TimetableFilter.maxWeek(effectiveData.courses))
            )
        }
    }

    // ───────────────────────── 学期 / 周次 ─────────────────────────

    fun selectTerm(term: Term) {
        val s = _state.value
        val user = s.username
        if (user.isEmpty()) return
        val meta = repo.meta(user)
        val start = meta.semesterStartByTerm?.get(term.key)?.let { LocalDate.ofEpochDay(it) }
        val cw = weekOf(start, LocalDate.now())
        val cached = repo.cached(user, term.xnm, term.xqm)
        rawData = cached
        val edits = repo.edits(user, term.xnm, term.xqm)
        val data = effective(cached, edits, term)
        _state.update {
            it.copy(
                term = term,
                data = data,
                edits = edits,
                semesterStart = start,
                currentWeek = cw,
                selectedWeek = clampWeek(cw ?: 1, data),
                error = null,
                lastSyncedAt = cached?.fetchedAt
            )
        }
        repo.saveMeta(user, meta.copy(lastTermKey = term.key))
        if (cached == null) refresh()
    }

    fun stepWeek(delta: Int) {
        _state.update { it.copy(selectedWeek = (it.selectedWeek + delta).coerceIn(1, it.maxWeek)) }
    }

    fun selectWeek(week: Int) {
        _state.update { it.copy(selectedWeek = week.coerceIn(1, it.maxWeek)) }
    }

    fun goCurrentWeek() {
        _state.update {
            val cw = it.currentWeek
            if (cw == null) it.copy(message = "请先设置第 1 周周一的日期")
            else it.copy(selectedWeek = cw.coerceIn(1, it.maxWeek))
        }
    }

    fun setViewMode(mode: ScheduleViewMode) {
        _state.update { it.copy(viewMode = mode) }
    }

    // ───────────────────────── 第 1 周周一 ─────────────────────────

    fun openStartDialog() = _state.update { it.copy(showStartDialog = true) }

    fun dismissStartDialog() = _state.update { it.copy(showStartDialog = false) }

    fun setSemesterStart(text: String) {
        val s = _state.value
        val term = s.term ?: return
        val parsed = runCatching { LocalDate.parse(text.trim()) }.getOrNull()
        if (parsed == null) {
            _state.update { it.copy(message = "日期格式不正确，请按 2026-09-07 的格式输入") }
            return
        }
        setSemesterStart(parsed)
    }

    /** 设置本学期第 1 周周一；传入任意日期都会归到当周周一。 */
    fun setSemesterStart(date: LocalDate) {
        val s = _state.value
        val term = s.term ?: return
        val user = s.username
        val monday = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val meta = repo.meta(user)
        val map = (meta.semesterStartByTerm ?: emptyMap()) + (term.key to monday.toEpochDay())
        repo.saveMeta(user, meta.copy(semesterStartByTerm = map, lastTermKey = term.key))
        val cw = weekOf(monday, LocalDate.now())
        _state.update {
            it.copy(
                semesterStart = monday,
                currentWeek = cw,
                selectedWeek = clampWeek(cw ?: it.selectedWeek, it.data),
                showStartDialog = false,
                message = "已设置第 1 周周一为 $monday"
            )
        }
    }

    // ───────────────────────── 课表手动修改 ─────────────────────────

    fun openAddCourse(prefillDay: Int? = null, prefillStart: Int? = null) =
        _state.update { it.copy(courseEditor = CourseEditorState(prefillDay = prefillDay, prefillStart = prefillStart)) }

    fun openEditCourse(course: Course) =
        _state.update { it.copy(courseEditor = CourseEditorState(original = course), detailCourse = null) }

    fun dismissCourseEditor() = _state.update { it.copy(courseEditor = null) }

    /**
     * 保存新增/编辑的课程；返回中文错误提示，null 表示成功。
     * 教务课程按原 key 覆盖保存，手动课程直接更新；刷新教务课表不会覆盖这些修改。
     */
    fun saveCourseEdit(
        name: String,
        teacher: String,
        room: String,
        day: Int,
        startSection: Int,
        endSection: Int,
        weekText: String
    ): String? {
        val s = _state.value
        val term = s.term ?: return "尚未选择学期"
        val editor = s.courseEditor ?: return "编辑窗口已关闭"
        val n = name.trim()
        if (n.isEmpty()) return "请填写课程名"
        if (day !in 1..7) return "请选择星期"
        if (startSection !in 1..16 || endSection !in startSection..16) {
            return "节次范围不正确，请选择 1-16 节且结束不早于开始"
        }
        if (weekText.isBlank()) return "请填写周次，例如 1-16周"
        val weeks = WeekParser.parse(weekText)
        if (weeks.isEmpty()) return "周次格式不正确，例如：1-16周、1-16周(单)、1-8,10-16周"
        if (weeks.any { it > 40 }) return "周次超出范围（1-40 周）"
        val sections = (startSection..endSection).toList()
        val sectionText = if (startSection == endSection) "${startSection}节" else "${startSection}-${endSection}节"
        val original = editor.original
        val course = if (original != null) {
            original.copy(
                name = n, teacher = teacher.trim(), room = room.trim(), day = day,
                sections = sections, weeks = weeks, weekText = weekText.trim(), sectionText = sectionText
            )
        } else {
            Course(
                key = ScheduleEditOps.manualKey(), name = n, teacher = teacher.trim(), room = room.trim(),
                day = day, sections = sections, weeks = weeks, weekText = weekText.trim(), sectionText = sectionText
            )
        }
        val rawKeys = rawData?.courses.orEmpty().map { it.key }.toSet()
        val newEdits = ScheduleEditOps.save(rawKeys, s.edits, course)
        repo.saveEdits(s.username, term.xnm, term.xqm, newEdits)
        val newData = effective(rawData, newEdits, term)
        _state.update {
            it.copy(
                edits = newEdits,
                data = newData,
                courseEditor = null,
                selectedWeek = it.selectedWeek.coerceIn(1, TimetableFilter.maxWeek(newData?.courses.orEmpty())),
                message = if (original == null) "已添加课程《$n》" else "已保存对《$n》的修改"
            )
        }
        return null
    }

    /** 删除课程：教务课程隐藏，手动课程直接移除。 */
    fun deleteCourse(course: Course) {
        val s = _state.value
        val term = s.term ?: return
        val rawKeys = rawData?.courses.orEmpty().map { it.key }.toSet()
        val newEdits = ScheduleEditOps.delete(rawKeys, s.edits, course)
        repo.saveEdits(s.username, term.xnm, term.xqm, newEdits)
        val newData = effective(rawData, newEdits, term)
        _state.update {
            it.copy(
                edits = newEdits,
                data = newData,
                detailCourse = null,
                courseEditor = null,
                selectedWeek = it.selectedWeek.coerceIn(1, TimetableFilter.maxWeek(newData?.courses.orEmpty())),
                message = "已删除课程《${course.name}》"
            )
        }
    }

    // ───────────────────────── 作息时间 ─────────────────────────

    fun openPeriodDialog() = _state.update { it.copy(showPeriodDialog = true) }

    fun dismissPeriodDialog() = _state.update { it.copy(showPeriodDialog = false) }

    /** 保存自定义作息时间；返回中文错误提示，null 表示成功。 */
    fun savePeriodTimes(times: List<PeriodTime>): String? {
        val err = PeriodTimes.validate(times)
        if (err != null) return err
        val s = _state.value
        val norm = PeriodTimes.normalized(times)
        repo.savePeriodTimes(s.username, norm)
        _state.update { it.copy(periodTimes = norm, showPeriodDialog = false, message = "作息时间已保存") }
        return null
    }

    // ───────────────────────── 今日待办（仅本机） ─────────────────────────

    fun addTodo(rawText: String) {
        val s = _state.value
        if (s.username.isEmpty() || rawText.isBlank()) return
        val updated = TodoOps.add(repo.todos(s.username), rawText, LocalDate.now().toString())
        repo.saveTodos(s.username, updated)
        _state.update { it.copy(todos = updated) }
    }

    fun toggleTodo(id: String) {
        val s = _state.value
        if (s.username.isEmpty()) return
        val updated = TodoOps.toggle(repo.todos(s.username), id)
        repo.saveTodos(s.username, updated)
        _state.update { it.copy(todos = updated) }
    }

    fun removeTodo(id: String) {
        val s = _state.value
        if (s.username.isEmpty()) return
        val updated = TodoOps.remove(repo.todos(s.username), id)
        repo.saveTodos(s.username, updated)
        _state.update { it.copy(todos = updated) }
    }

    // ───────────────────────── 其它 ─────────────────────────

    fun openCourse(course: Course) = _state.update { it.copy(detailCourse = course) }

    fun closeCourse() = _state.update { it.copy(detailCourse = null) }

    fun clearMessage() = _state.update { it.copy(message = null) }

    fun dismissError() = _state.update { it.copy(error = null) }

    fun logout() {
        val user = _state.value.username
        if (user.isNotEmpty()) repo.logout(user)
        rawData = null
        _state.value = ScheduleUiState()
    }

    // ───────────────────────── 纯函数：学期与周次 ─────────────────────────

    private fun clampWeek(week: Int, data: TimetableData?): Int =
        week.coerceIn(1, TimetableFilter.maxWeek(data?.courses.orEmpty()))

    private fun weekOf(start: LocalDate?, today: LocalDate): Int? {
        if (start == null) return null
        val days = ChronoUnit.DAYS.between(start, today)
        val w = Math.floorDiv(days, 7L).toInt() + 1
        return if (w in 1..40) w else null
    }

    private fun buildTerms(entryYear: Int?): List<Term> {
        val today = LocalDate.now()
        val ay = if (today.monthValue >= 8) today.year else today.year - 1
        val top = maxOf(ay, entryYear ?: 0)
        val bottom = (entryYear ?: (ay - 5)).coerceAtLeast(1999)
        val list = mutableListOf<Term>()
        for (y in top downTo bottom) {
            list.add(Term(y.toString(), "3", labelOf(y.toString(), "3")))
            list.add(Term(y.toString(), "12", labelOf(y.toString(), "12")))
            list.add(Term(y.toString(), "16", labelOf(y.toString(), "16")))
        }
        return list
    }

    private fun defaultTerm(): Term {
        val today = LocalDate.now()
        val pair = when (today.monthValue) {
            in 8..12 -> today.year.toString() to "3"
            1 -> (today.year - 1).toString() to "3"
            else -> (today.year - 1).toString() to "12"
        }
        return Term(pair.first, pair.second, labelOf(pair.first, pair.second))
    }

    private fun termFromKey(key: String): Term {
        val xnm = key.substringBefore("_")
        val xqm = key.substringAfter("_", "3")
        return Term(xnm, xqm, labelOf(xnm, xqm))
    }

    private fun labelOf(xnm: String, xqm: String): String {
        val next = (xnm.toIntOrNull() ?: return "$xnm 学年") + 1
        val name = when (xqm) {
            "3" -> "第1学期"
            "12" -> "第2学期"
            "16" -> "第3学期"
            else -> "第${xqm}学期"
        }
        return "$xnm-$next 学年$name"
    }
}
