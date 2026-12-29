package com.campus.assistant.ui.usage

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Shower
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.campus.assistant.data.qzxy.ActiveOrder
import com.campus.assistant.data.qzxy.DeviceKind
import com.campus.assistant.data.qzxy.QzxyFavorite
import com.campus.assistant.ui.scan.ScanActivity
import com.campus.assistant.ui.components.GlassCard
import com.campus.assistant.ui.components.GlassIconButton
import com.campus.assistant.ui.components.PillButton
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 饮水模块的强调色（绿色，参考项目 B 中饮水机的配色）。 */
private val WaterGreen = Color(0xFF10B981)

@Composable
fun UsageScreen(vm: UsageViewModel) {
    val state by vm.state.collectAsState()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val kind = vm.kind
    val strings = remember(kind) { usageStrings(kind) }

    // 每秒刷新一次“已用时长 / 自动关阀倒计时”
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            vm.tick()
        }
    }

    LaunchedEffect(state.message, state.error) {
        val text = state.error ?: state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(text)
        vm.clearNotice()
    }

    val scanLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            vm.onQrScanned(result.data?.getStringExtra(ScanActivity.EXTRA_RESULT))
        }
    }

    Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            if (!state.loggedIn) {
                UsageLogin(kind, strings, state, onLogin = vm::login)
            } else {
                UsageContent(
                    kind = kind,
                    strings = strings,
                    state = state,
                    onScan = { scanLauncher.launch(Intent(context, ScanActivity::class.java)) },
                    onRefreshBalance = vm::refreshBalance,
                    onFavoriteTap = vm::onFavoriteTap,
                    onRemoveFavorite = vm::removeFavorite,
                    onCloseOrder = vm::confirmClose,
                    onRefreshActive = vm::refreshActive
                )
            }
        }
    }

    val pending = state.pending
    if (pending != null) {
        PendingOpenDialog(
            pending = pending,
            strings = strings,
            busy = state.opInProgress,
            onFavoriteChange = vm::setPendingFavorite,
            onConfirm = vm::confirmOpen,
            onDismiss = vm::dismissPending
        )
    }
}

@Composable
private fun usageIcon(kind: DeviceKind): ImageVector = when (kind) {
    DeviceKind.SHOWER -> Icons.Outlined.Shower
    DeviceKind.WATER -> Icons.Outlined.WaterDrop
}

@Composable
private fun usageAccent(kind: DeviceKind): Color = when (kind) {
    DeviceKind.SHOWER -> MaterialTheme.colorScheme.primary
    DeviceKind.WATER -> WaterGreen
}

@Composable
private fun usageButtonColors(kind: DeviceKind) = when (kind) {
    DeviceKind.SHOWER -> ButtonDefaults.buttonColors()
    DeviceKind.WATER -> ButtonDefaults.buttonColors(containerColor = WaterGreen, contentColor = Color.White)
}

