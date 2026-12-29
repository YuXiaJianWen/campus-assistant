package com.campus.assistant.data.edu

import android.util.Base64
import com.campus.assistant.core.util.SectionParser
import com.campus.assistant.core.util.WeekParser
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.math.BigInteger
import java.net.SocketTimeoutException
import java.security.KeyFactory
import java.security.spec.RSAPublicKeySpec
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher

/**
 * 本校教务（正方 V-9.0）客户端，全部接口均由实测确认：
 *  - 登录页：GET  /jwglxt/xtgl/login_slogin.html
 *  - 公钥：  GET  /jwglxt/xtgl/login_getPublicKey.html
 *  - 登录：  POST /jwglxt/xtgl/login_slogin.html?time=...  (csrftoken + yhm + RSA(mm) [+ yzm])
 *  - 验证码：GET  /jwglxt/kaptcha
 *  - 失败次数：POST /jwglxt/xtgl/login_cxDlxgxx.html
 *  - 课表：  POST /jwglxt/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151  (xnm,xqm,kzlx=ck,xsdm,kclbdm)
 */
class EduClient {
    private val cookieJar = SessionCookieJar()
    private val http: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .followRedirects(true)
        .followSslRedirects(false)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var csrfToken: String? = null

    @Volatile
    private var loggedIn: Boolean = false

    fun hasSession(): Boolean = loggedIn

    fun reset() {
        csrfToken = null
        loggedIn = false
        cookieJar.clear()
    }

    // ───────────────────────── 登录 ─────────────────────────

    fun login(username: String, password: String, captcha: String?): EduLoginResult {
        val user = username.trim()
        return try {
            if (csrfToken == null && !loadLoginPage()) {
                return EduLoginResult.Failure("教务系统页面异常，请稍后重试")
            }
            val key = fetchPublicKey() ?: return EduLoginResult.Failure("获取登录公钥失败，请稍后重试")
            val encrypted = encryptPassword(password, key.first, key.second)

            val form = FormBody.Builder()
                .add("csrftoken", csrfToken.orEmpty())
                .add("language", "zh_CN")
                .add("yhm", user)
                .add("mm", encrypted)
                .apply { if (!captcha.isNullOrBlank()) add("yzm", captcha.trim()) }
                .build()

            val url = "$BASE/jwglxt/xtgl/login_slogin.html?time=${System.currentTimeMillis()}"
            newCall(Request.Builder().url(url).post(form).build()).use { r ->
                val html = r.body?.string().orEmpty()
                val finalUrl = r.request.url.toString()
                if (finalUrl.contains("index_initMenu") || !finalUrl.contains("login_slogin")) {
                    loggedIn = true
                    csrfToken = null
                    return EduLoginResult.Success
                }
                // 失败：服务器返回登录页，更新 csrftoken
                csrfToken = parseCsrf(html) ?: csrfToken
                if (CAPTCHA_FIELD.containsMatchIn(html)) {
                    val image = fetchCaptcha()
                    return if (captcha.isNullOrBlank()) {
                        EduLoginResult.CaptchaRequired(image)
                    } else {
                        EduLoginResult.Failure(
                            "验证码错误或已过期，请点击图片刷新后重试",
                            captchaRequired = true,
                            image = image
                        )
                    }
                }
                val message = parseTips(html) ?: failedCountMessage(user)
                EduLoginResult.Failure(message)
            }
        } catch (e: EduException) {
            return EduLoginResult.Failure(e.message ?: "登录失败")
        } catch (e: Exception) {
            return EduLoginResult.Failure("登录失败，请稍后重试")
        }
    }

