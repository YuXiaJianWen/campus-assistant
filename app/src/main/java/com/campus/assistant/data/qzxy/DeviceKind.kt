package com.campus.assistant.data.qzxy

/**
 * 趣智校园设备类别。洗澡与饮水机的开启/结束/查询接口完全一致（见参考项目 B 的 ShowerController
 * 与 DeviceModels），区别只在设备展示与归类，因此两种设备共用同一套控制流程，
 * 但常用设备与进行中订单按类别隔离保存。
 */
enum class DeviceKind(val key: String) {
    SHOWER("shower"),
    WATER("water");

    companion object {
        /** 兼容旧数据：没有 kind 字段的历史记录（模块二产生）一律按洗澡处理。 */
        fun from(value: String?): DeviceKind = entries.firstOrNull { it.key == value } ?: SHOWER
    }
}

/**
 * 常用设备 / 进行中订单的合并与过滤逻辑（纯函数，便于单元测试）。
 * 旧版本记录 kind 为空时视为 [DeviceKind.SHOWER]。
 */
object DeviceRecords {
    fun favorites(all: List<QzxyFavorite>, kind: DeviceKind): List<QzxyFavorite> =
        all.filter { DeviceKind.from(it.kind) == kind }

    fun mergeFavorite(all: List<QzxyFavorite>, favorite: QzxyFavorite, kind: DeviceKind): List<QzxyFavorite> {
        val tagged = favorite.copy(kind = kind.key)
        return (all.filterNot { it.snCode == favorite.snCode } + tagged).sortedByDescending { it.addedAt }
    }

    fun removeFavorite(all: List<QzxyFavorite>, snCode: String): List<QzxyFavorite> =
        all.filterNot { it.snCode == snCode }

    fun orders(all: List<ActiveOrder>, kind: DeviceKind): List<ActiveOrder> =
        all.filter { DeviceKind.from(it.kind) == kind }

    fun mergeOrders(all: List<ActiveOrder>, kind: DeviceKind, orders: List<ActiveOrder>): List<ActiveOrder> =
        all.filterNot { DeviceKind.from(it.kind) == kind } + orders.map { it.copy(kind = kind.key) }
}

/**
 * 蓝牙广播名对热水器/热水表与饮水机完全相同（都含 KLCXKJ-Water），
 * 只能根据服务端设备信息接口返回的 bigTypeId / 设备名称区分类型：
 * - bigTypeId == 5 → 饮水机（参考项目 B 的 isDrinkingWater 判断）；
 * - 名称含 饮水/直饮/开水/冷水/温水/净水/净饮 → 饮水机；
 * - 名称含 热水表/热水器/淋浴/浴室/洗手台/水控 → 洗澡（热水器/热水表）；
 * - 其余名称含“热水”且不以“热水器/热水表”开头 → 饮水机（与参考项目 B 一致）；
 * - 无法判断（信息缺失或名称不含上述关键字）→ null，调用方不显示，避免两类设备混在一起。
 */
object BleDeviceClassifier {
    private val waterKeywords = listOf("饮水", "直饮", "开水", "冷水", "温水", "净水", "净饮")
    private val showerKeywords = listOf("热水表", "热水器", "淋浴", "浴室", "洗手台", "水控")

    fun kindOf(info: DeviceInfo?): DeviceKind? {
        if (info == null) return null
        if (info.bigTypeId == 5) return DeviceKind.WATER
        classifyName(info.deviceName.orEmpty())?.let { return it }
        classifyName(info.bigTypeName.orEmpty())?.let { return it }
        return null
    }

    fun classifyName(raw: String): DeviceKind? {
        val name = raw.trim()
        if (name.isEmpty()) return null
        if (waterKeywords.any { name.contains(it) }) return DeviceKind.WATER
        if (showerKeywords.any { name.contains(it) }) return DeviceKind.SHOWER
        if (name.contains("热水") && !name.startsWith("热水器") && !name.startsWith("热水表")) {
            return DeviceKind.WATER
        }
        return null
    }
}
