package com.campus.assistant.ui.water

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * 唤起支付宝（饮水机实际出水在支付宝「趣智校园」小程序里完成）。
 *
 * 背景：学校饮水机在趣智校园官方 App 里扫码或蓝牙连接后，也会跳转到支付宝「趣智校园」小程序使用，
 * 因此本应用不再直接调用趣智校园的开启/结束接口，只负责把用户送到支付宝扫一扫。
 *
 * 支付宝官方小程序唤起 scheme：alipays://platformapi/startapp?appId={appId}
 * 支付宝扫一扫：alipays://platformapi/startapp?saId=10000007
 */
object AlipayLauncher {
    /** 支付宝包名（Android）。 */
    const val ALIPAY_PACKAGE = "com.eg.android.AlipayGphone"

    /** 支付宝扫一扫。 */
    const val SCAN_URI = "alipays://platformapi/startapp?saId=10000007"

    /** 支付宝首页。 */
    const val HOME_URI = "alipays://platformapi/startapp"

    /** 打开支付宝扫一扫；返回 false 表示未安装支付宝或无法唤起。 */
    fun openScan(context: Context): Boolean =
        launch(context, SCAN_URI, ALIPAY_PACKAGE) ||
            launch(context, SCAN_URI, null) ||
            launch(context, HOME_URI, ALIPAY_PACKAGE) ||
            launch(context, HOME_URI, null)

    /** 直接打开支付宝「趣智校园」小程序（需要配置小程序 appId）。 */
    fun miniProgramUri(appId: String): String =
        "alipays://platformapi/startapp?appId=${Uri.encode(appId)}"

    fun openMiniProgram(context: Context, appId: String): Boolean {
        if (appId.isBlank()) return false
        val uri = miniProgramUri(appId)
        return launch(context, uri, ALIPAY_PACKAGE) || launch(context, uri, null)
    }

    private fun launch(context: Context, uri: String, packageName: String?): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri))
        if (packageName != null) intent.setPackage(packageName)
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            if (intent.resolveActivity(context.packageManager) == null) return false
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
