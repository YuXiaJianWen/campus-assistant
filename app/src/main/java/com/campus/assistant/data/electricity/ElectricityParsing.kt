package com.campus.assistant.data.electricity

import com.google.gson.JsonElement
import com.google.gson.JsonObject

/**
 * 易校园电费接口响应解析（纯函数，便于单元测试）。
 * 字段候选顺序依据参考项目 astrbot_plugin_electricity_monitor 的 core/client.py。
 */
object ElectricityParsing {
    fun str(obj: JsonObject?, key: String): String? {
        if (obj == null) return null
        val e: JsonElement = obj.get(key) ?: return null
        if (e.isJsonNull || !e.isJsonPrimitive) return null
        val p = e.asJsonPrimitive
        val raw = if (p.isString) p.asString else p.toString()
        val t = raw.trim()
        return t.ifEmpty { null }
    }

    private fun firstStr(obj: JsonObject, keys: List<String>): String? {
        for (k in keys) str(obj, k)?.let { return it }
        return null
    }

    /**
     * 解析列表接口的 rows 列表。易校园位置接口的 rows 位于响应顶层（成功码 + rows），
     * 部分后端/参考实现把它包在 data.rows 中，两种结构都兼容。
     * code 候选字段按接口不同传入（例如 queryArea 以 id 优先）；
     * name 候选缺省时回退到 code，保证不会因为缺少名称而丢失选项。
     */
    fun parseOptions(payload: JsonObject?, codeKeys: List<String>, nameKeys: List<String>): List<ElecOption>? {
        val holder = when {
            payload?.get("rows")?.isJsonArray == true -> payload
            payload?.get("data")?.isJsonObject == true -> payload.getAsJsonObject("data")
            else -> null
        } ?: return null
        val rows = holder.get("rows")?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
        val out = ArrayList<ElecOption>(rows.size())
        for (el in rows) {
            if (!el.isJsonObject) continue
            val o = el.asJsonObject
            val code = firstStr(o, codeKeys) ?: continue
            val name = firstStr(o, nameKeys + listOf("name", "displayName")) ?: code
            out.add(ElecOption(code = code, name = name))
        }
        return out
    }

    /**
     * 解析 queryRoomSurplus / queryISIMSRoomSurplus 的 data：
     * - 含 surplusList 时按 ISIMS 表计结构解析（优先 mdname 含“电”的表，其值为 data.soc / meter.surplus，余额为 data.totalSocAmount / data.amount / meter.amount）；
     * - 否则按标准结构解析（剩余电量 = surplus ?? amount；仅当 surplus 与 amount 同时存在时 amount 作为余额）。
     */
    fun parseSurplus(data: JsonObject?, fallbackRoomName: String): ElecResult<ElecRoomSurplus> {
        if (data == null) return ElecResult.Err("电费接口返回数据为空")
        val displayName = str(data, "displayRoomName") ?: fallbackRoomName
        val listEl = data.get("surplusList")
        if (listEl != null && listEl.isJsonArray) {
            val meters = listEl.asJsonArray
                .filter { it.isJsonObject }
                .map { it.asJsonObject }
                .filter { str(it, "surplus") != null || str(it, "totalSurplus") != null }
            val meter = meters.firstOrNull {
                (str(it, "mdname") ?: str(it, "mdName") ?: "").contains("电")
            } ?: meters.firstOrNull()
                ?: return ElecResult.Err("该寝室暂无电费数据")
            val valueRaw = str(data, "soc") ?: str(meter, "surplus") ?: str(meter, "totalSurplus")
            val value = ElecNumbers.normalize(valueRaw)
                ?: return ElecResult.Err("电费数据格式异常")
            val balance = ElecNumbers.normalize(
                str(data, "totalSocAmount") ?: str(data, "amount") ?: str(meter, "amount")
            )
            return ElecResult.Ok(ElecRoomSurplus(value = value, balance = balance, roomName = displayName))
        }
        val surplusRaw = str(data, "surplus")
        val amountRaw = str(data, "amount")
        val valueRaw = surplusRaw ?: amountRaw
            ?: return ElecResult.Err("电费接口响应缺少 surplus/amount 字段")
        val value = ElecNumbers.normalize(valueRaw) ?: return ElecResult.Err("电费数据格式异常")
        val balance = if (surplusRaw != null && amountRaw != null) ElecNumbers.normalize(amountRaw) else null
        return ElecResult.Ok(ElecRoomSurplus(value = value, balance = balance, roomName = displayName))
    }

    val AREA_CODE_KEYS = listOf("id", "areaId", "areaCode", "code")
    val AREA_NAME_KEYS = listOf("areaName")
    val BUILDING_CODE_KEYS = listOf("buildingCode", "buildingId", "id", "code")
    val BUILDING_NAME_KEYS = listOf("buildingName")
    val FLOOR_CODE_KEYS = listOf("floorCode", "floorId", "id", "code")
    val FLOOR_NAME_KEYS = listOf("floorName")
    val ROOM_CODE_KEYS = listOf("roomCode", "roomId", "id", "code")
    val ROOM_NAME_KEYS = listOf("roomName", "displayRoomName")
}
