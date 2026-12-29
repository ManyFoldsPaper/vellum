package com.vellum.extras

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.vellum.design.IosDialogs
import com.vellum.design.IosScaffold
import com.vellum.design.TextPainter
import com.vellum.design.Ui
import com.vellum.design.VTheme
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Vellum Video — a small federated-video browser built on the public PeerTube search index
 * (Sepia Search, https://sepiasearch.org / https://joinpeertube.org). The search screen is
 * rendered as local HTML into a WebView; selecting a result opens that PeerTube instance's own
 * watch page in the same WebView. Architecture (search + list + play in one shell) is inspired
 * by NewPipe (GPL-3.0), but no NewPipe source or code is used here.
 */
class VideoActivity : Activity() {
    private lateinit var scaffold: IosScaffold
    private lateinit var web: WebView
    private lateinit var input: EditText
    private var scale = 1f
    private var d = 1f
    private val lastQuery = ArrayList<String>()
    private var currentQuery = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.edgeToEdge(this)
        d = resources.displayMetrics.density
        val dm = resources.displayMetrics
        val wDp = dm.widthPixels / d; val hDp = dm.heightPixels / d
        val tablet = VTheme.isTablet(this, wDp, hDp)
        scale = VTheme.pageScale(wDp, hDp, tablet).coerceIn(0.85f, 1.4f)
        scaffold = IosScaffold(this)
        scaffold.applyScale(scale)
        scaffold.navBar.title = "Video"
        scaffold.navBar.setBack("", visible = false, action = null)
        scaffold.navBar.setRight("Home") { showHome() }
        setContentView(scaffold)

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xFF15161A.toInt()) }
        // Search bar row styled like the iOS 4 Safari field.
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((8f * scale * d).roundToInt(), (6f * scale * d).roundToInt(), (8f * scale * d).roundToInt(), (6f * scale * d).roundToInt())
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF3C4048.toInt(), 0xFF23262B.toInt()))
        }
        input = EditText(this).apply {
            hint = "Search PeerTube videos"
            setHintTextColor(0xFF9AA1AC.toInt())
            setTextColor(0xFF11161C.toInt())
            textSize = 15f * scale
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            setPadding((10f * scale * d).roundToInt(), 0, (10f * scale * d).roundToInt(), 0)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 8f * scale * d
                colors = intArrayOf(0xFFFFFFFF.toInt(), 0xFFE9EDF2.toInt())
            }
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH || actionId == android.view.inputmethod.EditorInfo.IME_ACTION_GO || actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                    submit(); true
                } else false
            }
        }
        bar.addView(input, LinearLayout.LayoutParams(0, (36f * scale * d).roundToInt(), 1f))
        val go = TextView(this).apply {
            text = "Search"
            setTextColor(Color.WHITE)
            textSize = 14f * scale
            gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF5D96E8.toInt(), 0xFF2B66C4.toInt())).apply { cornerRadius = 8f * scale * d }
            setOnClickListener { submit() }
        }
        val glp = LinearLayout.LayoutParams((70f * scale * d).roundToInt(), (36f * scale * d).roundToInt())
        glp.leftMargin = (6f * scale * d).roundToInt()
        bar.addView(go, glp)
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        web = WebView(this).apply { setBackgroundColor(0xFF15161A.toInt()) }
        root.addView(web, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        scaffold.setContent(root)

        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = false
            displayZoomControls = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            cacheMode = WebSettings.LOAD_DEFAULT
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                return intercept(request?.url?.toString().orEmpty())
            }
            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                return intercept(url.orEmpty())
            }
            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                if (request?.isForMainFrame == true) {
                    val failing = request.url?.toString().orEmpty()
                    if (failing.startsWith("http")) showErrorPage(failing)
                }
            }
        }
        showHome()
    }

    private fun intercept(url: String): Boolean {
        if (url.startsWith("vellum://search?q=")) {
            val q = Uri.decode(url.removePrefix("vellum://search?q="))
            input.setText(q)
            search(q)
            return true
        }
        if (url == "vellum://home") { showHome(); return true }
        if (url == "vellum://retry") { search(currentQuery); return true }
        if (url.startsWith("vellum://")) return true
        return false
    }

    private fun submit() {
        val q = input.text.toString().trim()
        if (q.isEmpty()) { Ui.toast(this, "Type something to search"); return }
        hideKeyboard()
        search(q)
    }

    private fun hideKeyboard() {
        try {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
            imm.hideSoftInputFromWindow(input.windowToken, 0)
        } catch (_: Throwable) { }
        input.clearFocus()
    }

    private fun pageCss(): String = """
        <style>
        html,body{margin:0;padding:0;background:#15161a;color:#f2f3f5;font-family:-apple-system,Roboto,sans-serif;}
        .wrap{padding:12px;}
        h1{font-size:20px;margin:6px 0 4px;color:#fff;}
        p.sub{color:#a7adb8;font-size:13px;line-height:1.45;margin:0 0 12px;}
        .chips{display:flex;flex-wrap:wrap;gap:8px;margin:10px 0 16px;}
        .chip{display:inline-block;padding:9px 14px;border-radius:9px;color:#fff;text-decoration:none;font-size:14px;
          background:linear-gradient(#5d96e8,#2b66c4);box-shadow:0 1px 0 #1b3f7d,0 0 0 1px #244f96;}
        .note{font-size:11.5px;color:#8f96a2;line-height:1.5;margin-top:12px;}
        .card{display:block;text-decoration:none;color:inherit;background:#22242a;border:1px solid #30333b;border-radius:10px;margin:0 0 12px;overflow:hidden;}
        .thumb{display:block;width:100%;aspect-ratio:16/9;object-fit:cover;background:#0c0d10;}
        .meta{padding:9px 11px 11px;}
        .title{font-size:15px;font-weight:600;color:#fff;line-height:1.3;margin-bottom:5px;}
        .info{font-size:12px;color:#9aa2ae;}
        .count{font-size:12.5px;color:#a7adb8;margin:0 0 10px;}
        .spinner{width:28px;height:28px;border:3px solid #3a3e47;border-top-color:#5d96e8;border-radius:50%;margin:34px auto 12px;animation:spin 0.9s linear infinite;}
        @keyframes spin{to{transform:rotate(360deg);}}
        .center{text-align:center;color:#a7adb8;font-size:14px;padding:10px 16px;}
        .btn{display:inline-block;padding:10px 20px;border-radius:9px;color:#11161c;text-decoration:none;font-weight:700;font-size:14px;
          background:linear-gradient(#eef2f7,#b9c4d2);box-shadow:0 1px 0 #56657a;}
        </style>
    """.trimIndent()

    private fun showHome() {
        hideKeyboard()
        currentQuery = ""
        val chips = listOf("Music", "Technology", "Nature", "Space", "Cooking", "Documentary", "Animation", "Travel")
        val chipHtml = chips.joinToString("") { c ->
            "<a class='chip' href='vellum://search?q=${URLEncoder.encode(c, "UTF-8")}'>${TextUtils.htmlEncode(c)}</a>"
        }
        val html = "<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'>${pageCss()}</head><body><div class='wrap'>" +
            "<h1>Vellum Video</h1><p class='sub'>Search videos published across the PeerTube federation. Results come from the public Sepia Search index; playback uses each video's own PeerTube page.</p>" +
            "<div class='chips'>$chipHtml</div>" +
            "<p class='note'>Vellum Video is an independent client and is not affiliated with PeerTube, Framasoft or NewPipe. No accounts, no tracking, no recommendations \u2014 just the search you type.</p>" +
            "</div></body></html>"
        web.loadDataWithBaseURL("https://sepiasearch.org/", html, "text/html", "utf-8", null)
    }

    private fun showErrorPage(url: String) {
        val html = "<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'>${pageCss()}</head><body><div class='wrap'>" +
            "<h1>Can't load this page</h1><p class='sub'>The page could not be reached. Check the internet connection and try again.</p>" +
            "<p class='center'><a class='btn' href='vellum://retry'>Retry</a></p>" +
            "<p class='note'>${TextUtils.htmlEncode(url)}</p></div></body></html>"
        web.loadDataWithBaseURL("https://sepiasearch.org/", html, "text/html", "utf-8", null)
    }

    private fun search(query: String) {
        currentQuery = query
        lastQuery.add(0, query)
        while (lastQuery.size > 8) lastQuery.removeAt(lastQuery.size - 1)
        val loading = "<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'>${pageCss()}</head><body>" +
            "<div class='spinner'></div><p class='center'>Searching PeerTube for \u201C${TextUtils.htmlEncode(query)}\u201D\u2026</p></body></html>"
        web.loadDataWithBaseURL("https://sepiasearch.org/", loading, "text/html", "utf-8", null)
        Thread {
            try {
                val api = "https://sepiasearch.org/api/v1/search/videos?count=24&sort=-match&search=" + URLEncoder.encode(query, "UTF-8")
                val body = httpGet(api)
                val data = JSONObject(body).optJSONArray("data") ?: org.json.JSONArray()
                val sb = StringBuilder()
                sb.append("<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'>").append(pageCss()).append("</head><body><div class='wrap'>")
                sb.append("<h1>").append(TextUtils.htmlEncode(query)).append("</h1>")
                sb.append("<p class='count'>").append(data.length()).append(" result").append(if (data.length() == 1) "" else "s").append(" from Sepia Search</p>")
                var shown = 0
                for (i in 0 until data.length()) {
                    val v = data.optJSONObject(i) ?: continue
                    val name = v.optString("name", "").trim()
                    var url = v.optString("url", "").trim()
                    if (name.isEmpty() || url.isEmpty() || !url.startsWith("http")) continue
                    val thumbRaw = v.optString("thumbnailUrl", "")
                    val thumb = if (thumbRaw.startsWith("http")) thumbRaw else "https://sepiasearch.org" + (if (thumbRaw.startsWith("/")) "" else "/") + thumbRaw
                    val channel = v.optJSONObject("channel")?.optString("displayName", "") ?: ""
                    val duration = formatDuration(v.optLong("duration", 0))
                    val views = v.optLong("views", -1)
                    val embed = v.optString("embedUrl", "")
                    // Prefer the canonical watch URL so the instance's own player page is used.
                    sb.append("<a class='card' href='").append(TextUtils.htmlEncode(url)).append("'>")
                    sb.append("<img class='thumb' loading='lazy' src='").append(TextUtils.htmlEncode(thumb)).append("' alt=''>")
                    sb.append("<div class='meta'><div class='title'>").append(TextUtils.htmlEncode(name)).append("</div><div class='info'>")
                    if (channel.isNotEmpty()) sb.append(TextUtils.htmlEncode(channel)).append(" \u00B7 ")
                    if (duration.isNotEmpty()) sb.append(duration)
                    if (views >= 0) sb.append(" \u00B7 ").append(formatViews(views)).append(" views")
                    sb.append("</div></div></a>")
                    shown++
                }
                if (shown == 0) {
                    sb.append("<p class='center'>No videos matched \u201C").append(TextUtils.htmlEncode(query)).append("\u201D. Try another search.</p>")
                }
                sb.append("<p class='note'>Results provided by Sepia Search (sepiasearch.org), the public search index for the PeerTube federation. Videos play from their host instance.</p>")
                sb.append("</div></body></html>")
                val html = sb.toString()
                runOnUiThread { if (!isFinishing) web.loadDataWithBaseURL("https://sepiasearch.org/", html, "text/html", "utf-8", null) }
            } catch (e: Throwable) {
                runOnUiThread { if (!isFinishing) showErrorPage("Search failed: " + (e.message ?: e.javaClass.simpleName)) }
            }
        }.start()
    }

    private fun formatDuration(secs: Long): String {
        if (secs <= 0) return ""
        val h = secs / 3600; val m = (secs % 3600) / 60; val s = secs % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
    }

    private fun formatViews(v: Long): String = when {
        v >= 1_000_000 -> String.format(Locale.US, "%.1fM", v / 1_000_000.0)
        v >= 1_000 -> String.format(Locale.US, "%.1fK", v / 1000.0)
        else -> v.toString()
    }

    private fun httpGet(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 12000
        conn.readTimeout = 15000
        conn.setRequestProperty("Accept", "application/json")
        conn.setRequestProperty("User-Agent", "VellumVideo/1.0 (Android)")
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            return body
        } finally { conn.disconnect() }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.canGoBack()) { web.goBack() } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        try { web.destroy() } catch (_: Throwable) { }
        super.onDestroy()
    }
}
