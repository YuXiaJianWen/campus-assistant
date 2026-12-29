package com.campus.assistant.ui.electricity

/**
 * 易校园扫码登录页的用户提示文案（集中定义，便于修改和单元测试）。
 *
 * 背景：在易校园 App 内扫码并确认授权后，易校园的页面可能白屏或没有任何提示；
 * 此时只要直接切回本应用，本机回调服务就会收到授权结果并自动完成登录。
 */
object ElectricityQrGuide {
    const val TITLE = "使用易校园扫码登录"
    const val INTRO = "二维码在本机生成，授权结果也只在本机接收，登录态加密保存在本机，不上传第三方。"

    const val BLANK_NOTICE_TITLE = "扫码后易校园白屏或没提示？"
    const val BLANK_NOTICE_BODY =
        "这是正常现象。在易校园确认授权后，直接切回本应用即可，不用等易校园页面跳转，也不用重复扫码。"

    const val STEP_1 = "① 打开易校园 App 扫一扫上方二维码（同一台手机可先截图，再从相册识别）"
    const val STEP_2 = "② 在易校园中确认授权；页面白屏或没有任何提示时，不用等待"
    const val STEP_3 = "③ 直接切回本应用并保持本页打开，几秒内会自动登录并读取电费"

    const val VERIFYING = "已收到授权，正在登录易校园，请稍候…"
    const val RETURNED = "已切回本应用，正在确认授权结果…"
    const val EXPIRED = "二维码已过期，请重新生成二维码"
    const val IDLE_HINT = "提示：扫码后易校园可能白屏或没有提示，直接切回本应用即可完成登录。"

    /** 等待扫码时显示的倒计时文案。 */
    fun waitingText(minutes: Int, seconds: Int): String = "等待扫码授权… 剩余 %d:%02d".format(minutes, seconds)
}
