package com.campus.assistant.ui.usage

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.campus.assistant.CampusApp
import com.campus.assistant.core.util.Hashing
import com.campus.assistant.data.qzxy.ActiveOrder
import com.campus.assistant.data.qzxy.ApiResult
import com.campus.assistant.data.qzxy.CloseOutcome
import com.campus.assistant.data.qzxy.DeviceInfo
import com.campus.assistant.data.qzxy.DeviceKind
import com.campus.assistant.data.qzxy.OpenOutcome
import com.campus.assistant.data.qzxy.QzxyCrypto
import com.campus.assistant.data.qzxy.QzxyFavorite
import com.campus.assistant.data.qzxy.ShowerController
import com.campus.assistant.data.qzxy.WalletData
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 等待用户确认开启的设备信息（开启前必须展示给用户确认）。 */
data class PendingOpen(
    val snCode: String,
    val name: String? = null,
    val withholdMoney: Double = 0.0,
    val favorite: Boolean = false,
    /** 设备信息（device/info/mac）补充字段：设备类型名称（如“直饮水机”）。 */
    val deviceType: String? = null,
    /** 设备信息补充字段：是否在线；null 表示尚未取得或接口未返回。 */
    val online: Boolean? = null,
    /** 正在向服务器查询设备信息。 */
    val infoLoading: Boolean = false,
    /** 查询设备信息失败的原因（不阻止继续开启）。 */
    val infoError: String? = null
)

/** 一次用水结束后的结果摘要。 */
data class UsageResult(
    val snCode: String,
    val deviceName: String? = null,
    val amount: Double?,
    val elapsedSecs: Long,
    val at: Long
)

data class UsageUiState(
    val loggedIn: Boolean = false,
    val phone: String = "",
    val loggingIn: Boolean = false,
    val loginError: String? = null,

    val balance: WalletData? = null,
    val balanceLoading: Boolean = false,
    /** 最近一次成功获取余额的时间（毫秒）；null 表示尚未成功获取。 */
    val balanceAt: Long? = null,
    /** 最近一次获取余额失败的原因（保留旧余额时用于提示）。 */
    val balanceError: String? = null,

    val favorites: List<QzxyFavorite> = emptyList(),
    val activeOrders: List<ActiveOrder> = emptyList(),

    val pending: PendingOpen? = null,
    val opInProgress: Boolean = false,
    val now: Long = 0L,

    val message: String? = null,
    val error: String? = null,
    val lastResult: UsageResult? = null
) {
    val maskedPhone: String get() = if (phone.isBlank()) "" else Hashing.maskAccount(phone)
}

/**
 * 洗澡与饮水共用的控制页面逻辑：
 * - 两个页面各自一个实例（按 DeviceKind 区分本地常用设备与进行中订单）；
 * - 共用同一份趣智校园账号会话（QzxyRepository），在任一页面登录/退出后，
 *   其他页面通过 [syncSession] 同步显示。
 */
open class UsageViewModel(app: Application, val kind: DeviceKind) : AndroidViewModel(app) {
    private val repo = (app as CampusApp).container.qzxyRepository
    private val controller = ShowerController(repo, repo.localFor(kind))
    private val strings: UsageStrings = usageStrings(kind)

    private val _state = MutableStateFlow(UsageUiState())
    val state: StateFlow<UsageUiState> = _state.asStateFlow()

    init {
        restore()
    }

    // ───────────────────────── 启动恢复 / 会话同步 ─────────────────────────

    private fun restore() {
        val session = repo.session() ?: return
        _state.value = UsageUiState(loggedIn = true, phone = session.telephone, now = System.currentTimeMillis())
        reloadLocal()
        refreshBalance()
        if (_state.value.activeOrders.isNotEmpty()) refreshActive()
    }

    /** 在“洗澡 / 饮水 / 我的”之间切换时调用：若趣智校园会话已登录/退出/换号，则同步本页状态。 */
    fun syncSession() {
        val session = repo.session()
        val s = _state.value
        if (session == null) {
            if (s.loggedIn) _state.value = UsageUiState()
            return
        }
        if (!s.loggedIn || s.phone != session.telephone) {
            _state.value = UsageUiState(loggedIn = true, phone = session.telephone, now = System.currentTimeMillis())
            reloadLocal()
            refreshBalance()
            if (_state.value.activeOrders.isNotEmpty()) refreshActive()
        }
    }

