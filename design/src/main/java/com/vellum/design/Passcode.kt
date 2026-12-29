package com.vellum.design

import android.content.Context
import java.security.MessageDigest
import java.security.SecureRandom

/** Salted SHA-256 storage for the optional four-digit lock passcode. Plain digits are never persisted. */
object Passcode {
    fun hash(code: String, salt: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val digest = md.digest("$salt:$code".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun newSalt(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /** Reads salt + hash straight from launcher prefs while inside the launcher. */
    fun setLocal(context: Context, code: String) {
        val salt = newSalt()
        VellumPrefs.get(context).edit()
            .putString(VellumPrefs.PASSCODE_SALT, salt)
            .putString(VellumPrefs.PASSCODE_HASH, hash(code, salt))
            .putBoolean(VellumPrefs.PASSCODE_ENABLED, true)
            .apply()
    }

    fun clearLocal(context: Context) {
        VellumPrefs.get(context).edit()
            .remove(VellumPrefs.PASSCODE_SALT)
            .remove(VellumPrefs.PASSCODE_HASH)
            .putBoolean(VellumPrefs.PASSCODE_ENABLED, false)
            .apply()
    }

    fun isEnabledLocal(context: Context): Boolean {
        val p = VellumPrefs.get(context)
        return p.getBoolean(VellumPrefs.PASSCODE_ENABLED, false) && !p.getString(VellumPrefs.PASSCODE_HASH, null).isNullOrEmpty()
    }

    fun verifyLocal(context: Context, code: String): Boolean {
        val p = VellumPrefs.get(context)
        val salt = p.getString(VellumPrefs.PASSCODE_SALT, null) ?: return false
        val stored = p.getString(VellumPrefs.PASSCODE_HASH, null) ?: return false
        return hash(code, salt) == stored
    }

    /** For companion apps: verify using the SettingsClient snapshot. */
    fun verifyClient(context: Context, code: String): Boolean {
        val salt = SettingsClient.getString(context, VellumPrefs.PASSCODE_SALT, null) ?: return false
        val stored = SettingsClient.getString(context, VellumPrefs.PASSCODE_HASH, null) ?: return false
        return hash(code, salt) == stored
    }
}
