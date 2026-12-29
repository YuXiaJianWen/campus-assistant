package com.campus.assistant.ui.electricity

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.campus.assistant.data.electricity.ElecNumbers
import com.campus.assistant.data.electricity.ElecOption
import com.campus.assistant.ui.components.GlassCard
import com.campus.assistant.ui.components.GlassIconButton
import com.campus.assistant.ui.components.PageHeader
import com.campus.assistant.ui.components.PillButton
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ElectricityScreen(vm: ElectricityViewModel, modifier: Modifier = Modifier) {
    val state by vm.state.collectAsState()
    LaunchedEffect(Unit) { vm.onOpened() }

    // 从易校园切回本应用时给出“正在确认授权结果”的提示。
    val lifecycleOwner = LocalLifecycleOwner.current
    var wentBackground by remember { mutableStateOf(false) }
    var returnedFromScan by remember { mutableStateOf(false) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> wentBackground = true
                Lifecycle.Event.ON_RESUME -> if (wentBackground) {
                    wentBackground = false
                    returnedFromScan = true
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(state.qrActive) {
        if (!state.qrActive) returnedFromScan = false
    }

    Column(
        modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
    ) {
        PageHeader(
            title = "寝室电费",
            subtitle = "易校园 · 查询寝室电费余额"
        ) {
            if (state.loggedIn && state.room != null) {
                GlassIconButton(
                    icon = Icons.Outlined.Refresh,
                    contentDescription = "刷新电费",
                    onClick = { vm.refresh(true) },
                    enabled = !state.refreshing
                )
            }
        }
        Column(Modifier.padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(4.dp))

        if (!state.loggedIn) {
            ElecLoginContent(
                state = state,
                justReturned = returnedFromScan && state.qrActive,
                onStartQr = vm::startQrLogin
            )
        } else {
            ElecContent(
                state = state,
                onPickRoom = vm::openPicker,
                onRefresh = { vm.refresh(true) },
                onChangeWarning = vm::setWarningBalance
            )
        }
        Spacer(Modifier.height(24.dp))
        }
    }

    if (state.pickerOpen) {
        RoomPickerDialog(
            state = state,
            onDismiss = vm::closePicker,
            onPickArea = vm::pickArea,
            onPickBuilding = vm::pickBuilding,
            onPickFloor = vm::pickFloor,
            onPickRoom = vm::pickRoom,
            onConfirm = vm::confirmPickedRoom
        )
    }
}

@Composable
private fun ElecLoginContent(
    state: ElectricityUiState,
    justReturned: Boolean,
    onStartQr: () -> Unit
) {
    GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                ElectricityQrGuide.TITLE,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(6.dp))
            Text(
                ElectricityQrGuide.INTRO,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (state.error != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    state.error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center
                )
            }
            Spacer(Modifier.height(12.dp))

            when {
                state.qrLoggingIn -> {
                    CircularProgressIndicator(Modifier.size(36.dp), strokeWidth = 3.dp)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        ElectricityQrGuide.VERIFYING,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
                state.qrActive && state.qrUrl != null -> {
                    val bitmap = remember(state.qrUrl) { qrBitmap(state.qrUrl) }
                    if (bitmap != null) {
                        Surface(shape = RoundedCornerShape(10.dp), color = Color.White) {
                            Image(
                                bitmap = bitmap,
                                contentDescription = "易校园授权二维码",
                                modifier = Modifier
                                    .padding(8.dp)
                                    .size(220.dp)
                            )
                        }
                    } else {
                        Text(
                            "二维码生成失败，请点击下方按钮重试",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    val left = state.qrSecondsLeft
                    val mm = left / 60
                    val ss = left % 60
                    Text(
                        if (justReturned) ElectricityQrGuide.RETURNED
                        else ElectricityQrGuide.waitingText(mm, ss),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(10.dp))

                    // 易校园扫码后可能白屏或没有任何提示——把这一点写在最显眼的位置。
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                            Text(
                                ElectricityQrGuide.BLANK_NOTICE_TITLE,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                ElectricityQrGuide.BLANK_NOTICE_BODY,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                lineHeight = 18.sp
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))

                    Column(
                        Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            ElectricityQrGuide.STEP_1,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 18.sp
                        )
                        Text(
                            ElectricityQrGuide.STEP_2,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 18.sp
                        )
                        Text(
                            ElectricityQrGuide.STEP_3,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 18.sp
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    PillButton(text = "刷新二维码", onClick = onStartQr, color = MaterialTheme.colorScheme.primary, height = 44.dp)
                }
                else -> {
                    if (state.qrError != null) {
                        Text(
                            state.qrError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    PillButton(text = "生成授权二维码", onClick = onStartQr, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        ElectricityQrGuide.IDLE_HINT,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
private fun ElecContent(
    state: ElectricityUiState,
    onPickRoom: () -> Unit,
    onRefresh: () -> Unit,
    onChangeWarning: (Double) -> Unit
) {
    val room = state.room
    if (room == null) {
        GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text("已登录易校园，尚未绑定寝室", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text(
                    "请选择要查询电费的寝室（校区 → 楼栋 → 楼层 → 房间），绑定后每次进入本页会自动刷新电费。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                PillButton(text = "选择寝室", onClick = onPickRoom, color = MaterialTheme.colorScheme.primary)
                if (state.error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(state.error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        }
        return
    }

    // ── 余额卡：低于预警线时变为警示色，写明“余额不足”并给出充值指引 ──
    val balance = state.surplus?.balance
    val balanceNumber = balance?.toDoubleOrNull()
    val lowBalance = balanceNumber != null && balanceNumber < state.warningBalance
    val contentColor = if (lowBalance) MaterialTheme.colorScheme.onErrorContainer
    else MaterialTheme.colorScheme.onSurface
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(0.dp),
        containerColor = if (lowBalance) MaterialTheme.colorScheme.errorContainer else null
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "当前余额",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (lowBalance) contentColor else MaterialTheme.colorScheme.primary
                        )
                        if (lowBalance) {
                            Spacer(Modifier.width(8.dp))
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            ) {
                                Text(
                                    "余额不足",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        room.displayName,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (lowBalance) contentColor.copy(alpha = 0.8f)
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = onPickRoom) { Text("更换寝室") }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "¥${balance ?: "—"}",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                color = if (lowBalance) MaterialTheme.colorScheme.error else contentColor
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "最近更新：" + (state.updatedAt?.let { formatFullTime(it) } ?: "尚未成功获取"),
                style = MaterialTheme.typography.bodySmall,
                color = if (lowBalance) contentColor.copy(alpha = 0.85f)
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (lowBalance) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "余额低于预警线 ¥${java.text.DecimalFormat("#.##").format(state.warningBalance)}，请及时到“易校园”官方 App 充值电费。",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor
                )
            }
            if (state.loading || state.refreshing) {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (state.surplus == null) "正在获取电费…" else "正在刷新电费…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (state.error != null) {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        state.error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onRefresh, enabled = !state.refreshing) { Text("重试") }
                }
            }
        }
    }

    Spacer(Modifier.height(12.dp))

    // ── 余额趋势卡（年/月/日视图，增量新增） ──
    ElectricityTrendCard(
        readings = state.readings,
        warning = state.warningBalance,
        onChangeWarning = onChangeWarning,
        modifier = Modifier.fillMaxWidth()
    )

    Spacer(Modifier.height(12.dp))

    // ── 说明卡 ──
    GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text("说明", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(
                "· 打开 App 或刷新成功时会记录一次余额，用于绘制趋势曲线。\n" +
                    "· 余额低于预警线时，余额卡片会变为警示色，可在趋势卡片里自行修改预警线。\n" +
                    "· 登录凭据和电费历史只保存在本机，退出登录后会全部清除。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun RoomPickerDialog(
    state: ElectricityUiState,
    onDismiss: () -> Unit,
    onPickArea: (ElecOption) -> Unit,
    onPickBuilding: (ElecOption) -> Unit,
    onPickFloor: (ElecOption) -> Unit,
    onPickRoom: (ElecOption) -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择寝室") },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    "按 校区 → 楼栋 → 楼层 → 房间 依次选择",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (state.pickedAreaId != null) {
                    Spacer(Modifier.height(4.dp))
                    Text("校区：${state.pickedAreaName}", style = MaterialTheme.typography.bodySmall)
                }
                if (state.pickedBuildingCode != null) {
                    Text("楼栋：${state.pickedBuildingName}", style = MaterialTheme.typography.bodySmall)
                }
                if (state.pickedFloorCode != null) {
                    Text("楼层：${state.pickedFloorName}", style = MaterialTheme.typography.bodySmall)
                }
                if (state.pickedRoomCode != null) {
                    Text(
                        "房间：${state.pickedRoomName}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(Modifier.height(8.dp))

                if (state.pickerBusy) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("正在加载…", style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(6.dp))
                }
                if (state.pickerError != null) {
                    Text(
                        state.pickerError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    Spacer(Modifier.height(6.dp))
                }
                when {
                    state.pickedAreaId == null -> OptionList(state.areas, null, 240.dp, onPickArea)
                    state.pickedBuildingCode == null -> OptionList(state.buildings, null, 240.dp, onPickBuilding)
                    state.pickedFloorCode == null -> OptionList(state.floors, null, 240.dp, onPickFloor)
                    else -> OptionList(state.rooms, state.pickedRoomCode, 240.dp, onPickRoom)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = state.pickedRoomCode != null) { Text("确认绑定") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun OptionList(
    options: List<ElecOption>,
    selectedCode: String?,
    maxHeight: Dp,
    onPick: (ElecOption) -> Unit
) {
    if (options.isEmpty()) {
        Text(
            "暂无可选项",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }
    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        itemsIndexed(options) { _, option ->
            val selected = option.code == selectedCode
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
                    )
                    .clickable { onPick(option) }
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    option.name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    option.code,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun formatFullTime(ts: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(ts))

private fun qrBitmap(content: String, sizePx: Int = 560): ImageBitmap? = runCatching {
    val hints = mapOf(
        EncodeHintType.MARGIN to 1,
        EncodeHintType.CHARACTER_SET to "UTF-8",
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M
    )
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
    val pixels = IntArray(sizePx * sizePx)
    for (y in 0 until sizePx) {
        val offset = y * sizePx
        for (x in 0 until sizePx) {
            pixels[offset + x] = if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        }
    }
    Bitmap.createBitmap(pixels, sizePx, sizePx, Bitmap.Config.ARGB_8888).asImageBitmap()
}.getOrNull()
