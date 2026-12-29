package com.campus.assistant.ui.schedule

import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.campus.assistant.ui.components.GlassCard
import com.campus.assistant.ui.components.GlassIconButton
import com.campus.assistant.ui.components.PageHeader
import com.campus.assistant.ui.components.PillButton
import com.campus.assistant.core.util.PeriodTime
import com.campus.assistant.core.util.PeriodTimes
import com.campus.assistant.core.util.CourseCountdown
import com.campus.assistant.core.util.CoursePhase
import com.campus.assistant.core.util.TodayCountdown
import com.campus.assistant.core.util.ScheduleLanes
import com.campus.assistant.data.edu.Course
import com.campus.assistant.data.edu.TimetableFilter
import com.campus.assistant.data.edu.TodoItem
import com.campus.assistant.data.edu.TodoOps
import java.text.SimpleDateFormat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlin.math.abs

private val WEEK_DAYS = arrayOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

private fun dayLabel(day: Int): String = WEEK_DAYS[(day - 1).coerceIn(0, 6)]

@Composable
fun ScheduleScreen(vm: ScheduleViewModel = viewModel()) {
    val state by vm.state.collectAsState()
    if (!state.loggedIn) {
        LoginScreen(state, vm)
    } else {
        TimetableHome(state, vm)
    }
}

// ───────────────────────────── 登录页 ─────────────────────────────

