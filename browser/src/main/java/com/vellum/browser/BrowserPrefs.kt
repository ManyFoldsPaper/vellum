package com.vellum.browser

import android.content.Context
import android.content.SharedPreferences
import com.vellum.design.SettingsClient
import com.vellum.design.VellumPrefs
import org.json.JSONArray
import org.json.JSONObject

/** A saved bookmark: title shown in lists, URL loaded when tapped. */
data class Bookmark(val title: String, val url: String)

/** One entry of the local browsing history. */
data class HistoryEntry(val title: String, val url: String, val time: Long)

/**
 * Browser-owned preferences.
 *
 * The launcher owns the global settings (search engine, bookmarks, home page) and exposes them
 * through [SettingsClient]. Companion apps must remain usable when the launcher is absent, so the
 * browser keeps its own local mirror in the `browser_prefs` file:
 *
 *  - Reads prefer the mirror when it is present, otherwise they ask [SettingsClient] (which falls
 *    back to its own local copy when the launcher provider is unreachable).
 *  - Writes always go through [SettingsClient.put] first. If the provider accepted the value the
 *    mirror entry is dropped so later reads see the launcher's authoritative copy; if the write
 *    failed (launcher missing or provider refused) the value is kept in the mirror.
 */
object BrowserPrefs {
    private const val LOCAL = "browser_prefs"
    private const val K_SEARCH = "search_engine"
    private const val K_BOOKMARKS = "bookmarks"

    private const val HISTORY_FILE = "browser_history"
    private const val K_HISTORY = "entries"
    private const val K_SESSION_TABS = "session_tabs"
    private const val K_SESSION_INDEX = "session_index"
    const val MAX_HISTORY = 100

    val SEARCH_ENGINES = listOf("google", "duckduckgo", "bing", "brave")

    private fun local(c: Context): SharedPreferences =
        c.applicationContext.getSharedPreferences(LOCAL, Context.MODE_PRIVATE)

    // ---------------------------------------------------------------------------------------------
    // Search engine
    // ---------------------------------------------------------------------------------------------

    fun searchEngine(c: Context): String {
        val raw = local(c).getString(K_SEARCH, null)
            ?: SettingsClient.getString(c, VellumPrefs.BROWSER_SEARCH, null)
            ?: "google"
        val key = raw.trim().lowercase()
        return if (key in SEARCH_ENGINES) key else "google"
    }

    fun setSearchEngine(c: Context, engine: String) {
        val key = engine.trim().lowercase()
        if (key !in SEARCH_ENGINES) return
        val synced = SettingsClient.put(c, VellumPrefs.BROWSER_SEARCH, key)
        val e = local(c).edit()
        if (synced) e.remove(K_SEARCH) else e.putString(K_SEARCH, key)
        e.apply()
    }

    fun searchEngineLabel(engine: String): String = when (engine) {
        "duckduckgo" -> "DuckDuckGo"
        "bing" -> "Bing"
        "brave" -> "Brave Search"
        else -> "Google"
    }

    // ---------------------------------------------------------------------------------------------
    // Home page
    // ---------------------------------------------------------------------------------------------

    /** Home page URL configured in Vellum Settings; blank means "show the start page". */
    fun homeUrl(c: Context): String {
        val raw = SettingsClient.getString(c, VellumPrefs.BROWSER_HOME, null)?.trim().orEmpty()
        return if (raw.isEmpty()) "" else normalizeHome(raw)
    }

    private fun normalizeHome(raw: String): String = when {
        raw.startsWith("http://", true) || raw.startsWith("https://", true) -> raw
        else -> "https://$raw"
    }

    // ---------------------------------------------------------------------------------------------
    // Bookmarks (JSON array in VellumPrefs.BROWSER_BOOKMARKS)
    // ---------------------------------------------------------------------------------------------

    fun bookmarks(c: Context): List<Bookmark> {
        val raw = local(c).getString(K_BOOKMARKS, null)
            ?: SettingsClient.getString(c, VellumPrefs.BROWSER_BOOKMARKS, null)
            ?: return emptyList()
        return parseBookmarks(raw)
    }

