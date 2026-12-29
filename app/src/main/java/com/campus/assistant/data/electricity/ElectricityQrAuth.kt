package com.campus.assistant.data.electricity

import java.net.URLEncoder
import java.security.SecureRandom
import java.util.Base64

/**
 * 易校园扫码授权的 URL 生成规则，依据参考项目 astrbot_plugin_electricity_monitor 的 core/qr_auth.py：
 *
 * AUTH_ENDPOINT = https://auth.xiaofubao.com/authoriz/getCodeV2
 * 查询参数（按 urlencode 规则编码）：bindSkip=1、authType=2、ymAppId=1810181825222034、callbackUrl=<回调地址>
 * 回调地址形如 http://127.0.0.1:<端口>/electricity-monitor/qr/callback/<一次性 token>。
 *
 * 回调地址指向本机回环地址：易校园 App 在本机完成扫码授权后会打开该地址，
 * 由本机的 [ElectricityQrServer] 接收 ymCode（或 code），再换取 shiroJID 会话。
 */
object ElectricityQrAuth {
    const val AUTH_ENDPOINT = "https://auth.xiaofubao.com/authoriz/getCodeV2"
    const val YM_APP_ID = "1810181825222034"
    const val CALLBACK_PATH = "/electricity-monitor/qr/callback"
    const val FLOW_TTL_SECONDS = 300

    /** 与参考实现 secrets.token_urlsafe(32) 等价：32 字节随机数做无填充 URL-safe Base64。 */
    fun newToken(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        // java.util.Base64 在 Android API 26+ 可用，且与 JVM 单元测试一致。
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun callbackUrl(port: Int, token: String): String =
        "http://127.0.0.1:$port$CALLBACK_PATH/${encode(token)}"

    fun authorizeUrl(callbackUrl: String): String {
        val query = listOf(
            "bindSkip" to "1",
            "authType" to "2",
            "ymAppId" to YM_APP_ID,
            "callbackUrl" to callbackUrl
        ).joinToString("&") { (k, v) -> "$k=${encode(v)}" }
        return "$AUTH_ENDPOINT?$query"
    }

    private fun encode(v: String): String = URLEncoder.encode(v, "UTF-8").replace("+", "%20")
}
