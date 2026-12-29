package com.campus.assistant.data.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.campus.assistant.BuildConfig
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

sealed interface UpdateCheckResult {
    data class Available(val info: UpdateInfo) : UpdateCheckResult
    data object UpToDate : UpdateCheckResult
    data class Failed(val message: String) : UpdateCheckResult
}

/**
 * 在线更新：检查 GitHub Releases 最新版本、下载 APK、校验 SHA-256 与签名、调起系统安装器。
 * 只访问 api.github.com 与 Release 附件的下载地址，不上传任何用户数据。
 */
class UpdateRepository(private val context: Context) {

    private val owner: String = BuildConfig.UPDATE_GITHUB_OWNER
    private val repoName: String = BuildConfig.UPDATE_GITHUB_REPO

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val configured: Boolean
        get() = owner.isNotBlank() && repoName.isNotBlank() && !owner.startsWith("YOUR_")

    private val latestUrl: String
        get() = "https://api.github.com/repos/$owner/$repoName/releases/latest"

    private val latestPageUrl: String
        get() = "https://github.com/$owner/$repoName/releases/latest"

    private val noFollowClient = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    fun check(currentVersionCode: Int, currentVersionName: String): UpdateCheckResult {
        if (!configured) {
            return UpdateCheckResult.Failed("尚未配置更新仓库（请在 gradle.properties 中设置 UPDATE_GITHUB_OWNER / UPDATE_GITHUB_REPO）")
        }
        // 优先走 github.com 的 /releases/latest 重定向（不占 API 匿名限流额度），失败再回退 API
        checkViaLatestRedirect(currentVersionCode, currentVersionName)?.let { return it }
        return checkViaApi(currentVersionCode, currentVersionName)
    }

    /**
     * 访问 `https://github.com/{owner}/{repo}/releases/latest`，不跟随 302：
     * 从 Location 中解析最新 tag 并推导资产地址。返回 null 表示此路径不可用（需要回退 API）。
     */
    private fun checkViaLatestRedirect(currentVersionCode: Int, currentVersionName: String): UpdateCheckResult? {
        val request = Request.Builder()
            .url(latestPageUrl)
            .header("Accept", "text/html")
            .header("User-Agent", "CampusAssistant-Android")
            .build()
        return try {
            noFollowClient.newCall(request).execute().use { resp ->
                if (resp.code == 404) return UpdateCheckResult.Failed("仓库尚未发布任何 Release")
                val location = resp.header("Location") ?: return null
                val tag = GitHubReleaseParser.parseLatestLocation(location, owner, repoName) ?: return null
                val baseInfo = GitHubReleaseParser.buildFromTag(tag, owner, repoName) ?: return null
                if (!UpdateLogic.isNewer(baseInfo, 0, currentVersionName)) {
                    UpdateCheckResult.UpToDate
                } else {
                    // 有新版本时再尝试用 API 补充更新日志与安装包大小；失败则用 tag 推导的信息
                    val enriched = fetchApiInfo(currentVersionCode)
                        ?.takeIf { VersionCompare.compare(it.versionName, baseInfo.versionName) >= 0 }
                        ?: baseInfo
                    UpdateCheckResult.Available(enriched)
                }
            }
        } catch (e: IOException) {
            null
        } catch (e: Exception) {
            null
        }
    }

