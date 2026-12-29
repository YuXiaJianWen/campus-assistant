package com.campus.assistant.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Shower
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.campus.assistant.BuildConfig
import com.campus.assistant.core.util.Hashing
import com.campus.assistant.data.announce.AnnouncementRules
import com.campus.assistant.ui.announce.AnnouncementListDialog
import com.campus.assistant.ui.announce.AnnouncementPopupDialog
import com.campus.assistant.ui.announce.AnnouncementUiState
import com.campus.assistant.ui.announce.AnnouncementViewModel
import com.campus.assistant.ui.components.CampusBackdrop
import com.campus.assistant.ui.components.GlassBottomBar
import com.campus.assistant.ui.components.GlassCard
import com.campus.assistant.ui.components.GlassNavItem
import com.campus.assistant.ui.components.PageHeader
import com.campus.assistant.ui.components.PillButton
import com.campus.assistant.ui.components.SectionLabel
import com.campus.assistant.ui.electricity.ElectricityScreen
import com.campus.assistant.ui.electricity.ElectricityUiState
import com.campus.assistant.ui.electricity.ElectricityViewModel
import com.campus.assistant.ui.pickup.PickupDestination
import com.campus.assistant.ui.pickup.PickupLauncher
import com.campus.assistant.ui.pickup.PickupOpenResult
import com.campus.assistant.ui.qzxy.QzxyScreen
import com.campus.assistant.ui.schedule.ScheduleScreen
import com.campus.assistant.ui.schedule.ScheduleUiState
import com.campus.assistant.ui.schedule.ScheduleViewModel
import com.campus.assistant.ui.shower.ShowerViewModel
import com.campus.assistant.ui.usage.UsageUiState
import com.campus.assistant.ui.update.UpdateDialog
import com.campus.assistant.ui.update.UpdateViewModel
import com.campus.assistant.ui.water.WaterViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val navItems = listOf(
    GlassNavItem("课表", Icons.Outlined.CalendarMonth),
    GlassNavItem("趣智校园", Icons.Outlined.Shower),
    GlassNavItem("电费", Icons.Outlined.Bolt),
    GlassNavItem("我的", Icons.Outlined.Person)
)