@Composable
private fun UsageLogin(
    kind: DeviceKind,
    strings: UsageStrings,
    state: UsageUiState,
    onLogin: (String, String) -> Unit
) {
    var phone by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Spacer(Modifier.height(16.dp))
        Icon(
            usageIcon(kind),
            contentDescription = null,
            tint = usageAccent(kind),
            modifier = Modifier.size(48.dp)
        )
        Text(strings.loginTitle, style = MaterialTheme.typography.headlineMedium)
        Text(
            strings.loginDescription,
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
                Text(state.loginError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(4.dp))
        PillButton(
            text = if (state.loggingIn) "登录中…" else "登录趣智校园",
            onClick = { onLogin(phone, password) },
            enabled = !state.loggingIn,
            loading = state.loggingIn,
            color = usageAccent(kind),
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            "凭据仅加密保存在本机（Android Keystore），不会上传到第三方；退出登录会清除本机保存的该账号全部数据。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
internal fun UsageContent(
    kind: DeviceKind,
    strings: UsageStrings,
    state: UsageUiState,
    onScan: () -> Unit,
    onRefreshBalance: () -> Unit,
    onFavoriteTap: (QzxyFavorite) -> Unit,
    onRemoveFavorite: (String) -> Unit,
    onCloseOrder: (String) -> Unit,
    onRefreshActive: () -> Unit,
    onBleScan: (() -> Unit)? = null,
    showHeader: Boolean = true
) {
    val accent = usageAccent(kind)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (showHeader) item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(strings.headTitle, style = MaterialTheme.typography.headlineMedium)
                    Text(
                        "趣智校园 · ${state.maskedPhone} 已登录",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                GlassIconButton(
                    icon = Icons.Outlined.Refresh,
                    contentDescription = "刷新余额",
                    onClick = onRefreshBalance
                )
            }
        }

        item { BalanceCard(kind, state, onRefreshBalance) }

        // 常用设备放在扫码按钮上方：一点即开，设备名完整显示（不截断）
        if (state.favorites.isNotEmpty()) {
            item {
                Text("常用设备", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            items(state.favorites.size) { index ->
                val fav = state.favorites[index]
                FavoriteCard(
                    fav = fav,
                    icon = usageIcon(kind),
                    accent = accent,
                    active = state.activeOrders.any { it.snCode == fav.snCode },
                    busy = state.opInProgress,
                    onTap = { onFavoriteTap(fav) },
                    onRemove = { onRemoveFavorite(fav.snCode) }
                )
            }
        }

        item {
            PillButton(
                text = strings.scanLabel,
                onClick = onScan,
                enabled = !state.opInProgress,
                color = accent,
                icon = Icons.Outlined.QrCodeScanner,
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (onBleScan != null) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .clickable(enabled = !state.opInProgress) { onBleScan() }
                        .padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Outlined.Bluetooth,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("蓝牙搜索附近设备", color = accent, style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        if (state.activeOrders.isNotEmpty()) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "进行中",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = onRefreshActive, enabled = !state.opInProgress) {
                        Text("刷新状态")
                    }
                }
            }
            items(state.activeOrders.size) { index ->
                val order = state.activeOrders[index]
                ActiveOrderCard(
                    order = order,
                    strings = strings,
                    icon = usageIcon(kind),
                    accent = accent,
                    now = state.now,
                    busy = state.opInProgress,
                    onClose = { onCloseOrder(order.snCode) }
                )
            }
        }

        state.lastResult?.let { result ->
            item { UsageResultCard(result, strings) }
        }

        item {
            Text(
                strings.footer,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun BalanceCard(kind: DeviceKind, state: UsageUiState, onRefresh: () -> Unit) {
    val container = when (kind) {
        DeviceKind.SHOWER -> MaterialTheme.colorScheme.primaryContainer
        DeviceKind.WATER -> MaterialTheme.colorScheme.secondaryContainer
    }
    val onContainer = when (kind) {
        DeviceKind.SHOWER -> MaterialTheme.colorScheme.onPrimaryContainer
        DeviceKind.WATER -> MaterialTheme.colorScheme.onSecondaryContainer
    }
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = container),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
            Text("账户余额", style = MaterialTheme.typography.labelLarge, color = onContainer)
            val wallet = state.balance
            val total = wallet?.totalBalance
            when {
                total != null -> {
                    Text(
                        "¥" + formatMoney(total),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = onContainer
                    )
                }
                state.balanceLoading -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    Text("正在获取余额…", style = MaterialTheme.typography.bodySmall, color = onContainer)
                }
                else -> {
                    Text(
                        "¥—",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = onContainer
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "暂未获取到余额，请点击刷新重试",
                        style = MaterialTheme.typography.bodySmall,
                        color = onContainer.copy(alpha = 0.9f)
                    )
                }
            }
            val updatedAt = state.balanceAt?.let {
                SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(it))
            }
            Text(
                when {
                    state.balanceLoading && total != null -> "正在刷新…"
                    updatedAt != null -> "更新于 $updatedAt"
                    else -> "尚未成功获取余额"
                },
                style = MaterialTheme.typography.bodySmall,
                color = onContainer.copy(alpha = 0.9f)
            )
            if (state.balanceError != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        (if (total != null) "刷新失败（显示上次数据）：" else "获取失败：") +
                            state.balanceError,
                        style = MaterialTheme.typography.bodySmall,
                        color = onContainer,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onRefresh) {
                        Text("重试", color = onContainer)
                    }
                }
            }
            Text(
                "请到趣智官方 App 充值",
                style = MaterialTheme.typography.bodySmall,
                color = onContainer.copy(alpha = 0.85f)
            )
        }
    }
}

