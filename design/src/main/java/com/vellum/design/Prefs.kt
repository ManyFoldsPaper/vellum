package com.vellum.design

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.os.Bundle

/**
 * Settings are owned by the launcher process (the source of truth) and exposed to companion
 * apps through a signature-protected ContentProvider. Companion apps call [SettingsClient],
 * which falls back to local preferences if the launcher is not installed, so every companion
 * app remains usable on its own.
 */
object VellumPrefs {
    const val FILE = "vellum_prefs"
    const val ACTION_CHANGED = "com.vellum.SETTINGS_CHANGED"
    const val AUTHORITY = "com.vellum.launcher.settings"

    // Launcher / environment
    const val GLOSS = "gloss_enabled"
    const val LABELS = "labels_enabled"
    const val TABLET_MODE = "tablet_mode"            // auto | phone | tablet
    const val HOME_SCALE = "home_icon_scale"         // 0.85 .. 1.15
    const val PAGE_ANIM = "page_animation"
    const val JIGGLE = "jiggle_enabled"
    const val LAYOUT = "layout_json"
    const val KNOWN_APPS = "known_packages"
    const val ICON_OVERRIDES = "icon_overrides"
    const val LABEL_OVERRIDES = "label_overrides"
    const val WALLPAPER_ID = "wallpaper_id"
    const val WALLPAPER_LOCK_SAME = "wallpaper_lock_same"
    const val LOCK_ENABLED = "lock_enabled"
    const val LOCK_TIMEOUT = "lock_timeout_sec"
    const val LOCK_SHOW_CLOCK = "lock_show_clock"
    const val PASSCODE_ENABLED = "passcode_enabled"
    const val PASSCODE_HASH = "passcode_hash"
    const val PASSCODE_SALT = "passcode_salt"
    const val BADGES = "badge_counts"
    const val ROOT_ENABLED = "root_enabled"
    const val HIDDEN_ITEMS = "hidden_items"

    // Keyboard
    const val KB_LAYOUT = "kb_layout"                // qwerty | azerty | qwertz
    const val KB_SOUND = "kb_sound"
    const val KB_HAPTICS = "kb_haptics"
    const val KB_POPUP = "kb_popup"

    // Browser
    const val BROWSER_HOME = "browser_home"
    const val BROWSER_SEARCH = "browser_search"      // google | duckduckgo | bing | brave
    const val BROWSER_BOOKMARKS = "browser_bookmarks"

    // Store
    const val STORE_REPO = "store_repo"
    const val STORE_LAST_SYNC = "store_last_sync"
    const val STORE_WIFI_ONLY = "store_wifi_only"

    fun get(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}

/** Snapshot access for companion apps, backed by the launcher provider when available. */
object SettingsClient {
    @Volatile private var cache: Bundle? = null
    @Volatile private var lastLoad = 0L

    private fun provider(context: Context): Bundle? = try {
        context.contentResolver.call(
            Uri.parse("content://${VellumPrefs.AUTHORITY}"), "getAll", null, null
        )
    } catch (_: Throwable) { null }

    private fun local(context: Context): Bundle {
        val p = context.applicationContext.getSharedPreferences("vellum_local_prefs", Context.MODE_PRIVATE)
        val b = Bundle()
        for ((k, v) in p.all) putAny(b, k, v)
        return b
    }

    private fun putAny(b: Bundle, key: String, value: Any?) {
        when (value) {
            is Boolean -> b.putBoolean(key, value)
            is Int -> b.putInt(key, value)
            is Long -> b.putLong(key, value)
            is Float -> b.putFloat(key, value)
            is String -> b.putString(key, value)
        }
    }

    fun invalidate() { cache = null }

    @Synchronized
    fun snapshot(context: Context, maxAgeMs: Long = 1500L): Bundle {
        val now = System.currentTimeMillis()
        val c = cache
        if (c != null && now - lastLoad < maxAgeMs) return c
        val fresh = provider(context) ?: local(context)
        cache = fresh
        lastLoad = now
        return fresh
    }

    fun getBoolean(ctx: Context, key: String, def: Boolean): Boolean {
        val b = snapshot(ctx)
        return if (b.containsKey(key)) b.getBoolean(key, def) else def
    }
    fun getString(ctx: Context, key: String, def: String?): String? {
        val b = snapshot(ctx)
        return if (b.containsKey(key)) b.getString(key, def) else def
    }
    fun getInt(ctx: Context, key: String, def: Int): Int {
        val b = snapshot(ctx)
        return if (b.containsKey(key)) b.getInt(key, def) else def
    }
    fun getFloat(ctx: Context, key: String, def: Float): Float {
        val b = snapshot(ctx)
        return if (b.containsKey(key)) b.getFloat(key, def) else def
    }
    fun getLong(ctx: Context, key: String, def: Long): Long {
        val b = snapshot(ctx)
        return if (b.containsKey(key)) b.getLong(key, def) else def
    }

    /** Writes a setting. Returns true if it reached the launcher provider. */
    fun put(context: Context, key: String, value: Any): Boolean {
        val b = Bundle()
        when (value) {
            is Boolean -> b.putBoolean("v", value)
            is Int -> b.putInt("v", value)
            is Long -> b.putLong("v", value)
            is Float -> b.putFloat("v", value)
            is String -> b.putString("v", value)
            else -> return false
        }
        val ok = try {
            context.contentResolver.call(
                Uri.parse("content://${VellumPrefs.AUTHORITY}"), "put", key, b
            )?.getBoolean("ok", false) ?: false
        } catch (_: Throwable) { false }
        if (!ok) {
            // Standalone fallback: keep the value locally so the app still behaves consistently.
            val p = context.applicationContext.getSharedPreferences("vellum_local_prefs", Context.MODE_PRIVATE)
            val e = p.edit()
            when (value) {
                is Boolean -> e.putBoolean(key, value)
                is Int -> e.putInt(key, value)
                is Long -> e.putLong(key, value)
                is Float -> e.putFloat(key, value)
                is String -> e.putString(key, value)
            }
            e.apply()
        }
        cache = null
        return ok
    }

    fun launcherInstalled(context: Context): Boolean =
        context.packageManager.getPackageInfo("com.vellum.launcher", 0) != null

    /** Registers a dynamic listener for settings invalidations. Caller must unregister. */
    fun registerListener(context: Context, listener: () -> Unit): BroadcastReceiver {
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) { invalidate(); listener() }
        }
        val f = IntentFilter(VellumPrefs.ACTION_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(r, f, Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(r, f)
        }
        return r
    }
}
