package com.campus.assistant.data.electricity

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 易校园电费 HTTP 客户端。
 *
 * 接口依据（均来自参考项目 astrbot_plugin_electricity_monitor 的 core/client.py 与 core/qr_auth.py）：
 * - 业务接口：POST https://application.xiaofubao.com/app/electric/<endpoint>；
 *   查询参数（platform=YUNMA_APP、ymId、areaId、buildingCode 等）放在 URL 查询串中，请求体为空；
 *   这与参考实现 astrbot 的 session.post(url, params=query) 等价，也与 E-Campus PHP 的
 *   http_build_query 拼接到 URL 一致；
 *   ISIMS 回退接口 queryISIMSRoomSurplus 使用 application/x-www-form-urlencoded 扁平表单字段
 *   （参考实现 aiohttp 的 data=dict）；
 *   请求头 Cookie: shiroJID=<值>、User-Agent: YUNMA_APP、Accept: application/json；
 *   成功响应 success=true；statusCode=204 或 message 含“重新登录”视为登录过期；HTTP 401/403 同样视为过期。
 * - 扫码登录：先 GET /app 收集 Cookie，再 POST /app/login/getUser4Authorize（code/userId/schoolCode/authType/platform）。
 *
 * 与趣智客户端一致：关闭连接失败自动重试，网络异常统一返回 network=true，由上层提示用户而不是盲目重发。
 */
