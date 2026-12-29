package com.campus.assistant.data.qzxy

import java.security.MessageDigest

/**
 * 趣智校园相关的纯算法函数（无 Android 依赖，便于单元测试）：
 * - 登录密码加密口径来自参考项目 B 的 MD5Utils.encryptPassword；
 * - 设备二维码解析口径来自参考项目 B 的 QrScanActivity.parseSnCode（已用其源码注释中的样例核对）。
 */
object QzxyCrypto {
    fun md5Hex(text: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    /** MD5(明文) 后取末 10 位并转大写。 */
    fun encryptPassword(raw: String): String = md5Hex(raw).takeLast(10).uppercase()

    private val SN_PATTERN = Regex("^[0-9A-F]{12}$")

    /**
     * 解析趣智校园设备二维码：内容形如 "KLCXKJ-Water,M,C47F0EDA85D8"。
     * 取最后一个逗号后的片段、去掉冒号并转大写，结果为 12 位十六进制序列号；不符合则返回 null。
     */
    fun parseSnCode(raw: String?): String? {
        val last = raw?.split(',')?.lastOrNull()?.trim() ?: return null
        val sn = last.replace(":", "").trim().uppercase()
        return sn.takeIf { SN_PATTERN.matches(it) }
    }
}
