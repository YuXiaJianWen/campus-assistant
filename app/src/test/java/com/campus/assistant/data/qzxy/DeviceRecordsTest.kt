package com.campus.assistant.data.qzxy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceRecordsTest {

    private fun fav(sn: String, kind: String? = null, addedAt: Long = 1L) =
        QzxyFavorite(snCode = sn, name = "设备$sn", withholdMoney = 1.5, addedAt = addedAt, kind = kind)

    private fun order(sn: String, kind: String? = null) =
        ActiveOrder(snCode = sn, orderNo = "o-$sn", startedAt = 100L, kind = kind)

    @Test
    fun `legacy records without kind are treated as shower`() {
        assertEquals(DeviceKind.SHOWER, DeviceKind.from(null))
        assertEquals(DeviceKind.SHOWER, DeviceKind.from(""))
        assertEquals(DeviceKind.SHOWER, DeviceKind.from("unknown"))
        assertEquals(DeviceKind.WATER, DeviceKind.from("water"))
    }

    @Test
    fun `favorites are isolated by device kind`() {
        val all = listOf(fav("AAA", null), fav("BBB", "water"))
        assertEquals(listOf("AAA"), DeviceRecords.favorites(all, DeviceKind.SHOWER).map { it.snCode })
        assertEquals(listOf("BBB"), DeviceRecords.favorites(all, DeviceKind.WATER).map { it.snCode })
    }

    @Test
    fun `mergeFavorite dedupes by snCode keeps kind and sorts newest first`() {
        val first = DeviceRecords.mergeFavorite(emptyList(), fav("AAA", addedAt = 10L), DeviceKind.WATER)
        assertEquals("water", first.single().kind)
        val merged = DeviceRecords.mergeFavorite(
            first + fav("BBB", kind = "shower", addedAt = 5L),
            fav("AAA", addedAt = 20L),
            DeviceKind.WATER
        )
        val water = DeviceRecords.favorites(merged, DeviceKind.WATER)
        assertEquals(listOf("AAA"), water.map { it.snCode })
        assertEquals(20L, water.single().addedAt)
        // 洗澡设备不受影响
        assertEquals(listOf("BBB"), DeviceRecords.favorites(merged, DeviceKind.SHOWER).map { it.snCode })
    }

    @Test
    fun `removeFavorite removes regardless of kind`() {
        val all = listOf(fav("AAA", "shower"), fav("BBB", "water"))
        assertEquals(listOf("BBB"), DeviceRecords.removeFavorite(all, "AAA").map { it.snCode })
    }

    @Test
    fun `active orders are isolated and mergeOrders only replaces the given kind`() {
        val all = listOf(order("S1", null), order("W1", "water"))
        assertTrue(DeviceRecords.orders(all, DeviceKind.SHOWER).map { it.snCode } == listOf("S1"))
        assertTrue(DeviceRecords.orders(all, DeviceKind.WATER).map { it.snCode } == listOf("W1"))

        val merged = DeviceRecords.mergeOrders(all, DeviceKind.WATER, listOf(order("W2")))
        assertEquals(listOf("S1"), DeviceRecords.orders(merged, DeviceKind.SHOWER).map { it.snCode })
        val water = DeviceRecords.orders(merged, DeviceKind.WATER)
        assertEquals(listOf("W2"), water.map { it.snCode })
        assertEquals("water", water.single().kind)

        // 清空某一类订单不影响另一类
        val cleared = DeviceRecords.mergeOrders(merged, DeviceKind.WATER, emptyList())
        assertEquals(listOf("S1"), DeviceRecords.orders(cleared, DeviceKind.SHOWER).map { it.snCode })
        assertTrue(DeviceRecords.orders(cleared, DeviceKind.WATER).isEmpty())
    }
}
