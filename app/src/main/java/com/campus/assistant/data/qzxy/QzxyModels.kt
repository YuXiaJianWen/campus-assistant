package com.campus.assistant.data.qzxy

import com.google.gson.annotations.SerializedName

/** 趣智校园接口通用响应外壳（对应参考实现的 BaseResponse<T>）。 */
data class QzxyEnvelope<T>(
    val success: Boolean = false,
    val errorCode: Int = 0,
    val errorMessage: String? = null,
    val msg: String? = null,
    val data: T? = null
) {
    val displayMessage: String?
        get() = errorMessage?.takeIf { it.isNotBlank() } ?: msg?.takeIf { it.isNotBlank() }
}

/**
 * 统一结果类型。
 * - [Ok]：HTTP 成功且业务成功；当服务端用 errorCode=307 且带订单数据表示“设备使用中”时也归入 Ok，
 *   由上层根据 [Ok.code] 判断。
 * - [Err]：业务失败、登录过期或网络异常；[Err.authExpired] 表示需要重新登录，
 *   [Err.network] 表示请求未获得服务器响应（此时严禁盲目重试下发指令）。
 */
sealed interface ApiResult<out T> {
    data class Ok<out T>(
        val data: T?,
        val code: Int = 0,
        val message: String? = null
    ) : ApiResult<T>

    data class Err(
        val message: String,
        val code: Int = -1,
        val authExpired: Boolean = false,
        val network: Boolean = false
    ) : ApiResult<Nothing>
}

object QzxyError {
    private val AUTH_KEYWORDS = listOf("登录", "token", "失效", "过期", "认证", "未登录", "请重新")

    /** 参考实现中登录失效的判定口径：HTTP 401/403，或错误信息包含登录/token/失效等关键词。 */
    fun isAuthError(httpCode: Int, message: String?): Boolean {
        if (httpCode == 401 || httpCode == 403) return true
        val m = message ?: return false
        return AUTH_KEYWORDS.any { m.contains(it, ignoreCase = true) }
    }
}

/** 登录/鉴权参数；参考实现中 GET 走查询参数、POST 走表单字段。 */
data class QzxyAuth(
    val loginCode: String,
    val userId: String = "",
    val accountId: String = "",
    val projectId: String = "",
    val telephone: String = ""
)

data class QzxyUserAccount(
    val projectId: Long = 0,
    val accountId: Long = 0,
    val userId: Long = 0,
    val name: String? = null,
    val accountRealMoney: Double = 0.0
)

data class QzxyLoginData(
    val userId: Long = 0,
    val telephone: String? = null,
    val loginCode: String? = null,
    val userAccount: QzxyUserAccount? = null
)

data class WalletData(
    val accountRealMoney: Double? = null,
    val accountGivenMoney: Double? = null,
    val money: String? = null
) {
    /**
     * 账户总余额：
     * 1. 优先使用接口文档中的 `money`（总余额，字符串）；
     * 2. 若 `money` 缺失或不是数字，则退回“真实充值金额 + 赠送金额”；
     * 3. 都缺失时返回 null（界面显示“¥—”，不能用 0 冒充余额）。
     */
    val totalBalance: Double?
        get() {
            val raw = money?.trim()?.takeIf { it.isNotEmpty() }?.toDoubleOrNull()
            if (raw != null) return raw
            val parts = listOfNotNull(accountRealMoney, accountGivenMoney)
            return if (parts.isEmpty()) null else parts.sum()
        }

    /** 真实充值余额（接口缺失时为 null）。 */
    val realMoney: Double? get() = accountRealMoney

    /** 赠送余额（接口缺失时为 null）。 */
    val givenMoney: Double? get() = accountGivenMoney
}

data class DeviceInfo(
    val deviceId: Int = 0,
    val deviceName: String? = null,
    val snCode: String? = null,
    val macAddress: String? = null,
    val withholdMoney: Double = 0.0,
    val onlineStatusId: Int = 0,
    val bigTypeId: Int? = null,
    val bigTypeName: String? = null
) {
    /** 在线状态：参考实现中 onlineStatusId == 1 视为在线。 */
    val isOnline: Boolean get() = onlineStatusId == 1
}

data class OrderStatus(
    val orderNo: String? = null,
    val state: Int? = null,
    val snCode: String? = null,
    /** 未返回该字段时按 true（本人订单）处理，避免误判为他人占用。 */
    val isOwner: Boolean? = null
)

data class DownRateResult(
    val orderNo: String? = null,
    val autoDisConTime: Int? = null,
    val state: Int? = null,
    val result: Int? = null,
    val status: Int? = null,
    val preDeductMoney: Double? = null,
    val preDeductMoneySend: Double? = null,
    val rate: Double? = null,
    val consumeMoney: Double? = null
)

data class BillItem(
    @SerializedName("consumeBillDTO") val consumeBillDTO: BillDTO? = null
)

data class BillDTO(
    val orderId: String? = null,
    val consumeDate: String? = null,
    val consumeMoney: String? = null,
    val description: String? = null
)

/** 常用设备（本机收藏，按趣智校园手机号哈希目录隔离存放）。 */
data class QzxyFavorite(
    val snCode: String,
    val name: String? = null,
    val withholdMoney: Double = 0.0,
    val addedAt: Long = 0L,
    /** 设备类别（shower / water）；旧数据为空时按洗澡处理。 */
    val kind: String? = null
) {
    val displayName: String get() = name?.takeIf { it.isNotBlank() } ?: "设备 $snCode"
}

/** 本机记录的进行中订单（用于结束用水与结算本次消费）。 */
data class ActiveOrder(
    val snCode: String,
    val orderNo: String = "",
    val deviceName: String? = null,
    val withholdMoney: Double = 0.0,
    val startedAt: Long = 0L,
    val autoDisconRemainSec: Int = 0,
    /** 设备类别（shower / water）；旧数据为空时按洗澡处理。 */
    val kind: String? = null
) {
    val displayName: String get() = deviceName?.takeIf { it.isNotBlank() } ?: "设备 $snCode"
}
