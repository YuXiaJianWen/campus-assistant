package com.campus.assistant.data.announce

import android.content.Context
import com.campus.assistant.BuildConfig
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

sealed interface AnnouncementResult {
    data class Success(val doc: AnnouncementDoc) : AnnouncementResult
    data object Empty : AnnouncementResult
    data class Failed(val message: String) : AnnouncementResult
}

/**
 * 应用公告读取：从仓库 main 分支的 docs/announcements.json 拉取，并用内置公钥校验
 * docs/announcements.sig；优先 raw.githubusercontent.com，失败时回退 jsDelivr。
 * 只读公共文件，不携带任何用户数据或凭据。
 */
class AnnouncementRepository(
    owner: String = BuildConfig.UPDATE_GITHUB_OWNER,
    repo: String = BuildConfig.UPDATE_GITHUB_REPO,
    branch: String = "main",
    private val publicKeyPem: String = AnnouncementCrypto.PUBLIC_KEY_PEM,
    private val baseUrls: List<String> = defaultBaseUrls(owner, repo, branch)
) {
    private val configured = owner.isNotBlank() && repo.isNotBlank() && !owner.startsWith("YOUR_")

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun fetch(nowMillis: Long = System.currentTimeMillis()): AnnouncementResult {
        if (!configured && baseUrls.isEmpty()) return AnnouncementResult.Failed("尚未配置公告来源")
        val bust = nowMillis / 1000L
        var lastError: String? = null
        var sawNotFound = false

        for (base in baseUrls) {
            val root = base.trimEnd('/')
            val jsonBytes: ByteArray? = try {
                get("$root/announcements.json?t=$bust").use { resp ->
                    when {
                        resp.code == 404 -> {
                            sawNotFound = true
                            null
                        }
                        !resp.isSuccessful -> {
                            lastError = "获取公告失败（HTTP ${resp.code}）"
                            null
                        }
                        else -> resp.body?.bytes()
                    }
                }
            } catch (e: IOException) {
                lastError = "网络异常，请稍后重试"
                null
            } catch (e: Exception) {
                lastError = "获取公告失败"
                null
            }
            if (jsonBytes == null) continue
            if (jsonBytes.isEmpty() || jsonBytes.size > AnnouncementRules.MAX_DOC_BYTES) {
                lastError = "公告内容大小异常"
                continue
            }

            val sigText: String? = try {
                get("$root/announcements.sig?t=$bust").use { resp ->
                    if (resp.isSuccessful) resp.body?.string() else null
                }
            } catch (e: Exception) {
                null
            }
            if (sigText.isNullOrBlank()) {
                lastError = "公告签名缺失，已忽略"
                continue
            }
            if (!AnnouncementCrypto.verify(jsonBytes, sigText, publicKeyPem)) {
                lastError = "公告签名校验失败，已忽略不可信内容"
                continue
            }
            val doc = AnnouncementParser.parse(String(jsonBytes, Charsets.UTF_8))
            if (doc == null) {
                lastError = "公告格式不正确"
                continue
            }
            return AnnouncementResult.Success(doc)
        }

        return when {
            lastError != null -> AnnouncementResult.Failed(lastError!!)
            sawNotFound -> AnnouncementResult.Empty
            else -> AnnouncementResult.Failed("获取公告失败")
        }
    }

    private fun get(url: String): Response {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "CampusAssistant-Android")
            .header("Accept", "application/json, text/plain, */*")
            .build()
        return client.newCall(request).execute()
    }

    companion object {
        fun defaultBaseUrls(owner: String, repo: String, branch: String): List<String> = listOf(
            "https://raw.githubusercontent.com/$owner/$repo/$branch/docs",
            "https://cdn.jsdelivr.net/gh/$owner/$repo@$branch/docs"
        )
    }
}

/** 记录本机已读过的公告 id，新公告才会自动弹窗。 */
class AnnouncementReadStore(context: Context) {
    private val prefs = context.getSharedPreferences("campus_announcements", Context.MODE_PRIVATE)

    fun readIds(): Set<String> = prefs.getStringSet(KEY_READ_IDS, emptySet())?.toSet() ?: emptySet()

    fun markRead(ids: Collection<String>) {
        if (ids.isEmpty()) return
        val merged = LinkedHashSet(readIds())
        merged.addAll(ids)
        val trimmed = if (merged.size > MAX_KEEP) merged.toList().takeLast(MAX_KEEP).toSet() else merged
        prefs.edit().putStringSet(KEY_READ_IDS, trimmed).apply()
    }

    private companion object {
        const val KEY_READ_IDS = "read_ids"
        const val MAX_KEEP = 200
    }
}
