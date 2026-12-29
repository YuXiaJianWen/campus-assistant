package com.campus.assistant.data.qzxy

/**
 * 洗澡/饮水机流程用到的趣智校园接口集合。抽成接口便于在单元测试中替换为假实现。
 * 接口路径、字段与响应结构依据参考项目 B（QuZhiXiaoYuan-master）并已对照其 API-qzxy.md 核对。
 */
interface QzxyApi {
    suspend fun wallet(): ApiResult<WalletData>

    /** 查询设备当前是否有进行中的订单（返回 errorCode 307 或带 orderNo 时表示使用中）。 */
    suspend fun queryUsing(snCode: String): ApiResult<OrderStatus>

    /** 下发开启阀门指令；正常返回 data 为空，部分情况可能直接带 orderNo/autoDisConTime。 */
    suspend fun downRate(snCode: String): ApiResult<DownRateResult>

    /** 查询开阀结果（HTTP 轮询确认用）。 */
    suspend fun downRateResult(snCode: String): ApiResult<DownRateResult>

    /** 下发结束用水指令。 */
    suspend fun closeOrder(snCode: String, orderNo: String): ApiResult<DownRateResult>

    /** 查询关阀结果。 */
    suspend fun closeOrderResult(snCode: String, orderNo: String): ApiResult<DownRateResult>

    /** 查询某月消费账单（month 形如 yyyy-MM，billRequestType=2）。 */
    suspend fun billList(month: String): ApiResult<List<BillItem>>
}

/** 本机状态存取（进行中订单）。抽成接口便于单元测试替换。 */
interface ShowerLocal {
    fun activeOrders(): List<ActiveOrder>
    fun saveActiveOrders(list: List<ActiveOrder>)
}