@Composable
fun AppRoot(onOpenLegal: () -> Unit = {}) {
    val scheduleVm: ScheduleViewModel = viewModel()
    val scheduleState by scheduleVm.state.collectAsState()
    val showerVm: ShowerViewModel = viewModel()
    val showerState by showerVm.state.collectAsState()
    val waterVm: WaterViewModel = viewModel()
    val waterState by waterVm.state.collectAsState()
    val elecVm: ElectricityViewModel = viewModel()
    val elecState by elecVm.state.collectAsState()
    val updateVm: UpdateViewModel = viewModel()
    val updateState by updateVm.state.collectAsState()
    val announcementVm: AnnouncementViewModel = viewModel()
    val announcementState by announcementVm.state.collectAsState()
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // 悬浮底栏占用的高度（68dp 底栏 + 上下 8dp 外边距 + 系统导航条），内容区下方预留同等高度避免被裁切
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    // 每次打开 App 记录一次电费余额（60 秒内重复打开会被仓库去重忽略）
    LaunchedEffect(Unit) { elecVm.recordOnAppOpen() }
    // 每次打开 App / 回到前台：自动检查新版本与公告（各自 60 秒内不重复请求，有新版本或未读公告才提示）
    DisposableEffect(lifecycleOwner) {
        val lifecycle = lifecycleOwner.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) {
                updateVm.checkOnAppOpen()
                announcementVm.checkOnOpen()
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            updateVm.checkOnAppOpen()
            announcementVm.checkOnOpen()
        }
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(updateState.toast) {
        updateState.toast?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            updateVm.clearToast()
        }
    }

    CampusBackdrop {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(bottom = 92.dp + navInset)
            ) {
                when (tab) {
                    0 -> ScheduleScreen(scheduleVm)
                    1 -> QzxyScreen(showerVm, waterVm)
                    2 -> ElectricityScreen(elecVm)
                    else -> AccountScreen(
                        state = scheduleState,
                        showerState = showerState,
                        waterState = waterState,
                        elecState = elecState,
                        onOpenLegal = onOpenLegal,
                        announcementState = announcementState,
                        onOpenAnnouncements = { announcementVm.openList() },
                        onCheckUpdate = { updateVm.checkNow() },
                        checkingUpdate = updateState.checking,
                        onLogout = {
                            scheduleVm.logout()
                            showerVm.logout()
                            waterVm.logout()
                            elecVm.logout()
                        }
                    )
                }
            }
            GlassBottomBar(
                items = navItems,
                selectedIndex = tab,
                onSelect = { index ->
                    tab = index
                    // 趣智校园（洗澡 + 饮水）与“我的”共用同一会话，切换时同步一次
                    when (index) {
                        1, 2, 3 -> {
                            showerVm.syncSession()
                            waterVm.syncSession()
                            elecVm.syncSession()
                        }
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 8.dp)
            )
            UpdateDialog(
                state = updateState,
                onDownload = { updateVm.download() },
                onInstall = { updateVm.install() },
                onDismiss = { updateVm.dismissDialog() }
            )
            val openAnnouncementLink: (String) -> Unit = { raw ->
                val safe = AnnouncementRules.safeLink(raw)
                if (safe == null) {
                    Toast.makeText(context, "该链接不在允许打开的范围内", Toast.LENGTH_SHORT).show()
                } else {
                    try {
                        uriHandler.openUri(safe)
                    } catch (e: Exception) {
                        Toast.makeText(context, "暂时无法打开链接", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            AnnouncementPopupDialog(
                state = announcementState,
                onDismiss = { announcementVm.dismissPopup() },
                onOpenLink = openAnnouncementLink
            )
            AnnouncementListDialog(
                state = announcementState,
                onDismiss = { announcementVm.dismissList() },
                onRetry = { announcementVm.retry() },
                onOpenLink = openAnnouncementLink
            )
        }
    }
}

@Composable
private fun AccountScreen(
    state: ScheduleUiState,
    showerState: UsageUiState,
    waterState: UsageUiState,
    elecState: ElectricityUiState,
    onOpenLegal: () -> Unit,
    announcementState: AnnouncementUiState,
    onOpenAnnouncements: () -> Unit,
    onCheckUpdate: () -> Unit,
    checkingUpdate: Boolean,
    onLogout: () -> Unit
) {
    val qzxyLoggedIn = showerState.loggedIn || waterState.loggedIn
    val qzxySession = if (showerState.loggedIn) showerState else waterState
    val favoritesCount = showerState.favorites.size + waterState.favorites.size
    val activeOrdersCount = showerState.activeOrders.size + waterState.activeOrders.size
    val elecLoggedIn = elecState.loggedIn
    var confirm by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
    ) {
        PageHeader(title = "我的")
        Column(Modifier.padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(8.dp))

        AccountCard(
            icon = Icons.Outlined.School,
            tint = MaterialTheme.colorScheme.primary,
            title = "教务账号",
            primary = if (state.loggedIn) Hashing.maskAccount(state.username) else "未登录",
            secondary = if (state.loggedIn) {
                val synced = state.lastSyncedAt?.let {
                    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(it))
                }
                "当前学期：${state.term?.label ?: "—"} · 课程 ${state.data?.courses?.size ?: 0} 门" +
                    (if (synced != null) " · 最近同步 $synced" else "")
            } else {
                "登录后可同步课表并在离线时查看缓存"
            }
        )
        Spacer(Modifier.height(12.dp))

        AccountCard(
            icon = Icons.Outlined.Shower,
            tint = Color(0xFF34C759),
            title = "趣智校园账号（洗澡 / 饮水）",
            primary = if (qzxyLoggedIn) "已登录 · ${qzxySession.maskedPhone}" else "未登录",
            secondary = if (qzxyLoggedIn) {
                "常用设备 $favoritesCount 个 · 进行中订单 $activeOrdersCount 个"
            } else {
                "在“趣智校园”页登录后即可使用（洗澡与饮水共用同一账号）"
            }
        )
        Spacer(Modifier.height(12.dp))

        AccountCard(
            icon = Icons.Outlined.Bolt,
            tint = Color(0xFFFF9F0A),
            title = "易校园账号（寝室电费）",
            primary = if (elecLoggedIn) "已登录" else "未登录",
            secondary = if (elecLoggedIn) {
                val room = elecState.room
                val updated = elecState.updatedAt?.let {
                    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(it))
                }
                (room?.let { "已绑定寝室：${it.displayName}" } ?: "尚未绑定寝室") +
                    (if (updated != null) " · 最近更新 $updated" else "")
            } else {
                "在“电费”页使用易校园扫码登录后即可查询寝室电费与曲线"
            }
        )

        Spacer(Modifier.height(20.dp))
        SectionLabel("取件码快捷入口")
        Spacer(Modifier.height(8.dp))
        PickupCard()

        Spacer(Modifier.height(20.dp))
        SectionLabel("关于")
        Spacer(Modifier.height(8.dp))
        val unreadCount = announcementState.items.count { it.id !in announcementState.readIds }
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            onClick = onOpenAnnouncements
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.Campaign,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "公告",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        if (unreadCount > 0) "有 $unreadCount 条未读公告 · 点击查看全部"
                        else "查看应用公告与通知",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (unreadCount > 0) {
                    Box(
                        Modifier
                            .size(20.dp)
                            .background(MaterialTheme.colorScheme.error, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (unreadCount > 9) "9+" else unreadCount.toString(),
                            color = MaterialTheme.colorScheme.onError,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                }
                Icon(
                    Icons.Outlined.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            onClick = { if (!checkingUpdate) onCheckUpdate() }
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.SystemUpdate,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "检查更新",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        if (checkingUpdate) "正在检查…"
                        else "当前版本 v${BuildConfig.VERSION_NAME} · 点击检查新版本",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    Icons.Outlined.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        RepoLinkCard()

        Spacer(Modifier.height(20.dp))
        SectionLabel("隐私说明")
        Spacer(Modifier.height(8.dp))
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                "· 教务、趣智校园与易校园的凭据仅加密保存在本机，不会上传到第三方。\n" +
                    "· 本应用不包含统计上报、广告或第三方统计 SDK。\n" +
                    "· 课表、常用设备、进行中订单、寝室电费历史等数据按账号隔离保存。\n" +
                    "· 退出登录会清除本机该账号的全部缓存与凭据。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(8.dp))
        GlassCard(modifier = Modifier.fillMaxWidth(), onClick = onOpenLegal) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.Description,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "用户协议与隐私政策",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "查看《用户协议与免责声明》与《隐私政策》全文",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    Icons.Outlined.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(Modifier.height(20.dp))
        PillButton(
            text = "退出全部登录并清除本机数据",
            onClick = { confirm = true },
            enabled = state.loggedIn || qzxyLoggedIn || elecLoggedIn,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(24.dp))
        }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("退出登录") },
            text = { Text("将清除本机保存的教务、趣智校园与易校园登录凭据，以及该账号的课表缓存、常用设备、进行中订单和电费历史记录，确定退出？") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    onLogout()
                }) { Text("退出登录") }
            },
            dismissButton = {
                TextButton(onClick = { confirm = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun RepoLinkCard() {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val repoUrl = "https://github.com/${BuildConfig.UPDATE_GITHUB_OWNER}/${BuildConfig.UPDATE_GITHUB_REPO}"
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = {
            try {
                uriHandler.openUri(repoUrl)
            } catch (e: Exception) {
                Toast.makeText(context, "暂时无法打开链接", Toast.LENGTH_SHORT).show()
            }
        }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Outlined.Code,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "GitHub 项目主页",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    repoUrl,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun AccountCard(
    icon: ImageVector,
    tint: Color,
    title: String,
    primary: String,
    secondary: String
) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(40.dp)
                    .background(tint.copy(alpha = 0.16f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(21.dp))
            }
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.labelLarge,
                    color = tint
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    primary,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    secondary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun PickupCard() {
    val context = LocalContext.current
    val destinations = PickupDestination.entries.toList()
    GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) {
                Icon(
                    Icons.Outlined.Inventory2,
                    contentDescription = null,
                    tint = Color(0xFFAF52DE),
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.size(6.dp))
                Text(
                    "一键打开拼多多身份码 / 待取快递页面",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            destinations.chunked(2).forEach { rowItems ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rowItems.forEach { destination ->
                        PickupButton(
                            destination = destination,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                when (PickupLauncher.open(context, destination)) {
                                    is PickupOpenResult.Opened -> Unit
                                    PickupOpenResult.AppNotInstalledFallbackOpened -> Toast.makeText(
                                        context,
                                        destination.title + "没有公开直达链接，已打开官方 App，请在 App 内查看取件码",
                                        Toast.LENGTH_LONG
                                    ).show()
                                    PickupOpenResult.Failed -> Toast.makeText(
                                        context,
                                        "暂时无法打开" + destination.title,
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        )
                    }
                    if (rowItems.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun PickupButton(
    destination: PickupDestination,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    GlassCard(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
        onClick = onClick
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(30.dp)
                    .background(Color(0xFFAF52DE).copy(alpha = 0.16f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    destination.mark,
                    color = Color(0xFFAF52DE),
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }
            Spacer(Modifier.size(8.dp))
            Text(
                destination.title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
