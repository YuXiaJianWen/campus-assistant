package com.campus.assistant.data.qzxy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WalletDataTest {

    @Test
    fun `money string takes precedence when numeric`() {
        assertEquals(3.5, WalletData(accountRealMoney = 1.0, accountGivenMoney = 2.0, money = "3.50").totalBalance!!, 0.0001)
    }

    @Test
    fun `falls back to real plus given when money missing or invalid`() {
        assertEquals(12.5, WalletData(accountRealMoney = 10.0, accountGivenMoney = 2.5, money = null).totalBalance!!, 0.0001)
        assertEquals(3.0, WalletData(accountRealMoney = 1.0, accountGivenMoney = 2.0, money = "bad").totalBalance!!, 0.0001)
        assertEquals(10.0, WalletData(accountRealMoney = 10.0, accountGivenMoney = null, money = " ").totalBalance!!, 0.0001)
    }

    @Test
    fun `returns null when all fields missing instead of zero`() {
        assertNull(WalletData().totalBalance)
    }
}