    private fun reloadLocal() {
        _state.update {
            it.copy(
                favorites = repo.favorites(kind),
                activeOrders = repo.activeOrders(kind),
                now = System.currentTimeMillis()
            )
        }
    }

    // ───────────────────────── 登录 / 退出 ─────────────────────────

    fun login(phone: String, password: String) {
        if (_state.value.loggingIn) return
        val p = phone.trim()
        if (!PHONE_PATTERN.matches(p)) {
            _state.update { it.copy(loginError = "请输入 11 位手机号") }
            return
        }
        if (password.isBlank()) {
            _state.update { it.copy(loginError = "请输入趣智校园登录密码") }
            return
        }
        _state.update { it.copy(loggingIn = true, loginError = null) }
        viewModelScope.launch {
            when (val r = repo.login(p, password)) {
                is ApiResult.Ok -> {
                    _state.update {
                        it.copy(
                            loggedIn = true,
                            phone = p,
                            loggingIn = false,
                            loginError = null,
                            message = "趣智校园登录成功"
                        )
                    }
                    reloadLocal()
                    refreshBalance()
                }
                is ApiResult.Err -> _state.update { it.copy(loggingIn = false, loginError = r.message) }
            }
        }
    }

    /** 主动退出：清除趣智校园凭据与该账号全部本机数据并回到未登录界面。 */
    fun logout() {
        repo.logout()
        _state.value = UsageUiState()
    }

    private fun handleAuthExpired() {
        repo.expireSession()
        _state.update {
            UsageUiState(
                loggedIn = false,
                phone = it.phone,
                error = "趣智校园登录已过期，请重新登录"
            )
        }
    }

    // ───────────────────────── 余额与状态 ─────────────────────────

    fun refreshBalance() {
        if (_state.value.balanceLoading) return
        if (!_state.value.loggedIn) return
        _state.update { it.copy(balanceLoading = true, balanceError = null) }
        viewModelScope.launch {
            when (val r = repo.wallet()) {
                is ApiResult.Ok -> {
                    val now = System.currentTimeMillis()
                    if (r.data == null) {
                        _state.update {
                            it.copy(balanceLoading = false, balanceError = "余额数据为空，请稍后重试")
                        }
                    } else {
                        _state.update {
                            it.copy(
                                balance = r.data,
                                balanceLoading = false,
                                balanceAt = now,
                                balanceError = null
                            )
                        }
                    }
                }
                is ApiResult.Err -> {
                    if (r.authExpired) {
                        handleAuthExpired()
                    } else {
                        _state.update {
                            it.copy(
                                balanceLoading = false,
                                balanceError = r.message,
                                error = "余额获取失败：${r.message}"
                            )
                        }
                    }
                }
            }
        }
    }

    /** 网络异常后用：逐个查询进行中设备的服务端实际状态。 */
    fun refreshActive() {
        if (_state.value.opInProgress) return
        if (_state.value.activeOrders.isEmpty()) return
        _state.update { it.copy(opInProgress = true) }
        viewModelScope.launch {
            try {
                val orders = _state.value.activeOrders
                val hasNetworkError = runCatching {
                    var error = false
                    orders.forEach { order ->
                        // 直接调用接口，避免 reconcile 在网络异常时静默保留旧状态造成误判
                        when (val r = repo.queryUsing(order.snCode)) {
                            is ApiResult.Ok -> controller.reconcile(order.snCode)
                            is ApiResult.Err -> if (r.network) error = true
                        }
                    }
                    error
                }.getOrElse { false }
                reloadLocal()
                if (hasNetworkError) _state.update { it.copy(error = "网络异常，未能刷新设备状态，请稍后重试") }
            } finally {
                _state.update { it.copy(opInProgress = false) }
            }
        }
    }

    fun tick() {
        _state.update { it.copy(now = System.currentTimeMillis()) }
    }

    fun clearNotice() {
        _state.update { it.copy(message = null, error = null) }
    }

    // ───────────────────────── 扫码 / 选择设备 / 确认 ─────────────────────────

