package com.campus.assistant.data.electricity

import com.campus.assistant.core.util.Hashing
import java.math.BigDecimal

/** 易校园（寝室电费）凭据：shiroJID 为会话 Cookie，ymId 为易校园用户标识（手动登录时可空）。仅加密保存在本机。 */
data class ElecCredential(
    val shiroJid: String,
    val ymId: String = ""
)

/** 手动输入 shiroJID 的解析：支持纯值、"shiroJID=..." 或完整 Cookie 文本。 */
object ElecCredentialParser {
    private val cookiePattern = Regex("(?:^|[;\\s])shiroJID=([^;\\s]+)", RegexOption.IGNORE_CASE)

    fun parseShiroJid(raw: String): String? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val value = (cookiePattern.find(text)?.groupValues?.get(1) ?: text).trim().trim('"')
        if (value.isEmpty() || value.any { it.isWhitespace() || it == ';' }) return null
        return value
    }
}

/** 列表选项（校区 / 楼栋 / 楼层 / 房间）。 */
data class ElecOption(
    val code: String,
    val name: String
)

/** 寝室定位。 */
data class ElecRoom(
    val areaId: String,
    val areaName: String = "",
    val buildingCode: String = "",
    val buildingName: String = "",
    val floorCode: String = "",
    val floorName: String = "",
    val roomCode: String = "",
    val roomName: String = ""
) {
    /** 本地目录/历史使用的稳定标识（只用于本机隔离，不用于任何接口）。 */
    val key: String
        get() = Hashing.sha256Hex(listOf(areaId, buildingCode, floorCode, roomCode).joinToString("|")).take(32)

    val displayName: String
        get() = listOf(areaName, buildingName, floorName, roomName)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(" / ")
            .ifEmpty { roomName.ifBlank { roomCode } }
}

/** 一次电费查询的结果（value 为剩余电量，balance 为金额余额，单位按接口返回，通常为度 / 元）。 */
data class ElecRoomSurplus(
    val value: String,
    val balance: String? = null,
    val roomName: String = ""
)

/** 一条历史采样（保存在本机，用于时间曲线图）。 */
data class ElecReading(
    val value: String,
    val balance: String? = null,
    val roomName: String = "",
    val capturedAt: Long = 0L
) {
    val valueNumber: Double? get() = value.toDoubleOrNull()
    val balanceNumber: Double? get() = balance?.toDoubleOrNull()
}

/** 电费模块统一结果类型。 */
sealed interface ElecResult<out T> {
    data class Ok<out T>(val data: T) : ElecResult<T>
    data class Err(
        val message: String,
        val authExpired: Boolean = false,
        val network: Boolean = false
    ) : ElecResult<Nothing>
}

object ElecNumbers {
    /** 严格解析十进制数并规范化（去掉多余的 0）；非法或缺失返回 null。 */
    fun normalize(raw: String?): String? {
        val t = raw?.trim() ?: return null
        if (t.isEmpty() || !Regex("^[+-]?(\\d+(\\.\\d*)?|\\.\\d+)$").matches(t)) return null
        return try {
            BigDecimal(t).stripTrailingZeros().toPlainString()
        } catch (_: NumberFormatException) {
            null
        }
    }
}
