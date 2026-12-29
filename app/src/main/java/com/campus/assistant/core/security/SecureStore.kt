package com.campus.assistant.core.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * 本机加密存储（Android Keystore 主密钥 + AES-256 加密的 SharedPreferences）。
 * 只存凭据与登录态，不保存明文账号目录。
 */
class SecureStore(context: Context) {
    private val prefs: SharedPreferences = run {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "campus_secure_prefs",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    // ── 教务 ──
    fun eduActiveUser(): String? = prefs.getString(KEY_EDU_ACTIVE, null)

    fun eduPassword(user: String): String? = prefs.getString("edu_pwd_$user", null)

    fun saveEdu(user: String, password: String) {
        prefs.edit()
            .putString(KEY_EDU_ACTIVE, user)
            .putString("edu_pwd_$user", password)
            .apply()
    }

    fun clearEdu(user: String) {
        prefs.edit()
            .remove("edu_pwd_$user")
            .remove(KEY_EDU_ACTIVE)
            .apply()
    }

    // ── 趣智校园 ──
    fun qzxySession(): QzxySession? {
        val phone = prefs.getString(KEY_QZ_PHONE, null) ?: return null
        val loginCode = prefs.getString(KEY_QZ_LOGIN_CODE, null) ?: return null
        return QzxySession(
            telephone = phone,
            password = prefs.getString(KEY_QZ_PWD, null).orEmpty(),
            loginCode = loginCode,
            userId = prefs.getString(KEY_QZ_USER_ID, "").orEmpty(),
            accountId = prefs.getString(KEY_QZ_ACCOUNT_ID, "").orEmpty(),
            projectId = prefs.getString(KEY_QZ_PROJECT_ID, "").orEmpty()
        )
    }

    fun saveQzxy(session: QzxySession) {
        prefs.edit()
            .putString(KEY_QZ_PHONE, session.telephone)
            .putString(KEY_QZ_PWD, session.password)
            .putString(KEY_QZ_LOGIN_CODE, session.loginCode)
            .putString(KEY_QZ_USER_ID, session.userId)
            .putString(KEY_QZ_ACCOUNT_ID, session.accountId)
            .putString(KEY_QZ_PROJECT_ID, session.projectId)
            .apply()
    }

    fun clearQzxy() {
        prefs.edit()
            .remove(KEY_QZ_PHONE)
            .remove(KEY_QZ_PWD)
            .remove(KEY_QZ_LOGIN_CODE)
            .remove(KEY_QZ_USER_ID)
            .remove(KEY_QZ_ACCOUNT_ID)
            .remove(KEY_QZ_PROJECT_ID)
            .apply()
    }

    data class QzxySession(
        val telephone: String,
        val password: String,
        val loginCode: String,
        val userId: String,
        val accountId: String,
        val projectId: String
    )

    // ── 易校园（电费） ──
    fun elecCredential(): com.campus.assistant.data.electricity.ElecCredential? {
        val shiro = prefs.getString(KEY_ELEC_SHIRO, null) ?: return null
        if (shiro.isBlank()) return null
        return com.campus.assistant.data.electricity.ElecCredential(
            shiroJid = shiro,
            ymId = prefs.getString(KEY_ELEC_YMID, "").orEmpty()
        )
    }

    fun saveElec(credential: com.campus.assistant.data.electricity.ElecCredential) {
        prefs.edit()
            .putString(KEY_ELEC_SHIRO, credential.shiroJid)
            .putString(KEY_ELEC_YMID, credential.ymId)
            .apply()
    }

    fun clearElec() {
        prefs.edit()
            .remove(KEY_ELEC_SHIRO)
            .remove(KEY_ELEC_YMID)
            .apply()
    }

    private companion object {
        const val KEY_EDU_ACTIVE = "edu_active_user"
        const val KEY_QZ_PHONE = "qz_phone"
        const val KEY_QZ_PWD = "qz_pwd"
        const val KEY_QZ_LOGIN_CODE = "qz_login_code"
        const val KEY_QZ_USER_ID = "qz_user_id"
        const val KEY_QZ_ACCOUNT_ID = "qz_account_id"
        const val KEY_QZ_PROJECT_ID = "qz_project_id"
        const val KEY_ELEC_SHIRO = "elec_shiro_jid"
        const val KEY_ELEC_YMID = "elec_ym_id"
    }
}
