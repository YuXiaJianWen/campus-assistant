package com.campus.assistant.ui.legal

import android.content.Context

/**
 * 记录用户已同意的协议版本（仅保存版本号与同意时间，不包含任何个人信息）。
 * 协议版本升级后，[isAccepted] 返回 false，App 会重新弹出同意页。
 */
object AgreementStore {
    private const val PREFS_NAME = "campus_legal"
    private const val KEY_ACCEPTED_VERSION = "accepted_version"
    private const val KEY_ACCEPTED_AT = "accepted_at"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun acceptedVersion(context: Context): String? =
        prefs(context).getString(KEY_ACCEPTED_VERSION, null)

    fun isAccepted(context: Context): Boolean =
        acceptedVersion(context) == LegalInfo.LEGAL_VERSION

    fun acceptedAt(context: Context): Long =
        prefs(context).getLong(KEY_ACCEPTED_AT, 0L)

    fun accept(context: Context) {
        prefs(context).edit()
            .putString(KEY_ACCEPTED_VERSION, LegalInfo.LEGAL_VERSION)
            .putLong(KEY_ACCEPTED_AT, System.currentTimeMillis())
            .commit()
    }
}
