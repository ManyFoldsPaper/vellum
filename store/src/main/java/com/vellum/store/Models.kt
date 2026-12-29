package com.vellum.store

import android.content.Context
import android.net.Uri
import com.vellum.design.SettingsClient
import com.vellum.design.VellumPrefs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * One installable application from the F-Droid public repository index.
 * Fields mirror the real index data only: there are no ratings, review counts or download
 * figures because the index does not publish them.
 */
data class StoreApp(
    val packageName: String,
    val name: String,
    val summary: String,
    val description: String,
    val icon: String,
    val screenshots: List<String>,
    val categories: List<String>,
    val license: String,
    val versionName: String,
    val versionCode: Long,
    val size: Long,
    val hash: String,
    val apkName: String,
    val permissions: List<String>,
    val updatedAt: Long
) {
    /** Placeholder glyph used until the real icon has been downloaded. */
    val monogram: String
        get() = name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"

    val primaryCategory: String
        get() = categories.firstOrNull() ?: "Uncategorised"

    val iconKey: String
        get() = "$packageName|$icon"
}

object StoreFormat {
    fun size(bytes: Long): String {
        if (bytes <= 0L) return "Unknown"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
        return String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
    }

    fun date(millis: Long): String {
        if (millis <= 0L) return "Unknown"
        return try {
            SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(millis))
        } catch (_: Throwable) { "Unknown" }
    }

    /** "android.permission.INTERNET" -> "Internet"; leaves vendor permissions mostly intact. */
    fun permission(raw: String): String {
        var p = raw.trim()
        if (p.startsWith("android.permission.")) p = p.removePrefix("android.permission.")
        return p.split('_').joinToString(" ") { part ->
            if (part.isEmpty()) part else part[0].uppercaseChar() + part.substring(1).lowercase(Locale.US)
        }
    }
}

object RepoUrls {
    private fun enc(s: String): String = Uri.encode(s)

    fun iconUrl(repo: String, app: StoreApp): String? {
        if (app.icon.isBlank()) return null
        return "${repo.trimEnd('/')}/${enc(app.packageName)}/en-US/${enc(app.icon)}"
    }

    fun screenshotUrl(repo: String, app: StoreApp, shot: String): String =
        "${repo.trimEnd('/')}/${enc(app.packageName)}/en-US/phoneScreenshots/${enc(shot)}"

    fun apkUrl(repo: String, app: StoreApp): String =
        "${repo.trimEnd('/')}/${enc(app.apkName)}"
}

/**
 * Store settings wrapper. Values written by this app are mirrored to a private local
 * preference file so the store keeps working when the Vellum launcher (settings provider)
 * is not installed; when a local mirror exists it wins over the launcher snapshot.
 */
object StorePrefs {
    const val DEFAULT_REPO = "https://f-droid.org/repo"
    private const val FILE = "vellum_store_local"
    private const val KEY_REPO = VellumPrefs.STORE_REPO
    private const val KEY_SYNC = VellumPrefs.STORE_LAST_SYNC
    private const val KEY_WIFI = VellumPrefs.STORE_WIFI_ONLY

    private fun sp(c: Context) = c.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun normalizeRepo(url: String?): String {
        val v = (url ?: "").trim().trimEnd('/')
        return if (v.isEmpty() || (!v.startsWith("http://") && !v.startsWith("https://"))) DEFAULT_REPO else v
    }

    fun repo(c: Context): String {
        val local = sp(c).getString(KEY_REPO, null)
        val remote = try { SettingsClient.getString(c, KEY_REPO, DEFAULT_REPO) } catch (_: Throwable) { null }
        return normalizeRepo(local ?: remote)
    }

    fun setRepo(c: Context, url: String) {
        val v = normalizeRepo(url)
        sp(c).edit().putString(KEY_REPO, v).apply()
        try { SettingsClient.put(c, KEY_REPO, v) } catch (_: Throwable) {}
    }

    fun lastSync(c: Context): Long {
        val local = sp(c).getLong(KEY_SYNC, -1L)
        if (local >= 0L) return local
        return try { SettingsClient.getLong(c, KEY_SYNC, 0L) } catch (_: Throwable) { 0L }
    }

    fun setLastSync(c: Context, millis: Long) {
        sp(c).edit().putLong(KEY_SYNC, millis).apply()
        try { SettingsClient.put(c, KEY_SYNC, millis) } catch (_: Throwable) {}
    }

    fun wifiOnly(c: Context): Boolean {
        val p = sp(c)
        if (p.contains(KEY_WIFI)) return p.getBoolean(KEY_WIFI, false)
        return try { SettingsClient.getBoolean(c, KEY_WIFI, false) } catch (_: Throwable) { false }
    }

    fun setWifiOnly(c: Context, value: Boolean) {
        sp(c).edit().putBoolean(KEY_WIFI, value).apply()
        try { SettingsClient.put(c, KEY_WIFI, value) } catch (_: Throwable) {}
    }
}
