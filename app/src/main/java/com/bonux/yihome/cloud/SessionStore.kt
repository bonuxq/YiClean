package com.bonux.yihome.cloud

import android.content.Context
import android.content.SharedPreferences

class SessionStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("yiclean_session", Context.MODE_PRIVATE)

    fun saveSession(session: YiSession) {
        prefs.edit()
            .putString(KEY_REGION, session.region.code)
            .putString(KEY_EMAIL, session.email)
            .putString(KEY_USER_ID, session.userId)
            .putString(KEY_TOKEN, session.token)
            .putString(KEY_TOKEN_SECRET, session.tokenSecret)
            .putString(KEY_DISPLAY_NAME, session.displayName)
            .apply()
    }

    fun loadSession(): YiSession? {
        val userId = prefs.getString(KEY_USER_ID, null).orEmpty()
        val token = prefs.getString(KEY_TOKEN, null).orEmpty()
        val secret = prefs.getString(KEY_TOKEN_SECRET, null).orEmpty()
        if (userId.isBlank() || token.isBlank() || secret.isBlank()) return null
        return YiSession(
            region = YiRegion.fromCode(prefs.getString(KEY_REGION, YiRegion.EUROPE.code)),
            email = prefs.getString(KEY_EMAIL, "").orEmpty(),
            userId = userId,
            token = token,
            tokenSecret = secret,
            displayName = prefs.getString(KEY_DISPLAY_NAME, "").orEmpty()
        )
    }

    fun clearSession() {
        prefs.edit()
            .remove(KEY_USER_ID)
            .remove(KEY_TOKEN)
            .remove(KEY_TOKEN_SECRET)
            .remove(KEY_DISPLAY_NAME)
            .apply()
    }

    fun saveLastEmail(email: String, region: YiRegion) {
        prefs.edit()
            .putString(KEY_EMAIL, email)
            .putString(KEY_REGION, region.code)
            .apply()
    }

    fun getLastEmail(): String = prefs.getString(KEY_EMAIL, "").orEmpty()

    fun getLastRegion(): YiRegion = YiRegion.fromCode(prefs.getString(KEY_REGION, YiRegion.EUROPE.code))

    fun saveDevicePinPassword(uid: String, viewPassword: String) {
        prefs.edit().putString("pin_pwd_$uid", viewPassword).apply()
    }

    fun getDevicePinPassword(uid: String): String? = prefs.getString("pin_pwd_$uid", null)

    fun saveDevicePinCode(uid: String, pinCode: String) {
        prefs.edit().putString("pin_code_$uid", pinCode).apply()
    }

    fun getDevicePinCode(uid: String): String = prefs.getString("pin_code_$uid", "").orEmpty()

    fun clearDevicePinCache(uid: String) {
        prefs.edit().remove("pin_pwd_$uid").remove("pin_code_$uid").apply()
    }

    fun saveTnpInitString(initString: String) {
        if (initString.isNotBlank()) {
            prefs.edit().putString(KEY_TNP_INIT, initString).apply()
        }
    }

    fun getTnpInitString(): String = prefs.getString(KEY_TNP_INIT, "").orEmpty()

    companion object {
        private const val KEY_REGION = "region"
        private const val KEY_EMAIL = "email"
        private const val KEY_USER_ID = "user_id"
        private const val KEY_TOKEN = "token"
        private const val KEY_TOKEN_SECRET = "token_secret"
        private const val KEY_DISPLAY_NAME = "display_name"
        private const val KEY_TNP_INIT = "tnp_init_string"
    }
}
