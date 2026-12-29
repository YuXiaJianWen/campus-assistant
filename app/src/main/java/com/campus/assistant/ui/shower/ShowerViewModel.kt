package com.campus.assistant.ui.shower

import android.app.Application
import com.campus.assistant.data.qzxy.DeviceKind
import com.campus.assistant.ui.usage.UsageUiState
import com.campus.assistant.ui.usage.UsageViewModel

// 洗澡页与饮水页共用同一套控制流程（见 ui/usage），这里保留洗澡模块的状态类型名以兼容已有引用。
typealias ShowerUiState = UsageUiState

class ShowerViewModel(app: Application) : UsageViewModel(app, DeviceKind.SHOWER)
