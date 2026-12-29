package com.campus.assistant.data.edu

import com.campus.assistant.core.security.SecureStore
import com.campus.assistant.core.security.UserMeta
import com.campus.assistant.core.security.UserStore
import com.campus.assistant.core.util.Hashing
import com.campus.assistant.core.util.PeriodTime
import com.campus.assistant.core.util.PeriodTimesConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 教务业务入口：登录态、凭据、课表缓存、自动重登。
 * 约定：凭据只在 SecureStore（加密）里；课表缓存按用户隔离在 files/users/<key>/。
 */
class EduRepository(
    private val secure: SecureStore,
    private val users: UserStore
) {
    private val client = EduClient()

    fun activeUser(): String? = secure.eduActiveUser()

    fun keyFor(user: String): String = Hashing.userKey("edu", user.trim())

    fun savedPassword(user: String): String? = secure.eduPassword(user.trim())

    suspend fun login(user: String, password: String, captcha: String?): EduLoginResult =
        withContext(Dispatchers.IO) {
            val u = user.trim()
            val result = client.login(u, password, captcha)
            if (result is EduLoginResult.Success) {
                secure.saveEdu(u, password)
            }
            result
        }

    suspend fun fetchCaptcha(): ByteArray? = withContext(Dispatchers.IO) { client.fetchCaptcha() }

    /**
     * 拉取指定学期课表并写入本地缓存。
     * 会话过期时会用本机加密保存的密码自动重登一次；若重登需要验证码，则提示重新登录。
     */
    suspend fun fetchAndCache(user: String, xnm: String, xqm: String): Result<TimetableData> =
        withContext(Dispatchers.IO) {
            val u = user.trim()
            try {
                ensureSession(u)
                val data = try {
                    client.fetchTimetable(xnm, xqm)
                } catch (e: EduSessionExpiredException) {
                    client.reset()
                    ensureSession(u)
                    client.fetchTimetable(xnm, xqm)
                }
                users.saveTimetable(keyFor(u), data)
                val meta = users.loadMeta(keyFor(u))
                users.saveMeta(
                    keyFor(u),
                    meta.copy(
                        lastTermKey = "${xnm}_$xqm",
                        entryYear = data.entryYear ?: meta.entryYear
                    )
                )
                Result.success(data)
            } catch (e: Exception) {
                val mapped = if (e is EduException) e else EduNetworkException("加载课表失败，请稍后重试")
                Result.failure(mapped)
            }
        }

    /** 无会话时用本机保存的密码登录；需要验证码则抛出 EduAuthException 让界面回到登录页。 */
    private fun ensureSession(user: String) {
        if (client.hasSession()) return
        val pwd = secure.eduPassword(user) ?: throw EduAuthException("登录已过期，请重新登录")
        when (val r = client.login(user, pwd, null)) {
            is EduLoginResult.Success -> Unit
            is EduLoginResult.CaptchaRequired -> throw EduAuthException("登录已过期，请重新登录并输入图形验证码")
            is EduLoginResult.Failure -> throw EduAuthException("登录已过期：${r.message}")
        }
    }

    fun cached(user: String, xnm: String, xqm: String): TimetableData? =
        users.loadTimetable(keyFor(user), xnm, xqm)

    fun meta(user: String): UserMeta = users.loadMeta(keyFor(user))

    fun saveMeta(user: String, meta: UserMeta) = users.saveMeta(keyFor(user), meta)

    fun cachedCount(user: String): Int = users.cachedTimetableCount(keyFor(user))

    /** 某学期的课表手动修改（隐藏/覆盖/手动新增）。 */
    fun edits(user: String, xnm: String, xqm: String): ScheduleEdits =
        users.loadJson<ScheduleEdits>(keyFor(user), "edits_${xnm}_${xqm}.json", ScheduleEdits::class.java) ?: ScheduleEdits()

    fun saveEdits(user: String, xnm: String, xqm: String, edits: ScheduleEdits) =
        users.saveJson(keyFor(user), "edits_${xnm}_${xqm}.json", edits)

    /** 用户自定义的作息时间；未设置过返回 null（使用默认作息表）。 */
    fun periodTimes(user: String): List<PeriodTime>? =
        users.loadJson<PeriodTimesConfig>(keyFor(user), "period_times.json", PeriodTimesConfig::class.java)?.times

    fun savePeriodTimes(user: String, times: List<PeriodTime>) =
        users.saveJson(keyFor(user), "period_times.json", PeriodTimesConfig(times))

    /** 用户自定义的今日待办（仅本机，退出登录时随用户目录一起清除）。 */
    fun todos(user: String): List<TodoItem> =
        users.loadJson<TodoList>(keyFor(user), "todos.json", TodoList::class.java)?.items.orEmpty()

    fun saveTodos(user: String, items: List<TodoItem>) =
        users.saveJson(keyFor(user), "todos.json", TodoList(items))

    /** 退出登录：清除该用户全部本地课表缓存、元数据和加密凭据。 */
    fun logout(user: String) {
        val u = user.trim()
        client.reset()
        users.clearUser(keyFor(u))
        secure.clearEdu(u)
    }
}