    fun fetchCaptcha(): ByteArray? {
        return try {
            val req = Request.Builder()
                .url("$BASE/jwglxt/kaptcha?time=${System.currentTimeMillis()}")
                .header("Accept", "image/avif,image/webp,image/*,*/*;q=0.8")
                .build()
            newCall(req).use { r ->
                if (!r.isSuccessful) return null
                val bytes = r.body?.bytes() ?: return null
                if (bytes.size < 64) null else bytes
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun loadLoginPage(): Boolean {
        val req = Request.Builder()
            .url("$BASE/jwglxt/xtgl/login_slogin.html?time=${System.currentTimeMillis()}")
            .build()
        return newCall(req).use { r ->
            val html = r.body?.string().orEmpty()
            csrfToken = parseCsrf(html)
            r.isSuccessful && csrfToken != null
        }
    }

    private fun fetchPublicKey(): Pair<String, String>? {
        val req = Request.Builder()
            .url("$BASE/jwglxt/xtgl/login_getPublicKey.html?time=${System.currentTimeMillis()}")
            .header("Accept", "application/json, text/javascript, */*; q=0.01")
            .build()
        newCall(req).use { r ->
            if (!r.isSuccessful) return null
            val body = r.body?.string() ?: return null
            val obj = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull() ?: return null
            val modulus = obj.str("modulus")
            val exponent = obj.str("exponent").ifBlank { "AQAB" }
            if (modulus.isBlank()) return null
            return modulus to exponent
        }
    }

    private fun encryptPassword(password: String, modulusB64: String, exponentB64: String): String {
        val modulus = BigInteger(1, Base64.decode(modulusB64, Base64.DEFAULT))
        val exponent = BigInteger(1, Base64.decode(exponentB64, Base64.DEFAULT))
        val publicKey = KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(modulus, exponent))
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, publicKey)
        return Base64.encodeToString(cipher.doFinal(password.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }

    private fun failedCountMessage(user: String): String {
        return try {
            val form = FormBody.Builder().add("yhm", user).build()
            val req = Request.Builder()
                .url("$BASE/jwglxt/xtgl/login_cxDlxgxx.html?time=${System.currentTimeMillis()}")
                .header("X-Requested-With", "XMLHttpRequest")
                .post(form)
                .build()
            val body = newCall(req).use { it.body?.string().orEmpty() }.trim()
            if (body == "0" || body.isBlank()) return "账号或密码错误，请检查后重新输入"
            val match = Regex("""(\d+)_(\d+)""").find(body)
            if (match != null) {
                val count = match.groupValues[1].toIntOrNull() ?: 0
                val ts = match.groupValues[2].toLongOrNull() ?: 0L
                val lockMs = 3 * 60_000L
                if (count >= 3 && System.currentTimeMillis() - ts < lockMs) {
                    val remain = ((ts + lockMs - System.currentTimeMillis()) / 1000).coerceAtLeast(1)
                    return "连续失败次数过多，请在 ${remain} 秒后重试"
                }
                return "账号或密码错误（已失败 $count 次，连续失败 3 次将锁定 3 分钟）"
            }
            "账号或密码错误，请检查后重新输入"
        } catch (_: Exception) {
            "账号或密码错误，请检查后重新输入"
        }
    }

    // ───────────────────────── 课表 ─────────────────────────

    fun fetchTimetable(xnm: String, xqm: String): TimetableData {
        if (!loggedIn) throw EduSessionExpiredException()
        val form = FormBody.Builder()
            .add("xnm", xnm)
            .add("xqm", xqm)
            .add("kzlx", "ck")
            .add("xsdm", "")
            .add("kclbdm", "")
            .build()
        val url = "$BASE/jwglxt/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151"
        val req = Request.Builder()
            .url(url)
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Accept", "application/json, text/javascript, */*; q=0.01")
            .header("Referer", "$BASE/jwglxt/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151")
            .post(form)
            .build()
        newCall(req).use { r ->
            val body = r.body?.string().orEmpty()
            if (r.request.url.toString().contains("login_slogin")) throw EduSessionExpiredException()
            if (!r.isSuccessful) throw EduNetworkException("教务系统返回异常（HTTP ${r.code}），请稍后重试")
            val trimmed = body.trimStart()
            if (trimmed.startsWith("<")) throw EduSessionExpiredException()
            return parseTimetable(body, xnm, xqm)
        }
    }

    private fun parseTimetable(body: String, xnm: String, xqm: String): TimetableData {
        val root = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull()
            ?: throw EduDataException("课表数据解析失败，请稍后重试")
        val xsxx = root.get("xsxx")?.takeIf { it.isJsonObject }?.asJsonObject
        val kb = root.get("kbList")?.takeIf { it.isJsonArray }?.asJsonArray
            ?: throw EduDataException("课表数据格式异常，请稍后重试")
        val courses = mutableListOf<Course>()
        for (el in kb) {
            if (!el.isJsonObject) continue
            runCatching { parseCourse(el.asJsonObject) }.getOrNull()?.let { courses.add(it) }
        }
        val yearName = xsxx?.str("XNMC").orEmpty().ifBlank { "—" }
        val termName = xsxx?.str("XQMMC").orEmpty().ifBlank { "—" }
        return TimetableData(
            xnm = xnm,
            xqm = xqm,
            yearName = yearName,
            termName = termName,
            entryYear = xsxx?.str("NJDM_ID")?.toIntOrNull(),
            fetchedAt = System.currentTimeMillis(),
            courses = courses
        )
    }

    private fun parseCourse(obj: JsonObject): Course? {
        val day = obj.str("xqj").toIntOrNull() ?: return null
        if (day !in 1..7) return null
        val sectionRaw = obj.str("jcs").ifBlank { obj.str("jcor") }
        val sections = SectionParser.parse(sectionRaw)
        if (sections.isEmpty()) return null
        val weekText = obj.str("zcd")
        val weeks = WeekParser.parse(weekText)
        val name = obj.str("kcmc").trim()
        if (name.isEmpty()) return null
        return Course(
            key = "${obj.str("jxb_id")}|$day|$sectionRaw|$weekText|$name",
            name = name,
            teacher = obj.str("xm").trim(),
            room = obj.str("cdmc").trim(),
            campus = obj.str("xqmc").trim(),
            building = obj.str("lh").trim(),
            day = day,
            sections = sections,
            weeks = weeks,
            weekText = weekText,
            sectionText = obj.str("jc").ifBlank { sectionRaw },
            credits = obj.str("xf").trim(),
            hours = obj.str("zxs").trim(),
            teachingClass = obj.str("jxbmc").trim()
        )
    }

    // ───────────────────────── 基础 ─────────────────────────

    private fun newCall(request: Request): okhttp3.Response {
        try {
            return http.newCall(request).execute()
        } catch (e: SocketTimeoutException) {
            throw EduNetworkException("请求超时，请检查网络后重试")
        } catch (e: IOException) {
            throw EduNetworkException("网络连接失败，请检查网络后重试")
        }
    }

    private fun parseCsrf(html: String): String? {
        val patterns = listOf(
            Regex("""id=["']csrftoken["'][^>]*value=["']([^"']+)["']"""),
            Regex("""name=["']csrftoken["'][^>]*value=["']([^"']+)["']"""),
            Regex("""value=["']([^"']+)["'][^>]*(?:id|name)=["']csrftoken["']""")
        )
        for (p in patterns) {
            p.find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return null
    }

    private fun parseTips(html: String): String? {
        val m = Regex("""<span[^>]*id=["']tips["'][^>]*>(.*?)</span>""", RegexOption.DOT_MATCHES_ALL).find(html)
            ?: return null
        val text = m.groupValues[1]
            .replace(Regex("<[^>]+>"), "")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .trim()
        return text.takeIf { it.isNotBlank() && it.length <= 200 }
    }

    private fun JsonObject.str(name: String): String {
        val el = get(name) ?: return ""
        if (el.isJsonNull) return ""
        return runCatching {
            when {
                el.isJsonPrimitive -> el.asString
                else -> ""
            }
        }.getOrDefault("")
    }

    private class SessionCookieJar : CookieJar {
        private val store = mutableMapOf<String, Cookie>()
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            for (c in cookies) store["${c.name}@${c.domain}"] = c
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> =
            store.values.filter { it.matches(url) }

        fun clear() = store.clear()
    }

    private companion object {
        const val BASE = "http://221.233.125.126:8094"
        val CAPTCHA_FIELD = Regex("""name=["']yzm["']|id=["']yzm["']""")
    }
}
