package com.campus.assistant.ui.water

import android.app.Application
import com.campus.assistant.data.qzxy.DeviceKind
import com.campus.assistant.ui.usage.UsageViewModel

class WaterViewModel(app: Application) : UsageViewModel(app, DeviceKind.WATER)
