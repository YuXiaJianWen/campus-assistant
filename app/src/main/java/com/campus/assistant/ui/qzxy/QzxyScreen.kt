package com.campus.assistant.ui.qzxy

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Shower
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.campus.assistant.data.qzxy.DeviceKind
import com.campus.assistant.data.qzxy.BleDeviceClassifier
import com.campus.assistant.ui.components.GlassCard
import com.campus.assistant.ui.components.GlassIconButton
import com.campus.assistant.ui.components.PageHeader
import com.campus.assistant.ui.components.PillButton
import com.campus.assistant.ui.scan.ScanActivity
import com.campus.assistant.ui.shower.ShowerViewModel
import com.campus.assistant.ui.usage.PendingOpenDialog
import com.campus.assistant.ui.usage.UsageContent
import com.campus.assistant.ui.usage.UsageStrings
import com.campus.assistant.ui.usage.UsageUiState
import com.campus.assistant.ui.usage.usageStrings
import com.campus.assistant.ui.water.WaterViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val WaterGreen = Color(0xFF10B981)

/**
 * 趣智校园合并页：洗澡与饮水共用同一个趣智校园账号，只登录一次即可在两者间切换。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QzxyScreen(showerVm: ShowerViewModel, waterVm: WaterViewModel) {
    val showerState by showerVm.state.collectAsState()
    val waterState by waterVm.state.collectAsState()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var kind by rememberSaveable { mutableStateOf(DeviceKind.SHOWER) }

    val loggedIn = showerState.loggedIn || waterState.loggedIn
    val activeState = if (showerState.loggedIn) showerState else waterState
    val activeVm = when (kind) {
        DeviceKind.SHOWER -> showerVm
        DeviceKind.WATER -> waterVm
    }
    val activeUi = when (kind) {
        DeviceKind.SHOWER -> showerState
        DeviceKind.WATER -> waterState
    }
    val strings: UsageStrings = remember(kind) { usageStrings(kind) }

    // 两个模块都已登录时切换无需重新登录：保持两边会话状态一致
    LaunchedEffect(showerState.loggedIn, showerState.phone, waterState.loggedIn, waterState.phone) {
        if (showerState.loggedIn && (!waterState.loggedIn || waterState.phone != showerState.phone)) {
            waterVm.syncSession()
        }
        if (waterState.loggedIn && (!showerState.loggedIn || showerState.phone != waterState.phone)) {
            showerVm.syncSession()
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            showerVm.tick()
            waterVm.tick()
        }
    }

    LaunchedEffect(showerState.message, showerState.error) {
        val text = showerState.error ?: showerState.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(text)
        showerVm.clearNotice()
    }
    LaunchedEffect(waterState.message, waterState.error) {
        val text = waterState.error ?: waterState.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(text)
        waterVm.clearNotice()
    }

    val currentVm by rememberUpdatedState(activeVm)
    val scanLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            currentVm.onQrScanned(result.data?.getStringExtra(ScanActivity.EXTRA_RESULT))
        }
    }

    // 蓝牙搜索附近设备：权限 → 蓝牙开关 → 8 秒扫描 → 列表选择（MAC 交给服务端换序列号）
    val bleScanner = remember(context) { NearbyBleScanner(context) }
    var bleOpen by remember { mutableStateOf(false) }
    var bleScanning by remember { mutableStateOf(false) }
    var bleScanTick by remember { mutableStateOf(0) }
    var bleDevices by remember { mutableStateOf(listOf<NearbyBleDevice>()) }
    var bleMessage by remember { mutableStateOf<String?>(null) }
    // MAC → 服务端返回的真实设备名称（如“热水表-11号学生公寓…-103房”）
    var bleInfoNames by remember { mutableStateOf(mapOf<String, String>()) }
    // 正在向服务端识别类型的设备数 / 被过滤掉的其他类型设备数 / 查询失败的设备数
    var blePending by remember { mutableStateOf(0) }
    var bleOtherCount by remember { mutableStateOf(0) }
    var bleUnknownCount by remember { mutableStateOf(0) }
    val bleLookupRequested = remember { mutableSetOf<String>() }
    val bleScope = rememberCoroutineScope()

    fun beginBleScan() {
        bleDevices = emptyList()
        bleMessage = null
        bleInfoNames = emptyMap()
        blePending = 0
        bleOtherCount = 0
        bleUnknownCount = 0
        bleLookupRequested.clear()
        val requestedKind = currentVm.kind
        val started = bleScanner.start(
            onFound = found@{ device ->
                // 已经通过类型校验并显示的设备只更新信号强度，不重复查询
                if (bleDevices.any { it.mac == device.mac }) {
                    bleDevices = bleDevices
                        .map { if (it.mac == device.mac) it.copy(rssi = device.rssi) else it }
                        .sortedByDescending { it.rssi }
                    return@found
                }
                // 广播名只有 KLCXKJ-Water：先用 MAC 查服务端设备信息（拿真实名称和 bigTypeId），
                // 再按洗澡 / 饮水机分类过滤，另一类设备不显示，避免热水器和饮水机混在一起
                if (bleLookupRequested.add(device.mac)) {
                    blePending += 1
                    bleScope.launch {
                        try {
                            val info = runCatching { currentVm.lookupDeviceInfo(device.mac) }.getOrNull()
                            val deviceKind = BleDeviceClassifier.kindOf(info)
                            when {
                                deviceKind == null -> {
                                    if (info == null) bleUnknownCount += 1 else bleOtherCount += 1
                                }
                                deviceKind != requestedKind -> bleOtherCount += 1
                                else -> {
                                    val realName = info?.deviceName?.takeIf { it.isNotBlank() }
                                    if (realName != null) {
                                        bleInfoNames = bleInfoNames + (device.mac to realName)
                                    }
                                    // 期间可能已被重新扫描/切换，按 MAC 去重后加入
                                    bleDevices = (bleDevices.filterNot { it.mac == device.mac } + device)
                                        .sortedByDescending { it.rssi }
                                }
                            }
                        } finally {
                            blePending = (blePending - 1).coerceAtLeast(0)
                        }
                    }
                }
            },
            onError = { text ->
                bleMessage = text
                bleScanning = false
            }
        )
        bleScanning = started
        if (started) bleScanTick += 1
    }

    val blePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.isNotEmpty() && grants.values.all { it }) {
            bleOpen = true
            beginBleScan()
        } else {
            bleOpen = true
            bleMessage = BleScanRules.deniedMessage()
        }
    }

    val onRequestBle: () -> Unit = {
        bleOpen = true
        bleMessage = null
        bleDevices = emptyList()
        bleScanning = false
        blePending = 0
        bleOtherCount = 0
        bleUnknownCount = 0
        bleLookupRequested.clear()
        when {
            !bleScanner.isSupported -> bleMessage = "此手机不支持蓝牙搜索"
            !bleScanner.isBluetoothEnabled -> bleMessage = "请先开启手机蓝牙后再搜索"
            !BleScanRules.hasPermissions(context) -> blePermissionLauncher.launch(BleScanRules.requiredPermissions)
            else -> beginBleScan()
        }
    }

    // 扫描 8 秒后停止；服务端识别可能还在进行，识别结束后由下面的 effect 决定提示文案
    LaunchedEffect(bleScanTick, bleOpen) {
        if (bleOpen && bleScanTick > 0) {
            delay(8000)
            if (bleScanning) {
                bleScanner.stop()
                bleScanning = false
            }
        }
    }

    // 扫描结束且所有设备的类型识别都已完成：如果列表仍为空，才提示“未发现”
    LaunchedEffect(bleOpen, bleScanning, blePending, bleDevices.size, bleOtherCount, bleUnknownCount) {
        if (bleOpen && bleScanTick > 0 && !bleScanning && blePending == 0 && bleDevices.isEmpty() && bleMessage == null) {
            val label = if (currentVm.kind == DeviceKind.SHOWER) "热水器/热水表" else "饮水机"
            val extra = buildString {
                if (bleOtherCount > 0) append("（已过滤 ${bleOtherCount} 台其他类型设备）")
                if (bleUnknownCount > 0) append("（另有 ${bleUnknownCount} 台设备未能识别类型，已忽略）")
            }
            bleMessage = "扫描结束，未发现附近的$label 设备$extra，可点击“重新扫描”"
        }
    }

    DisposableEffect(Unit) {
        onDispose { bleScanner.stop() }
    }

    // contentWindowInsets 置零：避免 Scaffold 默认的系统栏内边距与页面内 statusBarsPadding 叠加，
    // 导致“趣智校园”页标题比其它页面明显偏低。
    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { padding ->
        Box(
            Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            if (!loggedIn) {
                QzxyLogin(state = showerState, onLogin = showerVm::login)
            } else {
                Column(
                    Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                ) {
                    PageHeader(
                        title = "趣智校园",
                        subtitle = "洗澡 · 饮水 · ${activeState.maskedPhone} 已登录"
                    ) {
                        GlassIconButton(
                            icon = Icons.Outlined.Refresh,
                            contentDescription = "刷新余额",
                            onClick = {
                                showerVm.refreshBalance()
                                waterVm.refreshBalance()
                            }
                        )
                    }

                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .clip(CircleShape)
                            .background(
                                MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
                                CircleShape
                            )
                            .padding(4.dp)
                    ) {
                        listOf(DeviceKind.SHOWER to "洗澡", DeviceKind.WATER to "饮水").forEach { (k, label) ->
                            val selected = kind == k
                            val target = if (k == DeviceKind.SHOWER) MaterialTheme.colorScheme.primary else WaterGreen
                            val bg by animateColorAsState(if (selected) target else Color.Transparent, label = "segment")
                            val tint by animateColorAsState(
                                if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                label = "segmentTint"
                            )
                            Row(
                                Modifier
                                    .weight(1f)
                                    .clip(CircleShape)
                                    .background(bg, CircleShape)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) { kind = k }
                                    .padding(vertical = 10.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    if (k == DeviceKind.SHOWER) Icons.Outlined.Shower else Icons.Outlined.WaterDrop,
                                    contentDescription = null,
                                    tint = tint,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    label,
                                    color = tint,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                )
                            }
                        }
                    }

                    AnimatedContent(
                        targetState = kind,
                        transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(160)) },
                        label = "qzxyKind",
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) { shownKind ->
                        val vm = when (shownKind) {
                            DeviceKind.SHOWER -> showerVm
                            DeviceKind.WATER -> waterVm
                        }
                        val ui = when (shownKind) {
                            DeviceKind.SHOWER -> showerState
                            DeviceKind.WATER -> waterState
                        }
                        UsageContent(
                            kind = shownKind,
                            strings = remember(shownKind) { usageStrings(shownKind) },
                            state = ui,
                            onScan = { scanLauncher.launch(Intent(context, ScanActivity::class.java)) },
                            onRefreshBalance = vm::refreshBalance,
                            onFavoriteTap = vm::onFavoriteTap,
                            onRemoveFavorite = vm::removeFavorite,
                            onCloseOrder = vm::confirmClose,
                            onRefreshActive = vm::refreshActive,
                            onBleScan = onRequestBle,
                            showHeader = false
                        )
                    }
                }
            }
        }
    }

    if (bleOpen) {
        ModalBottomSheet(
            onDismissRequest = {
                bleScanner.stop()
                bleScanning = false
                bleOpen = false
            },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp)
            ) {
                val bleKindLabel = if (currentVm.kind == DeviceKind.SHOWER) "热水器/热水表" else "饮水机"
                Text(
                    "蓝牙搜索附近$bleKindLabel",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    if (bleScanning) "正在搜索附近的$bleKindLabel（名称含 KLCXKJ-Water）…"
                    else "只显示识别为$bleKindLabel 的设备；饮水机与热水器会分开显示，设备名称会向服务器查询。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                bleMessage?.let { msg ->
                    Spacer(Modifier.height(10.dp))
                    Text(msg, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(12.dp))
                if (bleDevices.isEmpty()) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(120.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            when {
                                blePending > 0 -> "正在识别设备类型…"
                                bleScanning -> "搜索中…"
                                else -> "暂未发现$bleKindLabel"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        bleDevices.forEach { dev ->
                            val useDevice = {
                                bleScanner.stop()
                                bleScanning = false
                                bleOpen = false
                                currentVm.onQrScanned(dev.mac)
                            }
                            val displayName = bleInfoNames[dev.mac] ?: dev.name
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { useDevice() }
                                    .padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Outlined.Bluetooth,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        displayName,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "MAC:${dev.mac.lowercase()}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        "${dev.rssi} dBm",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    FilledTonalButton(
                                        onClick = { useDevice() },
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                                        modifier = Modifier.height(32.dp)
                                    ) {
                                        Text("使用", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { if (!bleScanning) beginBleScan() },
                        enabled = !bleScanning,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (bleScanning) "搜索中…" else "重新扫描")
                    }
                    Button(
                        onClick = {
                            bleScanner.stop()
                            bleScanning = false
                            bleOpen = false
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("关闭")
                    }
                }
            }
        }
    }

    showerState.pending?.let { pending ->
        PendingOpenDialog(
            pending = pending,
            strings = usageStrings(DeviceKind.SHOWER),
            busy = showerState.opInProgress,
            onFavoriteChange = showerVm::setPendingFavorite,
            onConfirm = showerVm::confirmOpen,
            onDismiss = showerVm::dismissPending
        )
    }
    waterState.pending?.let { pending ->
        PendingOpenDialog(
            pending = pending,
            strings = usageStrings(DeviceKind.WATER),
            busy = waterState.opInProgress,
            onFavoriteChange = waterVm::setPendingFavorite,
            onConfirm = waterVm::confirmOpen,
            onDismiss = waterVm::dismissPending
        )
    }
}

@Composable
private fun QzxyLogin(state: UsageUiState, onLogin: (String, String) -> Unit) {
    var phone by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Outlined.Shower,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(44.dp)
            )
            Spacer(Modifier.width(6.dp))
            Icon(
                Icons.Outlined.WaterDrop,
                contentDescription = null,
                tint = WaterGreen,
                modifier = Modifier.size(44.dp)
            )
        }
        Text("趣智校园", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            "登录一次即可同时使用洗澡与饮水：扫码或选择常用设备，一键开启/结束用水。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(4.dp))
        GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
            OutlinedTextField(
                value = phone,
                onValueChange = { v -> phone = v.filter { it.isDigit() }.take(11) },
                label = { Text("手机号") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = password,
                onValueChange = { v -> password = v.take(64) },
                label = { Text("趣智校园密码") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth()
            )
            if (state.loginError != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    state.loginError,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        PillButton(
            text = if (state.loggingIn) "登录中…" else "登录趣智校园",
            onClick = { onLogin(phone, password) },
            enabled = !state.loggingIn,
            loading = state.loggingIn,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            "凭据仅加密保存在本机（Android Keystore），不会上传到第三方；退出登录会清除本机保存的该账号全部数据。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
