package com.vellum.browser

import android.app.Activity
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Message
import android.view.View
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.GeolocationPermissions
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import com.vellum.design.IosDialogs
import com.vellum.design.Ui
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.max

/**
 * Vellum Browser: an original iOS 4 Safari-style browser built on a single reused WebView plus
 * custom-drawn Canvas chrome (URL strip, toolbar, start page, error page, tab switcher and
 * bookmarks/history overlay).
 *
 * Tabs keep their own back/forward URL stacks, so switching tabs only reloads the stored URL for
 * that tab while the WebView instance itself is shared and destroyed with the activity.
 */
class BrowserActivity : Activity() {

    private companion object {
        const val REQ_FILE_CHOOSER = 4101
        const val STATE_TABS = "browser_tabs_json"
        const val STATE_INDEX = "browser_current_index"
        const val MAX_TABS = TabsOverlayView.MAX_TABS
        const val MAX_PER_TAB_HISTORY = 60
    }

    private enum class Overlay { NONE, TABS, LIST }

    private class Tab(
        var url: String = "",
        var title: String = "",
        val back: ArrayList<String> = ArrayList(),
        val forward: ArrayList<String> = ArrayList()
    )

    private lateinit var root: BrowserRootLayout
    private lateinit var webView: WebView
    private lateinit var startPage: StartPageView
    private lateinit var errorView: ErrorView
    private lateinit var listOverlay: ListOverlayView
    private lateinit var tabsOverlay: TabsOverlayView

    private val tabs = ArrayList<Tab>()
    private var currentIndex = 0
    private var overlay = Overlay.NONE
    private var isLoading = false
    private var progress = 0
    private var pendingFileCallback: ValueCallback<Array<Uri>>? = null
    private var scale = 1f
    private var destroyed = false