@Composable
private fun LoginScreen(state: ScheduleUiState, vm: ScheduleViewModel) {
    var user by rememberSaveable { mutableStateOf("") }
    var pwd by rememberSaveable { mutableStateOf("") }
    var captcha by rememberSaveable { mutableStateOf("") }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(56.dp))
        Text(
            "湖师大文理助手",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "课表 · 洗澡 · 饮水 · 电费",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(28.dp))
        Text(
            "登录本校教务系统",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)
        )
        Spacer(Modifier.height(10.dp))
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(16.dp)
        ) {
            OutlinedTextField(
                value = user,
                onValueChange = { user = it.filter { ch -> !ch.isWhitespace() } },
                label = { Text("学号") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = pwd,
                onValueChange = { pwd = it },
                label = { Text("教务密码") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth()
            )
            if (state.needCaptcha) {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val bmp = remember(state.captchaBytes) {
                        state.captchaBytes?.let {
                            runCatching { BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull()
                        }
                    }
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "图形验证码，点击刷新",
                            modifier = Modifier
                                .size(width = 120.dp, height = 46.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { vm.refreshCaptcha() }
                        )
                    } else {
                        Text(
                            "验证码加载失败，点击刷新",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.clickable { vm.refreshCaptcha() }
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    OutlinedTextField(
                        value = captcha,
                        onValueChange = { captcha = it.filter { ch -> !ch.isWhitespace() } },
                        label = { Text("验证码") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            state.loginError?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        PillButton(
            text = if (state.loggingIn) "登录中…" else "登录教务系统",
            onClick = { vm.login(user, pwd, captcha) },
            enabled = !state.loggingIn,
            loading = state.loggingIn,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(16.dp))
        Text(
            "凭据仅加密保存在本机，不会上传到第三方。退出登录将清除本机该账号的课表缓存与登录信息。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(24.dp))
    }
}

// ───────────────────────────── 课表主页 ─────────────────────────────

@Composable
private fun TimetableHome(state: ScheduleUiState, vm: ScheduleViewModel) {
    val ctx = LocalContext.current
    var confirmLogout by remember { mutableStateOf(false) }

    LaunchedEffect(state.message) {
        val msg = state.message
        if (msg != null) {
            Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
            vm.clearMessage()
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        // 顶部栏（学期名已在下方的学期选择器里显示，副标题只保留同步时间）
        PageHeader(
            title = "课表",
            subtitle = state.lastSyncedAt?.let {
                "已同步 " + SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(it))
            } ?: "尚未同步"
        ) {
            GlassIconButton(
                icon = Icons.Outlined.Add,
                contentDescription = "添加课程",
                onClick = { vm.openAddCourse() }
            )
            GlassIconButton(
                icon = Icons.Outlined.Refresh,
                contentDescription = "刷新课表",
                onClick = { vm.refresh() },
                enabled = !state.loading
            )
            HeaderMenu(
                onAddCourse = { vm.openAddCourse() },
                onEditPeriod = { vm.openPeriodDialog() },
                onSetSemesterStart = { vm.openStartDialog() },
                onRefresh = { vm.refresh() },
                onLogout = { confirmLogout = true }
            )
        }

        // 学期 / 视图切换
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TermSelector(state, vm)
            Spacer(Modifier.weight(1f))
            ViewModeToggle(state, vm)
        }

        // 周次切换（仅总课表显示）
        if (state.viewMode == ScheduleViewMode.WEEK) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                WeekSelector(state, vm)
            }
        }

        // 提示条
        if (state.semesterStart == null) {
            HintBanner(
                text = "尚未设置第 1 周周一，周次和“本周”可能不准。点击设置 ›",
                container = MaterialTheme.colorScheme.tertiaryContainer,
                content = MaterialTheme.colorScheme.onTertiaryContainer,
                onClick = { vm.openStartDialog() }
            )
        } else if (state.currentWeek == null) {
            HintBanner(
                text = "当前日期不在本学期周次范围内，点击重新设置第 1 周周一 ›",
                container = MaterialTheme.colorScheme.tertiaryContainer,
                content = MaterialTheme.colorScheme.onTertiaryContainer,
                onClick = { vm.openStartDialog() }
            )
        } else if (state.viewMode == ScheduleViewMode.WEEK && state.currentWeek != state.selectedWeek) {
            HintBanner(
                text = "当前为第 ${state.currentWeek} 周，点击回到本周 ›",
                container = MaterialTheme.colorScheme.primaryContainer,
                content = MaterialTheme.colorScheme.onPrimaryContainer,
                onClick = { vm.goCurrentWeek() }
            )
        }

        state.error?.let { err ->
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Row(
                    Modifier.padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(err, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { vm.dismissError() }) { Text("知道了") }
                    TextButton(onClick = { vm.refresh() }, enabled = !state.loading) { Text("重试") }
                }
            }
        }

        // 主体
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            val data = state.data
            when {
                data == null && state.loading -> {
                    Column(
                        Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "正在加载课表…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                data == null -> {
                    Column(
                        Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            "暂无课表数据",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Button(onClick = { vm.refresh() }, enabled = !state.loading) { Text("重新加载") }
                            Spacer(Modifier.width(8.dp))
                            OutlinedButton(onClick = { vm.openAddCourse() }) { Text("手动添加课程") }
                        }
                    }
                }
                data.courses.isEmpty() -> {
                    Column(
                        Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            "该学期暂无课程数据（可能尚未排课或学期选择有误）",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Button(onClick = { vm.refresh() }, enabled = !state.loading) { Text("重新加载") }
                            Spacer(Modifier.width(8.dp))
                            OutlinedButton(onClick = { vm.openAddCourse() }) { Text("手动添加课程") }
                        }
                    }
                }
                state.viewMode == ScheduleViewMode.WEEK -> WeekGrid(state, vm)
                else -> TodayAgenda(state, vm)
            }
        }
    }

    if (state.showStartDialog) {
        SemesterStartDialog(state, vm)
    }
    if (state.showPeriodDialog) {
        PeriodTimesDialog(state, vm)
    }
    state.courseEditor?.let { editor ->
        CourseEditorDialog(editor, vm)
    }
    state.detailCourse?.let { course ->
        CourseDetailSheet(
            course = course,
            times = state.periodTimes,
            onDismiss = { vm.closeCourse() },
            onEdit = { vm.openEditCourse(course) },
            onDelete = { vm.deleteCourse(course) }
        )
    }
    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("退出登录") },
            text = { Text("退出后将清除本机保存的该账号课表缓存和登录凭据，确定退出？") },
            confirmButton = {
                TextButton(onClick = {
                    confirmLogout = false
                    vm.logout()
                }) { Text("退出登录") }
            },
            dismissButton = {
                TextButton(onClick = { confirmLogout = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun HeaderMenu(
    onAddCourse: () -> Unit,
    onEditPeriod: () -> Unit,
    onSetSemesterStart: () -> Unit,
    onRefresh: () -> Unit,
    onLogout: () -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Box {
        GlassIconButton(
            icon = Icons.Outlined.MoreVert,
            contentDescription = "更多",
            onClick = { open = true },
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("添加课程") }, onClick = {
                open = false
                onAddCourse()
            })
            DropdownMenuItem(text = { Text("调整作息时间") }, onClick = {
                open = false
                onEditPeriod()
            })
            DropdownMenuItem(text = { Text("设置第 1 周周一") }, onClick = {
                open = false
                onSetSemesterStart()
            })
            DropdownMenuItem(text = { Text("刷新课表") }, onClick = {
                open = false
                onRefresh()
            })
            DropdownMenuItem(text = { Text("退出登录") }, onClick = {
                open = false
                onLogout()
            })
        }
    }
}

@Composable
private fun TermSelector(state: ScheduleUiState, vm: ScheduleViewModel) {
    var open by remember { mutableStateOf(false) }
    val term = state.term
    Box {
        val short = term?.let { "${it.xnm}-${(it.xnm.toIntOrNull()?.plus(1)) ?: ""} ${shortTermName(it.xqm)}" } ?: "选择学期"
        Row(
            Modifier
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                .clickable { open = true }
                .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(short, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Outlined.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            state.terms.forEach { t ->
                DropdownMenuItem(
                    text = { Text(if (t.key == term?.key) "✓ ${t.label}" else t.label) },
                    onClick = {
                        open = false
                        vm.selectTerm(t)
                    }
                )
            }
        }
    }
}

private fun shortTermName(xqm: String): String = when (xqm) {
    "3" -> "第1学期"
    "12" -> "第2学期"
    "16" -> "第3学期"
    else -> "第${xqm}学期"
}

@Composable
private fun WeekSelector(state: ScheduleUiState, vm: ScheduleViewModel) {
    var open by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.72f))
    ) {
        IconButton(
            onClick = { vm.stepWeek(-1) },
            enabled = state.selectedWeek > 1,
            modifier = Modifier.size(32.dp)
        ) {
            Icon(Icons.Outlined.ChevronLeft, contentDescription = "上一周", modifier = Modifier.size(20.dp))
        }
        Box {
            Text(
                "第${state.selectedWeek}周",
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { open = true }
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
            )
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                for (w in 1..state.maxWeek) {
                    DropdownMenuItem(
                        text = { Text(if (w == state.currentWeek) "第${w}周（本周）" else "第${w}周") },
                        onClick = {
                            open = false
                            vm.selectWeek(w)
                        }
                    )
                }
            }
        }
        IconButton(
            onClick = { vm.stepWeek(1) },
            enabled = state.selectedWeek < state.maxWeek,
            modifier = Modifier.size(32.dp)
        ) {
            Icon(Icons.Outlined.ChevronRight, contentDescription = "下一周", modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun ViewModeToggle(state: ScheduleUiState, vm: ScheduleViewModel) {
    Row(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
            .padding(3.dp)
    ) {
        listOf("今日课表" to ScheduleViewMode.TODAY, "总课表" to ScheduleViewMode.WEEK).forEach { (label, mode) ->
            val selected = state.viewMode == mode
            Text(
                label,
                modifier = Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (selected) MaterialTheme.colorScheme.surface else Color.Transparent)
                    .clickable { vm.setViewMode(mode) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
            )
        }
    }
}

@Composable
private fun HintBanner(text: String, container: Color, content: Color, onClick: () -> Unit) {
    Surface(
        color = container,
        contentColor = content,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable { onClick() }
    ) {
        Text(text, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
    }
}

// ───────────────────────────── 周视图 ─────────────────────────────

@Composable
private fun WeekGrid(state: ScheduleUiState, vm: ScheduleViewModel) {
    val courses = state.data?.courses.orEmpty()
    val week = state.selectedWeek
    val today = LocalDate.now()
    val scroll = rememberScrollState()
    val cellHeight = 58.dp
    val sections = maxOf(state.periodTimes.size, courses.flatMap { it.sections }.maxOrNull() ?: 0)
    val gridHeight = cellHeight * sections
    // 周末没有课时隐藏周六、周日，让工作日每列更宽
    val showWeekend = remember(courses, week) {
        TimetableFilter.activeOn(courses, week, 6).isNotEmpty() ||
            TimetableFilter.activeOn(courses, week, 7).isNotEmpty()
    }
    val days: IntRange = if (showWeekend) 1..7 else 1..5

    Column(Modifier.fillMaxSize()) {
        // 星期表头
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 2.dp)
        ) {
            Spacer(Modifier.width(34.dp))
            for (d in days) {
                val isToday = state.currentWeek == week && today.dayOfWeek.value == d
                val cellDate = state.semesterStart?.plusDays(((week - 1) * 7 + (d - 1)).toLong())
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        dayLabel(d),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal
                    )
                    if (cellDate != null) {
                        Text(
                            "${cellDate.monthValue}/${cellDate.dayOfMonth}",
                            fontSize = 9.sp,
                            lineHeight = 11.sp,
                            color = if (isToday) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                        )
                    }
                }
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(scroll)
        ) {
            // 节次列
            Column(
                Modifier
                    .width(34.dp)
                    .height(gridHeight)
            ) {
                for (s in 1..sections) {
                    val t = state.periodTimes.getOrNull(s - 1)
                    Column(
                        Modifier
                            .height(cellHeight)
                            .fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            "$s",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 3.dp)
                        )
                        if (t != null) {
                            Text(
                                t.start,
                                fontSize = 7.5.sp,
                                lineHeight = 9.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                            )
                            Text(
                                t.end,
                                fontSize = 7.5.sp,
                                lineHeight = 9.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }
            // 工作日（周末无课时只显示周一到周五）
            for (d in days) {
                val dayCourses = TimetableFilter.activeOn(courses, week, d)
                val lanes = ScheduleLanes.place(dayCourses.map { it.startSection..it.endSection })
                BoxWithConstraints(
                    Modifier
                        .weight(1f)
                        .height(gridHeight)
                ) {
                    val colWidth = maxWidth
                    // 空白格：点击即可在该星期、该节次添加课程（如早自习、晚自习等教务课表之外的课）
                    for (s in 1..sections) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(cellHeight)
                                .offset(y = cellHeight * (s - 1))
                                .clickable { vm.openAddCourse(prefillDay = d, prefillStart = s) }
                        )
                    }
                    Canvas(Modifier.fillMaxSize()) {
                        val stroke = 1.dp.toPx()
                        val line = Color(0x16000000)
                        for (i in 0..sections) {
                            val y = i * cellHeight.toPx()
                            drawLine(line, Offset(0f, y), Offset(size.width, y), stroke)
                        }
                        drawLine(line, Offset(0f, 0f), Offset(0f, size.height), stroke)
                    }
                    dayCourses.forEachIndexed { i, c ->
                        val p = lanes[i]
                        val laneW = colWidth / p.laneCount
                        val start = c.startSection.coerceIn(1, sections)
                        val end = c.endSection.coerceIn(start, sections)
                        CourseCard(
                            course = c,
                            modifier = Modifier
                                .offset(x = laneW * p.lane, y = cellHeight * (start - 1))
                                .width(laneW)
                                .height(cellHeight * (end - start + 1))
                                .padding(1.dp),
                            onClick = { vm.openCourse(c) }
                        )
                    }
                }
            }
        }
    }
}

private data class CourseColors(val container: Color, val content: Color)

private val COURSE_PALETTE = listOf(
    CourseColors(Color(0xFFDCE7FF), Color(0xFF1F3C88)),
    CourseColors(Color(0xFFDDF2E4), Color(0xFF1E5631)),
    CourseColors(Color(0xFFFFE8D6), Color(0xFF7A3E00)),
    CourseColors(Color(0xFFF3E1FF), Color(0xFF4A2367)),
    CourseColors(Color(0xFFFFE3E8), Color(0xFF7A1F33)),
    CourseColors(Color(0xFFD9F1F5), Color(0xFF0E4C5C)),
    CourseColors(Color(0xFFE8E5D8), Color(0xFF4A4326)),
    CourseColors(Color(0xFFE3E7F5), Color(0xFF2C3A6B))
)

private fun courseColors(name: String): CourseColors =
    COURSE_PALETTE[(name.hashCode() and 0x7fffffff) % COURSE_PALETTE.size]

@Composable
private fun CourseCard(course: Course, modifier: Modifier, onClick: () -> Unit) {
    val colors = courseColors(course.name)
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = colors.container,
        contentColor = colors.content,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 3.dp, vertical = 1.dp)
        ) {
            Text(
                course.name,
                fontSize = 10.sp,
                lineHeight = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (course.room.isNotBlank()) {
                Text(
                    "@${course.room}",
                    fontSize = 8.sp,
                    lineHeight = 9.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 0.5.dp)
                )
            }
        }
    }
}

