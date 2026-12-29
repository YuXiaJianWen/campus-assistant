package com.campus.assistant.ui.water

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * 唤起支付宝里的「趣智校园」小程序（饮水机实际出水在小程序里完成）。
 *
 * 背景：学校饮水机在趣智校园官方 App 里扫码或蓝牙连接后，也会跳转到支付宝「趣智校园」小程序使用，
 * 因此本应用不再直接调用趣智校园的开启/结束接口，而是直接把用户送到支付宝的「趣智校园」小程序。
 *
 * 小程序 appId 来源（非猜测）：
 * 1. 第三方实测逆向项目 JUWPHub（Inonvation/JUWPHub，设计文档 04e-modules-services.md）记录
 *    趣智校园支付宝小程序 appId 为 2018090661238647，并给出真机跑通的深链格式
 *    alipays://platformapi/startapp?appId=2018090661238647&page=pages/recharge/recharge；
 * 2. 官方 APK 6.5.32 内 assets/mpaas.properties 记录 AppId=ALIPUB080DFB9030956，
 *    与上述文档「官方 App 用 mPaaS 把同一个小程序嵌在应用内跑」一致。
 *
 * 小程序内部页面路径（饮水设备页）未能从官方加固 APK 中核实，因此这里只拼 appId 打开小程序首页，
 * 不猜测 page/query 参数，由用户在小程序内扫码或连接设备。
 */
object AlipayLauncher {
    /** 支付宝包名（Android）。 */
    const val ALIPAY_PACKAGE = "com.eg.android.AlipayGphone"

    /** 支付宝「趣智校园」小程序 appId（来自 JUWPHub 实测记录，与官方 APK 的 mPaaS 配置吻合）。 */
    const val MINI_APP_ID = "2018090661238647"

    /** 打开支付宝「趣智校园」小程序首页的深链。 */
    const val MINI_URI = "alipays://platformapi/startapp?appId=2018090661238647"

    /** 支付宝首页。 */
    const val HOME_URI = "alipays://platformapi/startapp"

    /** 打开支付宝「趣智校园」小程序；返回 false 表示未安装支付宝或无法唤起。 */
    fun openMiniProgram(context: Context): Boolean =
        launch(context, MINI_URI, ALIPAY_PACKAGE) || launch(context, MINI_URI, null)

    /** 使用指定 appId 拼出支付宝小程序深链。 */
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
