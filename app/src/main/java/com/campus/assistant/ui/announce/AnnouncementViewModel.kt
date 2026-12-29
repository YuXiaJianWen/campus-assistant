package com.campus.assistant.ui.announce

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.campus.assistant.data.announce.Announcement
import com.campus.assistant.data.announce.AnnouncementReadStore
import com.campus.assistant.data.announce.AnnouncementRepository
import com.campus.assistant.data.announce.AnnouncementResult
import com.campus.assistant.data.announce.AnnouncementRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AnnouncementUiState(
    val loading: Boolean = false,
    val items: List<Announcement> = emptyList(),
    val readIds: Set<String> = emptySet(),
    val showPopup: Boolean = false,
    val showList: Boolean = false,
    val error: String? = null,
    val lastUpdatedAt: String = ""
)

class AnnouncementViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = AnnouncementRepository()
    private val store = AnnouncementReadStore(app)
    private val _state = MutableStateFlow(AnnouncementUiState())
    val state = _state.asStateFlow()

    private var lastAttemptAt = 0L

    /**
     * App 每次切到前台时调用（60 秒内不重复请求）：静默拉取公告，
     * 只有存在未读公告时才弹窗；失败不打扰用户。
     */
    fun checkOnOpen() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (_state.value.loading) return
        if (lastAttemptAt != 0L && now - lastAttemptAt < AUTO_INTERVAL_MS) return
        refresh(silent = true)
    }

    /** 打开“全部公告”列表并刷新。 */
    fun openList() {
        _state.update { it.copy(showList = true) }
        refresh(silent = false)
    }

    fun dismissList() {
        val ids = _state.value.items.map { it.id }
        store.markRead(ids)
        _state.update { it.copy(showList = false, showPopup = false, readIds = store.readIds()) }
    }

    /** 弹窗点“我知道了”：把当前所有未读标记为已读。 */
    fun dismissPopup() {
        val unread = _state.value.items.filter { it.id !in store.readIds() }.map { it.id }
        store.markRead(unread)
        _state.update { it.copy(showPopup = false, readIds = store.readIds()) }
    }

    fun retry() = refresh(silent = false)

    private fun refresh(silent: Boolean) {
        if (_state.value.loading) return
        lastAttemptAt = android.os.SystemClock.elapsedRealtime()
        _state.update { it.copy(loading = true) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { repo.fetch() }
            val now = System.currentTimeMillis()
            when (result) {
                is AnnouncementResult.Success -> {
                    val visible = AnnouncementRules.visible(result.doc.items, now)
                    val readIds = store.readIds()
                    val hasUnread = AnnouncementRules.unread(visible, readIds).isNotEmpty()
                    _state.update { s ->
                        s.copy(
                            loading = false,
                            items = visible,
                            readIds = readIds,
                            lastUpdatedAt = result.doc.updatedAt,
                            error = null,
                            showPopup = s.showPopup || (silent && hasUnread && !s.showList)
                        )
                    }
                }
                AnnouncementResult.Empty -> _state.update {
                    it.copy(
                        loading = false,
                        items = emptyList(),
                        error = if (silent) null else "暂无公告"
                    )
                }
                is AnnouncementResult.Failed -> _state.update {
                    it.copy(loading = false, error = result.message)
                }
            }
        }
    }

    private companion object {
        const val AUTO_INTERVAL_MS = 60_000L
    }
}