    // ---------------------------------------------------------------------------------------------
    // Lifecycle
    // ---------------------------------------------------------------------------------------------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.edgeToEdge(this)
        scale = computeScale()
        root = BrowserRootLayout(this, scale)
        buildContent()
        setContentView(root)
        wireListeners()
        restoreState(savedInstanceState)
    }

    private fun computeScale(): Float {
        val dm = resources.displayMetrics
        val density = if (dm.density > 0f) dm.density else 1f
        val shortestDp = minOf(dm.widthPixels, dm.heightPixels) / density
        val heightDp = max(dm.widthPixels, dm.heightPixels) / density
        val landscape = dm.widthPixels > dm.heightPixels
        return when {
            shortestDp >= 600f -> 1.12f            // tablets: slightly roomier chrome
            landscape && heightDp < 520f -> 0.86f // compact landscape phone chrome
            else -> 1f
        }
    }

    private fun applyScale(value: Float) {
        scale = value
        root.scale = value
        startPage.scale = value
        errorView.scale = value
        listOverlay.scale = value
        tabsOverlay.scale = value
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val ns = computeScale()
        if (ns != scale) applyScale(ns)
        // Overlays recompute their own geometry on the next draw.
        root.requestLayout()
    }

    private fun buildContent() {
        startPage = StartPageView(this, scale).apply { visibility = View.GONE }
        errorView = ErrorView(this, scale).apply { visibility = View.GONE }
        listOverlay = ListOverlayView(this, scale).apply { visibility = View.GONE }
        tabsOverlay = TabsOverlayView(this, scale).apply { visibility = View.GONE }
        webView = createWebView()
        val host = root.contentHost
        host.addView(webView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        host.addView(startPage, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        host.addView(errorView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        host.addView(listOverlay, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        host.addView(tabsOverlay, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }

    private fun createWebView(): WebView {
        val wv = WebView(this)
        wv.setBackgroundColor(Color.WHITE)
        // Android 12+ stretch overscroll on WebView paints a pale glow across the whole page while
        // scrolling; Safari had no such effect, so opt out and draw our own hairline feedback.
        wv.overScrollMode = View.OVER_SCROLL_NEVER
        configureWebView(wv)
        wv.webViewClient = browserClient
        wv.webChromeClient = browserChromeClient
        wv.setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
            startDownload(url, userAgent, contentDisposition, mimetype)
        })
        return wv
    }

    @Suppress("DEPRECATION")
    private fun configureWebView(wv: WebView) {
        val s = wv.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.databaseEnabled = true
        s.loadsImagesAutomatically = true
        s.useWideViewPort = true
        s.loadWithOverviewMode = true
        s.builtInZoomControls = true
        s.displayZoomControls = false
        s.setSupportZoom(true)
        s.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        // Never expose local files to web content; content:// (file chooser results) stays allowed.
        s.allowFileAccess = false
        s.allowContentAccess = true
        s.allowFileAccessFromFileURLs = false
        s.allowUniversalAccessFromFileURLs = false
        s.javaScriptCanOpenWindowsAutomatically = false
        s.setSupportMultipleWindows(false)
        s.cacheMode = WebSettings.LOAD_DEFAULT
        s.mediaPlaybackRequiresUserGesture = true
        try {
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            cm.setAcceptThirdPartyCookies(wv, true)
        } catch (_: Throwable) { }
    }

    override fun onPause() {
        super.onPause()
        // Persist the open tabs so both a configuration recreation and a later cold start restore them.
        BrowserPrefs.saveSession(this, serializeTabs(), currentIndex)
        try { webView.onPause() } catch (_: Throwable) { }
        try { CookieManager.getInstance().flush() } catch (_: Throwable) { }
    }

    override fun onResume() {
        super.onResume()
        try { webView.onResume() } catch (_: Throwable) { }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_TABS, serializeTabs())
        outState.putInt(STATE_INDEX, currentIndex)
    }

    override fun onDestroy() {
        destroyed = true
        try { pendingFileCallback?.onReceiveValue(null) } catch (_: Throwable) { }
        pendingFileCallback = null
        try {
            root.contentHost.removeView(webView)
            webView.stopLoading()
            webView.webChromeClient = null
            webView.setDownloadListener(null)
            webView.removeAllViews()
            webView.destroy()
        } catch (_: Throwable) { }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(Intent(intent))
        val data = intent.data ?: return
        if (intent.action != Intent.ACTION_VIEW) return
        val scheme = data.scheme?.lowercase(Locale.US) ?: return
        if (scheme != "http" && scheme != "https") return
        if (root.urlStrip.isEditing) root.urlStrip.cancelEdit()
        navigateTo(data.toString())
    }

    // ---------------------------------------------------------------------------------------------
    // State restore / persistence
    // ---------------------------------------------------------------------------------------------

    private fun restoreState(savedInstanceState: Bundle?) {
        val json = savedInstanceState?.getString(STATE_TABS) ?: BrowserPrefs.sessionTabs(this)
        val idx = if (savedInstanceState != null) {
            savedInstanceState.getInt(STATE_INDEX, 0)
        } else {
            BrowserPrefs.sessionIndex(this)
        }
        val restored = restoreTabs(json, idx)
        val viewUri = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.data
        val viewScheme = viewUri?.scheme?.lowercase(Locale.US)
        if (viewUri != null && (viewScheme == "http" || viewScheme == "https")) {
            if (!restored) {
                tabs.clear()
                tabs.add(Tab())
                currentIndex = 0
            }
            val tab = tabs[currentIndex]
            val u = viewUri.toString()
            if (tab.url.isNotEmpty() && tab.url != u) pushBack(tab, tab.url)
            tab.url = u
            tab.title = ""
            tab.forward.clear()
        } else if (!restored) {
            tabs.clear()
            tabs.add(Tab())
            currentIndex = 0
            // The very first tab of a fresh session honours the configured home page. New tabs
            // opened with "+" always start on the Vellum start page so it stays reachable.
            val home = BrowserPrefs.homeUrl(this)
            if (home.isNotEmpty()) tabs[0].url = home
        }
        loadCurrentInWebView()
    }

    private fun serializeTabs(): String {
        val arr = JSONArray()
        for (t in tabs) {
            try {
                val o = JSONObject()
                o.put("url", t.url)
                o.put("title", t.title)
                o.put("back", JSONArray(t.back))
                o.put("forward", JSONArray(t.forward))
                arr.put(o)
            } catch (_: Throwable) { }
        }
        return arr.toString()
    }

    private fun restoreTabs(json: String?, index: Int): Boolean {
        if (json.isNullOrBlank()) return false
        return try {
            val arr = JSONArray(json)
            val list = ArrayList<Tab>()
            for (i in 0 until arr.length()) {
                if (list.size >= MAX_TABS) break
                val o = arr.optJSONObject(i) ?: continue
                val tab = Tab(sanitizeUrl(o.optString("url", "")), o.optString("title", ""))
                val back = o.optJSONArray("back")
                if (back != null) for (j in 0 until back.length()) {
                    if (tab.back.size >= MAX_PER_TAB_HISTORY) break
                    val u = sanitizeUrl(back.optString(j, ""))
                    if (u.isNotEmpty()) tab.back.add(u)
                }
                val fwd = o.optJSONArray("forward")
                if (fwd != null) for (j in 0 until fwd.length()) {
                    if (tab.forward.size >= MAX_PER_TAB_HISTORY) break
                    val u = sanitizeUrl(fwd.optString(j, ""))
                    if (u.isNotEmpty()) tab.forward.add(u)
                }
                list.add(tab)
            }
            if (list.isEmpty()) {
                false
            } else {
                tabs.clear()
                tabs.addAll(list)
                currentIndex = index.coerceIn(0, tabs.lastIndex)
                true
            }
        } catch (_: Throwable) {
            false
        }
    }

    /** Only http(s) URLs are ever restored or replayed from saved state. */
    private fun sanitizeUrl(raw: String): String {
        val u = raw.trim()
        if (u.isEmpty() || u == "about:blank") return ""
        return if (BrowserPrefs.isWebUrl(u)) u else ""
    }

    private fun pushBack(tab: Tab, url: String) {
        if (url.isEmpty()) return
        if (tab.back.lastOrNull() == url) return
        tab.back.add(url)
        while (tab.back.size > MAX_PER_TAB_HISTORY) tab.back.removeAt(0)
    }

    // ---------------------------------------------------------------------------------------------
    // Wiring
    // ---------------------------------------------------------------------------------------------

    private fun wireListeners() {
        root.urlStrip.onSearch = { text ->
            val url = resolveInput(text)
            if (url != null) navigateTo(url)
        }
        root.urlStrip.onReload = { reloadCurrent() }
        root.urlStrip.onStop = { stopLoading() }

        root.toolbar.onAction = { key ->
            when (key) {
                "back" -> goBack()
                "forward" -> goForward()
                "share" -> shareCurrent()
                "book" -> showListOverlay(ListOverlayView.Mode.BOOKMARKS)
                "tabs" -> showTabsOverlay()
                "more" -> showMenu()
            }
        }

        startPage.onSearchTap = { root.urlStrip.startEdit() }
        startPage.onOpenUrl = { url -> navigateTo(url) }
        startPage.onOpenBookmarks = { showListOverlay(ListOverlayView.Mode.BOOKMARKS) }
        startPage.onAddBookmark = { addBookmarkDialog() }
        startPage.onClearHistory = { confirmClearHistory() }

        errorView.onRetry = { reloadCurrent() }

        listOverlay.onOpen = { url -> navigateTo(url) }
        listOverlay.onDeleteBookmark = { b -> deleteBookmark(b) }
        listOverlay.onAddBookmark = { addBookmarkDialog() }
        listOverlay.onClearHistory = { confirmClearHistory() }
        listOverlay.onClose = { hideOverlays(); refreshChrome() }

        tabsOverlay.onSelect = { i -> hideOverlays(); selectTab(i) }
        tabsOverlay.onClose = { i -> closeTab(i) }
        tabsOverlay.onNewTab = { addNewTab() }
        tabsOverlay.onDone = { hideOverlays(); refreshChrome() }
    }

    // ---------------------------------------------------------------------------------------------
    // Tabs
    // ---------------------------------------------------------------------------------------------

    private fun currentTab(): Tab? = tabs.getOrNull(currentIndex)

    private fun canGoBack(): Boolean = currentTab()?.back?.isNotEmpty() == true

    private fun canGoForward(): Boolean = currentTab()?.forward?.isNotEmpty() == true

    private fun currentTabCards(): List<TabCard> = tabs.map { TabCard(it.title, it.url) }

    private fun loadCurrentInWebView() {
        val tab = currentTab() ?: return
        errorView.visibility = View.GONE
        if (tab.url.isEmpty()) {
            try { webView.stopLoading() } catch (_: Throwable) { }
            webView.visibility = View.GONE
            isLoading = false
            progress = 0
            refreshChrome()
            return
        }
        webView.visibility = View.VISIBLE
        isLoading = true
        progress = 5
        webView.loadUrl(tab.url)
        refreshChrome()
    }

    private fun navigateTo(url: String) {
        val tab = currentTab() ?: return
        if (root.urlStrip.isEditing) root.urlStrip.cancelEdit()
        hideOverlays()
        errorView.visibility = View.GONE
        if (url == "about:blank" || url.isEmpty()) {
            // An explicit about:blank returns this tab to the Vellum start page.
            if (tab.url.isNotEmpty()) {
                pushBack(tab, tab.url)
                tab.forward.clear()
            }
            tab.url = ""
            tab.title = ""
            loadCurrentInWebView()
            return
        }
        if (tab.url.isNotEmpty() && tab.url != url) {
            pushBack(tab, tab.url)
            tab.forward.clear()
        }
        tab.url = url
        tab.title = ""
        loadCurrentInWebView()
    }

    private fun reloadCurrent() {
        val tab = currentTab() ?: return
        if (root.urlStrip.isEditing) root.urlStrip.cancelEdit()
        if (overlay != Overlay.NONE) hideOverlays()
        errorView.visibility = View.GONE
        if (tab.url.isEmpty()) {
            refreshChrome()
            return
        }
        loadCurrentInWebView()
    }

    private fun stopLoading() {
        try { webView.stopLoading() } catch (_: Throwable) { }
        isLoading = false
        progress = 0
        refreshChrome()
    }

    private fun goBack() {
        val tab = currentTab() ?: return
        if (tab.back.isEmpty()) return
        if (root.urlStrip.isEditing) root.urlStrip.cancelEdit()
        if (overlay != Overlay.NONE) hideOverlays()
        val prev = tab.back.removeAt(tab.back.size - 1)
        if (tab.url.isNotEmpty()) tab.forward.add(tab.url)
        tab.url = prev
        tab.title = ""
        loadCurrentInWebView()
    }

    private fun goForward() {
        val tab = currentTab() ?: return
        if (tab.forward.isEmpty()) return
        if (root.urlStrip.isEditing) root.urlStrip.cancelEdit()
        if (overlay != Overlay.NONE) hideOverlays()
        val next = tab.forward.removeAt(tab.forward.size - 1)
        if (tab.url.isNotEmpty()) pushBack(tab, tab.url)
        tab.url = next
        tab.title = ""
        loadCurrentInWebView()
    }

    private fun selectTab(index: Int) {
        if (index !in tabs.indices) return
        if (index == currentIndex) {
            refreshChrome()
            return
        }
        currentIndex = index
        errorView.visibility = View.GONE
        isLoading = false
        progress = 0
        loadCurrentInWebView()
    }

    private fun addNewTab() {
        if (tabs.size >= MAX_TABS) {
            Ui.toast(this, "Maximum of $MAX_TABS tabs reached")
            return
        }
        if (root.urlStrip.isEditing) root.urlStrip.cancelEdit()
        tabs.add(Tab())
        currentIndex = tabs.lastIndex
        errorView.visibility = View.GONE
        isLoading = false
        progress = 0
        hideOverlays()
        loadCurrentInWebView()
    }

    private fun closeTab(index: Int) {
        if (index !in tabs.indices) return
        if (tabs.size <= 1) {
            // Closing the last tab leaves a fresh start-page tab.
            tabs.clear()
            tabs.add(Tab())
            currentIndex = 0
            errorView.visibility = View.GONE
            hideOverlays()
            isLoading = false
            progress = 0
            loadCurrentInWebView()
            return
        }
        val wasCurrent = index == currentIndex
        tabs.removeAt(index)
        currentIndex = when {
            index < currentIndex -> currentIndex - 1
            index == currentIndex -> currentIndex.coerceAtMost(tabs.lastIndex)
            else -> currentIndex
        }
        if (wasCurrent) {
            errorView.visibility = View.GONE
            isLoading = false
            progress = 0
            loadCurrentInWebView()
        } else {
            refreshChrome()
        }
        if (overlay == Overlay.TABS) tabsOverlay.update(currentTabCards(), currentIndex)
    }

    // ---------------------------------------------------------------------------------------------
    // URL -> WebView state sync
    // ---------------------------------------------------------------------------------------------

    private fun syncFromWebView(url: String) {
        val tab = currentTab() ?: return
        val u = if (url == "about:blank") "" else url
        if (u.isEmpty()) {
            if (tab.url.isNotEmpty()) {
                // Web content navigated itself to about:blank: treat it like the start page.
                tab.url = ""
                tab.title = ""
                tab.forward.clear()
            }
            return
        }
        if (u == tab.url) return
        // A new document (link click, redirect, form submit) adds a history entry for this tab.
        if (tab.url.isNotEmpty()) pushBack(tab, tab.url)
        tab.forward.clear()
        tab.url = u
        tab.title = ""
    }

    private fun refreshChrome() {
        val tab = currentTab() ?: return
        val hasPage = tab.url.isNotEmpty()
        if (!hasPage) errorView.visibility = View.GONE
        root.urlStrip.setPage(tab.url, isLoading, if (isLoading) progress else 0, hasPage)
        root.toolbar.setState(canGoBack(), canGoForward(), tabs.size, isLoading)
        if (hasPage) {
            if (webView.visibility != View.VISIBLE) webView.visibility = View.VISIBLE
            startPage.visibility = View.GONE
        } else {
            if (webView.visibility != View.GONE) webView.visibility = View.GONE
            if (startPage.visibility != View.VISIBLE) {
                startPage.visibility = View.VISIBLE
                startPage.refresh(true)
            }
        }
    }

    private fun showError(url: String, message: String) {
        isLoading = false
        progress = 0
        errorView.show(url, message)
        errorView.visibility = View.VISIBLE
        refreshChrome()
    }

    private fun errorMessage(code: Int): String = when (code) {
        WebViewClient.ERROR_HOST_LOOKUP -> "the server could not be found."
        WebViewClient.ERROR_CONNECT -> "the server could not be reached."
        WebViewClient.ERROR_TIMEOUT -> "the server stopped responding."
        WebViewClient.ERROR_FAILED_SSL_HANDSHAKE -> "a secure connection could not be established."
        WebViewClient.ERROR_BAD_URL -> "the address is not valid."
        WebViewClient.ERROR_UNSUPPORTED_SCHEME -> "the address uses an unsupported protocol."
        WebViewClient.ERROR_REDIRECT_LOOP -> "the server redirected too many times."
        WebViewClient.ERROR_UNSUPPORTED_AUTH_SCHEME -> "the server requires an authentication method that isn't supported."
        WebViewClient.ERROR_AUTHENTICATION -> "the server rejected the authentication."
        WebViewClient.ERROR_PROXY_AUTHENTICATION -> "the proxy requires authentication."
        WebViewClient.ERROR_FILE_NOT_FOUND -> "the file could not be found."
        WebViewClient.ERROR_TOO_MANY_REQUESTS -> "the server is receiving too many requests."
        WebViewClient.ERROR_UNKNOWN -> "an unknown error occurred."
        else -> "an error occurred (code $code)."
    }

    // ---------------------------------------------------------------------------------------------
    // WebView clients
    // ---------------------------------------------------------------------------------------------

    private val browserClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
            val uri = request?.url ?: return false
            return handleNavigation(uri)
        }

        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            val u = url ?: return
            if (destroyed) return
            syncFromWebView(u)
            errorView.visibility = View.GONE
            isLoading = true
            if (progress < 5) progress = 5
            refreshChrome()
        }

        override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
            val u = url ?: return
            if (destroyed) return
            syncFromWebView(u)
            refreshChrome()
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            val raw = url ?: return
            if (destroyed) return
            if (errorView.visibility == View.VISIBLE) {
                // The error page is covering this failed load; don't record it as a normal visit.
                isLoading = false
                refreshChrome()
                return
            }
            syncFromWebView(raw)
            isLoading = false
            progress = 100
            val tab = currentTab()
            if (tab != null && tab.url.isNotEmpty() && tab.url == raw) {
                if (tab.title.isBlank()) tab.title = BrowserPrefs.displayHost(raw)
                BrowserPrefs.addHistory(this@BrowserActivity, tab.title, raw)
            }
            refreshChrome()
            if (overlay == Overlay.LIST && listOverlay.mode == ListOverlayView.Mode.HISTORY) {
                listOverlay.updateData(BrowserPrefs.bookmarks(this@BrowserActivity), BrowserPrefs.history(this@BrowserActivity))
            }
        }

        override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
            if (destroyed) return
            if (request?.isForMainFrame != true) return
            val code = error?.errorCode ?: WebViewClient.ERROR_UNKNOWN
            val failing = request.url?.toString() ?: currentTab()?.url.orEmpty()
            showError(failing, errorMessage(code))
        }

        override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: android.net.http.SslError?) {
            // Certificate problems always cancel; there is intentionally no "proceed anyway" path.
            handler?.cancel()
            if (destroyed) return
            val failing = error?.url ?: currentTab()?.url.orEmpty()
            showError(failing, "the server certificate is invalid or not trusted.")
        }

        override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
            // The renderer died: the old WebView instance is unusable, so build a fresh one and
            // reload the current tab instead of crashing the browser.
            if (destroyed) return true
            recreateWebView()
            return true
        }
    }

    private val browserChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            if (destroyed) return
            progress = newProgress
            root.urlStrip.setProgress(if (isLoading && newProgress < 100) newProgress else 0)
        }

        override fun onReceivedTitle(view: WebView?, title: String?) {
            if (destroyed) return
            val tab = currentTab() ?: return
            val t = title?.trim().orEmpty()
            if (t.isNotEmpty() && t != tab.title) {
                tab.title = t
                if (overlay == Overlay.TABS) tabsOverlay.update(currentTabCards(), currentIndex)
            }
        }

        override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?): Boolean {
            // Pop-up windows are not supported; returning false keeps target=_blank links from
            // opening a second WebView. (The request is simply declined.)
            return false
        }

        override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback?) {
            callback?.invoke(origin, false, false)
        }

        override fun onShowFileChooser(
            webView: WebView?, filePathCallback: ValueCallback<Array<Uri>>?, fileChooserParams: FileChooserParams?
        ): Boolean {
            // Cancel any previous, still-pending request so its callback never leaks.
            try { pendingFileCallback?.onReceiveValue(null) } catch (_: Throwable) { }
            pendingFileCallback = filePathCallback
            if (filePathCallback == null) return false
            val accept: List<String> = fileChooserParams?.acceptTypes?.filter { it.isNotBlank() } ?: emptyList()
            val intent = Intent(Intent.ACTION_GET_CONTENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*")
            if (accept.isNotEmpty()) intent.putExtra(Intent.EXTRA_MIME_TYPES, accept.toTypedArray())
            if (fileChooserParams?.mode == FileChooserParams.MODE_OPEN_MULTIPLE) {
                intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }
            val title = fileChooserParams?.title?.takeIf { it.isNotBlank() } ?: "Choose file"
            return try {
                @Suppress("DEPRECATION")
                startActivityForResult(Intent.createChooser(intent, title), REQ_FILE_CHOOSER)
                true
            } catch (t: Throwable) {
                pendingFileCallback = null
                try { filePathCallback.onReceiveValue(null) } catch (_: Throwable) { }
                Ui.toast(this@BrowserActivity, "No file picker is available")
                false
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == REQ_FILE_CHOOSER) {
            val cb = pendingFileCallback
            pendingFileCallback = null
            if (cb == null) return
            var results: Array<Uri>? = null
            if (resultCode == RESULT_OK && data != null) {
                try {
                    val clip = data.clipData
                    if (clip != null && clip.itemCount > 0) {
                        val list = ArrayList<Uri>()
                        for (i in 0 until clip.itemCount) {
                            val u = clip.getItemAt(i)?.uri
                            if (u != null) list.add(u)
                        }
                        if (list.isNotEmpty()) results = list.toTypedArray()
                    } else {
                        val u = data.data
                        if (u != null) results = arrayOf(u)
                    }
                } catch (_: Throwable) {
                    results = null
                }
            }
            try { cb.onReceiveValue(results) } catch (_: Throwable) { }
            return
        }
        super.onActivityResult(requestCode, resultCode, data)
    }

    private fun recreateWebView() {
        val old = webView
        try {
            root.contentHost.removeView(old)
            old.stopLoading()
            old.webChromeClient = null
            old.setDownloadListener(null)
            old.destroy()
        } catch (_: Throwable) { }
        webView = createWebView()
        root.contentHost.addView(webView, 0, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        errorView.visibility = View.GONE
        loadCurrentInWebView()
    }

    // ---------------------------------------------------------------------------------------------
    // Navigation policy
    // ---------------------------------------------------------------------------------------------

    /** Returns true when the URL was handled outside the WebView (external app). */
    private fun handleNavigation(uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase(Locale.US) ?: ""
        if (scheme == "http" || scheme == "https" || scheme == "about") return false
        openExternal(uri.toString())
        return true
    }

    private fun openExternal(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            Ui.toast(this, "No app can open this link")
        } catch (_: Throwable) {
            Ui.toast(this, "This link can't be opened")
        }
    }

    private fun searchUrl(query: String): String {
        val q = URLEncoder.encode(query, "UTF-8")
        return when (BrowserPrefs.searchEngine(this)) {
            "duckduckgo" -> "https://duckduckgo.com/?q=$q"
            "bing" -> "https://www.bing.com/search?q=$q"
            "brave" -> "https://search.brave.com/search?q=$q"
            else -> "https://www.google.com/search?q=$q"
        }
    }

    /**
     * Turns whatever the user typed into a URL to load, or null when it was handed off to another
     * app. Explicit http(s) URLs load as typed; bare domains are upgraded to https://; everything
     * else becomes a search query on the selected engine.
     */
    private fun resolveInput(raw: String): String? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val lower = text.lowercase(Locale.US)
        if (lower.startsWith("http://") || lower.startsWith("https://")) return text
        if (lower == "about:blank") return "about:blank"

        // "scheme:" detection. A scheme followed only by a port number (host:8080) is a host, not
        // a scheme; any other scheme (mailto:, tel:, intent:, ...) is handed to an external app.
        val m = Regex("^([a-zA-Z][a-zA-Z0-9+.\\-]*):").find(text)
        if (m != null) {
            val scheme = m.groupValues[1].lowercase(Locale.US)
            if (scheme != "about") {
                val rest = text.substring(m.range.last + 1)
                val port = rest.takeWhile { it.isDigit() }
                val isHostPort = port.isNotEmpty() &&
                    (port.length == rest.length || rest[port.length] == '/' || rest[port.length] == '?' || rest[port.length] == '#')
                if (!isHostPort) {
                    openExternal(text)
                    return null
                }
            }
        }
        if (looksLikeHost(text)) return "https://$text"
        return searchUrl(text)
    }

    private fun looksLikeHost(text: String): Boolean {
        if (text.any { it.isWhitespace() }) return false
        val hostPart = text.substringBefore('/').substringBefore('?').substringBefore('#')
        if (hostPart.isEmpty()) return false
        if (hostPart.contains('@')) return false
        val host = hostPart.substringBefore(':')
        if (host.equals("localhost", ignoreCase = true)) return true
        if (!host.contains('.')) return false
        if (host.startsWith('.') || host.endsWith('.') || host.contains("..")) return false
        val tld = host.substringAfterLast('.')
        return tld.length >= 2 && tld.all { it.isLetterOrDigit() }
    }

    // ---------------------------------------------------------------------------------------------
    // Downloads
    // ---------------------------------------------------------------------------------------------

    private fun startDownload(url: String, userAgent: String, contentDisposition: String, mimetype: String) {
        val lower = url.lowercase(Locale.US)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            Ui.toast(this, "This link can't be downloaded")
            return
        }
        try {
            val filename = URLUtil.guessFileName(url, contentDisposition, mimetype)
            val request = DownloadManager.Request(Uri.parse(url))
            if (mimetype.isNotBlank()) request.setMimeType(mimetype)
            // Extra request headers are best effort: a header problem must not abort the download.
            try { if (userAgent.isNotBlank()) request.addRequestHeader("User-Agent", userAgent) } catch (_: Throwable) { }
            try {
                val cookie = CookieManager.getInstance().getCookie(url)
                if (!cookie.isNullOrBlank()) request.addRequestHeader("Cookie", cookie)
            } catch (_: Throwable) { }
            request.setTitle(filename)
            request.setDescription("Downloading…")
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            request.setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, filename)
            val dm = getSystemService(DOWNLOAD_SERVICE) as? DownloadManager
            if (dm == null) {
                Ui.toast(this, "Downloads aren't available on this device")
                return
            }
            dm.enqueue(request)
            Ui.toast(this, "Download started: $filename")
        } catch (t: Throwable) {
            val reason = t.message?.takeIf { it.isNotBlank() } ?: "unavailable"
            Ui.toast(this, "Download failed: $reason")
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Overlays
    // ---------------------------------------------------------------------------------------------

    private fun hideOverlays() {
        overlay = Overlay.NONE
        tabsOverlay.visibility = View.GONE
        listOverlay.visibility = View.GONE
    }

    private fun showTabsOverlay() {
        if (root.urlStrip.isEditing) root.urlStrip.cancelEdit()
        overlay = Overlay.TABS
        listOverlay.visibility = View.GONE
        tabsOverlay.show(currentTabCards(), currentIndex)
        tabsOverlay.visibility = View.VISIBLE
    }

    private fun showListOverlay(mode: ListOverlayView.Mode) {
        if (root.urlStrip.isEditing) root.urlStrip.cancelEdit()
        overlay = Overlay.LIST
        tabsOverlay.visibility = View.GONE
        listOverlay.show(mode, BrowserPrefs.bookmarks(this), BrowserPrefs.history(this))
        listOverlay.visibility = View.VISIBLE
    }

    // ---------------------------------------------------------------------------------------------
    // Bookmarks / history / sharing / settings
    // ---------------------------------------------------------------------------------------------

    private fun refreshDataViews() {
        startPage.refresh(false)
        if (overlay == Overlay.LIST) {
            listOverlay.updateData(BrowserPrefs.bookmarks(this), BrowserPrefs.history(this))
        }
        if (overlay == Overlay.TABS) tabsOverlay.update(currentTabCards(), currentIndex)
    }

    private fun saveBookmark(title: String, url: String) {
        val list = BrowserPrefs.bookmarks(this).toMutableList()
        val t = title.trim().ifEmpty { BrowserPrefs.displayHost(url) }
        val existing = list.indexOfFirst { it.url == url }
        if (existing >= 0) list[existing] = Bookmark(t, url) else list.add(0, Bookmark(t, url))
        BrowserPrefs.saveBookmarks(this, list)
        refreshDataViews()
        Ui.toast(this, if (existing >= 0) "Bookmark updated" else "Bookmark added")
    }

    private fun addBookmarkDialog() {
        val tab = currentTab()
        val url = tab?.url.orEmpty()
        if (url.isEmpty()) {
            // Start page: ask for the address first, then save it under its host name.
            IosDialogs.prompt(this, "Add Bookmark", "", "https://example.com", "Next") { input ->
                val resolved = resolveInput(input)
                if (resolved == null || normalizedBookmarkUrl(resolved) == null) {
                    Ui.toast(this, "Enter a web address to bookmark")
                } else {
                    val finalUrl = normalizedBookmarkUrl(resolved)!!
                    saveBookmark(BrowserPrefs.displayHost(finalUrl), finalUrl)
                }
            }
            return
        }
        val suggested = tab?.title.orEmpty().ifBlank { BrowserPrefs.displayHost(url) }
        IosDialogs.prompt(this, "Add Bookmark", suggested, "Title", "Save") { title ->
            saveBookmark(title, url)
        }
    }

    private fun normalizedBookmarkUrl(url: String): String? {
        return if (BrowserPrefs.isWebUrl(url)) url else null
    }

    private fun deleteBookmark(b: Bookmark) {
        val list = BrowserPrefs.bookmarks(this).filterNot { it.url == b.url }
        BrowserPrefs.saveBookmarks(this, list)
        refreshDataViews()
        Ui.toast(this, "Bookmark deleted")
    }

    private fun confirmClearHistory() {
        IosDialogs.alert(
            this, "Clear History", "Do you want to clear all browsing history?",
            listOf(
                "Cancel" to null,
                "Clear History" to {
                    BrowserPrefs.clearHistory(this)
                    refreshDataViews()
                    Ui.toast(this, "History cleared")
                }
            )
        )
    }

    private fun shareCurrent() {
        val tab = currentTab()
        val url = tab?.url.orEmpty()
        if (url.isEmpty()) {
            Ui.toast(this, "Open a page to share it")
            return
        }
        val title = tab?.title.orEmpty().ifBlank { BrowserPrefs.displayHost(url) }
        try {
            val send = Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, title)
                .putExtra(Intent.EXTRA_TEXT, "$title\n$url")
            startActivity(Intent.createChooser(send, "Share Page"))
        } catch (_: Throwable) {
            Ui.toast(this, "No app is available to share this page")
        }
    }

    private fun showMenu() {
        IosDialogs.actionSheet(
            this, "Vellum Browser",
            listOf(
                "Add Bookmark" to { addBookmarkDialog() },
                "Bookmarks" to { showListOverlay(ListOverlayView.Mode.BOOKMARKS) },
                "History" to { showListOverlay(ListOverlayView.Mode.HISTORY) },
                "Share Page" to { shareCurrent() },
                "Reload" to { reloadCurrent() },
                "Search Engine" to { showSearchEngineSheet() },
                "Open Vellum Settings" to { openVellumSettings() }
            )
        )
    }

    private fun showSearchEngineSheet() {
        val current = BrowserPrefs.searchEngine(this)
        val items = BrowserPrefs.SEARCH_ENGINES.map { engine ->
            val label = BrowserPrefs.searchEngineLabel(engine)
            val title = if (engine == current) "$label  ✓" else label
            title to {
                BrowserPrefs.setSearchEngine(this, engine)
                Ui.toast(this, "Search engine: $label")
            }
        }
        IosDialogs.actionSheet(this, "Search Engine (currently ${BrowserPrefs.searchEngineLabel(current)})", items)
    }

    private fun openVellumSettings() {
        try {
            val intent = Intent().setComponent(ComponentName("com.vellum.settings", "com.vellum.settings.SettingsActivity"))
            startActivity(intent)
        } catch (_: Throwable) {
            Ui.toast(this, "Vellum Settings isn't installed")
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Back button
    // ---------------------------------------------------------------------------------------------

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (root.urlStrip.isEditing) {
            root.urlStrip.cancelEdit()
            return
        }
        if (overlay != Overlay.NONE) {
            hideOverlays()
            refreshChrome()
            return
        }
        if (canGoBack()) {
            goBack()
            return
        }
        if (tabs.size > 1) {
            // More than one tab open: offer the tab switcher instead of leaving the browser.
            showTabsOverlay()
            return
        }
        super.onBackPressed()
    }
}
