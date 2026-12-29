package com.campus.assistant.ui.electricity

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.campus.assistant.CampusApp
import com.campus.assistant.data.electricity.ElecCredential
import com.campus.assistant.data.electricity.ElecOption
import com.campus.assistant.data.electricity.ElecReading
import com.campus.assistant.data.electricity.ElecResult
import com.campus.assistant.data.electricity.ElecRoom
import com.campus.assistant.data.electricity.ElecRoomSurplus
import com.campus.assistant.data.electricity.ElecTrendRules
import com.campus.assistant.data.electricity.ElectricityQrAuth
import com.campus.assistant.data.electricity.ElectricityQrServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class ElectricityUiState(
    val loggedIn: Boolean = false,
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val room: ElecRoom? = null,
    val surplus: ElecRoomSurplus? = null,
    val readings: List<ElecReading> = emptyList(),
    val updatedAt: Long? = null,
    val error: String? = null,
    /** 电费预警线（元）：余额低于该值时余额卡片显示警示色，曲线中该线下方标红。 */
    val warningBalance: Double = ElecTrendRules.WARNING_BALANCE,

    // 扫码登录
    val qrActive: Boolean = false,
    val qrUrl: String? = null,
    val qrExpiresAt: Long? = null,
    val qrNow: Long = 0L,
    val qrError: String? = null,
    val qrLoggingIn: Boolean = false,

    // 寝室选择
    val pickerOpen: Boolean = false,
    val pickerBusy: Boolean = false,
    val pickerError: String? = null,
    val areas: List<ElecOption> = emptyList(),
    val buildings: List<ElecOption> = emptyList(),
    val floors: List<ElecOption> = emptyList(),
    val rooms: List<ElecOption> = emptyList(),
    val pickedAreaId: String? = null,
    val pickedAreaName: String = "",
    val pickedBuildingCode: String? = null,
    val pickedBuildingName: String = "",
    val pickedFloorCode: String? = null,
    val pickedFloorName: String = "",
    val pickedRoomCode: String? = null,
    val pickedRoomName: String = ""
) {
    val qrSecondsLeft: Int
        get() {
            val exp = qrExpiresAt ?: return 0
            return ((exp - qrNow) / 1000L).toInt().coerceAtLeast(0)
        }
}

/**
 * 寝室电费页面逻辑：
 * - 扫码登录：本机生成易校园授权二维码 → 本机回环回调接收 ymCode → 换取 shiroJID 并校验 → 保存；
 * - 绑定寝室：校区 → 楼栋 → 楼层 → 房间 级联查询，确认后保存；
 * - 每次进入页面（或手动刷新）查询一次电费，成功结果写入该寝室的 30 天历史曲线。
 */
class ElectricityViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = (app as CampusApp).container.electricityRepository
    private val server = ElectricityQrServer()

    private val _state = MutableStateFlow(ElectricityUiState())
    val state: StateFlow<ElectricityUiState> = _state.asStateFlow()

    private var qrJob: Job? = null
    private var tickerJob: Job? = null

    // ───────────────────────── 页面生命周期 ─────────────────────────

    /** 进入电费页时调用：加载本地绑定与历史，并自动刷新一次当前余额。 */
    fun onOpened() {
        val loggedIn = repo.isLoggedIn()
        val room = if (loggedIn) repo.activeRoom() else null
        _state.update {
            it.copy(
                loggedIn = loggedIn,
                room = room,
                readings = repo.readings(room),
                warningBalance = repo.warningBalance(),
                error = null
            )
        }
        if (loggedIn && room != null) refresh(manual = false)
    }

    /**
     * App 启动时调用一次（见 AppRoot）：若已扫码登录并绑定寝室，则查询一次余额并尝试记录。
     * 是否真正新增记录由仓库的 60 秒去重规则决定（不足 60 秒直接忽略）。
     */
    fun recordOnAppOpen() {
        if (!repo.isLoggedIn()) return
        val room = repo.activeRoom() ?: return
        if (_state.value.refreshing) return
        if (_state.value.room == null) {
            _state.update {
                it.copy(
                    loggedIn = true,
                    room = room,
                    readings = repo.readings(room)
                )
            }
        }
        refresh(manual = false)
    }

    /** 在“我的”页退出登录后同步：清除本页状态并停止扫码回调等待。 */
    fun syncSession() {
        if (!repo.isLoggedIn()) {
            stopQr()
            _state.value = ElectricityUiState()
        } else {
            _state.update { it.copy(loggedIn = true) }
            onOpened()
        }
    }

    /** 保存用户自设的预警线（元），只保存在本机该账号目录下。 */
    fun setWarningBalance(value: Double) {
        val v = value.coerceIn(0.0, 100000.0)
        repo.saveWarningBalance(v)
        _state.update { it.copy(warningBalance = v) }
    }

    // ───────────────────────── 刷新电费 ─────────────────────────

    fun refresh(manual: Boolean = true) {
        val s = _state.value
        if (s.refreshing) return
        val room = repo.activeRoom()
        if (room == null) {
            _state.update { it.copy(error = "尚未选择寝室，请先选择并确认寝室") }
            return
        }
        _state.update { it.copy(refreshing = true, error = null, loading = s.surplus == null) }
        viewModelScope.launch {
            when (val r = repo.queryBoundRoom()) {
                is ElecResult.Ok -> {
                    val surplus = r.data
                    if (surplus == null) {
                        _state.update { it.copy(refreshing = false, loading = false, error = "电费数据为空，请稍后重试") }
                        return@launch
                    }
                    val now = System.currentTimeMillis()
                    repo.appendReading(
                        ElecReading(
                            value = surplus.value.ifBlank { surplus.balance ?: "" },
                            balance = surplus.balance,
                            roomName = surplus.roomName.ifBlank { room.roomName },
                            capturedAt = now
                        ),
                        room
                    )
                    _state.update {
                        it.copy(
                            refreshing = false,
                            loading = false,
                            loggedIn = true,
                            surplus = surplus,
                            readings = repo.readings(room),
                            updatedAt = now,
                            error = null
                        )
                    }
                }
                is ElecResult.Err -> {
                    if (r.authExpired) {
                        stopQr()
                        _state.value = ElectricityUiState(
                            loggedIn = false,
                            error = "易校园登录已过期，请重新扫码登录"
                        )
                    } else {
                        _state.update {
                            it.copy(
                                refreshing = false,
                                loading = false,
                                error = r.message
                            )
                        }
                    }
                }
            }
        }
    }

    // ───────────────────────── 扫码登录 ─────────────────────────

    fun startQrLogin() {
        stopQr()
        if (!server.start()) {
            _state.update {
                it.copy(
                    qrActive = false,
                    qrUrl = null,
                    qrExpiresAt = null,
                    qrLoggingIn = false,
                    qrError = "无法在本机启动回调服务（端口 ${ElectricityQrServer.DEFAULT_PORT}），请关闭占用该端口的应用后重试"
                )
            }
            return
        }
        val token = ElectricityQrAuth.newToken()
        val url = ElectricityQrAuth.authorizeUrl(ElectricityQrAuth.callbackUrl(server.boundPort, token))
        val now = System.currentTimeMillis()
        val wait = server.begin(token)
        _state.update {
            it.copy(
                qrActive = true,
                qrUrl = url,
                qrExpiresAt = now + ElectricityQrAuth.FLOW_TTL_SECONDS * 1000L,
                qrNow = now,
                qrError = null,
                qrLoggingIn = false,
                error = null
            )
        }

        qrJob = viewModelScope.launch {
            try {
                val callback = withTimeoutOrNull(ElectricityQrAuth.FLOW_TTL_SECONDS * 1000L) { wait.await() }
                if (callback == null) {
                    server.cancel()
                    _state.update {
                        it.copy(
                            qrActive = false,
                            qrUrl = null,
                            qrExpiresAt = null,
                            qrLoggingIn = false,
                            qrError = ElectricityQrGuide.EXPIRED
                        )
                    }
                    return@launch
                }
                _state.update { it.copy(qrLoggingIn = true, qrError = null) }
                when (val r = repo.loginByCallback(callback)) {
                    is ElecResult.Ok -> onLoginSuccess()
                    is ElecResult.Err -> _state.update {
                        it.copy(
                            qrActive = false,
                            qrUrl = null,
                            qrExpiresAt = null,
                            qrLoggingIn = false,
                            qrError = if (r.network) "网络异常，请检查网络后刷新二维码重试" else r.message
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        qrActive = false,
                        qrUrl = null,
                        qrExpiresAt = null,
                        qrLoggingIn = false,
                        qrError = e.message ?: "扫码授权失败，请刷新二维码重试"
                    )
                }
            }
        }
        tickerJob = viewModelScope.launch {
            while (isActive && _state.value.qrActive) {
                _state.update { it.copy(qrNow = System.currentTimeMillis()) }
                delay(1000)
            }
        }
    }

    fun refreshQrLogin() = startQrLogin()

    fun cancelQrLogin() {
        stopQr()
        _state.update {
            it.copy(qrActive = false, qrUrl = null, qrExpiresAt = null, qrLoggingIn = false)
        }
    }

    private fun stopQr() {
        qrJob?.cancel()
        qrJob = null
        tickerJob?.cancel()
        tickerJob = null
        server.cancel()
    }

    private fun onLoginSuccess() {
        stopQr()
        val room = repo.activeRoom()
        _state.update {
            it.copy(
                loggedIn = true,
                qrActive = false,
                qrUrl = null,
                qrExpiresAt = null,
                qrLoggingIn = false,
                qrError = null,
                error = null,
                room = room,
                surplus = null,
                readings = repo.readings(room),
                updatedAt = null
            )
        }
        if (room != null) refresh(manual = true)
    }

    /** 退出登录（电费单模块退出；清除凭据与本地数据）。 */
    fun logout() {
        stopQr()
        repo.logout()
        _state.value = ElectricityUiState()
    }

    // ───────────────────────── 寝室级联选择 ─────────────────────────

    fun openPicker() {
        _state.update {
            it.copy(
                pickerOpen = true,
                pickerBusy = true,
                pickerError = null,
                areas = emptyList(),
                buildings = emptyList(),
                floors = emptyList(),
                rooms = emptyList(),
                pickedAreaId = null,
                pickedAreaName = "",
                pickedBuildingCode = null,
                pickedBuildingName = "",
                pickedFloorCode = null,
                pickedFloorName = "",
                pickedRoomCode = null,
                pickedRoomName = ""
            )
        }
        viewModelScope.launch {
            when (val r = repo.areas()) {
                is ElecResult.Ok -> _state.update {
                    it.copy(pickerBusy = false, areas = r.data.orEmpty(), pickerError = null)
                }
                is ElecResult.Err -> handlePickerError(r)
            }
        }
    }

    fun closePicker() {
        _state.update { it.copy(pickerOpen = false) }
    }

    fun pickArea(option: ElecOption) {
        _state.update {
            it.copy(
                pickedAreaId = option.code,
                pickedAreaName = option.name,
                pickedBuildingCode = null,
                pickedBuildingName = "",
                pickedFloorCode = null,
                pickedFloorName = "",
                pickedRoomCode = null,
                pickedRoomName = "",
                buildings = emptyList(),
                floors = emptyList(),
                rooms = emptyList(),
                pickerBusy = true,
                pickerError = null
            )
        }
        viewModelScope.launch {
            when (val r = repo.buildings(option.code)) {
                is ElecResult.Ok -> _state.update {
                    it.copy(pickerBusy = false, buildings = r.data.orEmpty(), pickerError = null)
                }
                is ElecResult.Err -> handlePickerError(r)
            }
        }
    }

    fun pickBuilding(option: ElecOption) {
        val areaId = _state.value.pickedAreaId ?: return
        _state.update {
            it.copy(
                pickedBuildingCode = option.code,
                pickedBuildingName = option.name,
                pickedFloorCode = null,
                pickedFloorName = "",
                pickedRoomCode = null,
                pickedRoomName = "",
                floors = emptyList(),
                rooms = emptyList(),
                pickerBusy = true,
                pickerError = null
            )
        }
        viewModelScope.launch {
            when (val r = repo.floors(areaId, option.code)) {
                is ElecResult.Ok -> _state.update {
                    it.copy(pickerBusy = false, floors = r.data.orEmpty(), pickerError = null)
                }
                is ElecResult.Err -> handlePickerError(r)
            }
        }
    }

    fun pickFloor(option: ElecOption) {
        val s = _state.value
        val areaId = s.pickedAreaId ?: return
        val buildingCode = s.pickedBuildingCode ?: return
        _state.update {
            it.copy(
                pickedFloorCode = option.code,
                pickedFloorName = option.name,
                pickedRoomCode = null,
                pickedRoomName = "",
                rooms = emptyList(),
                pickerBusy = true,
                pickerError = null
            )
        }
        viewModelScope.launch {
            when (val r = repo.rooms(areaId, buildingCode, option.code)) {
                is ElecResult.Ok -> _state.update {
                    it.copy(pickerBusy = false, rooms = r.data.orEmpty(), pickerError = null)
                }
                is ElecResult.Err -> handlePickerError(r)
            }
        }
    }

    fun pickRoom(option: ElecOption) {
        _state.update {
            it.copy(pickedRoomCode = option.code, pickedRoomName = option.name, pickerError = null)
        }
    }

    fun confirmPickedRoom() {
        val s = _state.value
        val areaId = s.pickedAreaId ?: return
        val buildingCode = s.pickedBuildingCode ?: return
        val floorCode = s.pickedFloorCode ?: return
        val roomCode = s.pickedRoomCode ?: return
        val room = ElecRoom(
            areaId = areaId,
            areaName = s.pickedAreaName,
            buildingCode = buildingCode,
            buildingName = s.pickedBuildingName,
            floorCode = floorCode,
            floorName = s.pickedFloorName,
            roomCode = roomCode,
            roomName = s.pickedRoomName
        )
        repo.saveRoom(room)
        _state.update {
            it.copy(
                pickerOpen = false,
                room = room,
                surplus = null,
                readings = repo.readings(room),
                updatedAt = null,
                error = null
            )
        }
        refresh(manual = true)
    }

    private fun handlePickerError(r: ElecResult.Err) {
        if (r.authExpired) {
            stopQr()
            _state.value = ElectricityUiState(
                loggedIn = false,
                error = "易校园登录已过期，请重新扫码登录"
            )
        } else {
            _state.update { it.copy(pickerBusy = false, pickerError = r.message) }
        }
    }

    override fun onCleared() {
        stopQr()
        server.close()
        super.onCleared()
    }
}
