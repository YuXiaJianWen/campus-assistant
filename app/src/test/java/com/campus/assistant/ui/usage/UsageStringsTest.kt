package com.campus.assistant.ui.usage

import com.campus.assistant.data.qzxy.DeviceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageStringsTest {

    @Test
    fun `shower and water use distinct wording`() {
        val shower = usageStrings(DeviceKind.SHOWER)
        val water = usageStrings(DeviceKind.WATER)

        assertEquals("洗澡", shower.headTitle)
        assertEquals("饮水", water.headTitle)
        assertEquals("扫码用水", shower.scanLabel)
        assertEquals("扫码接水", water.scanLabel)
        assertEquals("结束用水", shower.endButtonLabel)
        assertEquals("结束出水", water.endButtonLabel)
        assertEquals("已结束用水", shower.doneMessage)
        assertEquals("已结束出水", water.doneMessage)
        assertEquals("确认开启洗澡设备", shower.confirmTitle)
        assertEquals("确认开启饮水设备", water.confirmTitle)
        assertEquals("本次用水", shower.resultTitle)
        assertEquals("本次出水", water.resultTitle)
        assertNotEquals(shower.footer, water.footer)
    }

    @Test
    fun `all strings are non blank`() {
        DeviceKind.entries.forEach { kind ->
            val s = usageStrings(kind)
            listOf(
                s.headTitle, s.loginTitle, s.loginDescription, s.scanLabel,
                s.alreadyActiveMessage, s.closingProgress, s.openedMessage, s.resumedMessage,
                s.doneMessage, s.endedByServerMessage, s.endButtonLabel, s.elapsedLabel,
                s.resultTitle, s.confirmTitle, s.footer
            ).forEach { assertTrue(it.isNotBlank()) }
        }
    }
}
