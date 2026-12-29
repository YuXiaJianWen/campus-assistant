package com.campus.assistant.ui.legal

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.campus.assistant.ui.components.CampusBackdrop
import com.campus.assistant.ui.components.GlassCard
import com.campus.assistant.ui.components.GlassIconButton
import com.campus.assistant.ui.components.PageHeader
import com.campus.assistant.ui.components.PillButton

/**
 * 首次启动的协议同意页：勾选同意后才能进入 App。
 */
@Composable
fun LegalGate(onAgree: () -> Unit, onDecline: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var checked by rememberSaveable { mutableStateOf(false) }
    var confirmDecline by remember { mutableStateOf(false) }

    CampusBackdrop {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 2.dp)) {
                Text(
                    "欢迎使用${LegalInfo.APP_NAME}",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "使用前请阅读并同意以下协议；同意后方可使用本应用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            LegalTabRow(
                selected = tab,
                onSelect = { tab = it },
                modifier = Modifier.padding(top = 10.dp)
            )
            LegalDocCard(
                doc = LegalDocs.all[tab],
                modifier = Modifier.weight(1f).padding(top = 10.dp)
            )
            Column(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Checkbox(
                        checked = checked,
                        onCheckedChange = { checked = it },
                        colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary)
                    )
                    Text(
                        "我已阅读并同意《用户协议与免责声明》和《隐私政策》",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f).clickable { checked = !checked }
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { confirmDecline = true },
                        shape = CircleShape,
                        modifier = Modifier.weight(1f).height(52.dp)
                    ) {
                        Text("不同意并退出")
                    }
                    PillButton(
                        text = "同意并继续",
                        onClick = onAgree,
                        enabled = checked,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    if (confirmDecline) {
        AlertDialog(
            onDismissRequest = { confirmDecline = false },
            title = { Text("不同意协议") },
            text = { Text("不同意《用户协议与免责声明》和《隐私政策》将退出应用，且无法使用本应用的任何功能。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDecline = false
                    onDecline()
                }) { Text("退出应用") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDecline = false }) { Text("再看看") }
            }
        )
    }
}

/**
 * 从“我的”页进入的协议查看页（只读）。
 */
@Composable
fun LegalViewer(onBack: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    BackHandler(onBack = onBack)
    CampusBackdrop {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            PageHeader(
                title = "用户协议与隐私政策",
                actions = {
                    GlassIconButton(
                        icon = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "返回",
                        onClick = onBack
                    )
                }
            )
            LegalTabRow(
                selected = tab,
                onSelect = { tab = it },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            LegalDocCard(
                doc = LegalDocs.all[tab],
                modifier = Modifier.weight(1f).padding(horizontal = 16.dp).padding(bottom = 16.dp)
            )
        }
    }
}

@Composable
private fun LegalTabRow(selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.55f), CircleShape)
            .padding(4.dp)
    ) {
        LegalDocs.all.forEachIndexed { index, doc ->
            val active = selected == index
            val bg by animateColorAsState(
                if (active) MaterialTheme.colorScheme.primary else Color.Transparent,
                label = "legalTab"
            )
            val tint by animateColorAsState(
                if (active) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                label = "legalTabTint"
            )
            Box(
                Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(bg, CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onSelect(index) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    doc.tabTitle,
                    color = tint,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun LegalDocCard(doc: LegalDoc, modifier: Modifier = Modifier) {
    val scroll = rememberScrollState()
    LaunchedEffect(doc.tabTitle) { scroll.scrollTo(0) }
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(0.dp)
    ) {
        SelectionContainer(Modifier.weight(1f)) {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll)
                    .padding(18.dp)
            ) {
                Text(
                    doc.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    doc.meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                doc.intro.forEach { p ->
                    LegalParagraphText(p)
                    Spacer(Modifier.height(8.dp))
                }
                doc.sections.forEach { section ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        section.heading,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(6.dp))
                    section.paragraphs.forEach { p ->
                        LegalParagraphText(p)
                        Spacer(Modifier.height(6.dp))
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun LegalParagraphText(p: LegalParagraph) {
    Text(
        p.text,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = if (p.bold) FontWeight.SemiBold else FontWeight.Normal,
        color = MaterialTheme.colorScheme.onSurface,
        lineHeight = 21.sp
    )
}
