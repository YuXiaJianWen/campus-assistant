package com.campus.assistant.data.qzxy

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.lang.reflect.Type
import java.util.concurrent.TimeUnit

/**
 * 趣智校园 HTTP 客户端（v3 接口，基地址与字段依据参考项目 B 的 QzxyService / NetworkModule）。
 *
 * 稳定性约定：
 * - 关闭 OkHttp 连接失败自动重试（retryOnConnectionFailure(false)），避免开阀/关阀 POST 被静默重发导致重复扣费；
 * - 网络异常统一返回 ApiResult.Err(network = true)，由业务层决定是否先查询实际状态；
 * - 登录失效（HTTP 401/403 或错误信息含登录/token/失效等关键词）返回 ApiResult.Err(authExpired = true)。
 */
class QzxyClient(
    baseUrl: String = BASE_URL,
    private val gson: Gson = Gson(),
    private val okHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()
) {
    private val base = baseUrl.trimEnd('/')

    @Volatile
    private var auth: QzxyAuth? = null

    fun setAuth(auth: QzxyAuth?) {
        this.auth = auth
    }

    fun clearAuth() {
        auth = null
    }

    // ───────────────────────── 业务接口 ─────────────────────────

    suspend fun login(telephone: String, passwordRaw: String): ApiResult<QzxyLoginData> {
        val fields = mapOf(
            "telephone" to telephone,
            "password" to QzxyCrypto.encryptPassword(passwordRaw),
            "phoneSystem" to "android",
            "type" to "0",
            "version" to APP_VERSION
        )
        return request(METHOD_POST, "user/login", fields, withAuth = false, envelopeType(QzxyLoginData::class.java))
    }

    suspend fun wallet(): ApiResult<WalletData> =
        get("account/wallet", emptyMap(), envelopeType(WalletData::class.java))

    suspend fun deviceInfo(macAddress: String): ApiResult<DeviceInfo> =
        get("device/info/mac", mapOf("macAddress" to macAddress), envelopeType(DeviceInfo::class.java))

    suspend fun downRate(snCode: String): ApiResult<DownRateResult> =
        post(
            "order/tcpDevice/downRate/rateOrder",
            mapOf("xfModel" to "0", "snCode" to snCode),
            envelopeType(DownRateResult::class.java)
        )

    suspend fun downRateResult(snCode: String): ApiResult<DownRateResult> =
        post(
            "order/tcpDevice/query/downRateResult",
            mapOf("snCode" to snCode),
            envelopeType(DownRateResult::class.java)
        )

    suspend fun queryUsing(snCode: String): ApiResult<OrderStatus> =
        post(
            "order/tcpDevice/query/rateOrder/using",
            mapOf("xfModel" to "0", "snCode" to snCode),
            envelopeType(OrderStatus::class.java)
        )

    suspend fun closeOrder(snCode: String, orderNo: String): ApiResult<DownRateResult> =
        post(
            "order/tcpDevice/closeOrder",
            mapOf("snCode" to snCode, "orderNo" to orderNo),
            envelopeType(DownRateResult::class.java)
        )

    suspend fun closeOrderResult(snCode: String, orderNo: String): ApiResult<DownRateResult> =
        post(
            "order/tcpDevice/closeOrder/result/query",
            mapOf("snCode" to snCode, "orderNo" to orderNo),
            envelopeType(DownRateResult::class.java)
        )

    suspend fun billList(month: String): ApiResult<List<BillItem>> =
        get(
            "order/query/account/bill/list",
            mapOf("month" to month, "billRequestType" to "2"),
            billListEnvelopeType
        )

    // ───────────────────────── 请求构造与解析 ─────────────────────────

    private suspend fun <T> get(path: String, fields: Map<String, String>, dataType: Type): ApiResult<T> =
        request(METHOD_GET, path, fields, withAuth = true, dataType = dataType)

    private suspend fun <T> post(path: String, fields: Map<String, String>, dataType: Type): ApiResult<T> =
        request(METHOD_POST, path, fields, withAuth = true, dataType = dataType)

    private fun envelopeType(dataClass: Class<*>): Type =
        TypeToken.getParameterized(QzxyEnvelope::class.java, dataClass).type

    private val billListEnvelopeType: Type = TypeToken.getParameterized(
        QzxyEnvelope::class.java,
        TypeToken.getParameterized(List::class.java, BillItem::class.java).type
    ).type

    private fun buildRequest(method: String, path: String, fields: Map<String, String>, withAuth: Boolean): Request? {
        val a = auth
        if (withAuth && (a == null || a.loginCode.isBlank())) return null
        val url = "$base/$path".toHttpUrl()
        return if (method == METHOD_GET) {
            val b = url.newBuilder()
            fields.forEach { (k, v) -> b.addQueryParameter(k, v) }
            if (withAuth && a != null) addAuthParams(a) { k, v -> b.addQueryParameter(k, v) }
            Request.Builder().url(b.build()).get().build()
        } else {
            val form = FormBody.Builder()
            fields.forEach { (k, v) -> form.add(k, v) }
            if (withAuth && a != null) addAuthParams(a) { k, v -> form.add(k, v) }
            Request.Builder().url(url).post(form.build()).build()
        }
    }

    private inline fun addAuthParams(a: QzxyAuth, add: (String, String) -> Unit) {
        add("loginCode", a.loginCode)
        add("userId", a.userId)
        add("accountId", a.accountId)
        add("projectId", a.projectId)
        add("telephone", a.telephone)
        add("telPhone", a.telephone)
        add("phoneSystem", "android")
        add("version", APP_VERSION)
    }

    private data class RawResponse(val httpCode: Int, val body: String, val ioError: String? = null)

    private suspend fun execute(request: Request): RawResponse = withContext(Dispatchers.IO) {
        try {
            okHttp.newCall(request).execute().use { resp ->
                RawResponse(resp.code, resp.body?.string().orEmpty())
            }
        } catch (e: IOException) {
            RawResponse(0, "", e.message ?: "网络异常")
        }
    }

    private suspend fun <T> request(
        method: String,
        path: String,
        fields: Map<String, String>,
        withAuth: Boolean,
        dataType: Type
    ): ApiResult<T> {
        val request = buildRequest(method, path, fields, withAuth)
            ?: return ApiResult.Err("趣智校园登录状态缺失，请重新登录", authExpired = true)

        val raw = execute(request)
        if (raw.ioError != null) return ApiResult.Err("网络异常，请检查网络后重试", network = true)

        val env: QzxyEnvelope<T>? = try {
            gson.fromJson(raw.body, dataType)
        } catch (e: Exception) {
            null
        }
        if (env == null) {
            return ApiResult.Err("服务器返回数据格式异常（HTTP ${raw.httpCode}），请稍后重试", code = raw.httpCode)
        }

        val message = env.displayMessage
        if (QzxyError.isAuthError(raw.httpCode, message)) {
            return ApiResult.Err(
                message?.takeIf { it.isNotBlank() } ?: "趣智校园登录已过期，请重新登录",
                code = env.errorCode,
                authExpired = true
            )
        }
        if (raw.httpCode !in 200..299) {
            return ApiResult.Err(
                message?.takeIf { it.isNotBlank() } ?: "服务器异常（HTTP ${raw.httpCode}），请稍后重试",
                code = env.errorCode
            )
        }
        if (env.success) return ApiResult.Ok(env.data, env.errorCode, message)
        // 307 = 设备使用中；服务端可能同时返回当前订单数据，需要保留给上层判断是否本人订单
        if (env.errorCode == 307 && env.data != null) return ApiResult.Ok(env.data, 307, message)
        return ApiResult.Err(
            message?.takeIf { it.isNotBlank() } ?: "请求失败（错误码 ${env.errorCode}）",
            code = env.errorCode
        )
    }

    companion object {
        const val BASE_URL = "https://v3-api.china-qzxy.cn"
        const val APP_VERSION = "6.5.24"
        private const val METHOD_GET = "GET"
        private const val METHOD_POST = "POST"
    }
}
