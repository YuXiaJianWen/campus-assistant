package com.campus.assistant.data.announce

import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * 公告签名校验：RSA-2048 + SHA256withRSA（PKCS#1 v1.5）。
 *
 * 签名文件 announcements.sig 是 announcements.json 原始字节的签名（Base64）。
 * 私钥只保存在仓库的 Actions Secret（ANNOUNCE_PRIVATE_KEY）中，由 GitHub Actions 在
 * docs/announcements.json 变更后自动签名；应用内只内置公钥，因此即使下载源/CDN 被篡改，
 * 校验失败的公告也会被整体丢弃。
 */
object AnnouncementCrypto {

    /** 公告验签公钥（与仓库 docs/announcements.pub.pem 一致）。 */
    const val PUBLIC_KEY_PEM = """
-----BEGIN PUBLIC KEY-----
MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAo1/wMlR7tQGZdwipQ5gE
zEcmjFXCUw8cBcgD3PamTTH+rMBGStKZgLIzey0Wg1i0qhBgZxIu2hTCSSra5x3d
/iuuvpHErwDBt/CyqJyB6PoADm4QtjF2YUDoEX0NmiGeV3m3GX1RuVIFnAoG3uTj
3so6rg8yjpMZUkIUTzZMURPcI/ZO0JahewI2nAj7YluQkFvT0HVF2/j53e9HMotd
bXLEh0WfqOJ2tK2yv/kEUt9Hmf+tGoj0Si/kd3Aiu3tbLYNrAgu68TM3Xn0Y1iJl
p5o9DmaCba44QL5Pk+xvGXpBbBePyUKkhh+V6QcQh5rPVqvRzygTJ7DbH295aFa2
zwIDAQAB
-----END PUBLIC KEY-----
"""

    fun verify(
        content: ByteArray,
        signatureBase64: String,
        publicKeyPem: String = PUBLIC_KEY_PEM
    ): Boolean {
        if (content.isEmpty() || content.size > AnnouncementRules.MAX_DOC_BYTES) return false
        val sigText = signatureBase64.trim()
        if (sigText.isEmpty() || sigText.length > 8192) return false
        return try {
            val sigBytes = Base64.getMimeDecoder().decode(sigText)
            val pemBody = publicKeyPem
                .replace(Regex("-----[^-]+-----"), "")
                .replace(Regex("\\s+"), "")
            val keyBytes = Base64.getDecoder().decode(pemBody)
            val key = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(keyBytes))
            val verifier = Signature.getInstance("SHA256withRSA")
            verifier.initVerify(key)
            verifier.update(content)
            verifier.verify(sigBytes)
        } catch (e: Exception) {
            false
        }
    }
}