class ElectricityClient(
    private val baseUrl: String = BASE_URL,
    private val gson: Gson = Gson(),
    private val okHttp: OkHttpClient = defaultClient()
) {
    @Volatile
    private var credential: ElecCredential? = null

    /** 服务端在响应中轮换了 shiroJID 时回调（由仓库写入加密存储）。 */
    @Volatile
    var onCredentialRefreshed: ((String) -> Unit)? = null

    private val base = baseUrl.trimEnd('/')

    fun setCredential(c: ElecCredential?) {
        credential = c
    }

    fun clearCredential() {
        credential = null
    }

    fun credential(): ElecCredential? = credential

    /** 用同一 HTTP 配置创建持有指定凭据的独立客户端（用于登录校验，不影响当前会话）。 */
    fun copyFor(c: ElecCredential): ElectricityClient =
        ElectricityClient(baseUrl, gson, okHttp).also { it.setCredential(c) }

    // ───────────────────────── 业务接口 ─────────────────────────

    suspend fun queryAreas(): ElecResult<List<ElecOption>> =
        options("queryArea", mapOf("type" to 1), ElectricityParsing.AREA_CODE_KEYS, ElectricityParsing.AREA_NAME_KEYS)

    suspend fun queryBuildings(areaId: String): ElecResult<List<ElecOption>> =
        options("queryBuilding", mapOf("areaId" to areaId), ElectricityParsing.BUILDING_CODE_KEYS, ElectricityParsing.BUILDING_NAME_KEYS)

    suspend fun queryFloors(areaId: String, buildingCode: String): ElecResult<List<ElecOption>> =
        options(
            "queryFloor",
            mapOf("areaId" to areaId, "buildingCode" to buildingCode),
            ElectricityParsing.FLOOR_CODE_KEYS,
            ElectricityParsing.FLOOR_NAME_KEYS
        )

    suspend fun queryRooms(areaId: String, buildingCode: String, floorCode: String): ElecResult<List<ElecOption>> =
        options(
            "queryRoom",
            mapOf("areaId" to areaId, "buildingCode" to buildingCode, "floorCode" to floorCode),
            ElectricityParsing.ROOM_CODE_KEYS,
            ElectricityParsing.ROOM_NAME_KEYS
        )

    /**
     * 查询房间剩余电量与余额。
     * 当 queryRoomSurplus 返回“房间信息不存在/房间不存在”时，按参考实现降级到 ISIMS 表计接口 queryISIMSRoomSurplus。
     */
    suspend fun querySurplus(room: ElecRoom): ElecResult<ElecRoomSurplus> {
        val params = mapOf(
            "areaId" to room.areaId,
            "buildingCode" to room.buildingCode,
            "floorCode" to room.floorCode,
            "roomCode" to room.roomCode
        )
        var r: ElecResult<JsonObject> = apiCall("queryRoomSurplus", params)
        if (r is ElecResult.Err && !r.authExpired && !r.network &&
            (r.message.contains("房间信息不存在") || r.message.contains("房间不存在"))
        ) {
            r = apiCall("queryISIMSRoomSurplus", params, isims = true)
        }
        return when (r) {
            is ElecResult.Err -> r
            is ElecResult.Ok -> {
                val data = dataObject(r.data) ?: return ElecResult.Err("电费接口返回数据为空")
                ElectricityParsing.parseSurplus(data, room.roomName)
            }
        }
    }

    private suspend fun options(
        endpoint: String,
        params: Map<String, Any?>,
        codeKeys: List<String>,
        nameKeys: List<String>
    ): ElecResult<List<ElecOption>> {
        return when (val r = apiCall(endpoint, params)) {
            is ElecResult.Err -> r
            is ElecResult.Ok -> {
                // 位置接口的 rows 位于响应顶层（参考实现 _location_rows / queryArea 均直接读顶层 rows）
                val list = ElectricityParsing.parseOptions(r.data, codeKeys, nameKeys)
                    ?: return ElecResult.Err("易校园位置接口响应缺少 rows 列表。")
                ElecResult.Ok(list)
            }
        }
    }

    // ───────────────────────── 扫码授权换取凭据 ─────────────────────────

    /**
     * 用扫码授权回调里的 code 换取会话：
     * 1. GET {base}/app（手动跟随重定向，收集 Cookie）；
     * 2. POST {base}/app/login/getUser4Authorize 表单 code/userId/schoolCode/authType/platform；
     * 3. 从 Cookie 中取 shiroJID，data.ymId（或 data.id）作为 ymId。
     */
    suspend fun exchangeAuthorizationCode(
        code: String,
        authType: String = "2",
        platform: String = "",
        schoolCode: String = ""
    ): ElecResult<ElecCredential> = withContext(Dispatchers.IO) {
        val jar = LinkedHashMap<String, String>()
        val noRedirect = okHttp.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

        fun exec(req: Request): Raw = try {
            noRedirect.newCall(req).execute().use { resp ->
                Raw(
                    code = resp.code,
                    body = resp.body?.string().orEmpty(),
                    setCookies = resp.headers("Set-Cookie"),
                    location = resp.header("Location"),
                    ioError = null
                )
            }
        } catch (e: IOException) {
            Raw(0, "", emptyList(), null, e.message ?: "网络异常")
        }

        // 1) GET /app
        var url = "$base/app"
        var last: Raw? = null
        for (i in 0 until 6) {
            val b = Request.Builder().url(url)
                .header("User-Agent", UA_BROWSER)
                .header("Accept", "application/json")
            jarHeader(url, jar)?.let { b.header("Cookie", it) }
            val raw = exec(b.get().build())
            if (raw.ioError != null) {
                return@withContext ElecResult.Err("网络异常，请检查网络后重试", network = true)
            }
            absorbCookies(jar, raw.setCookies)
            last = raw
            if (raw.code in 300..399 && !raw.location.isNullOrBlank()) {
                url = url.toHttpUrlOrNull()?.resolve(raw.location)?.toString() ?: break
            } else {
                break
            }
        }
        val got = last
        if (got == null) return@withContext ElecResult.Err("易校园登录服务无响应，请稍后重试", network = true)
        if (got.code >= 400) {
            return@withContext ElecResult.Err("易校园登录服务暂时不可用（HTTP ${got.code}）")
        }

        // 2) POST /app/login/getUser4Authorize
        val authUrl = "$base/app/login/getUser4Authorize"
        val form = FormBody.Builder()
            .add("code", code)
            .add("userId", "")
            .add("schoolCode", schoolCode)
            .add("authType", authType)
            .add("platform", platform)
            .build()
        val pb = Request.Builder().url(authUrl)
            .header("User-Agent", UA_BROWSER)
            .header("Accept", "application/json")
            .header("X-Requested-With", "XMLHttpRequest")
            .post(form)
        jarHeader(authUrl, jar)?.let { pb.header("Cookie", it) }
        val raw = exec(pb.build())
        if (raw.ioError != null) {
            return@withContext ElecResult.Err("网络异常，请检查网络后重试", network = true)
        }
        absorbCookies(jar, raw.setCookies)
        if (raw.code == 401 || raw.code == 403) {
            return@withContext ElecResult.Err("易校园授权已失效，请刷新二维码重试")
        }
        if (raw.code >= 400) {
            return@withContext ElecResult.Err("易校园授权失败（HTTP ${raw.code}）")
        }
        val obj = parseObject(raw.body) ?: return@withContext ElecResult.Err("易校园授权响应解析失败")
        val success = obj.get("success")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false
        if (!success) {
            val msg = ElectricityParsing.str(obj, "message") ?: ElectricityParsing.str(obj, "msg") ?: "授权失败"
            return@withContext ElecResult.Err("易校园授权失败：$msg")
        }
        val data = dataObject(obj)
        val ymId = ElectricityParsing.str(data, "ymId") ?: ElectricityParsing.str(data, "id") ?: ""
        val shiro = jar["shiroJID"] ?: extractCookie(raw.setCookies, "shiroJID")
        if (shiro.isNullOrBlank()) {
            return@withContext ElecResult.Err("扫码授权成功，但未建立 shiroJID 会话，请刷新二维码重试")
        }
        ElecResult.Ok(ElecCredential(shiroJid = shiro, ymId = ymId))
    }

    // ───────────────────────── 通用请求 ─────────────────────────

    private data class Raw(
        val code: Int,
        val body: String,
        val setCookies: List<String>,
        val location: String?,
        val ioError: String?
    )

    private suspend fun apiCall(
        endpoint: String,
        params: Map<String, Any?>,
        isims: Boolean = false
    ): ElecResult<JsonObject> {
        val cred = credential
            ?: return ElecResult.Err("易校园未登录，请先登录", authExpired = true)
        if (cred.shiroJid.isBlank()) {
            return ElecResult.Err("易校园登录状态缺失，请重新登录", authExpired = true)
        }
        // 参考实现 astrbot core/client.py 中 `session.post(url, params=query)` 会把参数放到 URL 查询串、
        // 请求体为空；`data=query` 则是扁平表单字段。早期版本误把参数整体写进表单的 params=<JSON>，
        // 导致 queryBuilding 读不到 areaId，报“校区ID不能为空”。
        val urlBuilder = "$base/app/electric/$endpoint".toHttpUrlOrNull()?.newBuilder()
            ?: return ElecResult.Err("易校园接口地址无效")
        val form = FormBody.Builder()
        form.add("platform", "YUNMA_APP")
        params.forEach { (k, v) -> if (v != null) form.add(k, v.toString()) }
        if (cred.ymId.isNotBlank()) form.add("ymId", cred.ymId)
        val body = if (isims) {
            form.build()
        } else {
            urlBuilder.addQueryParameter("platform", "YUNMA_APP")
            params.forEach { (k, v) -> if (v != null) urlBuilder.addQueryParameter(k, v.toString()) }
            if (cred.ymId.isNotBlank()) urlBuilder.addQueryParameter("ymId", cred.ymId)
            FormBody.Builder().build()
        }
        val request = Request.Builder()
            .url(urlBuilder.build())
            .header("Cookie", "shiroJID=${cred.shiroJid}")
            .header("User-Agent", UA_APP)
            .header("Accept", "application/json")
            .post(body)
            .build()

        val raw = execute(request)
        if (raw.ioError != null) {
            return ElecResult.Err("网络异常，请检查网络后重试", network = true)
        }

        // 服务端轮换 Cookie 时同步更新本机加密保存的凭据
        val newShiro = extractCookie(raw.setCookies, "shiroJID")
        if (newShiro != null && newShiro != cred.shiroJid) {
            val updated = cred.copy(shiroJid = newShiro)
            credential = updated
            onCredentialRefreshed?.invoke(newShiro)
        }

        if (raw.code == 401 || raw.code == 403) {
            return ElecResult.Err("易校园登录已过期，请重新登录", authExpired = true)
        }
        val obj = parseObject(raw.body)
        if (raw.code >= 400) {
            val msg = ElectricityParsing.str(obj, "message") ?: ElectricityParsing.str(obj, "msg")
            return ElecResult.Err("易校园接口调用失败：${msg ?: "HTTP ${raw.code}"}")
        }
        if (obj == null) return ElecResult.Err("易校园接口响应解析失败")

        val success = obj.get("success")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false
        if (!success) {
            val message = ElectricityParsing.str(obj, "message")
                ?: ElectricityParsing.str(obj, "msg")
                ?: "请求失败"
            val statusCode = ElectricityParsing.str(obj, "statusCode")?.toIntOrNull()
            if (statusCode == 204 || message.contains("重新登录")) {
                return ElecResult.Err("易校园登录已过期，请重新登录", authExpired = true)
            }
            return ElecResult.Err("易校园接口调用失败：$message")
        }
        return ElecResult.Ok(obj)
    }

    private suspend fun execute(request: Request): Raw = withContext(Dispatchers.IO) {
        try {
            okHttp.newCall(request).execute().use { resp ->
                Raw(
                    code = resp.code,
                    body = resp.body?.string().orEmpty(),
                    setCookies = resp.headers("Set-Cookie"),
                    location = resp.header("Location"),
                    ioError = null
                )
            }
        } catch (e: IOException) {
            Raw(0, "", emptyList(), null, e.message ?: "网络异常")
        }
    }

    private fun parseObject(body: String): JsonObject? =
        runCatching { JsonParser.parseString(body) }.getOrNull()
            ?.takeIf { it.isJsonObject }
            ?.asJsonObject

    private fun dataObject(obj: JsonObject): JsonObject? =
        obj.get("data")?.takeIf { it.isJsonObject }?.asJsonObject

    private fun jarHeader(url: String, jar: Map<String, String>): String? {
        if (jar.isEmpty()) return null
        val host = url.toHttpUrlOrNull()?.host ?: return null
        // 只向与基址同域的地址发送流程中收集到的 Cookie，避免重定向到第三方域名时外泄。
        val baseHost = base.toHttpUrlOrNull()?.host ?: return null
        if (!host.equals(baseHost, ignoreCase = true)) return null
        return jar.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    private fun absorbCookies(jar: MutableMap<String, String>, setCookies: List<String>) {
        for (h in setCookies) {
            val first = h.substringBefore(';')
            val i = first.indexOf('=')
            if (i <= 0) continue
            val name = first.substring(0, i).trim()
            val value = first.substring(i + 1).trim().trim('"')
            if (name.isNotEmpty()) jar[name] = value
        }
    }

    private fun extractCookie(setCookies: List<String>, name: String): String? {
        for (h in setCookies) {
            val first = h.substringBefore(';')
            val i = first.indexOf('=')
            if (i <= 0) continue
            if (first.substring(0, i).trim().equals(name, ignoreCase = true)) {
                val v = first.substring(i + 1).trim().trim('"')
                if (v.isNotEmpty()) return v
            }
        }
        return null
    }

    companion object {
        const val BASE_URL = "https://application.xiaofubao.com"
        const val UA_APP = "YUNMA_APP"
        const val UA_BROWSER =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36 YUNMA_APP"

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }
}
