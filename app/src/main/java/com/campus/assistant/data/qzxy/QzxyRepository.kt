package com.campus.assistant.data.qzxy

import com.campus.assistant.core.security.SecureStore
import com.campus.assistant.core.security.UserStore
import com.campus.assistant.core.util.Hashing
import com.google.gson.reflect.TypeToken
import java.lang.reflect.Type

/**
 * 趣智校园仓库：
 * - 登录凭据（手机号、密码、loginCode 等）只写入 SecureStore（Android Keystore + AES 加密的 SharedPreferences）；
 * - 常用设备、进行中订单存放在 UserStore 的独立用户目录（目录名 = 手机号的哈希，不落盘明文账号）；
 * - 请求遇到登录失效时，用本机加密保存的密码自动重新登录一次并重放该请求（仅对未被服务端执行的鉴权失败重放）。
 */
class QzxyRepository(
    private val secure: SecureStore,
    private val users: UserStore,
    baseUrl: String = QzxyClient.BASE_URL
) : QzxyApi, ShowerLocal {

    private val client = QzxyClient(baseUrl)

    private val favoritesType: Type = object : TypeToken<List<QzxyFavorite>>() {}.type
    private val activeType: Type = object : TypeToken<List<ActiveOrder>>() {}.type

    init {
        secure.qzxySession()?.let { client.setAuth(it.toAuth()) }
    }

    // ───────────────────────── 会话 ─────────────────────────

    fun session(): SecureStore.QzxySession? = secure.qzxySession()

    fun isLoggedIn(): Boolean = secure.qzxySession() != null

    fun telephone(): String? = secure.qzxySession()?.telephone

    private fun key(): String? =
        secure.qzxySession()?.telephone?.takeIf { it.isNotBlank() }?.let { Hashing.userKey("qzxy", it) }

    suspend fun login(telephone: String, passwordRaw: String): ApiResult<Unit> {
        val phone = telephone.trim()
        if (!PHONE_PATTERN.matches(phone)) return ApiResult.Err("请输入 11 位手机号")
        if (passwordRaw.isBlank()) return ApiResult.Err("请输入趣智校园登录密码")

        val previousPhone = secure.qzxySession()?.telephone
        return when (val r = client.login(phone, passwordRaw)) {
            is ApiResult.Err -> r
            is ApiResult.Ok -> {
                val d = r.data
                val code = d?.loginCode
                if (d == null || code.isNullOrBlank()) {
                    return ApiResult.Err("登录返回数据异常，请稍后重试")
                }
                // 同一台手机只保留当前趣智校园账号的数据：切换账号时清掉上一个账号的本机目录
                if (!previousPhone.isNullOrBlank() && previousPhone != phone) {
                    users.clearUser(Hashing.userKey("qzxy", previousPhone))
                }
                val session = SecureStore.QzxySession(
                    telephone = d.telephone?.takeIf { it.isNotBlank() } ?: phone,
                    password = passwordRaw,
                    loginCode = code,
                    userId = d.userId.toString(),
                    accountId = d.userAccount?.accountId?.toString().orEmpty(),
                    projectId = d.userAccount?.projectId?.toString().orEmpty()
                )
                secure.saveQzxy(session)
                client.setAuth(session.toAuth())
                ApiResult.Ok(Unit)
            }
        }
    }

    /** 登录态失效：只清除登录会话，保留本机收藏（重新登录同一账号后可继续使用）。 */
    fun expireSession() {
        client.clearAuth()
        secure.clearQzxy()
    }

    /** 主动退出登录：清除趣智校园凭据与该账号全部本机数据。 */
    fun logout() {
        val k = key()
        client.clearAuth()
        secure.clearQzxy()
        if (k != null) users.clearUser(k)
    }

    private suspend fun <T> withAuth(block: suspend () -> ApiResult<T>): ApiResult<T> {
        val first = block()
        if (first !is ApiResult.Err || !first.authExpired) return first

        val session = secure.qzxySession()
        if (session == null || session.password.isBlank()) {
            return ApiResult.Err("趣智校园登录已过期，请重新登录", authExpired = true)
        }
        val relogin = client.login(session.telephone, session.password)
        if (relogin !is ApiResult.Ok) {
            return ApiResult.Err("趣智校园登录已过期，请重新登录", authExpired = true)
        }
        val d = relogin.data
        val newCode = d?.loginCode
        if (d == null || newCode.isNullOrBlank()) {
            return ApiResult.Err("趣智校园登录已过期，请重新登录", authExpired = true)
        }
        val renewed = session.copy(
            telephone = d.telephone?.takeIf { it.isNotBlank() } ?: session.telephone,
            loginCode = newCode,
            userId = d.userId.toString(),
            accountId = d.userAccount?.accountId?.toString().orEmpty(),
            projectId = d.userAccount?.projectId?.toString().orEmpty()
        )
        secure.saveQzxy(renewed)
        client.setAuth(renewed.toAuth())
        return block()
    }

    // ───────────────────────── QzxyApi ─────────────────────────

    override suspend fun wallet(): ApiResult<WalletData> = withAuth { client.wallet() }

    override suspend fun queryUsing(snCode: String): ApiResult<OrderStatus> = withAuth { client.queryUsing(snCode) }

    override suspend fun downRate(snCode: String): ApiResult<DownRateResult> = withAuth { client.downRate(snCode) }

    override suspend fun downRateResult(snCode: String): ApiResult<DownRateResult> =
        withAuth { client.downRateResult(snCode) }

    override suspend fun closeOrder(snCode: String, orderNo: String): ApiResult<DownRateResult> =
        withAuth { client.closeOrder(snCode, orderNo) }

    override suspend fun closeOrderResult(snCode: String, orderNo: String): ApiResult<DownRateResult> =
        withAuth { client.closeOrderResult(snCode, orderNo) }

    override suspend fun billList(month: String): ApiResult<List<BillItem>> = withAuth { client.billList(month) }

    /**
     * 查询设备信息。参考项目 B 中该接口既传过设备序列号（扫码后）也传过 MAC 地址，
     * 因此这里把参数统一命名为 snCode（与设备二维码里的序列号对应）。
     */
    suspend fun deviceInfo(snCode: String): ApiResult<DeviceInfo> = withAuth { client.deviceInfo(snCode) }

    // ───────────────────────── 本机数据 ─────────────────────────

    private fun allFavorites(): List<QzxyFavorite> =
        key()?.let { users.loadJson<List<QzxyFavorite>>(it, FILE_FAVORITES, favoritesType) } ?: emptyList()

    private fun allActiveOrders(): List<ActiveOrder> =
        key()?.let { users.loadJson<List<ActiveOrder>>(it, FILE_ACTIVE, activeType) } ?: emptyList()

    /** 某类设备（洗澡 / 饮水）的常用设备，默认洗澡。 */
    fun favorites(kind: DeviceKind = DeviceKind.SHOWER): List<QzxyFavorite> =
        DeviceRecords.favorites(allFavorites(), kind)

    fun addFavorite(favorite: QzxyFavorite, kind: DeviceKind = DeviceKind.SHOWER) {
        val k = key() ?: return
        val addedAt = favorite.addedAt.takeIf { it > 0 } ?: System.currentTimeMillis()
        val merged = DeviceRecords.mergeFavorite(allFavorites(), favorite.copy(addedAt = addedAt), kind)
        users.saveJson(k, FILE_FAVORITES, merged)
    }

    /** 移除收藏（设备序列号全校唯一，按序列号移除即可，不区分类别）。 */
    fun removeFavorite(snCode: String) {
        val k = key() ?: return
        users.saveJson(k, FILE_FAVORITES, DeviceRecords.removeFavorite(allFavorites(), snCode))
    }

    /** 某类设备的进行中订单，默认洗澡。 */
    fun activeOrders(kind: DeviceKind): List<ActiveOrder> =
        DeviceRecords.orders(allActiveOrders(), kind)

    override fun activeOrders(): List<ActiveOrder> = activeOrders(DeviceKind.SHOWER)

    private fun saveActiveOrdersFor(kind: DeviceKind, list: List<ActiveOrder>) {
        val k = key() ?: return
        users.saveJson(k, FILE_ACTIVE, DeviceRecords.mergeOrders(allActiveOrders(), kind, list))
    }

    override fun saveActiveOrders(list: List<ActiveOrder>) = saveActiveOrdersFor(DeviceKind.SHOWER, list)

    /** 某类设备的本地订单存储适配器，供 ShowerController 使用（控制器只看到该类设备的订单）。 */
    fun localFor(kind: DeviceKind): ShowerLocal = object : ShowerLocal {
        override fun activeOrders(): List<ActiveOrder> = activeOrders(kind)
        override fun saveActiveOrders(list: List<ActiveOrder>) = saveActiveOrdersFor(kind, list)
    }

    private fun SecureStore.QzxySession.toAuth(): QzxyAuth =
        QzxyAuth(
            loginCode = loginCode,
            userId = userId,
            accountId = accountId,
            projectId = projectId,
            telephone = telephone
        )

    companion object {
        private val PHONE_PATTERN = Regex("^1\\d{10}$")
        private const val FILE_FAVORITES = "qzxy_favorites.json"
        private const val FILE_ACTIVE = "qzxy_active_orders.json"
    }
}
