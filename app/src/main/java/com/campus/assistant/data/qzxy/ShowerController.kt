package com.campus.assistant.data.qzxy

import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface OpenOutcome {
    data class Opened(val orderNo: String, val autoDisconSec: Int) : OpenOutcome
    data class Resumed(val orderNo: String) : OpenOutcome
    data class InUseByOthers(val message: String) : OpenOutcome
    data class Failed(val message: String) : OpenOutcome

    /** 开阀指令已发出但结果未确认（网络异常/轮询超时）；调用方必须查询服务端实际状态，不得直接重发开阀指令。 */
    data object Unknown : OpenOutcome
    data object AuthExpired : OpenOutcome
}

sealed interface CloseOutcome {
    data class Closed(val startTimeMs: Long, val amount: Double?) : CloseOutcome
    data class Failed(val message: String) : CloseOutcome

    /** 结束指令已发出但结果未确认；调用方必须查询服务端实际状态，不得直接重发结束指令。 */
    data object Unknown : CloseOutcome
    data object AuthExpired : CloseOutcome
}

/**
 * 洗浴设备开关流程控制（逻辑对照参考项目 B 的 ShowerController，并补充“网络异常先查询实际状态”的处理）：
 *
 * 开启：先 queryUsing 查实际状态（本人进行中订单 → 直接恢复显示，不重复开阀；他人订单 → 提示被占用）
 *      → 确认无订单才下发一次 downRate → HTTP 轮询 downRateResult 最多 9 次 × 700ms 确认开阀。
 * 结束：本地有订单号 → closeOrder 一次 → 轮询 closeOrderResult 最多 5 次 × 1s → 清理本地状态 → 查账单结算本次消费；
 *      本地无订单号或 closeOrder 业务报错 → queryUsing 核对服务端实际状态。
 * 任何网络异常都不会自动重发开阀/关阀指令，而是返回 Unknown 交给上层调用 reconcile 核对。
 */
