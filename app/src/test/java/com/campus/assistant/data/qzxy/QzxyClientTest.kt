package com.campus.assistant.data.qzxy

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class QzxyClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: QzxyClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val okHttp = OkHttpClient.Builder().retryOnConnectionFailure(false).build()
        client = QzxyClient(server.url("/").toString().trimEnd('/'), okHttp = okHttp)
        client.setAuth(QzxyAuth(loginCode = "LC1", userId = "1001", accountId = "2002", projectId = "3003", telephone = "13800138000"))
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `login posts md5 password last 10 uppercase and parses data`() = runBlocking {
        server.enqueue(MockResponse().setBody(
            """{"success":true,"errorCode":0,"data":{"userId":1001,"telephone":"13800138000","loginCode":"NEWCODE","userAccount":{"projectId":3003,"accountId":2002,"userId":1001}}}"""
        ))
        val r = client.login("13800138000", "123456")
        assertTrue(r is ApiResult.Ok)
        r as ApiResult.Ok
        assertEquals("NEWCODE", r.data?.loginCode)
        assertEquals(2002L, r.data?.userAccount?.accountId)

        val req = server.takeRequest()
        assertEquals("/user/login", req.path)
        assertEquals("POST", req.method)
        val body = req.body.readUtf8()
        assertTrue(body.contains("telephone=13800138000"))
        assertTrue(body.contains("password=57F20F883E"))
        assertTrue(body.contains("phoneSystem=android"))
        assertTrue(body.contains("version=6.5.24"))
        assertTrue(body.contains("type=0"))
        // 登录请求不应携带鉴权参数
        assertFalse(body.contains("loginCode="))
    }

    @Test
    fun `downRate posts form with auth params and parses order`() = runBlocking {
        server.enqueue(MockResponse().setBody(
            """{"success":true,"errorCode":0,"data":{"orderNo":"ORD1","autoDisConTime":300}}"""
        ))
        val r = client.downRate("C47F0EDA85D8")
        assertTrue(r is ApiResult.Ok)
        r as ApiResult.Ok
        assertEquals("ORD1", r.data?.orderNo)
        assertEquals(300, r.data?.autoDisConTime)

        val req = server.takeRequest()
        assertEquals("/order/tcpDevice/downRate/rateOrder", req.path)
        val body = req.body.readUtf8()
        assertTrue(body.contains("xfModel=0"))
        assertTrue(body.contains("snCode=C47F0EDA85D8"))
        assertTrue(body.contains("loginCode=LC1"))
        assertTrue(body.contains("userId=1001"))
        assertTrue(body.contains("accountId=2002"))
        assertTrue(body.contains("projectId=3003"))
        assertTrue(body.contains("telPhone=13800138000"))
        assertTrue(body.contains("phoneSystem=android"))
        assertTrue(body.contains("version=6.5.24"))
    }

    @Test
    fun `wallet sends auth params as query string`() = runBlocking {
        server.enqueue(MockResponse().setBody(
            """{"success":true,"errorCode":0,"data":{"accountRealMoney":12.5,"accountGivenMoney":0,"money":"12.50"}}"""
        ))
        val r = client.wallet()
        assertTrue(r is ApiResult.Ok)
        r as ApiResult.Ok
        assertEquals(12.5, r.data!!.accountRealMoney!!, 0.0001)
        assertEquals("12.50", r.data!!.money)
        assertEquals(12.5, r.data!!.totalBalance!!, 0.0001)

        val req = server.takeRequest()
        assertEquals("GET", req.method)
        val url = req.requestUrl!!
        assertEquals("/account/wallet", url.encodedPath)
        assertEquals("LC1", url.queryParameter("loginCode"))
        assertEquals("1001", url.queryParameter("userId"))
        assertEquals("13800138000", url.queryParameter("telephone"))
        assertEquals("android", url.queryParameter("phoneSystem"))
        assertEquals("6.5.24", url.queryParameter("version"))
    }

    @Test
    fun `queryUsing keeps data when errorCode is 307`() = runBlocking {
        server.enqueue(MockResponse().setBody(
            """{"success":false,"errorCode":307,"errorMessage":"设备正在使用中","data":{"orderNo":"ORD9","snCode":"C47F0EDA85D8","isOwner":true}}"""
        ))
        val r = client.queryUsing("C47F0EDA85D8")
        assertTrue(r is ApiResult.Ok)
        r as ApiResult.Ok
        assertEquals(307, r.code)
        assertEquals("ORD9", r.data?.orderNo)

        val req = server.takeRequest()
        assertEquals("/order/tcpDevice/query/rateOrder/using", req.path)
        val body = req.body.readUtf8()
        assertTrue(body.contains("snCode=C47F0EDA85D8"))
        assertTrue(body.contains("xfModel=0"))
    }

    @Test
    fun `business error returns Err with server message and code`() = runBlocking {
        server.enqueue(MockResponse().setBody(
            """{"success":false,"errorCode":12,"errorMessage":"余额不足，请充值"}"""
        ))
        val r = client.downRate("C47F0EDA85D8")
        assertTrue(r is ApiResult.Err)
        r as ApiResult.Err
        assertEquals(12, r.code)
        assertEquals("余额不足，请充值", r.message)
        assertFalse(r.authExpired)
        assertFalse(r.network)
    }

    @Test
    fun `http 401 is treated as auth expired`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody(
            """{"success":false,"errorCode":5,"errorMessage":"登录失效，请重新登录"}"""
        ))
        val r = client.wallet()
        assertTrue(r is ApiResult.Err)
        r as ApiResult.Err
        assertTrue(r.authExpired)
    }

    @Test
    fun `non json body returns format error`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(502).setBody("<html>bad gateway</html>"))
        val r = client.wallet()
        assertTrue(r is ApiResult.Err)
        r as ApiResult.Err
        assertTrue(r.message.contains("格式异常"))
        assertFalse(r.authExpired)
        assertFalse(r.network)
    }

    @Test
    fun `network failure returns Err with network flag`() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        val r = client.wallet()
        assertTrue(r is ApiResult.Err)
        r as ApiResult.Err
        assertTrue(r.network)
        assertFalse(r.authExpired)
    }

    @Test
    fun `bill list parses consumeBillDTO items`() = runBlocking {
        server.enqueue(MockResponse().setBody(
            """{"success":true,"errorCode":0,"data":[{"consumeBillDTO":{"orderId":"ORD1","consumeDate":"2026-12-29 10:00:00","consumeMoney":"0.08","description":"洗澡"}}]}"""
        ))
        val r = client.billList("2026-12")
        assertTrue(r is ApiResult.Ok)
        r as ApiResult.Ok
        assertEquals(1, r.data?.size)
        assertEquals("ORD1", r.data?.first()?.consumeBillDTO?.orderId)
        assertEquals("0.08", r.data?.first()?.consumeBillDTO?.consumeMoney)

        val req = server.takeRequest()
        val url = req.requestUrl!!
        assertEquals("/order/query/account/bill/list", url.encodedPath)
        assertEquals("2026-12", url.queryParameter("month"))
        assertEquals("2", url.queryParameter("billRequestType"))
        assertEquals("LC1", url.queryParameter("loginCode"))
    }

    @Test
    fun `missing auth returns auth expired without sending request`() = runBlocking {
        val anon = QzxyClient(server.url("/").toString().trimEnd('/'), okHttp = OkHttpClient.Builder().build())
        val r = anon.wallet()
        assertTrue(r is ApiResult.Err)
        r as ApiResult.Err
        assertTrue(r.authExpired)
        assertNull(server.takeRequest(50, java.util.concurrent.TimeUnit.MILLISECONDS))
        assertNotNull(r.message)
    }
}
