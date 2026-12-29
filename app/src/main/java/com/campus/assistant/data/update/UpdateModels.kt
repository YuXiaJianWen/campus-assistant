package com.campus.assistant.data.update

import com.google.gson.JsonParser
import java.io.File
import java.security.MessageDigest

/** GitHub Release 中解析出的更新信息。 */
data class UpdateInfo(
    val tagName: String = "",
    val versionName: String = "",
    val versionCode: Int = 0,
    val notes: String = "",
    val apkName: String = "",
    val apkUrl: String = "",
    val apkSize: Long = 0L,
    val sha256SumsUrl: String? = null
)

/** 点分版本号比较（忽略 v 前缀以及 -pre/+build 等后缀）。 */
object VersionCompare {
    fun normalize(tag: String): String = tag.trim().removePrefix("v").removePrefix("V").trim()

    private fun core(v: String): List<Int> =
        normalize(v).substringBefore('-').substringBefore('+').split('.')
            .map { it.trim().toIntOrNull() ?: 0 }

    fun compare(a: String, b: String): Int {
        val pa = core(a)
        val pb = core(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    fun isNewer(remote: String, current: String): Boolean = compare(remote, current) > 0
}

object UpdateLogic {
    /** 优先比较 versionCode（来自 Release 正文的 `versionCode: N`），没有时再比较版本号。 */
    fun isNewer(info: UpdateInfo, currentVersionCode: Int, currentVersionName: String): Boolean =
        if (info.versionCode > 0) info.versionCode > currentVersionCode
        else VersionCompare.isNewer(info.versionName, currentVersionName)
}

/** 前台自动检查节流：冷启动/首次调用立即执行，之后 minIntervalMs 内不重复。 */
class UpdateThrottle(private val minIntervalMs: Long = 60_000L) {
    private var lastAt = Long.MIN_VALUE

    fun shouldCheck(nowElapsedMs: Long): Boolean {
        if (lastAt != Long.MIN_VALUE && nowElapsedMs >= lastAt && nowElapsedMs - lastAt < minIntervalMs) {
            return false
        }
        lastAt = nowElapsedMs
        return true
    }
}

/** 解析 GitHub Releases API 的 `releases/latest` 返回 JSON。 */
object GitHubReleaseParser {
    private val versionCodeRegex = Regex("versionCode\\s*[:=]\\s*(\\d+)", RegexOption.IGNORE_CASE)

    fun parseVersionCode(notes: String): Int =
        versionCodeRegex.find(notes)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

    /**
     * 解析 `https://github.com/{owner}/{repo}/releases/latest` 的 302 Location，
     * 得到最新 tag（如 `v0.8.0`）。这条路径不占用 GitHub API 匿名限流额度。
     * 域名/仓库不匹配、地址畸形时返回 null。
     */
    fun parseLatestLocation(location: String, owner: String, repo: String): String? {
        if (location.isBlank()) return null
        val path = try {
            java.net.URI(location.trim()).path
        } catch (e: Exception) {
            null
        } ?: return null
        val prefix = "/$owner/$repo/releases/tag/"
        if (!path.startsWith(prefix, ignoreCase = true)) return null
        val tag = path.substring(prefix.length).trim('/')
        if (tag.isEmpty() || tag.contains('/')) return null
        return tag
    }

    /**
     * 根据 tag 推导 Release 资产地址（与 release.yml 的命名约定一致）：
     * `campus-assistant-{tag}.apk` 与 `SHA256SUMS.txt`。
     */
    fun buildFromTag(tag: String, owner: String, repo: String): UpdateInfo? {
        val t = tag.trim()
        if (!t.startsWith("v") || t.length < 2) return null
        val normalized = VersionCompare.normalize(t)
        if (normalized.isEmpty()) return null
        val base = "https://github.com/$owner/$repo/releases/download/$t"
        return UpdateInfo(
            tagName = t,
            versionName = normalized,
            versionCode = 0,
            notes = "",
            apkName = "campus-assistant-$t.apk",
            apkUrl = "$base/campus-assistant-$t.apk",
            apkSize = 0L,
            sha256SumsUrl = "$base/SHA256SUMS.txt"
        )
    }

    /** JSON 非法、为草稿或没有 APK 资产时返回 null。 */
    fun parse(json: String): UpdateInfo? {
        val obj = try {
            JsonParser.parseString(json).asJsonObject
        } catch (e: Exception) {
            return null
        }
        if (obj.get("draft")?.takeIf { !it.isJsonNull }?.asBoolean == true) return null
        val tag = obj.get("tag_name")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        if (tag.isEmpty()) return null
        val body = obj.get("body")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
        val assets = obj.get("assets")?.takeIf { it.isJsonArray }?.asJsonArray ?: return null

        var apkName = ""
        var apkUrl = ""
        var apkSize = 0L
        var sumsUrl: String? = null
        for (el in assets) {
            val a = try { el.asJsonObject } catch (e: Exception) { continue }
            val name = a.get("name")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
            val url = a.get("browser_download_url")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
            val size = a.get("size")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
            if (name.equals("SHA256SUMS.txt", ignoreCase = true) && sumsUrl == null) {
                sumsUrl = url
            } else if (name.endsWith(".apk", ignoreCase = true) && apkUrl.isEmpty() && url.isNotBlank()) {
                apkName = name
                apkUrl = url
                apkSize = size
            }
        }
        if (apkUrl.isEmpty()) return null
        return UpdateInfo(
            tagName = tag,
            versionName = VersionCompare.normalize(tag),
            versionCode = parseVersionCode(body),
            notes = body.trim(),
            apkName = apkName,
            apkUrl = apkUrl,
            apkSize = apkSize,
            sha256SumsUrl = sumsUrl
        )
    }
}

object Sha256Util {
    fun hex(bytes: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-256").digest(bytes)
        val sb = StringBuilder(md.size * 2)
        for (b in md) sb.append("%02x".format(b))
        return sb.toString()
    }

    fun ofFile(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** 从 `sha256sum` 格式文本里找到指定文件名对应的 64 位十六进制哈希。 */
    fun findSum(sumsText: String, fileName: String): String? {
        for (raw in sumsText.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            val parts = line.split(Regex("\\s+"))
            if (parts.size < 2) continue
            val hash = parts[0].lowercase()
            val name = parts[1].removePrefix("*").substringAfterLast('/')
            if (hash.length == 64 && hash.all { it in '0'..'9' || it in 'a'..'f' } &&
                name.equals(fileName, ignoreCase = true)
            ) {
                return hash
            }
        }
        return null
    }
}
