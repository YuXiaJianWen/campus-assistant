package com.campus.assistant.data.electricity

import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.URLDecoder

class ElectricityClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: ElectricityClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val okHttp = OkHttpClient.Builder().retryOnConnectionFailure(false).build()
        client = ElectricityClient(server.url("/").toString().trimEnd('/'), okHttp = okHttp)
        client.setCredential(ElecCredential(shiroJid = "SH1", ymId = "YM1"))
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun formField(body: String, name: String): String {
        return body.split("&").first { it.startsWith("$name=") }.substringAfter("=")
            .let { URLDecoder.decode(it, "UTF-8") }
    }

    @Test
    fun `queryAreas posts params json with platform ymId and shiroJID cookie`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"success":true,"data":{"rows":[{"id":"A1","areaName":"南校区"},{"areaId":"A2","areaName":"东校区"}]}}"""
            )
        )
        val r = client.queryAreas()
        assertTrue(r is ElecResult.Ok)
        val list = (r as ElecResult.Ok).data
        assertEquals(listOf("A1", "A2"), list.map { it.code })
        assertEquals(listOf("南校区", "东校区"), list.map { it.name })

        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/app/electric/queryArea", req.requestUrl!!.encodedPath)
        assertEquals("shiroJID=SH1", req.getHeader("Cookie"))
        assertEquals("YUNMA_APP", req.getHeader("User-Agent"))
        val url = req.requestUrl!!
        assertEquals("YUNMA_APP", url.queryParameter("platform"))
        assertEquals("YM1", url.queryParameter("ymId"))
        assertEquals("1", url.queryParameter("type"))
        assertEquals(0L, req.bodySize)
    }

    @Test
    fun `queryAreas returns error when rows missing`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"success":true,"data":{}}"""))
        val r = client.queryAreas()
        assertTrue(r is ElecResult.Err)
        assertEquals("易校园位置接口响应缺少 rows 列表。", (r as ElecResult.Err).message)
    }

    @Test
    fun `querySurplus parses standard response`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"success":true,"data":{"surplus":"12.50","amount":"100.00","displayRoomName":"东1-101"}}"""
            )
        )
        val room = ElecRoom(areaId = "A1", buildingCode = "B1", floorCode = "F1", roomCode = "101", roomName = "101")
        val r = client.querySurplus(room)
        assertTrue(r is ElecResult.Ok)
        val d = (r as ElecResult.Ok).data
        assertEquals("12.5", d.value)
        assertEquals("100", d.balance)
        assertEquals("东1-101", d.roomName)

        val req = server.takeRequest()
        assertEquals("/app/electric/queryRoomSurplus", req.requestUrl!!.encodedPath)
        val url = req.requestUrl!!
        assertEquals("A1", url.queryParameter("areaId"))
        assertEquals("B1", url.queryParameter("buildingCode"))
        assertEquals("F1", url.queryParameter("floorCode"))
        assertEquals("101", url.queryParameter("roomCode"))
        assertEquals("YUNMA_APP", url.queryParameter("platform"))
        assertEquals("YM1", url.queryParameter("ymId"))
    }

    @Test
    fun `querySurplus falls back to ISIMS with data form field`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"success":false,"message":"房间信息不存在"}"""))
        server.enqueue(
            MockResponse().setBody(
                """{"success":true,"data":{"surplusList":[{"mdname":"电表","surplus":"7.5","amount":"20"}],"totalSocAmount":"12.5"}}"""
            )
        )
        val room = ElecRoom(areaId = "A1", buildingCode = "B1", floorCode = "F1", roomCode = "101", roomName = "101")
        val r = client.querySurplus(room)
        assertTrue(r is ElecResult.Ok)
        val d = (r as ElecResult.Ok).data
        assertEquals("7.5", d.value)
        assertEquals("12.5", d.balance)

        val first = server.takeRequest()
        assertEquals("/app/electric/queryRoomSurplus", first.requestUrl!!.encodedPath)
        val second = server.takeRequest()
        assertEquals("/app/electric/queryISIMSRoomSurplus", second.requestUrl!!.encodedPath)
        val body = second.body.readUtf8()
        assertEquals("101", formField(body, "roomCode"))
        assertEquals("YUNMA_APP", formField(body, "platform"))
        assertEquals("A1", formField(body, "areaId"))
        assertEquals("YM1", formField(body, "ymId"))
    }

    @Test
    fun `querySurplus does not fall back for other errors`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"success":false,"message":"系统繁忙"}"""))
        val room = ElecRoom(areaId = "A1", buildingCode = "B1", floorCode = "F1", roomCode = "101")
        val r = client.querySurplus(room)
        assertTrue(r is ElecResult.Err)
        assertEquals("易校园接口调用失败：系统繁忙", (r as ElecResult.Err).message)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `http 401 and statusCode 204 are reported as expired`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("unauthorized"))
        val r1 = client.queryAreas()
        assertTrue(r1 is ElecResult.Err)
        assertTrue((r1 as ElecResult.Err).authExpired)

        server.enqueue(MockResponse().setBody("""{"success":false,"statusCode":204,"message":"登录已失效"}"""))
        val r2 = client.queryAreas()
        assertTrue(r2 is ElecResult.Err)
        assertTrue((r2 as ElecResult.Err).authExpired)
    }

    @Test
    fun `rotated shiroJID cookie updates credential and notifies callback`() = runBlocking {
        var refreshed: String? = null
        client.onCredentialRefreshed = { refreshed = it }
        server.enqueue(
            MockResponse()
                .setHeader("Set-Cookie", "shiroJID=SH2; Path=/; HttpOnly")
                .setBody("""{"success":true,"data":{"rows":[]}}""")
        )
        val r = client.queryAreas()
        assertTrue(r is ElecResult.Ok)
        assertEquals("SH2", refreshed)
        assertEquals("SH2", client.credential()!!.shiroJid)
    }

    @Test
    fun `network failure is flagged and not retried`() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        val r = client.queryAreas()
        assertTrue(r is ElecResult.Err)
        assertTrue((r as ElecResult.Err).network)
    }

    @Test
    fun `api call without credential reports auth expired`() = runBlocking {
        client.clearCredential()
        val r = client.queryAreas()
        assertTrue(r is ElecResult.Err)
        assertTrue((r as ElecResult.Err).authExpired)
        assertEquals("易校园未登录，请先登录", (r as ElecResult.Err).message)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `exchangeAuthorizationCode follows app redirect and creates credential from shiroJID cookie`() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.method == "GET" && request.path == "/app" -> MockResponse()
                    .setResponseCode(302)
                    .setHeader("Location", "/app/login?redirect=x")
                    .setHeader("Set-Cookie", "JSESSIONID=J1; Path=/app")

                request.method == "GET" && request.path == "/app/login?redirect=x" -> MockResponse()
                    .setResponseCode(200)
                    .setHeader("Set-Cookie", "SESSION=abc; Path=/app")
                    .setBody("<html>ok</html>")

                request.method == "POST" && request.path == "/app/login/getUser4Authorize" -> MockResponse()
                    .setResponseCode(200)
                    .setHeader("Set-Cookie", "shiroJID=N1; Path=/app")
                    .setBody("""{"success":true,"data":{"ymId":"Y1"}}""")

                else -> MockResponse().setResponseCode(404)
            }
        }

        val r = client.exchangeAuthorizationCode(code = "C1", authType = "2", platform = "android", schoolCode = "13256")
        assertTrue(r is ElecResult.Ok)
        val cred = (r as ElecResult.Ok).data
        assertEquals("N1", cred.shiroJid)
        assertEquals("Y1", cred.ymId)

        val getApp = server.takeRequest()
        assertEquals("/app", getApp.path)
        assertTrue(getApp.getHeader("User-Agent")!!.contains("YUNMA_APP"))
        val follow = server.takeRequest()
        assertEquals("/app/login?redirect=x", follow.path)
        val post = server.takeRequest()
        assertEquals("/app/login/getUser4Authorize", post.path)
        assertNotNull(post.getHeader("Cookie"))
        assertTrue(post.getHeader("Cookie")!!.contains("JSESSIONID=J1"))
        val body = post.body.readUtf8()
        assertTrue(body.contains("code=C1"))
        assertTrue(body.contains("authType=2"))
        assertTrue(body.contains("platform=android"))
        assertTrue(body.contains("schoolCode=13256"))
    }

    @Test
    fun `exchangeAuthorizationCode reports failure when shiroJID missing`() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.method == "GET" -> MockResponse().setResponseCode(200).setBody("ok")
                else -> MockResponse().setResponseCode(200).setBody("""{"success":true,"data":{"ymId":"Y1"}}""")
            }
        }
        val r = client.exchangeAuthorizationCode(code = "C1")
        assertTrue(r is ElecResult.Err)
        assertEquals("扫码授权成功，但未建立 shiroJID 会话，请刷新二维码重试", (r as ElecResult.Err).message)
    }
}
