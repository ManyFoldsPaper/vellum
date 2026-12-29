package com.vellum.launcher

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import com.vellum.design.VellumPrefs

/**
 * Signature-protected bridge so Vellum Settings (and other companion apps) can read and change
 * launcher-owned settings without deprecated sharedUserId or unreliable multi-process SharedPreferences.
 */
class VellumSettingsProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val ctx = context ?: return Bundle()
        val prefs = VellumPrefs.get(ctx)
        val out = Bundle()
        when (method) {
            "getAll" -> {
                for ((k, v) in prefs.all) {
                    when (v) {
                        is Boolean -> out.putBoolean(k, v)
                        is Int -> out.putInt(k, v)
                        is Long -> out.putLong(k, v)
                        is Float -> out.putFloat(k, v)
                        is String -> out.putString(k, v)
                    }
                }
                out.putBoolean("_provider", true)
            }
            "put" -> {
                if (arg == null || extras == null) { out.putBoolean("ok", false); return out }
                @Suppress("DEPRECATION")
                val v = extras.get("v")
                val e = prefs.edit()
                when (v) {
                    is Boolean -> e.putBoolean(arg, v)
                    is Int -> e.putInt(arg, v)
                    is Long -> e.putLong(arg, v)
                    is Float -> e.putFloat(arg, v)
                    is String -> e.putString(arg, v)
                    else -> { out.putBoolean("ok", false); return out }
                }
                e.apply()
                out.putBoolean("ok", true)
                try { ctx.sendBroadcast(Intent(VellumPrefs.ACTION_CHANGED)) } catch (_: Throwable) {}
            }
        }
        return out
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
