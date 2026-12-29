package com.campus.assistant.ui.update

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.campus.assistant.BuildConfig
import java.util.Locale

/** 发现新版本弹窗：显示更新日志、下载进度、安装入口。 */
@Composable
fun UpdateDialog(
    state: UpdateUiState,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onDismiss: () -> Unit
) {
    val info = state.info ?: return
    if (!state.showDialog) return
    AlertDialog(
        onDismissRequest = { if (!state.downloading) onDismiss() },
        title = { Text("发现新版本 v${info.versionName}") },
        text = {
            Column(
                Modifier
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    "当前版本 v${BuildConfig.VERSION_NAME} · 安装包 ${formatSize(info.apkSize)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    info.notes.ifBlank { "修复已知问题，提升使用体验。" },
                    style = MaterialTheme.typography.bodyMedium
                )
                if (state.downloading) {
                    Spacer(Modifier.height(14.dp))
                    LinearProgressIndicator(
                        progress = { state.progress },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "正在下载 ${(state.progress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (state.downloadedApk != null && !state.downloading) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "下载完成，点击“立即安装”后按系统提示完成安装。",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                state.error?.let { err ->
                    Spacer(Modifier.height(10.dp))
                    Text(
                        err,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            when {
                state.downloadedApk != null && !state.downloading ->
                    TextButton(onClick = onInstall) { Text("立即安装") }
                state.downloading ->
                    TextButton(onClick = {}, enabled = false) { Text("下载中…") }
                else ->
                    TextButton(onClick = onDownload) { Text(if (state.error != null) "重试下载" else "立即更新") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !state.downloading) { Text("稍后") }
        }
    )
}

private fun formatSize(bytes: Long): String = when {
    bytes <= 0L -> "未知大小"
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
    else -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
}