    private fun parseBookmarks(raw: String): List<Bookmark> {
        val out = ArrayList<Bookmark>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val url = o.optString("url", "").trim()
                if (!isWebUrl(url)) continue
                val title = o.optString("title", "").trim().ifEmpty { displayHost(url) }
                out.add(Bookmark(title, url))
            }
        } catch (_: Throwable) {
            return emptyList()
        }
        return out
    }

    fun saveBookmarks(c: Context, list: List<Bookmark>) {
        val arr = JSONArray()
        for (b in list) {
            if (!isWebUrl(b.url)) continue
            try {
                arr.put(JSONObject().apply {
                    put("title", b.title)
                    put("url", b.url)
                })
            } catch (_: Throwable) { }
        }
        val json = arr.toString()
        val synced = SettingsClient.put(c, VellumPrefs.BROWSER_BOOKMARKS, json)
        val e = local(c).edit()
        if (synced) e.remove(K_BOOKMARKS) else e.putString(K_BOOKMARKS, json)
        e.apply()
    }

    // ---------------------------------------------------------------------------------------------
    // History (local only, most recent first, capped at MAX_HISTORY)
    // ---------------------------------------------------------------------------------------------

    fun history(c: Context): List<HistoryEntry> {
        val raw = c.applicationContext.getSharedPreferences(HISTORY_FILE, Context.MODE_PRIVATE)
            .getString(K_HISTORY, null) ?: return emptyList()
        val out = ArrayList<HistoryEntry>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val url = o.optString("url", "")
                if (!isWebUrl(url)) continue
                out.add(HistoryEntry(o.optString("title", ""), url, o.optLong("time", 0L)))
            }
        } catch (_: Throwable) {
            return emptyList()
        }
        return out
    }

    private fun saveHistory(c: Context, list: List<HistoryEntry>) {
        val arr = JSONArray()
        for (h in list.take(MAX_HISTORY)) {
            try {
                arr.put(JSONObject().apply {
                    put("title", h.title); put("url", h.url); put("time", h.time)
                })
            } catch (_: Throwable) { }
        }
        c.applicationContext.getSharedPreferences(HISTORY_FILE, Context.MODE_PRIVATE)
            .edit().putString(K_HISTORY, arr.toString()).apply()
    }

    fun addHistory(c: Context, title: String, url: String) {
        if (!isWebUrl(url)) return
        val cleanTitle = title.trim().ifEmpty { displayHost(url) }
        val list = ArrayList(history(c))
        list.removeAll { it.url == url }
        list.add(0, HistoryEntry(cleanTitle, url, System.currentTimeMillis()))
        saveHistory(c, list.take(MAX_HISTORY))
    }

    fun clearHistory(c: Context) {
        c.applicationContext.getSharedPreferences(HISTORY_FILE, Context.MODE_PRIVATE)
            .edit().remove(K_HISTORY).apply()
    }

    // ---------------------------------------------------------------------------------------------
    // Session (open tabs, saved outside the settings provider: purely local browser state)
    // ---------------------------------------------------------------------------------------------

    fun sessionTabs(c: Context): String? =
        c.applicationContext.getSharedPreferences(HISTORY_FILE, Context.MODE_PRIVATE).getString(K_SESSION_TABS, null)

    fun sessionIndex(c: Context): Int =
        c.applicationContext.getSharedPreferences(HISTORY_FILE, Context.MODE_PRIVATE).getInt(K_SESSION_INDEX, 0)

    fun saveSession(c: Context, tabsJson: String, index: Int) {
        c.applicationContext.getSharedPreferences(HISTORY_FILE, Context.MODE_PRIVATE).edit()
            .putString(K_SESSION_TABS, tabsJson).putInt(K_SESSION_INDEX, index).apply()
    }

    // ---------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------

    fun isWebUrl(url: String): Boolean {
        val u = url.trim()
        return u.startsWith("http://", true) || u.startsWith("https://", true)
    }

    /** Host part of [url] (without "www."), or the raw URL when it cannot be parsed. */
    fun displayHost(url: String): String {
        return try {
            val uri = android.net.Uri.parse(url)
            val h = uri.host ?: return url
            h.removePrefix("www.")
        } catch (_: Throwable) {
            url
        }
    }
}