    private fun fetchApiInfo(currentVersionCode: Int): UpdateInfo? = try {
        val request = Request.Builder()
            .url(latestUrl)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "CampusAssistant-Android")
            .build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) null
            else GitHubReleaseParser.parse(resp.body?.string().orEmpty())
                ?.takeIf { UpdateLogic.isNewer(it, currentVersionCode, "") }
        }
    } catch (e: Exception) {
        null
    }

    private fun checkViaApi(currentVersionCode: Int, currentVersionName: String): UpdateCheckResult {
        val request = Request.Builder()
            .url(latestUrl)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "CampusAssistant-Android")
            .build()
        return try {
            client.newCall(request).execute().use { resp ->
                when {
                    resp.code == 404 -> UpdateCheckResult.Failed("仓库尚未发布任何 Release")
                    !resp.isSuccessful -> UpdateCheckResult.Failed("检查更新失败（HTTP ${resp.code}）")
                    else -> {
                        val body = resp.body?.string().orEmpty()
                        val info = GitHubReleaseParser.parse(body)
                            ?: return UpdateCheckResult.Failed("最新 Release 中没有找到 APK 安装包")
                        if (UpdateLogic.isNewer(info, currentVersionCode, currentVersionName)) {
                            UpdateCheckResult.Available(info)
                        } else {
                            UpdateCheckResult.UpToDate
                        }
                    }
                }
            }
        } catch (e: IOException) {
            UpdateCheckResult.Failed("网络异常，请检查网络后重试")
        } catch (e: Exception) {
            UpdateCheckResult.Failed("检查更新失败：${e.message ?: "未知错误"}")
        }
    }

    /** 下载 APK 到 cacheDir/updates/update.apk；若 Release 附带 SHA256SUMS.txt 则校验哈希。 */
    fun download(info: UpdateInfo, onProgress: (Float) -> Unit): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val target = File(dir, "update.apk")
        val part = File(dir, "update.apk.part")
        // 同一大小且已存在的安装包直接复用（签名会在调用方再校验）
        if (target.exists() && info.apkSize > 0L && target.length() == info.apkSize) return target
        if (part.exists()) part.delete()

        val request = Request.Builder().url(info.apkUrl)
            .header("User-Agent", "CampusAssistant-Android")
            .build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("下载失败（HTTP ${resp.code}）")
            val body = resp.body ?: throw IOException("下载失败：响应为空")
            val total = body.contentLength().takeIf { it > 0L } ?: info.apkSize
            var read = 0L
            body.byteStream().use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        read += n
                        if (total > 0L) onProgress((read.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
        }
        // 若发布时附带 SHA256SUMS.txt，则比对下载文件的哈希
        val sumsUrl = info.sha256SumsUrl
        if (!sumsUrl.isNullOrBlank()) {
            val expected = fetchText(sumsUrl)?.let { Sha256Util.findSum(it, info.apkName) }
            if (expected != null) {
                val actual = Sha256Util.ofFile(part)
                if (!actual.equals(expected, ignoreCase = true)) {
                    part.delete()
                    throw IOException("安装包校验失败（SHA-256 不一致），已取消下载")
                }
            }
        }
        if (target.exists()) target.delete()
        if (!part.renameTo(target)) {
            part.delete()
            throw IOException("保存安装包失败")
        }
        return target
    }

    private fun fetchText(url: String): String? = try {
        val request = Request.Builder().url(url).header("User-Agent", "CampusAssistant-Android").build()
        client.newCall(request).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
    } catch (e: Exception) {
        null
    }

    /** 校验下载的 APK 与当前 App 包名一致、签名证书一致，防止安装被替换的包。 */
    fun signatureMatches(apk: File): Boolean {
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val flags = if (Build.VERSION.SDK_INT >= 28) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val remote: PackageInfo = try {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(apk.absolutePath, flags)
        } catch (e: Exception) {
            null
        } ?: return false
        if (remote.packageName != context.packageName) return false
        val self: PackageInfo = try {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, flags)
        } catch (e: Exception) {
            null
        } ?: return false
        val a = certDigests(remote)
        val b = certDigests(self)
        return a.isNotEmpty() && a == b
    }

    private fun certDigests(pkg: PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= 28) {
            val info = pkg.signingInfo ?: return emptySet()
            if (info.hasMultipleSigners()) info.apkContentsSigners else info.signingCertificateHistory
        } else {
            @Suppress("DEPRECATION")
            pkg.signatures ?: return emptySet()
        }
        return sigs.map { Sha256Util.hex(it.toByteArray()) }.toSet()
    }

    fun canInstallPackages(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    /** 通过 FileProvider 把下载的 APK 交给系统安装器；返回是否成功发起。 */
    fun install(apk: File): Boolean = try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(intent)
        true
    } catch (e: Exception) {
        false
    }
}
