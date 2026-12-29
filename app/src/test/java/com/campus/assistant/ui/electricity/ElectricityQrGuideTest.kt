package com.campus.assistant.ui.electricity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ElectricityQrGuideTest {

    @Test
    fun `blank screen notice tells user to return to our app`() {
        assertTrue(ElectricityQrGuide.BLANK_NOTICE_TITLE.contains("白屏"))
        assertTrue(ElectricityQrGuide.BLANK_NOTICE_BODY.contains("正常现象"))
        assertTrue(ElectricityQrGuide.BLANK_NOTICE_BODY.contains("切回本应用"))
        assertTrue(ElectricityQrGuide.BLANK_NOTICE_BODY.contains("不用重复扫码"))
    }

    @Test
    fun `steps cover scan confirm and return`() {
        assertTrue(ElectricityQrGuide.STEP_1.contains("易校园"))
        assertTrue(ElectricityQrGuide.STEP_1.contains("截图"))
        assertTrue(ElectricityQrGuide.STEP_2.contains("确认授权"))
        assertTrue(ElectricityQrGuide.STEP_2.contains("不用等待"))
        assertTrue(ElectricityQrGuide.STEP_3.contains("切回本应用"))
        assertTrue(ElectricityQrGuide.STEP_3.contains("自动登录"))
    }

    @Test
    fun `idle hint warns about blank screen before generating qr`() {
        assertTrue(ElectricityQrGuide.IDLE_HINT.contains("白屏"))
        assertTrue(ElectricityQrGuide.IDLE_HINT.contains("切回本应用"))
    }

    @Test
    fun `returning from scan shows confirming status`() {
        assertTrue(ElectricityQrGuide.RETURNED.contains("已切回本应用"))
        assertTrue(ElectricityQrGuide.RETURNED.contains("确认授权结果"))
        assertTrue(ElectricityQrGuide.VERIFYING.contains("已收到授权"))
    }

    @Test
    fun `waiting text formats countdown`() {
        assertEquals("等待扫码授权… 剩余 4:05", ElectricityQrGuide.waitingText(4, 5))
        assertEquals("等待扫码授权… 剩余 0:00", ElectricityQrGuide.waitingText(0, 0))
    }

    @Test
    fun `expired message asks to regenerate`() {
        assertTrue(ElectricityQrGuide.EXPIRED.contains("已过期"))
        assertTrue(ElectricityQrGuide.EXPIRED.contains("重新生成"))
    }
}