@Composable
private fun FavoriteCard(
    fav: QzxyFavorite,
    icon: ImageVector,
    accent: Color,
    active: Boolean,
    busy: Boolean,
    onTap: () -> Unit,
    onRemove: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(enabled = !busy, onClick = onTap),
        shape = RoundedCornerShape(18.dp)
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    fav.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    if (active) "使用中" else "点击开启 · 序列号 ${fav.snCode}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (active) accent else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(8.dp))
            IconButton(onClick = onRemove, enabled = !busy, modifier = Modifier.size(36.dp)) {
                Icon(
                    Icons.Outlined.DeleteOutline,
                    contentDescription = "移除常用设备",
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ActiveOrderCard(
    order: ActiveOrder,
    strings: UsageStrings,
    icon: ImageVector,
    accent: Color,
    now: Long,
    busy: Boolean,
    onClose: () -> Unit
) {
    val primary = MaterialTheme.colorScheme.primary
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(order.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "设备序列号 ${order.snCode}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            val elapsed = elapsedSeconds(order.startedAt, now)
            Text(
                "${strings.elapsedLabel} ${formatDuration(elapsed)}",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            if (order.withholdMoney > 0) {
                Text(
                    "预扣金额 ¥${formatMoney(order.withholdMoney)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            val remain = order.autoDisconRemainSec - elapsed
            if (order.autoDisconRemainSec > 0 && remain > 0) {
                Text(
                    "约 ${formatDuration(remain)} 后自动关阀",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(10.dp))
            PillButton(
                text = if (busy) "处理中…" else strings.endButtonLabel,
                onClick = onClose,
                enabled = !busy,
                loading = busy,
                color = if (accent == primary) primary else accent,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun UsageResultCard(result: UsageResult, strings: UsageStrings) {
    Card(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(strings.resultTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(
                if (result.amount != null) "消费 ¥${formatMoney(result.amount)}" else "消费金额：账单生成中（稍后可在趣智校园 App 查看）",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "${result.deviceName ?: "设备"} · 序列号 ${result.snCode}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "用时 ${formatDuration(result.elapsedSecs)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun PendingOpenDialog(
    pending: PendingOpen,
    strings: UsageStrings,
    busy: Boolean,
    onFavoriteChange: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(strings.confirmTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("设备名称：${pending.name ?: "未命名设备"}", style = MaterialTheme.typography.bodyMedium)
                Text("设备序列号：${pending.snCode}", style = MaterialTheme.typography.bodyMedium)
                pending.deviceType?.let {
                    Text("设备类型：$it", style = MaterialTheme.typography.bodyMedium)
                }
                if (pending.withholdMoney > 0) {
                    Text("预扣金额：¥${formatMoney(pending.withholdMoney)}", style = MaterialTheme.typography.bodyMedium)
                }
                when {
                    pending.infoLoading -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "正在查询设备信息…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    pending.online == true -> Text(
                        "设备状态：在线",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    pending.online == false -> Text(
                        "设备状态：离线，开启可能失败",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (pending.infoError != null) {
                    Text(
                        pending.infoError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "请核对以上信息与现场设备二维码挂牌一致后再开启。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = pending.favorite,
                        onCheckedChange = onFavoriteChange,
                        enabled = !busy
                    )
                    Text("设为常用设备", style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            Button(onClick = onConfirm, enabled = !busy) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Text("确认开启")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) {
                Text("取消")
            }
        }
    )
}

private fun formatMoney(value: Double): String = String.format(Locale.US, "%.2f", value)

private fun formatDuration(seconds: Long): String {
    val s = seconds.coerceAtLeast(0)
    return String.format(Locale.US, "%02d:%02d", s / 60, s % 60)
}

private fun elapsedSeconds(startedAt: Long, now: Long): Long {
    if (startedAt <= 0 || now <= startedAt) return 0
    return (now - startedAt) / 1000
}
