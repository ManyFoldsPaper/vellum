package com.vellum.keyboard

import android.content.Context
import android.content.SharedPreferences
import com.vellum.design.SettingsClient

/**
 * Keyboard settings bridge.
 *
 * Writes go to the launcher's settings provider through [SettingsClient]. When the launcher is
 * not installed (or rejects the write) the value is mirrored into a private SharedPreferences file
 * owned by the keyboard so the standalone IME keeps its preferences. Reads prefer the local mirror
 * whenever it holds an explicitly written value.
 */
object KeyboardPrefs {
    private const val FILE = "vellum_keyboard_prefs"

    private fun local(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun getBoolean(ctx: Context, key: String, def: Boolean): Boolean {
        val p = local(ctx)
        if (p.contains(key)) return p.getBoolean(key, def)
        return SettingsClient.getBoolean(ctx, key, def)
    }

    fun getString(ctx: Context, key: String, def: String): String {
        val p = local(ctx)
        if (p.contains(key)) return p.getString(key, def) ?: def
        return SettingsClient.getString(ctx, key, def) ?: def
    }

    fun put(ctx: Context, key: String, value: Any) {
        val reachedLauncher = SettingsClient.put(ctx, key, value)
        val e = local(ctx).edit()
        if (reachedLauncher) {
            // The launcher provider is the source of truth; drop any stale local mirror.
            e.remove(key)
        } else {
            when (value) {
                is Boolean -> e.putBoolean(key, value)
                is Int -> e.putInt(key, value)
                is Long -> e.putLong(key, value)
                is Float -> e.putFloat(key, value)
                is String -> e.putString(key, value)
            }
        }
        e.apply()
    }
}
