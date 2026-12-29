package com.campus.assistant.ui.water

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlipayLauncherTest {

    @Test
    fun miniAppIdIsTheVerifiedQuzhiCampusMiniProgram() {
        assertEquals("2018090661238647", AlipayLauncher.MINI_APP_ID)
    }

    @Test
    fun miniUriOpensQuzhiMiniProgramHomeWithoutGuessedPage() {
        assertEquals(
            "alipays://platformapi/startapp?appId=2018090661238647",
            AlipayLauncher.MINI_URI
        )
        assertTrue(AlipayLauncher.MINI_URI.startsWith("alipays://platformapi/startapp?appId="))
        assertFalse(AlipayLauncher.MINI_URI.contains("page="))
        assertFalse(AlipayLauncher.MINI_URI.contains("saId=10000007"))
    }

    @Test
    fun alipayPackageAndHomeUriStayStable() {
        assertEquals("com.eg.android.AlipayGphone", AlipayLauncher.ALIPAY_PACKAGE)
        assertEquals("alipays://platformapi/startapp", AlipayLauncher.HOME_URI)
    }
}
