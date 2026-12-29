package com.campus.assistant.ui.pickup

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * 取件码快捷打开（参考 pickup-code-launcher 的深链跳转流程，仅保留跳转逻辑，不含任何统计、广告或个人信息）。
 *
 * 跳转顺序：官方 App 深链 → （菜鸟）打开已安装 App → 官方 App 内置 HTTPS → 系统浏览器 / 默认处理。
 * 所有失败都被捕获，调用方根据返回值给出提示；不申请任何额外权限。
 */
enum class PickupDestination(
    val key: String,
    val title: String,
    val mark: String,
    val packageName: String,
    val appUris: List<String>,
    val webUri: String,
    val openAppWhenDeepLinkUnavailable: Boolean = false
) {
    PINDUODUO(
        key = "pinduoduo",
        title = "拼多多身份码",
        mark = "拼",
        packageName = "com.xunmeng.pinduoduo",
        appUris = listOf(
            "pinduoduo://com.xunmeng.pinduoduo/mdkd/package?tab=ID_CODE&entry_source=11&refer_page_name=login&refer_page_sn=10169",
            "pinduoduo://com.xunmeng.pinduoduo/mdkd/package?tab=ID_CODE&entry_source=11",
            "pinduoduo://com.xunmeng.pinduoduo/mdkd/package"
        ),
        webUri = "https://m.pinduoduo.net/mdkd/package?entry_source=18&extra_params=from_wx_jump%3D1&p_channel=0"
    ),
    PINDUODUO_PENDING(
        key = "pinduoduo_pending",
        title = "拼多多待取快递",
        mark = "拼",
        packageName = "com.xunmeng.pinduoduo",
        appUris = listOf("pinduoduo://com.xunmeng.pinduoduo/mdkd/package"),
        webUri = "https://m.pinduoduo.net/mdkd/package?entry_source=18&extra_params=from_wx_jump%3D1&p_channel=0"
    )
}

sealed interface PickupOpenResult {
    data class Opened(val via: String) : PickupOpenResult
    data object AppNotInstalledFallbackOpened : PickupOpenResult
    data object Failed : PickupOpenResult
}

object PickupLauncher {

    fun open(context: Context, destination: PickupDestination): PickupOpenResult {
        for (uri in destination.appUris) {
            if (tryOpen(context, uri, destination.packageName)) {
                return PickupOpenResult.Opened(uri)
            }
        }
        if (destination.openAppWhenDeepLinkUnavailable && tryOpenInstalledApp(context, destination.packageName)) {
            return PickupOpenResult.AppNotInstalledFallbackOpened
        }
        if (tryOpen(context, destination.webUri, destination.packageName)) {
            return PickupOpenResult.Opened(destination.webUri)
        }
        if (tryOpen(context, destination.webUri, null)) {
            return PickupOpenResult.Opened(destination.webUri)
        }
        return PickupOpenResult.Failed
    }

    private fun tryOpenInstalledApp(context: Context, packageName: String): Boolean {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (context !is android.app.Activity) launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(launchIntent)
            true
        } catch (e: ActivityNotFoundException) {
            false
        } catch (e: SecurityException) {
            false
        } catch (e: IllegalArgumentException) {
            false
        }
    }

    private fun tryOpen(context: Context, uri: String, packageName: String?): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri))
        if (packageName != null) intent.setPackage(packageName)
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            val resolved: ComponentName? = intent.resolveActivity(context.packageManager)
            if (resolved == null) return false
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            false
        } catch (e: SecurityException) {
            false
        } catch (e: IllegalArgumentException) {
            false
        }
    }
}