    fun onQrScanned(raw: String?) {
        if (raw == null) return
        if (!_state.value.loggedIn) return
        val sn = QzxyCrypto.parseSnCode(raw)
        if (sn == null) {
            _state.update { it.copy(error = "未识别的设备二维码，请扫描趣智校园设备上的二维码") }
            return
        }
        val fav = _state.value.favorites.firstOrNull { it.snCode == sn }
        _state.update {
            it.copy(
                pending = PendingOpen(
                    snCode = sn,
                    name = fav?.name,
                    withholdMoney = fav?.withholdMoney ?: 0.0,
                    favorite = fav != null,
                    infoLoading = true
                ),
                error = null,
                message = null
            )
        }
        enrichPending(sn)
    }

    fun onFavoriteTap(fav: QzxyFavorite) {
        if (_state.value.opInProgress) return
        _state.update {
            it.copy(
                pending = PendingOpen(
                    snCode = fav.snCode,
                    name = fav.name,
                    withholdMoney = fav.withholdMoney,
                    favorite = true,
                    infoLoading = true
                ),
                error = null,
                message = null
            )
        }
        enrichPending(fav.snCode)
    }

    /**
     * 蓝牙扫描到设备后，用 MAC/序列号向服务端查询设备信息（拿到真实的设备名称，如“热水表-11号…-103房”）。
     * 失败返回 null，由界面回退显示蓝牙广播名。
     */
    suspend fun lookupDeviceInfo(snCode: String): DeviceInfo? {
        val result = runCatching { repo.deviceInfo(snCode) }.getOrNull()
        return (result as? ApiResult.Ok)?.data
    }

    /** 向服务器查询设备名称、类型、预扣金额与在线状态；失败时保留已有信息，不阻止继续开启。 */
    private fun enrichPending(snCode: String) {
        viewModelScope.launch {
            val result = runCatching { repo.deviceInfo(snCode) }.getOrNull()
            val pending = _state.value.pending
            if (pending == null || pending.snCode != snCode) return@launch
            when (result) {
                is ApiResult.Ok -> {
                    val info = result.data
                    if (info == null) {
                        _state.update { s ->
                            val p = s.pending
                            if (p == null || p.snCode != snCode) s
                            else s.copy(
                                pending = p.copy(
                                    infoLoading = false,
                                    infoError = "设备信息获取失败：返回数据为空"
                                )
                            )
                        }
                    } else {
                        _state.update { s ->
                            val p = s.pending
                            if (p == null || p.snCode != snCode) s
                            else s.copy(
                                pending = p.copy(
                                    // 蓝牙扫描拿到的是设备 MAC，服务端会返回真正的设备序列号 snCode
                                    snCode = info.snCode?.takeIf { it.isNotBlank() } ?: p.snCode,
                                    name = info.deviceName?.takeIf { it.isNotBlank() } ?: p.name,
                                    withholdMoney = if (info.withholdMoney > 0) info.withholdMoney else p.withholdMoney,
                                    deviceType = info.bigTypeName?.takeIf { it.isNotBlank() },
                                    online = info.isOnline,
                                    infoLoading = false,
                                    infoError = null
                                )
                            )
                        }
                    }
                }
                is ApiResult.Err -> {
                    if (result.authExpired) {
                        _state.update { it.copy(pending = null) }
                        handleAuthExpired()
                    } else {
                        _state.update { s ->
                            val p = s.pending
                            if (p == null || p.snCode != snCode) s
                            else s.copy(
                                pending = p.copy(
                                    infoLoading = false,
                                    infoError = "设备信息获取失败：${result.message}"
                                )
                            )
                        }
                    }
                }
                null -> {
                    _state.update { s ->
                        val p = s.pending
                        if (p == null || p.snCode != snCode) s
                        else s.copy(
                            pending = p.copy(
                                infoLoading = false,
                                infoError = "设备信息获取失败：网络异常"
                            )
                        )
                    }
                }
            }
        }
    }

    fun dismissPending() {
        _state.update { it.copy(pending = null) }
    }

    fun setPendingFavorite(favorite: Boolean) {
        _state.update { it.copy(pending = it.pending?.copy(favorite = favorite)) }
    }

    fun removeFavorite(snCode: String) {
        repo.removeFavorite(snCode)
        reloadLocal()
    }

    // ───────────────────────── 开启 / 结束 ─────────────────────────

