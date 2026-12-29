package com.campus.assistant.data.electricity

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ElectricityParsingTest {

    private fun obj(s: String): JsonObject = JsonParser.parseString(s).asJsonObject

    @Test
    fun `parseOptions reads code and name from candidate fields and skips rows without code`() {
        val rows = ElectricityParsing.parseOptions(
            obj("""{"rows":[{"buildingCode":"B1","buildingName":"一号楼"},{"buildingId":"B2"},{"buildingName":"无编码"}]}"""),
            ElectricityParsing.BUILDING_CODE_KEYS,
            ElectricityParsing.BUILDING_NAME_KEYS
        )
        assertNotNull(rows)
        rows!!
        assertEquals(2, rows.size)
        assertEquals("B1", rows[0].code)
        assertEquals("一号楼", rows[0].name)
        assertEquals("B2", rows[1].code)
        assertEquals("B2", rows[1].name) // 缺省名称回退到 code
    }

    @Test
    fun `parseOptions area uses id first`() {
        val rows = ElectricityParsing.parseOptions(
            obj("""{"rows":[{"id":"A1","areaId":"Z1","areaName":"南校区"}]}"""),
            ElectricityParsing.AREA_CODE_KEYS,
            ElectricityParsing.AREA_NAME_KEYS
        )!!
        assertEquals("A1", rows[0].code)
        assertEquals("南校区", rows[0].name)
    }

    @Test
    fun `parseOptions returns null when rows missing`() {
        assertNull(ElectricityParsing.parseOptions(obj("{}"), ElectricityParsing.AREA_CODE_KEYS, ElectricityParsing.AREA_NAME_KEYS))
        assertNull(ElectricityParsing.parseOptions(null, ElectricityParsing.AREA_CODE_KEYS, ElectricityParsing.AREA_NAME_KEYS))
    }

    @Test
    fun `parseOptions accepts rows nested inside data object`() {
        // 易校园部分接口把 rows 放在 data 对象里（参考实现 E-Campus 读 data.rows）
        val rows = ElectricityParsing.parseOptions(
            obj("""{"code":0,"data":{"rows":[{"id":"A1","areaName":"南校区"},{"id":"A2","areaName":"北校区"}]}}"""),
            ElectricityParsing.AREA_CODE_KEYS,
            ElectricityParsing.AREA_NAME_KEYS
        )
        assertNotNull(rows)
        assertEquals(2, rows!!.size)
        assertEquals("A1", rows[0].code)
        assertEquals("北校区", rows[1].name)

        // 顶层 rows 优先于 data.rows
        val preferTop = ElectricityParsing.parseOptions(
            obj("""{"rows":[{"id":"TOP","areaName":"顶层"}],"data":{"rows":[{"id":"IN","areaName":"内层"}]}}"""),
            ElectricityParsing.AREA_CODE_KEYS,
            ElectricityParsing.AREA_NAME_KEYS
        )!!
        assertEquals(listOf("TOP"), preferTop.map { it.code })
    }

    @Test
    fun `parseOptions accepts empty rows list`() {
        val rows = ElectricityParsing.parseOptions(obj("""{"rows":[]}"""), ElectricityParsing.AREA_CODE_KEYS, ElectricityParsing.AREA_NAME_KEYS)
        assertNotNull(rows)
        assertTrue(rows!!.isEmpty())
    }

    @Test
    fun `parseSurplus standard uses surplus as value and amount as balance`() {
        val r = ElectricityParsing.parseSurplus(
            obj("""{"surplus":"12.50","amount":"100.00","displayRoomName":"东1-101"}"""),
            "fallback"
        )
        assertTrue(r is ElecResult.Ok)
        r as ElecResult.Ok
        assertEquals("12.5", r.data.value)
        assertEquals("100", r.data.balance)
        assertEquals("东1-101", r.data.roomName)
    }

    @Test
    fun `parseSurplus standard without surplus uses amount and has no balance`() {
        val r = ElectricityParsing.parseSurplus(obj("""{"amount":"8.8"}"""), "东1-101") as ElecResult.Ok
        assertEquals("8.8", r.data.value)
        assertNull(r.data.balance)
        assertEquals("东1-101", r.data.roomName)
    }

    @Test
    fun `parseSurplus isims prefers electricity meter and uses soc when present`() {
        val r = ElectricityParsing.parseSurplus(
            obj("""{"surplusList":[{"mdname":"冷水表","surplus":"1"},{"mdname":"电表","surplus":"5","amount":"20"},{"mdname":"电表2","totalSurplus":"9"}],"soc":"18.40","totalSocAmount":"66.60"}"""),
            "fallback"
        ) as ElecResult.Ok
        assertEquals("18.4", r.data.value)
        assertEquals("66.6", r.data.balance)
        assertEquals("fallback", r.data.roomName)
    }

    @Test
    fun `parseSurplus isims falls back to electricity meter value when soc missing`() {
        val r = ElectricityParsing.parseSurplus(
            obj("""{"surplusList":[{"mdname":"冷水表","surplus":"1"},{"mdname":"电表","surplus":"5.5","amount":"20"}],"displayRoomName":"西2-303"}"""),
            "fallback"
        ) as ElecResult.Ok
        assertEquals("5.5", r.data.value)
        assertEquals("20", r.data.balance)
        assertEquals("西2-303", r.data.roomName)
    }

    @Test
    fun `parseSurplus reports error when fields missing`() {
        val r = ElectricityParsing.parseSurplus(obj("""{"foo":"bar"}"""), "x")
        assertTrue(r is ElecResult.Err)
        assertEquals("电费接口响应缺少 surplus/amount 字段", (r as ElecResult.Err).message)

        val r2 = ElectricityParsing.parseSurplus(obj("""{"surplusList":[]}"""), "x")
        assertTrue(r2 is ElecResult.Err)
    }

    @Test
    fun `mergeReadings dedupes sorts prunes old points and caps size`() {
        val base = 1_800_000_000_000L
        val day = 24L * 60 * 60 * 1000
        val existing = listOf(
            ElecReading(value = "1", capturedAt = base),
            ElecReading(value = "2", capturedAt = base + 10 * day),
            ElecReading(value = "3", capturedAt = base + 40 * day)
        )
        val merged = ElectricityRepository.mergeReadings(existing, ElecReading(value = "4", capturedAt = base + 40 * day + 1000))
        // 年视图需要全年历史：以最新一次采集时间为基准保留约 3 年，因此 4 条都保留
        assertEquals(listOf("1", "2", "3", "4"), merged.map { it.value })

        // 超过 1100 天的旧记录在合并时被裁剪
        val old = ElecReading(value = "9", capturedAt = base - 1200 * day)
        val pruned = ElectricityRepository.mergeReadings(listOf(old, ElecReading(value = "5", capturedAt = base)), ElecReading(value = "6", capturedAt = base + 1000))
        assertEquals(listOf("5", "6"), pruned.map { it.value })
        assertTrue(merged.zipWithNext().all { (a, b) -> a.capturedAt <= b.capturedAt })

        // 同一时间戳再次采集：保留最新值，不重复
        val sameTime = ElectricityRepository.mergeReadings(
            listOf(ElecReading(value = "3", capturedAt = base + 40 * day)),
            ElecReading(value = "4", capturedAt = base + 40 * day)
        )
        assertEquals(listOf("4"), sameTime.map { it.value })

        val many = (0 until 1500).map { ElecReading(value = "$it", capturedAt = base + it.toLong()) }
        val merged2 = ElectricityRepository.mergeReadings(many, ElecReading(value = "x", capturedAt = base + 1500))
        assertTrue(merged2.size <= 2000)
        assertEquals(1501, merged2.size)
    }
}