class ShowerController(
    private val api: QzxyApi,
    private val local: ShowerLocal,
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleep: suspend (Long) -> Unit = { delay(it) }
) {
    fun activeOrder(snCode: String): ActiveOrder? = local.activeOrders().firstOrNull { it.snCode == snCode }

    suspend fun open(
        snCode: String,
        deviceName: String? = null,
        withholdMoney: Double = 0.0,
        budgetMs: Long = OPEN_POLL_BUDGET_MS
    ): OpenOutcome {
        if (snCode.isBlank()) return OpenOutcome.Failed("设备序列号为空，请重新扫码")

        // 1) 先查询设备实际状态
        val status = when (val r = api.queryUsing(snCode)) {
            is ApiResult.Err -> return when {
                r.authExpired -> OpenOutcome.AuthExpired
                r.network -> OpenOutcome.Failed("网络异常，未能确认设备状态，请检查网络后重试")
                else -> OpenOutcome.Failed(r.message)
            }
            is ApiResult.Ok -> r
        }
        val orderOnServer = status.data?.orderNo?.takeIf { it.isNotBlank() }
        val inUse = status.code == 307 || orderOnServer != null
        if (inUse) {
            // 307 且没有订单详情时无法确认是谁的订单，按“正在被使用”处理，绝不发起开阀
            if (orderOnServer == null || status.data?.isOwner == false) {
                return OpenOutcome.InUseByOthers("该设备正在被他人使用")
            }
            ensureActiveOrder(snCode, orderOnServer, deviceName, withholdMoney, 0)
            return OpenOutcome.Resumed(orderOnServer)
        }

        // 2) 确认无进行中订单后才下发开阀指令（只发送一次）
        var autoDiscon = 0
        val resp = when (val r = api.downRate(snCode)) {
            is ApiResult.Err -> return when {
                r.authExpired -> OpenOutcome.AuthExpired
                r.network -> OpenOutcome.Unknown
                else -> OpenOutcome.Failed(r.message)
            }
            is ApiResult.Ok -> r
        }
        val directOrderNo = resp.data?.orderNo?.takeIf { it.isNotBlank() }
        if (directOrderNo != null) {
            autoDiscon = resp.data?.autoDisConTime ?: 0
            ensureActiveOrder(snCode, directOrderNo, deviceName, withholdMoney, autoDiscon)
            return OpenOutcome.Opened(directOrderNo, autoDiscon)
        }

        // 3) 轮询确认开阀：最多 9 次 × 700ms，受截止时间约束
        val deadline = clock() + budgetMs
        var i = 0
        while (i < 9) {
            if (i > 0 && clock() >= deadline) return OpenOutcome.Unknown
            sleep(POLL_INTERVAL_OPEN_MS)
            i++
            val r = api.downRateResult(snCode)
            if (r is ApiResult.Ok) {
                val d = r.data
                val opened = r.code == 0 && (d?.state == 0 || d?.result == 0 || !d?.orderNo.isNullOrBlank())
                if (opened) {
                    autoDiscon = d?.autoDisConTime?.takeIf { it > 0 } ?: autoDiscon
                    val orderNo = d?.orderNo.orEmpty()
                    ensureActiveOrder(snCode, orderNo, deviceName, withholdMoney, autoDiscon)
                    return OpenOutcome.Opened(orderNo, autoDiscon)
                }
            }
        }
        return OpenOutcome.Unknown
    }

    suspend fun close(snCode: String, orderNoArg: String = ""): CloseOutcome {
        if (snCode.isBlank()) return CloseOutcome.Failed("设备信息不完整，请重新扫码")
        val localOrder = activeOrder(snCode)
        var orderNo = orderNoArg.ifBlank { localOrder?.orderNo.orEmpty() }
        val startTime = localOrder?.startedAt ?: 0L

        // 本地没有订单号：先查服务端实际状态
        if (orderNo.isBlank()) {
            val status = when (val r = api.queryUsing(snCode)) {
                is ApiResult.Err -> return when {
                    r.authExpired -> CloseOutcome.AuthExpired
                    r.network -> CloseOutcome.Unknown
                    else -> CloseOutcome.Failed(r.message)
                }
                is ApiResult.Ok -> r
            }
            val serverOrder = status.data?.orderNo?.takeIf { it.isNotBlank() }
            if (status.code == 307 && serverOrder == null) return CloseOutcome.Failed("该设备正在被他人使用")
            if (serverOrder == null) {
                clearOrder(snCode)
                return CloseOutcome.Closed(startTime, null)
            }
            if (status.data?.isOwner == false) return CloseOutcome.Failed("该设备当前订单不是你的，无法结束")
            orderNo = serverOrder
        }

        // 下发结束指令（只发送一次；网络异常返回 Unknown 由上层核对）
        val resp = api.closeOrder(snCode, orderNo)
        if (resp is ApiResult.Err) {
            if (resp.authExpired) return CloseOutcome.AuthExpired
            if (resp.network) return CloseOutcome.Unknown
            val alreadyClosed = resp.code == 307 || resp.message.contains("已在") || resp.message.contains("已关")
            if (!alreadyClosed) {
                // 业务报错时核对服务端实际状态：若已无进行中订单，按已结束处理
                val p = api.queryUsing(snCode)
                val noActive = p is ApiResult.Ok && p.code != 307 && p.data?.orderNo.isNullOrBlank()
                if (!noActive) return CloseOutcome.Failed(resp.message)
            }
        }

        // 轮询确认关阀（最多 5 次 × 1s；确认超时只影响提示，不影响本地收尾，与参考实现一致）
        val deadline = clock() + CLOSE_POLL_BUDGET_MS
        var i = 0
        while (i < 5) {
            if (i > 0 && clock() >= deadline) break
            sleep(POLL_INTERVAL_CLOSE_MS)
            i++
            val r = api.closeOrderResult(snCode, orderNo)
            if (r is ApiResult.Ok) {
                val d = r.data
                val closed = d == null || d.state == 0 || d.status == 0 || d.orderNo.isNullOrBlank()
                if (closed) break
            }
        }
        clearOrder(snCode)
        val amount = settleAmount(orderNo, startTime, snCode)
        return CloseOutcome.Closed(startTime, amount)
    }

    /** 查询服务端实际状态并同步本机记录；返回该设备当前是否存在（本人的）进行中订单。 */
    suspend fun reconcile(snCode: String): Boolean {
        val r = api.queryUsing(snCode)
        if (r !is ApiResult.Ok) return local.activeOrders().any { it.snCode == snCode }
        val orderNo = r.data?.orderNo?.takeIf { it.isNotBlank() }
        val active = r.code == 307 || orderNo != null
        if (active) {
            if (orderNo != null && r.data?.isOwner != false) {
                ensureActiveOrder(snCode, orderNo, null, 0.0, 0)
                return true
            }
            // 307 且无订单详情：无法判断是否本人订单，保留本机记录等待人工核对
            return local.activeOrders().any { it.snCode == snCode }
        }
        clearOrder(snCode)
        return false
    }

    /**
     * 查账单结算本次消费：先按订单号精确匹配，匹配不到再取“消费时间 >= 开始时间”的最新一笔。
     * 最多 6 次 × 1.2s；未能取得时返回 null（账单可能延迟生成）。
     */
    suspend fun settleAmount(orderNo: String, startTimeMs: Long, snCode: String): Double? {
        val dayFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        var i = 0
        while (i < 6) {
            sleep(BILL_POLL_INTERVAL_MS)
            i++
            val month = SimpleDateFormat("yyyy-MM", Locale.US).format(Date(clock()))
            val r = api.billList(month)
            if (r !is ApiResult.Ok) continue
            val bills = r.data ?: return null

            val matched = bills.firstOrNull { item ->
                val dto = item.consumeBillDTO
                dto?.orderId == orderNo && (dto.consumeMoney?.toDoubleOrNull() ?: 0.0) > 0
            }
            if (matched != null) return matched.consumeBillDTO?.consumeMoney?.toDoubleOrNull()

            if (startTimeMs > 0) {
                val latest = bills.mapNotNull { item ->
                    val dto = item.consumeBillDTO ?: return@mapNotNull null
                    val ts = runCatching { dayFormat.parse(dto.consumeDate.orEmpty())?.time }.getOrNull()
                        ?: return@mapNotNull null
                    val money = dto.consumeMoney?.toDoubleOrNull() ?: 0.0
                    if (ts >= startTimeMs && money > 0) ts to money else null
                }.maxByOrNull { it.first }
                if (latest != null) return latest.second
            }
        }
        return null
    }

    // ───────────────────────── 本机订单记录维护 ─────────────────────────

    private fun ensureActiveOrder(
        snCode: String,
        orderNo: String,
        deviceName: String?,
        withholdMoney: Double,
        autoDisconSec: Int
    ) {
        val list = local.activeOrders().toMutableList()
        val idx = list.indexOfFirst { it.snCode == snCode }
        if (idx < 0) {
            list += ActiveOrder(
                snCode = snCode,
                orderNo = orderNo,
                deviceName = deviceName,
                withholdMoney = withholdMoney,
                startedAt = clock(),
                autoDisconRemainSec = autoDisconSec
            )
        } else {
            val cur = list[idx]
            list[idx] = cur.copy(
                orderNo = cur.orderNo.ifBlank { orderNo },
                deviceName = cur.deviceName ?: deviceName,
                withholdMoney = if (cur.withholdMoney > 0) cur.withholdMoney else withholdMoney,
                startedAt = if (cur.startedAt > 0) cur.startedAt else clock(),
                autoDisconRemainSec = if (autoDisconSec > 0) autoDisconSec else cur.autoDisconRemainSec
            )
        }
        local.saveActiveOrders(list)
    }

    private fun clearOrder(snCode: String) {
        local.saveActiveOrders(local.activeOrders().filterNot { it.snCode == snCode })
    }

    companion object {
        const val OPEN_POLL_BUDGET_MS = 6_000L
        const val CLOSE_POLL_BUDGET_MS = 5_000L
        const val POLL_INTERVAL_OPEN_MS = 700L
        const val POLL_INTERVAL_CLOSE_MS = 1_000L
        const val BILL_POLL_INTERVAL_MS = 1_200L
    }
}
