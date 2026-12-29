package com.campus.assistant.ui.update

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.campus.assistant.BuildConfig
import com.campus.assistant.data.update.UpdateCheckResult
import com.campus.assistant.data.update.UpdateInfo
import com.campus.assistant.data.update.UpdateRepository
import com.campus.assistant.data.update.UpdateThrottle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class UpdateUiState(
    val checking: Boolean = false,
    val info: UpdateInfo? = null,
    val showDialog: Boolean = false,
    val downloading: Boolean = false,
    val progress: Float = 0f,
    val downloadedApk: File? = null,
    val error: String? = null,
    val toast: String? = null
)

class UpdateViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = UpdateRepository(app)
    private val _state = MutableStateFlow(UpdateUiState())
    val state = _state.asStateFlow()
    private val throttle = UpdateThrottle()

    /**
     * 每次 App 回到前台时调用（由 AppRoot 的 Lifecycle ON_START 触发）：
     * 60 秒内最多检查一次；发现新版本才弹窗，失败/超时不打扰用户。
     */
    fun checkOnAppOpen() {
        if (_state.value.checking || _state.value.downloading) return
        if (!throttle.shouldCheck(SystemClock.elapsedRealtime())) return
        doCheck(silent = true)
    }

    /** “我的”页手动检查：无论结果如何都给出提示。 */
    fun checkNow() {
        if (_state.value.checking || _state.value.downloading) return
        doCheck(silent = false)
    }

    private fun doCheck(silent: Boolean) {
        if (_state.value.checking) return
        _state.update { it.copy(checking = true) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                repo.check(BuildConfig.VERSION_CODE, BuildConfig.VERSION_NAME)
            }
            when (result) {
                is UpdateCheckResult.Available -> _state.update {
                    it.copy(
                        checking = false,
                        info = result.info,
                        showDialog = true,
                        downloadedApk = null,
                        error = null,
                        progress = 0f,
                        toast = if (silent) null else null
                    )
                }
                is UpdateCheckResult.UpToDate -> _state.update {
                    it.copy(
                        checking = false,
                        toast = if (silent) null else "已是最新版本（v${BuildConfig.VERSION_NAME}）"
                    )
                }
                is UpdateCheckResult.Failed -> _state.update {
                    it.copy(
                        checking = false,
                        toast = if (silent) null else "检查更新失败：${result.message}"
                    )
                }
            }
        }
    }

    fun download() {
        val info = _state.value.info ?: return
        if (_state.value.downloading || _state.value.checking) return
        _state.update { it.copy(downloading = true, progress = 0f, error = null) }
        viewModelScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    repo.download(info) { p ->
                        _state.update { s -> s.copy(progress = p) }
                    }
                }
                val ok = withContext(Dispatchers.IO) { repo.signatureMatches(file) }
                if (!ok) {
                    withContext(Dispatchers.IO) { file.delete() }
                    _state.update {
                        it.copy(
                            downloading = false,
                            progress = 0f,
                            downloadedApk = null,
                            error = "安装包签名校验失败，已删除下载文件（请确认安装来源与当前应用一致）"
                        )
                    }
                    return@launch
                }
                _state.update {
                    it.copy(downloading = false, progress = 1f, downloadedApk = file, error = null)
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(downloading = false, error = e.message ?: "下载失败，请稍后重试")
                }
            }
        }
    }

    /** 安装已下载的 APK；尚未授予“安装未知应用”权限时先跳到系统设置。 */
    fun install() {
        val file = _state.value.downloadedApk ?: return
        if (!file.exists()) {
            _state.update { it.copy(downloadedApk = null, error = "安装包已不存在，请重新下载") }
            return
        }
        if (!repo.canInstallPackages()) {
            repo.openInstallPermissionSettings()
            _state.update { it.copy(toast = "请允许本应用“安装未知应用”，返回后再点一次“立即安装”") }
            return
        }
        if (!repo.install(file)) {
            _state.update { it.copy(toast = "无法启动系统安装器，请检查安装权限") }
        }
    }

    fun dismissDialog() {
        if (_state.value.downloading) return
        _state.update { it.copy(showDialog = false) }
    }

    fun clearToast() = _state.update { it.copy(toast = null) }
}
