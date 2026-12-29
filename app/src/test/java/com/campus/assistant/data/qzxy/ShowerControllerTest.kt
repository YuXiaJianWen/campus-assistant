package com.campus.assistant.data.qzxy

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShowerControllerTest {

    private class FakeApi : QzxyApi {
        var onWallet: () -> ApiResult<WalletData> = { ApiResult.Ok(WalletData(10.0)) }
        var onQueryUsing: (String) -> ApiResult<OrderStatus> = { ApiResult.Ok(null) }
        var onDownRate: (String) -> ApiResult<DownRateResult> = { ApiResult.Ok(null) }
        var onDownRateResult: (String) -> ApiResult<DownRateResult> = { ApiResult.Ok(null) }
        var onCloseOrder: (String, String) -> ApiResult<DownRateResult> = { _, _ -> ApiResult.Ok(null) }
        var onCloseOrderResult: (String, String) -> ApiResult<DownRateResult> = { _, _ -> ApiResult.Ok(DownRateResult(state = 0)) }
        var onBillList: (String) -> ApiResult<List<BillItem>> = { ApiResult.Ok(emptyList()) }

        var downRateCalls = 0
        var downRateResultCalls = 0
        var closeOrderCalls = 0
        var closeOrderResultCalls = 0
        var queryUsingCalls = 0
        var billListCalls = 0

        override suspend fun wallet(): ApiResult<WalletData> {
            return onWallet()
        }

        override suspend fun queryUsing(snCode: String): ApiResult<OrderStatus> {
            queryUsingCalls++
            return onQueryUsing(snCode)
        }

        override suspend fun downRate(snCode: String): ApiResult<DownRateResult> {
            downRateCalls++
            return onDownRate(snCode)
        }

        override suspend fun downRateResult(snCode: String): ApiResult<DownRateResult> {
            downRateResultCalls++
            return onDownRateResult(snCode)
        }

        override suspend fun closeOrder(snCode: String, orderNo: String): ApiResult<DownRateResult> {
            closeOrderCalls++
            return onCloseOrder(snCode, orderNo)
        }

        override suspend fun closeOrderResult(snCode: String, orderNo: String): ApiResult<DownRateResult> {
            closeOrderResultCalls++
            return onCloseOrderResult(snCode, orderNo)
        }

        override suspend fun billList(month: String): ApiResult<List<BillItem>> {
            billListCalls++
            return onBillList(month)
        }
    }

    private class FakeLocal : ShowerLocal {
        var list: List<ActiveOrder> = emptyList()
        override fun activeOrders(): List<ActiveOrder> = list
        override fun saveActiveOrders(list: List<ActiveOrder>) {
            this.list = list
        }
    }

    private class Harness {
        val api = FakeApi()
        val local = FakeLocal()
        var now = 0L
        val controller = ShowerController(api, local, clock = { now }, sleep = { now += it })
    }

    @Test
    fun `open resumes own active order without sending downRate again`() = runBlocking {
        val h = Harness()
        h.api.onQueryUsing = { ApiResult.Ok(OrderStatus(orderNo = "O1", isOwner = true), code = 307) }
        val out = h.controller.open("SN1", "1号浴室", 20.0)
        assertTrue(out is OpenOutcome.Resumed)
        assertEquals("O1", (out as OpenOutcome.Resumed).orderNo)
        assertEquals(0, h.api.downRateCalls)
        assertEquals(1, h.local.list.size)
        assertEquals("O1", h.local.list[0].orderNo)
    }

    @Test
    fun `open reports in use by others and never sends downRate`() = runBlocking {
        val h = Harness()
        h.api.onQueryUsing = { ApiResult.Ok(OrderStatus(orderNo = "O1", isOwner = false), code = 307) }
        val out = h.controller.open("SN1")
        assertTrue(out is OpenOutcome.InUseByOthers)
        assertEquals(0, h.api.downRateCalls)
        assertTrue(h.local.list.isEmpty())
    }

    @Test
    fun `open treats 307 without order details as in use`() = runBlocking {
        val h = Harness()
        h.api.onQueryUsing = { ApiResult.Ok(null, code = 307) }
        val out = h.controller.open("SN1")
        assertTrue(out is OpenOutcome.InUseByOthers)
        assertEquals(0, h.api.downRateCalls)
    }

    @Test
    fun `open polls downRateResult until opened`() = runBlocking {
        val h = Harness()
        h.api.onQueryUsing = { ApiResult.Ok(null) }
        h.api.onDownRate = { ApiResult.Ok(null) }
        var poll = 0
        h.api.onDownRateResult = {
            poll++
            if (poll < 3) ApiResult.Ok(DownRateResult(state = 1)) else ApiResult.Ok(DownRateResult(state = 0, orderNo = "O2", autoDisConTime = 300))
        }
        val out = h.controller.open("SN2")
        assertTrue(out is OpenOutcome.Opened)
        out as OpenOutcome.Opened
        assertEquals("O2", out.orderNo)
        assertEquals(300, out.autoDisconSec)
        assertEquals(1, h.api.downRateCalls)
        assertEquals(3, h.api.downRateResultCalls)
        assertEquals("O2", h.local.list.single().orderNo)
    }

    @Test
    fun `open uses direct orderNo from downRate response`() = runBlocking {
        val h = Harness()
        h.api.onDownRate = { ApiResult.Ok(DownRateResult(orderNo = "O3", autoDisConTime = 120)) }
        val out = h.controller.open("SN3")
        assertTrue(out is OpenOutcome.Opened)
        out as OpenOutcome.Opened
        assertEquals("O3", out.orderNo)
        assertEquals(120, out.autoDisconSec)
        assertEquals(0, h.api.downRateResultCalls)
        assertEquals("O3", h.local.list.single().orderNo)
    }

    @Test
    fun `open network error returns Unknown and never re-sends downRate`() = runBlocking {
        val h = Harness()
        h.api.onDownRate = { ApiResult.Err("网络异常，请检查网络后重试", network = true) }
        val out = h.controller.open("SN4")
        assertTrue(out is OpenOutcome.Unknown)
        assertEquals(1, h.api.downRateCalls)
        assertEquals(0, h.api.downRateResultCalls)
        assertTrue(h.local.list.isEmpty())
    }

    @Test
    fun `open business failure returns server message`() = runBlocking {
        val h = Harness()
        h.api.onDownRate = { ApiResult.Err("余额不足，请充值", code = 12) }
        val out = h.controller.open("SN5")
        assertTrue(out is OpenOutcome.Failed)
        assertEquals("余额不足，请充值", (out as OpenOutcome.Failed).message)
        assertEquals(1, h.api.downRateCalls)
    }

    @Test
    fun `open polling never confirmed returns Unknown after budget`() = runBlocking {
        val h = Harness()
        h.api.onDownRate = { ApiResult.Ok(null) }
        h.api.onDownRateResult = { ApiResult.Ok(DownRateResult(state = 1)) }
        val out = h.controller.open("SN6")
        assertTrue(out is OpenOutcome.Unknown)
        assertEquals(1, h.api.downRateCalls)
        assertTrue(h.api.downRateResultCalls in 1..9)
        assertTrue(h.local.list.isEmpty())
    }

    @Test
    fun `close sends closeOrder once and settles amount from bill by order id`() = runBlocking {
        val h = Harness()
        h.local.list = listOf(ActiveOrder(snCode = "SN1", orderNo = "O1", startedAt = 1000L))
        h.now = 2000L
        h.api.onBillList = {
            ApiResult.Ok(
                listOf(
                    BillItem(BillDTO(orderId = "OTHER", consumeMoney = "9.99", consumeDate = "2026-12-29 10:00:00")),
                    BillItem(BillDTO(orderId = "O1", consumeMoney = "0.08", consumeDate = "2026-12-29 10:05:00"))
                )
            )
        }
        val out = h.controller.close("SN1")
        assertTrue(out is CloseOutcome.Closed)
        out as CloseOutcome.Closed
        assertEquals(1000L, out.startTimeMs)
        assertEquals(0.08, out.amount!!, 0.0001)
        assertEquals(1, h.api.closeOrderCalls)
        assertTrue(h.local.list.isEmpty())
    }

    @Test
    fun `close network error returns Unknown keeps local order and does not resend`() = runBlocking {
        val h = Harness()
        h.local.list = listOf(ActiveOrder(snCode = "SN1", orderNo = "O1", startedAt = 1000L))
        h.api.onCloseOrder = { _, _ -> ApiResult.Err("网络异常", network = true) }
        val out = h.controller.close("SN1")
        assertTrue(out is CloseOutcome.Unknown)
        assertEquals(1, h.api.closeOrderCalls)
        assertEquals(0, h.api.closeOrderResultCalls)
        assertEquals(1, h.local.list.size)
    }

    @Test
    fun `close without local order queries server and clears when no active order`() = runBlocking {
        val h = Harness()
        h.local.list = listOf(ActiveOrder(snCode = "SN1", orderNo = "", startedAt = 500L))
        h.api.onQueryUsing = { ApiResult.Ok(null) }
        val out = h.controller.close("SN1")
        assertTrue(out is CloseOutcome.Closed)
        assertEquals(0, h.api.closeOrderCalls)
        assertTrue(h.local.list.isEmpty())
    }

    @Test
    fun `close business error proceeds when server shows no active order`() = runBlocking {
        val h = Harness()
        h.local.list = listOf(ActiveOrder(snCode = "SN1", orderNo = "O1", startedAt = 1000L))
        h.api.onCloseOrder = { _, _ -> ApiResult.Err("订单不存在") }
        h.api.onQueryUsing = { ApiResult.Ok(null) }
        val out = h.controller.close("SN1")
        assertTrue(out is CloseOutcome.Closed)
        out as CloseOutcome.Closed
        assertNull(out.amount)
        assertTrue(h.local.list.isEmpty())
        assertEquals(1, h.api.closeOrderCalls)
    }

    @Test
    fun `reconcile clears stale local order when server has none`() = runBlocking {
        val h = Harness()
        h.local.list = listOf(ActiveOrder(snCode = "SN1", orderNo = "O1", startedAt = 1000L))
        h.api.onQueryUsing = { ApiResult.Ok(null) }
        assertFalse(h.controller.reconcile("SN1"))
        assertTrue(h.local.list.isEmpty())
    }

    @Test
    fun `reconcile restores active order from server`() = runBlocking {
        val h = Harness()
        h.api.onQueryUsing = { ApiResult.Ok(OrderStatus(orderNo = "O9", isOwner = true), code = 0) }
        assertTrue(h.controller.reconcile("SN9"))
        assertEquals("O9", h.local.list.single().orderNo)
    }
}
