package com.campus.assistant.data.electricity

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL

class ElectricityQrServerTest {

    private lateinit var server: ElectricityQrServer

    @Before
    fun setUp() {
        server = ElectricityQrServer(preferredPort = 0)
        assertTrue(server.start())
        assertTrue(server.boundPort > 0)
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun get(path: String): Pair<Int, String> {
        val url = URL("http://127.0.0.1:${server.boundPort}$path")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 3000
            readTimeout = 3000
        }
        val code = conn.responseCode
        val stream = if (code < 400) conn.inputStream else conn.errorStream
        val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        conn.disconnect()
        return code to body
    }

    @Test
    fun `health probe responds 200 without consuming pending token`() {
        val token = ElectricityQrAuth.newToken()
        val deferred = server.begin(token)
        val (code, body) = get("/electricity-monitor/qr/health")
        assertEquals(200, code)
        assertTrue(body.contains("服务正常"))
        assertFalse(deferred.isCompleted)
    }

    @Test
    fun `unknown path returns 404`() {
        val (code, _) = get("/other")
        assertEquals(404, code)
    }

    @Test
    fun `callback with matching token and ymCode completes deferred`() = runBlocking {
        val token = ElectricityQrAuth.newToken()
        val deferred = server.begin(token)
        val (code, body) = get(
            "/electricity-monitor/qr/callback/$token?ymCode=CODE1&authType=2&platform=android&schoolCode=13256"
        )
        assertEquals(200, code)
        assertTrue(body.contains("授权已收到"))
        val cb = withTimeout(2000) { deferred.await() }
        assertEquals("CODE1", cb.code)
        assertEquals("2", cb.authType)
        assertEquals("android", cb.platform)
        assertEquals("13256", cb.schoolCode)
    }

    @Test
    fun `callback falls back to code param when ymCode missing`() = runBlocking {
        val token = ElectricityQrAuth.newToken()
        val deferred = server.begin(token)
        val (code, _) = get("/electricity-monitor/qr/callback/$token?code=CODE2")
        assertEquals(200, code)
        val cb = withTimeout(2000) { deferred.await() }
        assertEquals("CODE2", cb.code)
        assertEquals("", cb.authType)
    }

    @Test
    fun `wrong token returns 410 and keeps pending flow alive`() = runBlocking {
        val token = ElectricityQrAuth.newToken()
        val deferred = server.begin(token)
        val (badCode, badBody) = get("/electricity-monitor/qr/callback/wrong-token?ymCode=X")
        assertEquals(410, badCode)
        assertTrue(badBody.contains("二维码已失效"))
        assertFalse(deferred.isCompleted)

        val (goodCode, _) = get("/electricity-monitor/qr/callback/$token?ymCode=OK")
        assertEquals(200, goodCode)
        assertEquals("OK", withTimeout(2000) { deferred.await() }.code)
    }

    @Test
    fun `cancelled flow rejects late callback with 410`() {
        val token = ElectricityQrAuth.newToken()
        server.begin(token)
        server.cancel()
        val (code, _) = get("/electricity-monitor/qr/callback/$token?ymCode=X")
        assertEquals(410, code)
    }

    @Test
    fun `callback without code fails the deferred`() = runBlocking {
        val token = ElectricityQrAuth.newToken()
        val deferred = server.begin(token)
        val (code, body) = get("/electricity-monitor/qr/callback/$token")
        assertEquals(200, code)
        assertTrue(body.contains("授权未完成"))
        val failed = runCatching { withTimeout(2000) { deferred.await() } }.isFailure
        assertTrue(failed)
    }

    @Test
    fun `authorize url contains encoded callback url and app id`() {
        val token = ElectricityQrAuth.newToken()
        assertEquals(43, token.length)
        assertTrue(token.all { it.isLetterOrDigit() || it == '-' || it == '_' })
        val callback = ElectricityQrAuth.callbackUrl(6190, token)
        assertEquals("http://127.0.0.1:6190/electricity-monitor/qr/callback/$token", callback)
        val url = ElectricityQrAuth.authorizeUrl(callback)
        assertTrue(url.startsWith("https://auth.xiaofubao.com/authoriz/getCodeV2?"))
        assertTrue(url.contains("bindSkip=1"))
        assertTrue(url.contains("authType=2"))
        assertTrue(url.contains("ymAppId=${ElectricityQrAuth.YM_APP_ID}"))
        assertTrue(url.contains("callbackUrl=http%3A%2F%2F127.0.0.1%3A6190%2Felectricity-monitor%2Fqr%2Fcallback%2F$token"))
    }
}
