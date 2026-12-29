package com.campus.assistant.ui.qzxy

import com.campus.assistant.data.qzxy.QzxyCrypto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BleScanRulesTest {

    @Test
    fun `matches accepts KLCXKJ-Water names case-insensitively`() {
        assertTrue(BleScanRules.matches("KLCXKJ-Water"))
        assertTrue(BleScanRules.matches("klcxkj-water"))
        assertTrue(BleScanRules.matches("KLCXKJ-Water-01"))
        assertTrue(BleScanRules.matches("  KLCXKJ-WATER  "))
        assertFalse(BleScanRules.matches("KLCXKJ-Shower"))
        assertFalse(BleScanRules.matches(""))
        assertFalse(BleScanRules.matches(null))
    }

    @Test
    fun `ble mac address is normalized into a 12 hex serial like qr code`() {
        // 参考项目 B：蓝牙设备地址传给服务端 device/info/mac 换取 snCode
        assertEquals("C47F0EDA85D8", QzxyCrypto.parseSnCode("C4:7F:0E:DA:85:D8"))
        assertEquals("C47F0EDA85D8", QzxyCrypto.parseSnCode("c4:7f:0e:da:85:d8"))
        assertEquals("C47F0EDA85D8", QzxyCrypto.parseSnCode("KLCXKJ-Water,M,C47F0EDA85D8"))
    }
}
