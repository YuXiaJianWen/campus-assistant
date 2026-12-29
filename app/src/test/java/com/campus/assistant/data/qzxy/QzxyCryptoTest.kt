package com.campus.assistant.data.qzxy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QzxyCryptoTest {

    @Test
    fun `encryptPassword matches MD5 last 10 uppercase`() {
        // MD5("123456") = e10adc3949ba59abbe56e057f20f883e → 后 10 位大写
        assertEquals("57F20F883E", QzxyCrypto.encryptPassword("123456"))
        assertEquals(10, QzxyCrypto.encryptPassword("anything").length)
        assertEquals("e10adc3949ba59abbe56e057f20f883e", QzxyCrypto.md5Hex("123456"))
    }

    @Test
    fun `parseSnCode extracts the last comma part and normalizes hex`() {
        assertEquals("C47F0EDA85D8", QzxyCrypto.parseSnCode("KLCXKJ-Water,M,C47F0EDA85D8"))
        assertEquals("C47F0EDA85D8", QzxyCrypto.parseSnCode("KLCXKJ-Water,M,c47f0eda85d8"))
        assertEquals("C47F0EDA85D8", QzxyCrypto.parseSnCode("  C47F0EDA85D8  "))
        assertEquals("C47F0EDA85D8", QzxyCrypto.parseSnCode("KLCXKJ-Water,M,:C47F0EDA85D8"))
    }

    @Test
    fun `parseSnCode rejects invalid payloads`() {
        assertNull(QzxyCrypto.parseSnCode(null))
        assertNull(QzxyCrypto.parseSnCode(""))
        assertNull(QzxyCrypto.parseSnCode("https://example.com/abc"))
        assertNull(QzxyCrypto.parseSnCode("KLCXKJ-Water,M,XYZ"))
        assertNull(QzxyCrypto.parseSnCode("KLCXKJ-Water,M,C47F0EDA85D"))
    }
}
