package com.campus.assistant.data.electricity

import com.campus.assistant.core.security.SecureStore
import com.campus.assistant.core.security.UserStore
import com.campus.assistant.core.util.Hashing
import com.google.gson.reflect.TypeToken
import java.lang.reflect.Type

/**
 * 易校园电费仓库：
 * - 凭据（shiroJID、ymId）只写入 SecureStore（Android Keystore + AES 加密的 SharedPreferences）；
 * - 绑定的寝室与电费历史存放在 UserStore 的独立用户目录（目录名 = ymId/shiroJID 的哈希，不落盘明文）；
 * - 登录方式沿用参考项目的“扫码授权拿 code → 换取 shiroJID 会话”，换取后先用一次鉴权接口校验再保存；
 * - 登录过期只清凭据、保留历史；主动退出清凭据并删除该账号目录下的全部数据。
 */
class ElectricityRepository(
    private val secure: SecureStore,
    private val users: UserStore,
    baseUrl: String = ElectricityClient.BASE_URL
) {
    private val client = ElectricityClient(baseUrl)

    private val readingsType: Type = object : TypeToken<List<ElecReading>>() {}.type

    init {
        client.onCredentialRefreshed = { newShiro ->
            val old = secure.elecCredential()
            if (old != null) secure.saveElec(old.copy(shiroJid = newShiro))
        }
        secure.elecCredential()?.let { client.setCredential(it) }
    }

    // ───────────────────────── 会话 ─────────────────────────

    fun credential(): ElecCredential? = secure.elecCredential()

    fun isLoggedIn(): Boolean = secure.elecCredential() != null

    fun activeRoom(): ElecRoom? {
        val k = userKey() ?: return null
        return users.loadJson(k, ROOM_FILE, ElecRoom::class.java)
    }

    /** 该账号下指定寝室的历史采样（不同寝室各自一条曲线）。 */
    fun readings(room: ElecRoom? = activeRoom()): List<ElecReading> {
        val k = userKey() ?: return emptyList()
        if (room == null) return emptyList()
        return users.loadJson<List<ElecReading>>(k, readingsFile(room), readingsType).orEmpty()
    }

    private fun readingsFile(room: ElecRoom): String = "elec_readings_${room.key}.json"

    private fun userKey(): String? {
        val c = secure.elecCredential() ?: return null
        val identity = c.ymId.ifBlank { c.shiroJid }
        return identity.takeIf { it.isNotBlank() }?.let { Hashing.userKey("elec", it) }
    }

    /**
     * 用本机保存的凭据校验一次（只读接口 queryArea）。
     * 返回 Ok(true) 表示登录有效；Ok(false) 仅用于调试输出不会出现。
     */
    suspend fun verifySession(): ElecResult<Unit> {
        val cred = secure.elecCredential()
            ?: return ElecResult.Err("易校园未登录", authExpired = true)
        val temp = client.copyFor(cred)
        return when (val r = temp.queryAreas()) {
            is ElecResult.Err -> r
            is ElecResult.Ok -> {
                // 校验过程中若服务端轮换了 Cookie，同步保存
                temp.credential()?.let { if (it.shiroJid != cred.shiroJid) saveCredential(it) }
                ElecResult.Ok(Unit)
            }
        }
    }

    /**
     * 扫码回调拿到授权 code 后：
     * 1. 换取 shiroJID / ymId；
     * 2. 用临时客户端调用 queryArea 校验会话有效；
     * 3. 校验通过后替换本机保存的凭据（切换账号时清除上一个账号的本地目录）。
     */
    suspend fun loginByCallback(callback: ElectricityQrServer.Callback): ElecResult<Unit> {
        val exchanged = client.exchangeAuthorizationCode(
            code = callback.code,
            authType = callback.authType.ifBlank { "2" },
            platform = callback.platform,
            schoolCode = callback.schoolCode
        )
        val cred = when (exchanged) {
            is ElecResult.Err -> return exchanged
            is ElecResult.Ok -> exchanged.data!!
        }
        return validateAndSave(cred)
    }

    private suspend fun validateAndSave(cred: ElecCredential): ElecResult<Unit> {
        val temp = client.copyFor(cred)
        val verified = when (val r = temp.queryAreas()) {
            is ElecResult.Err -> r
            is ElecResult.Ok -> {
                val refreshed = temp.credential() ?: cred
                saveCredential(refreshed)
                ElecResult.Ok(Unit)
            }
        }
        return verified
    }

    private fun saveCredential(cred: ElecCredential) {
        val previous = secure.elecCredential()
        val oldKey = previous?.let { Hashing.userKey("elec", it.ymId.ifBlank { it.shiroJid }) }
        val newKey = Hashing.userKey("elec", cred.ymId.ifBlank { cred.shiroJid })
        if (oldKey != null && oldKey != newKey) users.clearUser(oldKey)
        secure.saveElec(cred)
        client.setCredential(cred)
    }

    /** 登录态过期：只清除凭据（历史保留，重新登录同账号后可继续查看）。 */
    fun expireSession() {
        client.clearCredential()
        secure.clearElec()
    }

    /** 主动退出登录：清除凭据并删除该账号的本机目录。 */
    fun logout() {
        val k = userKey()
        client.clearCredential()
        secure.clearElec()
        if (k != null) users.clearUser(k)
    }

    // ───────────────────────── 业务查询 ─────────────────────────

    suspend fun areas(): ElecResult<List<ElecOption>> = authed { client.queryAreas() }

    suspend fun buildings(areaId: String): ElecResult<List<ElecOption>> = authed { client.queryBuildings(areaId) }

    suspend fun floors(areaId: String, buildingCode: String): ElecResult<List<ElecOption>> =
        authed { client.queryFloors(areaId, buildingCode) }

    suspend fun rooms(areaId: String, buildingCode: String, floorCode: String): ElecResult<List<ElecOption>> =
        authed { client.queryRooms(areaId, buildingCode, floorCode) }

    /** 查询当前绑定的寝室电费，并将成功结果追加为该账号的电费历史采样。 */
    suspend fun queryBoundRoom(): ElecResult<ElecRoomSurplus> {
        val room = activeRoom() ?: return ElecResult.Err("尚未选择寝室，请先选择并确认寝室")
        return authed { client.querySurplus(room) }
    }

    suspend fun fetchSurplus(room: ElecRoom): ElecResult<ElecRoomSurplus> {
        val r = authed { client.querySurplus(room) }
        return r
    }

    fun saveRoom(room: ElecRoom) {
        val k = userKey() ?: return
        users.saveJson(k, ROOM_FILE, room)
    }

    /** 用户自设的电费预警线（元），未设置时使用默认 50 元。随该易校园账号保存在本机。 */
    fun warningBalance(): Double {
        val k = userKey() ?: return ElecTrendRules.WARNING_BALANCE
        return users.loadJson<Double>(k, WARNING_FILE, Double::class.javaObjectType)
            ?.takeIf { it.isFinite() && it >= 0.0 } ?: ElecTrendRules.WARNING_BALANCE
    }

    fun saveWarningBalance(value: Double) {
        val k = userKey() ?: return
        users.saveJson(k, WARNING_FILE, value.coerceIn(0.0, 100000.0))
    }

    /**
     * 把一次查询结果追加到该寝室的电费历史。
     * 60 秒去重：距离上一条记录不足 60 秒的打开/刷新直接忽略，不新增记录（规则见 ElecTrendRules）。
     * 其余按时间升序去重，保留最近约 3 年（支持年视图），最多 20000 条。
     */
    fun appendReading(reading: ElecReading, room: ElecRoom? = activeRoom()) {
        val k = userKey() ?: return
        if (room == null) return
        val existing = readings(room)
        val latestCapturedAt = existing.maxOfOrNull { it.capturedAt }
        if (!ElecTrendRules.shouldRecord(latestCapturedAt, reading.capturedAt)) return
        val merged = mergeReadings(existing, reading)
        users.saveJson(k, readingsFile(room), merged)
    }

    private suspend fun <T> authed(block: suspend () -> ElecResult<T>): ElecResult<T> {
        val r = block()
        if (r is ElecResult.Err && r.authExpired) {
            expireSession()
        }
        return r
    }

    companion object {
        private const val ROOM_FILE = "elec_room.json"
        private const val WARNING_FILE = "elec_warning.json"
        // 年视图需要整年的历史，因此保留约 3 年的采样（此前只保留 30 天）
        private const val KEEP_MILLIS = 1100L * 24 * 60 * 60 * 1000
        private const val MAX_POINTS = 20000

        fun mergeReadings(existing: List<ElecReading>, incoming: ElecReading): List<ElecReading> {
            val byTime = LinkedHashMap<Long, ElecReading>()
            (existing + incoming)
                .filter { it.capturedAt > 0 && (it.value.isNotBlank() || !it.balance.isNullOrBlank()) }
                .sortedBy { it.capturedAt }
                .forEach { byTime[it.capturedAt] = it }
            val newest = byTime.values.maxOfOrNull { it.capturedAt } ?: incoming.capturedAt
            val cutoff = newest - KEEP_MILLIS
            val pruned = byTime.values.filter { it.capturedAt >= cutoff }.toMutableList()
            while (pruned.size > MAX_POINTS) pruned.removeAt(0)
            return pruned
        }
    }
}
