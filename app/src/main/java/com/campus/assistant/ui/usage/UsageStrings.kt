package com.campus.assistant.ui.usage

import com.campus.assistant.data.qzxy.DeviceKind

/** 洗澡 / 饮水两个页面共用的控制流程里需要随设备类别变化的文案。 */
data class UsageStrings(
    val headTitle: String,
    val loginTitle: String,
    val loginDescription: String,
    val scanLabel: String,
    val alreadyActiveMessage: String,
    val closingProgress: String,
    val openedMessage: String,
    val resumedMessage: String,
    val doneMessage: String,
    val endedByServerMessage: String,
    val endButtonLabel: String,
    val elapsedLabel: String,
    val resultTitle: String,
    val confirmTitle: String,
    val footer: String
)

fun usageStrings(kind: DeviceKind): UsageStrings = when (kind) {
    DeviceKind.SHOWER -> UsageStrings(
        headTitle = "洗澡",
        loginTitle = "趣智校园 · 洗澡",
        loginDescription = "使用你在学校趣智校园的账号登录，用于快捷开启/结束洗澡设备。",
        scanLabel = "扫码用水",
        alreadyActiveMessage = "该设备已在用水中，可直接点击“结束用水”",
        closingProgress = "正在结束用水…",
        openedMessage = "已开启，正在出水",
        resumedMessage = "检测到该设备上有你的进行中订单，已恢复显示（未重复开启）",
        doneMessage = "已结束用水",
        endedByServerMessage = "已通过服务器状态核对：用水已结束",
        endButtonLabel = "结束用水",
        elapsedLabel = "已用水",
        resultTitle = "本次用水",
        confirmTitle = "确认开启洗澡设备",
        footer = "扫码或蓝牙搜索附近洗澡设备，开启前会显示设备信息供你确认。"
    )
    DeviceKind.WATER -> UsageStrings(
        headTitle = "饮水",
        loginTitle = "趣智校园 · 饮水",
        loginDescription = "使用你在学校趣智校园的账号登录，用于快捷开启/结束饮水设备。",
        scanLabel = "扫码接水",
        alreadyActiveMessage = "该设备已在用水中，可直接点击“结束出水”",
        closingProgress = "正在结束出水…",
        openedMessage = "已开启，正在出水",
        resumedMessage = "检测到该设备上有你的进行中订单，已恢复显示（未重复开启）",
        doneMessage = "已结束出水",
        endedByServerMessage = "已通过服务器状态核对：出水已结束",
        endButtonLabel = "结束出水",
        elapsedLabel = "已用",
        resultTitle = "本次出水",
        confirmTitle = "确认开启饮水设备",
        footer = "扫码或蓝牙搜索附近饮水设备，开启前会显示设备信息供你确认。"
    )
}