// ───────────────────────────── 今日课表 ─────────────────────────────

@Composable
private fun TodayAgenda(state: ScheduleUiState, vm: ScheduleViewModel) {
    val today = LocalDate.now()
    val todayKey = today.toString()
    val week = state.currentWeek
    val courses = state.data?.courses.orEmpty()
    val todayCourses = if (week != null) {
        TimetableFilter.activeOn(courses, week, today.dayOfWeek.value)
    } else {
        emptyList()
    }
    val start = state.semesterStart
    val todayTodos = remember(state.todos, todayKey) { TodoOps.forDate(state.todos, todayKey) }
    // 每秒刷新一次当前时间，用于课程倒计时（只影响今日课表页）。
    var nowSeconds by remember { mutableIntStateOf(TodayCountdown.nowSeconds()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowSeconds = TodayCountdown.nowSeconds()
            delay(1000)
        }
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "today-header") {
            Column {
                Text(
                    "${today.monthValue}月${today.dayOfMonth}日 ${dayLabel(today.dayOfWeek.value)}",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                val subtitle = when {
                    week == null && start == null -> "尚未校准第 1 周周一，无法确定当前周次"
                    week == null -> "当前日期不在本学期周次范围内"
                    todayCourses.isEmpty() -> "第${week}周 · 今天没有课，好好休息一下～"
                    else -> "第${week}周 · 今天共 ${todayCourses.size} 节课"
                }
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (week == null) {
            item(key = "today-calibrate") {
                Button(onClick = { vm.openStartDialog() }) {
                    Text(if (start == null) "校准第 1 周周一" else "重新校准第 1 周周一")
                }
            }
        } else {
            items(todayCourses, key = { "today-${it.key}" }) { c ->
                val countdown = TodayCountdown.status(
                    PeriodTimes.start(state.periodTimes, c.startSection),
                    PeriodTimes.end(state.periodTimes, c.endSection),
                    nowSeconds
                )
                TodayCourseRow(c, state.periodTimes, countdown) { vm.openCourse(c) }
            }
        }
        item(key = "today-todos") {
            TodayTodoSection(todayTodos, vm)
        }
    }
}

@Composable
private fun TodayCourseRow(
    course: Course,
    times: List<PeriodTime>,
    countdown: CourseCountdown?,
    onClick: () -> Unit
) {
    val colors = courseColors(course.name)
    val startTime = PeriodTimes.start(times, course.startSection)
    val endTime = PeriodTimes.end(times, course.endSection)
    val clock = PeriodTimes.range(times, course.sections)
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(18.dp))
            .clickable { onClick() }
    ) {
        Column(
            Modifier
                .width(54.dp)
                .padding(top = 12.dp),
            horizontalAlignment = Alignment.End
        ) {
            Text(
                startTime ?: "第${course.startSection}节",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            if (endTime != null) {
                Text(
                    endTime,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Column(
            Modifier
                .width(22.dp)
                .fillMaxHeight()
                .padding(top = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(colors.content)
            )
        }
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = colors.container,
            contentColor = colors.content,
            modifier = Modifier.weight(1f)
        ) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                Text(
                    course.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                val timeLine = buildString {
                    append("第 ${course.sectionRangeText} 节")
                    if (clock != null) append(" · $clock")
                }
                Text(timeLine, style = MaterialTheme.typography.labelMedium)
                if (countdown != null) {
                    val statusColor = when (countdown.phase) {
                        CoursePhase.ONGOING -> Color(0xFF1E8E3E)
                        CoursePhase.UPCOMING -> MaterialTheme.colorScheme.primary
                        CoursePhase.FINISHED -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Spacer(Modifier.height(5.dp))
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = statusColor.copy(alpha = 0.14f),
                        contentColor = statusColor
                    ) {
                        Text(
                            countdown.text,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                if (course.room.isNotBlank()) {
                    Text(
                        "教室：${course.room}",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
                if (course.teacher.isNotBlank()) {
                    Text("教师：${course.teacher}", style = MaterialTheme.typography.bodySmall)
                }
                if (course.weekText.isNotBlank()) {
                    Text(
                        "周次：${course.weekText}",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
        }
    }
}

/** 今日计划：自定义待办，勾选完成、删除、回车或点“+”添加，仅保存在本机。 */
@Composable
private fun TodayTodoSection(todos: List<TodoItem>, vm: ScheduleViewModel) {
    var input by rememberSaveable { mutableStateOf("") }
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "今日计划",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            val remaining = todos.count { !it.done }
            Text(
                if (todos.isEmpty()) "暂无待办" else "还有 $remaining 项未完成",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(4.dp))
        if (todos.isEmpty()) {
            Text(
                "写下今天要做的事，方便安排时间。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            todos.forEach { item ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(checked = item.done, onCheckedChange = { vm.toggleTodo(item.id) })
                    Text(
                        item.text,
                        modifier = Modifier
                            .weight(1f)
                            .clickable { vm.toggleTodo(item.id) },
                        style = MaterialTheme.typography.bodyMedium,
                        textDecoration = if (item.done) TextDecoration.LineThrough else null,
                        color = if (item.done) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.onSurface
                    )
                    IconButton(onClick = { vm.removeTodo(item.id) }) {
                        Icon(
                            Icons.Outlined.Delete,
                            contentDescription = "删除待办",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input,
                onValueChange = { if (it.length <= TodoOps.MAX_TEXT_LENGTH) input = it },
                placeholder = { Text("添加今天要做的事") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(6.dp))
            IconButton(
                onClick = {
                    if (input.isNotBlank()) {
                        vm.addTodo(input)
                        input = ""
                    }
                },
                enabled = input.isNotBlank()
            ) {
                Icon(
                    Icons.Outlined.Add,
                    contentDescription = "添加待办",
                    tint = if (input.isNotBlank()) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// ───────────────────────────── 课程详情 ─────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CourseDetailSheet(
    course: Course,
    times: List<PeriodTime>,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Text(course.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            val clock = PeriodTimes.range(times, course.sections)
            DetailRow(
                "时间",
                "${dayLabel(course.day)} 第 ${course.sectionRangeText} 节" + if (clock != null) "（$clock）" else ""
            )
            DetailRow("周次", course.weekText.ifBlank { "—" })
            DetailRow("教室", course.room.ifBlank { "—" })
            DetailRow("校区", course.campus.ifBlank { "—" })
            if (course.building.isNotBlank()) DetailRow("教学楼", course.building)
            DetailRow("教师", course.teacher.ifBlank { "—" })
            DetailRow(
                "学分 / 学时",
                listOf(course.credits, course.hours).filter { it.isNotBlank() }.joinToString(" / ").ifBlank { "—" }
            )
            if (course.teachingClass.isNotBlank()) DetailRow("教学班", course.teachingClass)
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(onClick = onEdit, modifier = Modifier.weight(1f)) { Text("编辑课程") }
                Button(
                    onClick = onDelete,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("删除课程") }
            }
            Text(
                "修改只保存在本机，刷新教务课表不会覆盖。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(Modifier.padding(vertical = 5.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(76.dp)
        )
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

// ───────────────────────────── 第 1 周周一校准 ─────────────────────────────

@Composable
private fun SemesterStartDialog(state: ScheduleUiState, vm: ScheduleViewModel) {
    val initial = state.semesterStart ?: LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    var year by remember { mutableIntStateOf(initial.year) }
    var month by remember { mutableIntStateOf(initial.monthValue) }
    var day by remember { mutableIntStateOf(initial.dayOfMonth) }
    var seed by remember { mutableIntStateOf(0) }
    val years = remember { ((initial.year - 5)..(initial.year + 5)).toList() }
    val months = remember { (1..12).toList() }
    val days = remember(year, month) { (1..YearMonth.of(year, month).lengthOfMonth()).toList() }
    val picked = LocalDate.of(year, month, day.coerceAtMost(days.size))
    val monday = picked.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    AlertDialog(
        onDismissRequest = { vm.dismissStartDialog() },
        title = { Text("校准课表 · 第 1 周周一") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "上下滑动选择本学期第 1 周的周一；保存后会自动归到当周周一。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(200.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f))
                    )
                    key(seed) {
                        Row(Modifier.fillMaxWidth()) {
                            WheelColumn(
                                items = years,
                                selected = year,
                                unit = "年",
                                modifier = Modifier.weight(1f)
                            ) { v ->
                                year = v
                                val dc = YearMonth.of(v, month).lengthOfMonth()
                                if (day > dc) day = dc
                            }
                            WheelColumn(
                                items = months,
                                selected = month,
                                unit = "月",
                                modifier = Modifier.weight(1f)
                            ) { v ->
                                month = v
                                val dc = YearMonth.of(year, v).lengthOfMonth()
                                if (day > dc) day = dc
                            }
                            key(year, month) {
                                WheelColumn(
                                    items = days,
                                    selected = day,
                                    unit = "日",
                                    modifier = Modifier.weight(1f)
                                ) { v -> day = v }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "已选 $picked → 第 1 周周一为 $monday",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        val d = LocalDate.now()
                        year = d.year
                        month = d.monthValue
                        day = d.dayOfMonth
                        seed++
                    }) { Text("今天") }
                    TextButton(onClick = {
                        val d = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                        year = d.year
                        month = d.monthValue
                        day = d.dayOfMonth
                        seed++
                    }) { Text("本周一") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.setSemesterStart(picked) }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = { vm.dismissStartDialog() }) { Text("取消") }
        }
    )
}

@Composable
private fun WheelColumn(
    items: List<Int>,
    selected: Int,
    unit: String,
    modifier: Modifier = Modifier,
    onSelected: (Int) -> Unit
) {
    val initialIndex = items.indexOf(selected).coerceAtLeast(0)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialIndex)
    val fling = rememberSnapFlingBehavior(lazyListState = listState)
    var reported by remember { mutableIntStateOf(initialIndex) }
    LaunchedEffect(listState) {
        snapshotFlow { listState.layoutInfo }.collect { info ->
            val center = (info.viewportStartOffset + info.viewportEndOffset) / 2
            val nearest = info.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - center) }
                ?: return@collect
            if (nearest.index != reported) {
                reported = nearest.index
                items.getOrNull(nearest.index)?.let(onSelected)
            }
        }
    }
    LazyColumn(
        state = listState,
        flingBehavior = fling,
        modifier = modifier.height(200.dp),
        contentPadding = PaddingValues(vertical = 80.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        itemsIndexed(items) { index, value ->
            val isSelected = index == reported
            Box(
                Modifier
                    .height(40.dp)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "$value$unit",
                    style = if (isSelected) MaterialTheme.typography.titleMedium
                    else MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                    color = if (isSelected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// ───────────────────────────── 添加 / 编辑课程 ─────────────────────────────

@Composable
private fun CourseEditorDialog(editor: CourseEditorState, vm: ScheduleViewModel) {
    val original = editor.original
    var name by remember { mutableStateOf(original?.name ?: "") }
    var teacher by remember { mutableStateOf(original?.teacher ?: "") }
    var room by remember { mutableStateOf(original?.room ?: "") }
    var day by remember { mutableStateOf(original?.day ?: editor.prefillDay ?: 1) }
    val initialStart = original?.startSection ?: editor.prefillStart ?: 1
    var startSection by remember { mutableStateOf(initialStart) }
    var endSection by remember {
        mutableStateOf(
            original?.endSection
                ?: if (original != null) original.startSection else (initialStart + 1).coerceAtMost(16)
        )
    }
    var weekText by remember { mutableStateOf(original?.weekText ?: "1-16周") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { vm.dismissCourseEditor() },
        title = { Text(if (original == null) "添加课程" else "编辑课程") },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; error = null },
                    label = { Text("课程名 *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = teacher,
                        onValueChange = { teacher = it },
                        label = { Text("教师") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = room,
                        onValueChange = { room = it },
                        label = { Text("教室") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                PickerField(
                    label = "星期",
                    value = dayLabel(day),
                    options = (1..7).map { it to dayLabel(it) },
                    modifier = Modifier.fillMaxWidth()
                ) { day = it; error = null }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PickerField(
                        label = "开始节",
                        value = "第${startSection}节",
                        options = (1..16).map { it to "第${it}节" },
                        modifier = Modifier.weight(1f)
                    ) {
                        startSection = it
                        if (endSection < it) endSection = it
                        error = null
                    }
                    PickerField(
                        label = "结束节",
                        value = "第${endSection}节",
                        options = (startSection..16).map { it to "第${it}节" },
                        modifier = Modifier.weight(1f)
                    ) { endSection = it; error = null }
                }
                Text(
                    "节次与教务课表一致（教务第 1 节即第 1 节）；晚自习等可添加到更后面的节次（最多 16 节），" +
                        "并在右上角菜单“调整作息时间”里设置对应时间。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = weekText,
                    onValueChange = { weekText = it; error = null },
                    label = { Text("周次 *") },
                    supportingText = { Text("如 1-16周、1-16周(单)、1-16周(双)、1-8,10-16周") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                error = vm.saveCourseEdit(name, teacher, room, day, startSection, endSection, weekText)
            }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = { vm.dismissCourseEditor() }) { Text("取消") }
        }
    )
}

@Composable
private fun PickerField(
    label: String,
    value: String,
    options: List<Pair<Int, String>>,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(
            onClick = { open = true },
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(value, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Outlined.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (v, text) ->
                DropdownMenuItem(text = { Text(text) }, onClick = {
                    open = false
                    onSelect(v)
                })
            }
        }
    }
}

// ───────────────────────────── 调整作息时间 ─────────────────────────────

@Composable
private fun PeriodTimesDialog(state: ScheduleUiState, vm: ScheduleViewModel) {
    val rows = remember { state.periodTimes.map { it.start to it.end }.toMutableStateList() }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { vm.dismissPeriodDialog() },
        title = { Text("调整作息时间") },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    "每节课的开始 / 结束时间（HH:mm），只保存在本机；今日课表与总课表会按这里显示。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    rows.forEachIndexed { i, row ->
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                "第${i + 1}节",
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.width(44.dp)
                            )
                            OutlinedTextField(
                                value = row.first,
                                onValueChange = { v -> rows[i] = v to rows[i].second; error = null },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Text("–", style = MaterialTheme.typography.bodyMedium)
                            OutlinedTextField(
                                value = row.second,
                                onValueChange = { v -> rows[i] = rows[i].first to v; error = null },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            if (rows.size > 1) {
                                TextButton(
                                    onClick = {
                                        rows.removeAt(i)
                                        error = null
                                    },
                                    contentPadding = PaddingValues(0.dp),
                                    modifier = Modifier.width(34.dp)
                                ) { Text("删") }
                            }
                        }
                    }
                    if (rows.size < 16) {
                        TextButton(onClick = {
                            val lastEnd = PeriodTimes.normalize(rows.lastOrNull()?.second.orEmpty())
                            val endTime = lastEnd?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
                            val start = endTime?.plusMinutes(10) ?: LocalTime.of(19, 0)
                            val end = start.plusMinutes(45)
                            rows.add(
                                "%02d:%02d".format(start.hour, start.minute) to
                                    "%02d:%02d".format(end.hour, end.minute)
                            )
                            error = null
                        }) { Text("＋ 添加一节（第${rows.size + 1}节，可用于晚自习等）") }
                    }
                }
                error?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = {
                    rows.clear()
                    rows.addAll(PeriodTimes.defaults.map { it.start to it.end })
                    error = null
                }) { Text("恢复默认") }
                TextButton(onClick = {
                    error = vm.savePeriodTimes(rows.map { PeriodTime(it.first, it.second) })
                }) { Text("保存") }
            }
        },
        dismissButton = {
            TextButton(onClick = { vm.dismissPeriodDialog() }) { Text("取消") }
        }
    )
}