    fun confirmOpen() {
        val s = _state.value
        if (s.opInProgress) return
        val p = s.pending ?: return
        if (s.activeOrders.any { it.snCode == p.snCode }) {
            // 本地已记录该设备在用：不再下发开阀，仅提示
            _state.update { it.copy(pending = null, message = strings.alreadyActiveMessage) }
            return
        }
        // 立即关闭确认框并进入进行中状态，防止重复点击
        _state.update { it.copy(opInProgress = true, error = null, message = null, pending = null) }
        viewModelScope.launch {
            try {
                if (p.favorite && repo.favorites(kind).none { it.snCode == p.snCode }) {
                    repo.addFavorite(
                        QzxyFavorite(snCode = p.snCode, name = p.name, withholdMoney = p.withholdMoney),
                        kind
                    )
                }
                val outcome = controller.open(p.snCode, p.name, p.withholdMoney)
                handleOpenOutcome(p.snCode, outcome)
            } finally {
                reloadLocal()
                _state.update { it.copy(opInProgress = false) }
            }
        }
    }

    private suspend fun handleOpenOutcome(snCode: String, outcome: OpenOutcome) {
        when (outcome) {
            is OpenOutcome.Opened -> {
                _state.update { it.copy(message = strings.openedMessage) }
                refreshBalance()
            }
            is OpenOutcome.Resumed -> {
                _state.update { it.copy(message = strings.resumedMessage) }
                refreshBalance()
            }
            is OpenOutcome.InUseByOthers -> _state.update { it.copy(error = outcome.message) }
            is OpenOutcome.Failed -> _state.update { it.copy(error = outcome.message) }
            OpenOutcome.AuthExpired -> handleAuthExpired()
            OpenOutcome.Unknown -> {
                val active = controller.reconcile(snCode)
                if (active) {
                    _state.update { it.copy(message = "已通过服务器状态核对：设备已开启") }
                    refreshBalance()
                } else {
                    _state.update {
                        it.copy(error = "未能确认开启成功（服务器当前没有你的进行中订单）。请查看设备状态后再试。")
                    }
                }
            }
        }
    }

    fun confirmClose(snCode: String) {
        val s = _state.value
        if (s.opInProgress) return
        val order = s.activeOrders.firstOrNull { it.snCode == snCode } ?: return
        _state.update { it.copy(opInProgress = true, error = null, message = strings.closingProgress) }
        viewModelScope.launch {
            try {
                val outcome = controller.close(snCode, order.orderNo)
                handleCloseOutcome(snCode, order, outcome)
            } finally {
                reloadLocal()
                _state.update { it.copy(opInProgress = false) }
            }
        }
    }

    private suspend fun handleCloseOutcome(snCode: String, order: ActiveOrder, outcome: CloseOutcome) {
        when (outcome) {
            is CloseOutcome.Closed -> {
                val elapsed = elapsedSeconds(outcome.startTimeMs)
                _state.update {
                    it.copy(
                        message = strings.doneMessage,
                        lastResult = UsageResult(
                            snCode = snCode,
                            deviceName = order.deviceName,
                            amount = outcome.amount,
                            elapsedSecs = elapsed,
                            at = System.currentTimeMillis()
                        )
                    )
                }
                refreshBalance()
            }
            is CloseOutcome.Failed -> _state.update { it.copy(error = outcome.message, message = null) }
            CloseOutcome.AuthExpired -> handleAuthExpired()
            CloseOutcome.Unknown -> {
                // 结束指令已发出但结果未确认：先查服务端实际状态，不重复发送结束指令
                val stillActive = controller.reconcile(snCode)
                if (stillActive) {
                    _state.update {
                        it.copy(
                            message = null,
                            error = "结束指令已发出，但网络异常且服务器仍显示使用中，请稍后点击“刷新状态”或再次结束。"
                        )
                    }
                } else {
                    val amount = controller.settleAmount(order.orderNo, order.startedAt, snCode)
                    _state.update {
                        it.copy(
                            message = strings.endedByServerMessage,
                            lastResult = UsageResult(
                                snCode = snCode,
                                deviceName = order.deviceName,
                                amount = amount,
                                elapsedSecs = elapsedSeconds(order.startedAt),
                                at = System.currentTimeMillis()
                            )
                        )
                    }
                    refreshBalance()
                }
            }
        }
    }

    private fun elapsedSeconds(startedAt: Long): Long {
        if (startedAt <= 0) return 0
        return ((System.currentTimeMillis() - startedAt) / 1000).coerceAtLeast(0)
    }

    companion object {
        private val PHONE_PATTERN = Regex("^1\\d{10}$")
    }
}
