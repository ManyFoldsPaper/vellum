package com.vellum.store

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.vellum.design.Glyphs
import com.vellum.design.IosButton
import com.vellum.design.IosScaffold
import com.vellum.design.IosTabBar
import com.vellum.design.TabItem
import com.vellum.design.TextPainter
import com.vellum.design.Ui
import com.vellum.design.VButtonStyle
import com.vellum.design.VTheme
import com.vellum.design.vellumFooter
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Vellum Store: an original iOS 4 App-Store-style client for the public F-Droid repository.
 * Single activity; every screen is a custom View swapped into the shared [IosScaffold].
 */
class StoreActivity : Activity(), StoreRepository.Listener, InstallManager.Listener {

    private enum class Screen { ROOT, CATEGORY, SECTION, DETAIL }

    private lateinit var scaffold: IosScaffold
    private lateinit var tabBar: IosTabBar
    private lateinit var icons: IconLoader
    private lateinit var installer: InstallManager
    private lateinit var repo: StoreRepository

    private var scale = 1f
    private val d get() = resources.displayMetrics.density
    private val tp = TextPainter()

    private var installed: Map<String, Long> = emptyMap()
    private var selectedTab = 0
    private var screen = Screen.ROOT
    private val backStack = ArrayList<() -> Unit>()
    private var tabBarShown = true

    private var currentCategory: String? = null
    private var categoryQuery = ""
    private var currentSection = SECTION_NEW
    private var currentDetail: DetailScreen? = null
    private var currentBanner: TextView? = null
    private var currentLoadingLabel: TextView? = null

    private var searchQuery = ""
    private var topMode = 0
    private var topAll: List<StoreApp> = emptyList()
    private var topLimit = PAGE_SIZE

    private var lastUpdatesSig = ""
    private val updateQueue = ArrayDeque<String>()
    private var updateAllActive = false

    private var lastIme = -1
    private var imeBottom = 0
    private var resumedOnce = false

    // ---------------------------------------------------------------------------------------
    // Lifecycle
    // ---------------------------------------------------------------------------------------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.edgeToEdge(this)
        val wDp = Ui.screenWidthDp(this)
        val hDp = Ui.screenHeightDp(this)
        val tablet = VTheme.isTablet(this, wDp, hDp)
        scale = VTheme.scale(wDp, tablet)

        icons = IconLoader(this)
        installed = PackageUtils.installedVersions(this)
        installer = InstallManager(this, this)
        repo = StoreRepository(this, this)
        if (savedInstanceState != null) searchQuery = savedInstanceState.getString(KEY_SEARCH, "") ?: ""

        scaffold = IosScaffold(this)
        scaffold.applyScale(scale)
        tabBar = IosTabBar(this).apply {
            this.scale = scale
            items = listOf(
                TabItem("star", "Featured"),
                TabItem("grid", "Categories"),
                TabItem("updates", "Top"),
                TabItem("search", "Search"),
                TabItem("download", "Updates")
            )
            onSelect = { idx -> if (screen != Screen.DETAIL) showTab(idx) }
        }
        scaffold.setBottomBar(tabBar)
        setContentView(scaffold)
        setupImeInsets()
        showTab(0)
        repo.start()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_SEARCH, searchQuery)
    }

    /** Keeps the search field and lists above the on-screen keyboard on API 30+. */
    private fun setupImeInsets() {
        if (Build.VERSION.SDK_INT < 30) return
        scaffold.setOnApplyWindowInsetsListener { v, insets ->
            val ime = insets.getInsets(WindowInsets.Type.ime()).bottom
            if (ime != lastIme) {
                lastIme = ime
                imeBottom = ime
                applyImePadding()
            }
            // Keep dispatching to the scaffold's children (status bar, tab bar insets).
            v.onApplyWindowInsets(insets)
            insets
        }
    }

    /**
     * IosScaffold lays its children out edge to edge and ignores its own padding, so the
     * keyboard inset is applied as bottom padding on the current screen's root view instead.
     */
    private fun applyImePadding() {
        if (!::scaffold.isInitialized) return
        val child = scaffold.content.getChildAt(0) ?: return
        val barH = if (tabBarShown) tabBar.height else 0
        val pad = max(0, imeBottom - barH)
        if (child.paddingBottom != pad) child.setPadding(child.paddingLeft, child.paddingTop, child.paddingRight, pad)
    }

    override fun onResume() {
        super.onResume()
        if (!resumedOnce) { resumedOnce = true; return }
        // Returning from system settings (e.g. unknown-sources toggle) or another app.
        if (::installer.isInitialized) {
            refreshInstalled()
            if (screen == Screen.DETAIL) currentDetail?.refreshInstallState()
            else if (screen == Screen.ROOT && selectedTab == 4) renderCurrent()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (screen == Screen.DETAIL || screen == Screen.CATEGORY || screen == Screen.SECTION) {
            goBack()
        } else {
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        if (::installer.isInitialized) installer.destroy()
        if (::repo.isInitialized) repo.destroy()
        if (::icons.isInitialized) icons.destroy()
        InstallEvents.handler = null
        super.onDestroy()
    }

    // ---------------------------------------------------------------------------------------
    // Navigation
    // ---------------------------------------------------------------------------------------

    private fun dp(v: Float): Int = (v * d).roundToInt()
    private fun scrollContentLp(): FrameLayout.LayoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT)

    private fun hideKeyboard() {
        try {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            val focus = currentFocus
            if (focus != null) {
                imm?.hideSoftInputFromWindow(focus.windowToken, 0)
                focus.clearFocus()
            }
            imm?.hideSoftInputFromWindow(scaffold.windowToken, 0)
        } catch (_: Throwable) {}
    }

    private fun tabTitle(): String = TAB_TITLES.getOrElse(selectedTab) { "Featured" }

    private fun showTab(index: Int) {
        hideKeyboard()
        backStack.clear()
        selectedTab = index.coerceIn(0, TAB_TITLES.size - 1)
        screen = Screen.ROOT
        currentDetail = null
        currentCategory = null
        showTabBar(true)
        scaffold.navBar.title = tabTitle()
        scaffold.navBar.setBack(visible = false)
        scaffold.navBar.setRight("Refresh") { onRefreshClicked() }
        renderCurrent()
    }

    /** Returns to the root tab without touching the back stack (used by back navigation). */
    private fun restoreRoot() {
        hideKeyboard()
        screen = Screen.ROOT
        currentDetail = null
        currentCategory = null
        showTabBar(true)
        scaffold.navBar.title = tabTitle()
        scaffold.navBar.setBack(visible = false)
        scaffold.navBar.setRight("Refresh") { onRefreshClicked() }
        renderCurrent()
    }

    private fun showTabBar(show: Boolean) {
        if (show == tabBarShown) return
        tabBarShown = show
        scaffold.setBottomBar(if (show) tabBar else null)
        scaffold.post { applyImePadding() }
    }

    private fun showCategory(category: String, push: Boolean) {
        hideKeyboard()
        if (push) {
            categoryQuery = ""
            backStack.add { restoreRoot() }
        }
        screen = Screen.CATEGORY
        currentDetail = null
        currentCategory = category
        currentBanner = null
        scaffold.navBar.title = category
        scaffold.navBar.setBack(tabTitle()) { goBack() }
        scaffold.navBar.setRight(null, null)
        renderCurrent()
    }

    private fun showSection(id: Int, push: Boolean) {
        hideKeyboard()
        if (push) backStack.add { restoreRoot() }
        screen = Screen.SECTION
        currentDetail = null
        currentSection = id
        currentBanner = null
        scaffold.navBar.title = sectionTitle(id)
        scaffold.navBar.setBack(tabTitle()) { goBack() }
        scaffold.navBar.setRight(null, null)
        renderCurrent()
    }

    private fun sectionTitle(id: Int): String = when (id) {
        SECTION_NEW -> "New & Updated"
        else -> "Apps"
    }

    private fun openDetail(app: StoreApp) {
        hideKeyboard()
        val restore: () -> Unit = when (screen) {
            Screen.CATEGORY -> {
                val cat = currentCategory ?: app.primaryCategory
                { showCategory(cat, push = false) }
            }
            Screen.SECTION -> {
                val id = currentSection
                { showSection(id, push = false) }
            }
            else -> { { restoreRoot() } }
        }
        if (screen != Screen.DETAIL) backStack.add(restore)
        screen = Screen.DETAIL
        currentBanner = null
        currentLoadingLabel = null
        showTabBar(false)
        scaffold.navBar.title = app.name
        scaffold.navBar.setBack("Back") { goBack() }
        scaffold.navBar.setRight(null, null)
        val detail = DetailScreen(
            context = this,
            app = app,
            scale = scale,
            icons = icons,
            repoUrl = { repo.repoUrl },
            installedProvider = { installed },
            stateProvider = { pkg -> installer.stateOf(pkg) },
            onInstall = { a -> installOrOpen(a) },
            onOpen = { a -> installOrOpen(a) }
        )
        currentDetail = detail
        scaffold.setContent(detail.root)
    }

    private fun goBack() {
        hideKeyboard()
        if (backStack.isNotEmpty()) {
            val restore = backStack.removeAt(backStack.size - 1)
            restore()
        } else {
            restoreRoot()
        }
    }

    private fun onRefreshClicked() {
        icons.clearFailures()
        repo.refresh()
        updateBanner()
    }

    // ---------------------------------------------------------------------------------------
    // Catalog state callbacks (main thread)
    // ---------------------------------------------------------------------------------------

    override fun onCatalogProgress(text: String) {
        val label = currentLoadingLabel
        if (label != null) label.text = text.ifBlank { "Loading catalog…" }
        updateBanner()
    }

    override fun onCatalogNote(note: String?) {
        updateBanner()
    }

    override fun onCatalogChanged() {
        if (screen == Screen.DETAIL) return
        renderCurrent()
    }

    private fun renderCurrent() {
        when (screen) {
            Screen.ROOT -> {
                scaffold.setContent(buildTab(selectedTab))
            }
            Screen.CATEGORY -> {
                scaffold.setContent(buildCategoryApps(currentCategory ?: ""))
            }
            Screen.SECTION -> {
                scaffold.setContent(buildSectionList(currentSection))
            }
            Screen.DETAIL -> currentDetail?.refreshInstallState()
        }
        applyImePadding()
    }

    private fun updateBanner() {
        val b = currentBanner ?: return
        val text = repo.progressText?.takeIf { it.isNotBlank() } ?: repo.note
        if (text.isNullOrBlank()) {
            b.visibility = View.GONE
        } else {
            b.text = text
            b.visibility = View.VISIBLE
        }
    }

    // ---------------------------------------------------------------------------------------
    // Install / update actions
    // ---------------------------------------------------------------------------------------

    private fun installOrOpen(app: StoreApp) {
        val st = installer.stateOf(app.packageName)
        if (st.isActive) return
        val iv = installed[app.packageName]
        if (iv != null && iv >= app.versionCode) {
            if (!PackageUtils.launch(this, app.packageName)) Ui.toast(this, "No launchable activity found for ${app.name}")
        } else {
            installer.install(app, iv, repo.repoUrl)
        }
    }

    private fun refreshInstalled() {
        installed = PackageUtils.installedVersions(this)
    }

    override fun onInstallStateChanged(pkg: String, state: InstallManager.InstallState) {
        if (!::repo.isInitialized) return
        val detail = currentDetail
        if (detail != null && detail.app.packageName == pkg) detail.refreshInstallState()
        if (screen == Screen.ROOT && selectedTab == 4) {
            // Rebuild only when a phase changes, not on every progress tick.
            if (updatesSignature() != lastUpdatesSig) renderCurrent()
        }
    }

    override fun onInstallFinished(pkg: String, success: Boolean) {
        refreshInstalled()
        val detail = currentDetail
        if (detail != null) detail.refreshInstallState()
        if (updateAllActive) {
            if (success) {
                if (updateQueue.isNotEmpty() && updateQueue.first() == pkg) updateQueue.removeFirst() else updateQueue.remove(pkg)
                continueUpdateQueue()
            } else {
                updateAllActive = false
                updateQueue.clear()
                refreshUpdatesIfVisible()
            }
            return
        }
        refreshUpdatesIfVisible()
    }

    private fun refreshUpdatesIfVisible() {
        if (screen == Screen.ROOT && selectedTab == 4) renderCurrent()
    }

    private fun startUpdateAll(updates: List<StoreApp>) {
        if (updateAllActive || updates.isEmpty()) return
        updateQueue.clear()
        for (u in updates) updateQueue.addLast(u.packageName)
        updateAllActive = true
        continueUpdateQueue()
    }

    private fun continueUpdateQueue() {
        while (updateQueue.isNotEmpty()) {
            val pkg = updateQueue.first()
            val app = repo.byPackage[pkg]
            val iv = installed[pkg]
            if (app == null || (iv != null && iv >= app.versionCode)) { updateQueue.removeFirst(); continue }
            if (installer.stateOf(pkg).isActive) return
            val started = installer.install(app, iv, repo.repoUrl)
            if (started) { refreshUpdatesIfVisible(); return }
            updateAllActive = false
            updateQueue.clear()
            refreshUpdatesIfVisible()
            return
        }
        updateAllActive = false
        Ui.toast(this, "All updates installed")
        refreshUpdatesIfVisible()
    }

    // ---------------------------------------------------------------------------------------
    // Shared building blocks
    // ---------------------------------------------------------------------------------------

    private fun newBanner(): TextView = TextView(this).apply {
        setTextColor(0xFF2F3F55.toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_PX, 12f * scale * d)
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        gravity = Gravity.CENTER
        setPadding(dp(10f * scale), dp(6f * scale), dp(10f * scale), dp(6f * scale))
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFFF3F6FA.toInt(), 0xFFDCE4EE.toInt())).apply {
            setStroke(max(1, dp(1f)), 0xFF9FAAB8.toInt())
        }
        visibility = View.GONE
    }

    /** Wraps content in a vertical container with a slim status/offline banner on top. */
    private fun withBanner(content: View): View {
        currentLoadingLabel = null
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val banner = newBanner()
        currentBanner = banner
        root.addView(banner, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        root.addView(content, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        updateBanner()
        return root
    }

    private fun loadingView(): View {
        currentBanner = null
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(0xFFC7CFD8.toInt())
            setPadding(dp(24f * scale), 0, dp(24f * scale), dp(40f * scale))
        }
        val spinner = ActivityIndicatorView(this, scale)
        col.addView(spinner, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        val label = TextView(this).apply {
            text = repo.progressText?.takeIf { it.isNotBlank() } ?: "Loading catalog…"
            setTextColor(0xFF2E3A4E.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 14.5f * scale * d)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            gravity = Gravity.CENTER
            setShadowLayer(0.6f * d, 0f, 1f * d, 0x88FFFFFF.toInt())
            setPadding(0, dp(14f * scale), 0, 0)
        }
        currentLoadingLabel = label
        col.addView(label, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        return col
    }

    private fun errorView(message: String): View {
        currentBanner = null
        currentLoadingLabel = null
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackground(Ui.pinstripe(this@StoreActivity, scale))
            setPadding(dp(26f * scale), dp(20f * scale), dp(26f * scale), dp(40f * scale))
        }
        val title = TextView(this).apply {
            text = "Unable to Load Catalog"
            setTextColor(VTheme.label)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 19f * scale * d)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            gravity = Gravity.CENTER
            setShadowLayer(0.6f * d, 0f, 1f * d, 0x88FFFFFF.toInt())
        }
        val body = TextView(this).apply {
            text = message
            setTextColor(0xFF3C4350.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 14f * scale * d)
            gravity = Gravity.CENTER
            setPadding(0, dp(10f * scale), 0, dp(18f * scale))
            setLineSpacing(dp(2f).toFloat(), 1f)
        }
        val retry = IosButton(this, "Retry", VButtonStyle.BLUE, scale).apply {
            setOnClickListener { icons.clearFailures(); repo.refresh() }
        }
        col.addView(title, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        col.addView(body, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        col.addView(retry, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        return col
    }

    private fun footerButton(text: String, onClick: () -> Unit): TextView = TextView(this).apply {
        this.text = text
        gravity = Gravity.CENTER
        setTextColor(0xFF2A5C9E.toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_PX, 14f * scale * d)
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        setPadding(dp(12f), dp(11f * scale), dp(12f), dp(11f * scale))
        setTextColor(android.content.res.ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_pressed), intArrayOf()),
            intArrayOf(Color.WHITE, 0xFF2A5C9E.toInt())
        ))
        background = android.graphics.drawable.StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF2F86E8.toInt(), 0xFF0B62CC.toInt())).apply { setStroke(max(1, dp(1f)), 0xFF1D4C92.toInt()) })
            addState(intArrayOf(), GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFFF4F5F7.toInt(), 0xFFDCE0E6.toInt())).apply { setStroke(max(1, dp(1f)), 0xFF9AA2AD.toInt()) })
        }
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    private fun styledEditText(hint: String, initial: String, onText: (String) -> Unit): EditText {
        val edit = EditText(this)
        edit.hint = hint
        edit.isSingleLine = true
        edit.inputType = InputType.TYPE_CLASS_TEXT
        edit.imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        edit.setTextSize(TypedValue.COMPLEX_UNIT_PX, 15.5f * scale * d)
        edit.setTextColor(Color.BLACK)
        edit.setHintTextColor(0xFF8A9099.toInt())
        edit.gravity = Gravity.CENTER_VERTICAL or Gravity.START
        edit.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFFFFFFFF.toInt(), 0xFFF0F2F5.toInt())).apply {
            cornerRadius = 10f * scale * d
            setStroke(max(1, dp(1f)), 0xFF8B929C.toInt())
        }
        edit.setPadding(dp(8f * scale), dp(7f * scale), dp(8f * scale), dp(7f * scale))
        edit.compoundDrawablePadding = dp(5f * scale)
        edit.setCompoundDrawablesRelativeWithIntrinsicBounds(GlyphDrawable("search", dp(15f * scale), 0xFF7A828E.toInt()), null, null, null)
        edit.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        edit.minHeight = dp(34f * scale)
        if (initial.isNotEmpty()) {
            edit.setText(initial)
            edit.setSelection(initial.length)
        }
        edit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { onText(s?.toString() ?: "") }
        })
        edit.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) { hideKeyboard(); true } else false
        }
        return edit
    }

    // ---------------------------------------------------------------------------------------
    // Data helpers (all derived from the real catalog, nothing invented)
    // ---------------------------------------------------------------------------------------

    private fun meta(app: StoreApp): String {
        val parts = ArrayList<String>(3)
        parts.add(app.primaryCategory)
        if (app.size > 0) parts.add(StoreFormat.size(app.size))
        parts.add("v${app.versionName}")
        return parts.joinToString(" · ")
    }

    private fun recentlyUpdated(): List<StoreApp> =
        repo.catalog.sortedWith(
            compareByDescending<StoreApp> { it.updatedAt }
                .thenByDescending { it.versionCode }
                .thenBy { it.name.lowercase() }
        )

    private fun categoriesWithCounts(): List<Pair<String, Int>> {
        val counts = HashMap<String, Int>()
        for (a in repo.catalog) for (c in a.categories) counts[c] = (counts[c] ?: 0) + 1
        return counts.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key.lowercase() })
            .map { it.key to it.value }
    }

    private fun shuffleKey(pkg: String): Int {
        var h = pkg.hashCode() * -1640531527 // 0x9E3779B1
        h = Integer.rotateLeft(h, 13)
        h = h xor 0x5bd1e995
        return h
    }

    private fun pickFeatured(): List<StoreApp> {
        // Deterministic: depends only on the catalog contents.
        return repo.catalog.asSequence()
            .filter { it.summary.isNotBlank() && it.icon.isNotBlank() && it.description.length >= 80 }
            .sortedBy { Integer.rotateLeft(it.packageName.hashCode() * 0x45d9f3b, 11) xor 0x2545F491 }
            .take(5)
            .toList()
    }

    private fun matches(app: StoreApp, queryLower: String): Boolean =
        app.name.lowercase().contains(queryLower) || app.summary.lowercase().contains(queryLower) ||
            app.packageName.lowercase().contains(queryLower)

    private fun computeUpdates(): List<StoreApp> =
        repo.catalog.filter { app ->
            val iv = installed[app.packageName]
            iv != null && iv < app.versionCode
        }.sortedWith(compareByDescending<StoreApp> { it.updatedAt }.thenBy { it.name.lowercase() })

    private fun updatesSignature(): String =
        computeUpdates().joinToString("|") { it.packageName + ":" + installer.stateOf(it.packageName).phase.ordinal }

    // ---------------------------------------------------------------------------------------
    // Tab roots
    // ---------------------------------------------------------------------------------------

    private fun buildTab(tab: Int): View {
        if (!repo.loaded) {
            val err = repo.error
            return if (err != null) errorView(err) else loadingView()
        }
        return when (tab) {
            0 -> featuredView()
            1 -> categoriesView()
            2 -> topView()
            3 -> searchView()
            else -> updatesView()
        }
    }

    // ---- Featured ------------------------------------------------------------------------

    private fun featuredView(): View {
        val scroll = ScrollView(this).apply {
            isFillViewport = false
            setBackground(Ui.pinstripe(this@StoreActivity, scale))
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(16f * scale))
        }

        // Rotating hero card with deterministic real apps.
        val hero = HeroView(this, scale, icons) { repo.repoUrl }
        hero.setApps(pickFeatured())
        hero.onOpen = { openDetail(it) }
        col.addView(hero, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))

        // New & Updated section.
        val recent = recentlyUpdated()
        if (recent.isNotEmpty()) {
            col.addView(sectionHeaderView(this, scale, "New & Updated"), android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
            val embedded = AppListView(this, scale, icons) { repo.repoUrl }.apply {
                scrollEnabled = false
                items = recent.take(8).map { AppListRow(it, meta(it)) }
                onAppClick = { openDetail(it) }
            }
            col.addView(embedded, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
            if (recent.size > 8) {
                col.addView(footerButton("See All ${recent.size} Recently Updated Apps") { showSection(SECTION_NEW, push = true) },
                    android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
            }
        }

        // Browse categories strip.
        val cats = categoriesWithCounts()
        if (cats.isNotEmpty()) {
            val headerLp = android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT)
            headerLp.topMargin = dp(6f * scale)
            col.addView(sectionHeaderView(this, scale, "Browse Categories"), headerLp)
            val strip = CategoryStripView(this, scale).apply {
                rows = cats.take(30)
                onCategory = { showCategory(it, push = true) }
            }
            col.addView(strip, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
            col.addView(footerButton("All ${cats.size} Categories") { showTab(1) },
                android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        }

        col.addView(vellumFooter(this, scale,
            "Catalog: ${repo.repoUrl.replaceFirst("https://", "").replaceFirst("http://", "")} · ${repo.catalog.size} apps\nLast synced ${StoreFormat.date(repo.lastSync)}\nData comes from the public F-Droid repository index."),
            android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        scroll.addView(col, scrollContentLp())
        return withBanner(scroll)
    }

    // ---- Categories ----------------------------------------------------------------------

    private fun categoriesView(): View {
        val scroll = ScrollView(this).apply {
            isFillViewport = false
            setBackground(Ui.pinstripe(this@StoreActivity, scale))
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val cats = categoriesWithCounts()
        col.addView(sectionHeaderView(this, scale, "${cats.size} Categories · ${repo.catalog.size} Apps"),
            android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        val rows = CategoryRowsView(this, scale).apply {
            this.rows = cats
            onCategory = { showCategory(it, push = true) }
        }
        col.addView(rows, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        col.addView(vellumFooter(this, scale, "Categories and app counts are taken directly from the F-Droid index."),
            android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        scroll.addView(col, scrollContentLp())
        return withBanner(scroll)
    }

    // ---- Category apps (with in-category filter + pagination) ----------------------------

    private fun buildCategoryApps(category: String): View {
        currentBanner = null
        currentLoadingLabel = null
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackground(Ui.pinstripe(this@StoreActivity, scale))
        }
        val apps = repo.catalog.filter { it.categories.contains(category) } // already sorted by name
        val list = AppListView(this, scale, icons) { repo.repoUrl }
        var limit = PAGE_SIZE
        var query = categoryQuery

        fun update() {
            val q = query.trim().lowercase()
            val filtered = if (q.isEmpty()) apps else apps.filter { matches(it, q) }
            list.items = filtered.take(limit).map { AppListRow(it, meta(it)) }
            list.hasMore = filtered.size > limit
            list.loadMoreLabel = "Load more (${filtered.size - limit} more)"
            if (filtered.isEmpty()) {
                list.emptyTitle = "No Matches"
                list.emptySubtitle = if (q.isEmpty()) "No apps are listed in $category." else "No apps in $category match “${query.trim()}”."
            } else {
                list.emptyTitle = ""
                list.emptySubtitle = ""
            }
            list.requestHeight()
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(9f * scale), dp(8f * scale), dp(9f * scale), dp(8f * scale))
        }
        val edit = styledEditText("Filter in $category", categoryQuery) { text ->
            categoryQuery = text
            query = text
            limit = PAGE_SIZE
            list.scrollToTop()
            update()
        }
        bar.addView(edit, android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(bar, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        val countLabel = TextView(this).apply {
            setTextColor(0xFF2E3A4E.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 11.5f * scale * d)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setPadding(dp(12f * scale), dp(2f * scale), dp(12f * scale), dp(6f * scale))
            text = "${apps.size} ${if (apps.size == 1) "app" else "apps"} in $category"
        }
        root.addView(countLabel, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        list.onLoadMore = { limit += PAGE_SIZE; update() }
        list.onAppClick = { openDetail(it) }
        root.addView(list, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        // Initial render without resetting the remembered filter.
        val remembered = categoryQuery
        query = remembered
        update()
        return root
    }

    private fun buildSectionList(id: Int): View {
        currentBanner = null
        currentLoadingLabel = null
        val all = if (id == SECTION_NEW) recentlyUpdated() else repo.catalog
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackground(Ui.pinstripe(this@StoreActivity, scale))
        }
        val head = sectionHeaderView(this, scale, "${sectionTitle(id)} · ${all.size} Apps")
        root.addView(head, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        val list = AppListView(this, scale, icons) { repo.repoUrl }
        var limit = PAGE_SIZE
        fun update() {
            list.items = all.take(limit).map { AppListRow(it, meta(it)) }
            list.hasMore = all.size > limit
            list.loadMoreLabel = "Load more (${all.size - limit} more)"
        }
        list.onLoadMore = { limit += PAGE_SIZE; update() }
        list.onAppClick = { openDetail(it) }
        update()
        root.addView(list, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    // ---- Top (Recently Updated / A–Z / deterministic shuffle) ----------------------------

    private fun topView(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackground(Ui.pinstripe(this@StoreActivity, scale))
        }
        val seg = SegmentedView(this, scale, listOf("Recent", "A–Z", "Shuffle")).apply {
            selected = topMode
            onSelect = { mode -> topMode = mode; setupTopPage() }
        }
        root.addView(seg, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        val caption = TextView(this).apply {
            setTextColor(0xFF3C4657.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 11.5f * scale * d)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            gravity = Gravity.CENTER
            setShadowLayer(0.6f * d, 0f, 1f * d, 0x88FFFFFF.toInt())
            setPadding(dp(10f * scale), dp(3f * scale), dp(10f * scale), dp(7f * scale))
        }
        root.addView(caption, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        val list = AppListView(this, scale, icons) { repo.repoUrl }
        list.onAppClick = { openDetail(it) }
        root.addView(list, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        // Holds the current sort result; re-evaluated whenever the tab is (re)built.
        topAll = when (topMode) {
            0 -> recentlyUpdated()
            1 -> repo.catalog.sortedWith(compareBy<StoreApp> { it.name.lowercase() }.thenBy { it.packageName })
            else -> repo.catalog.sortedWith(compareBy<StoreApp> { shuffleKey(it.packageName) }.thenBy { it.packageName })
        }
        topLimit = PAGE_SIZE
        caption.text = when (topMode) {
            0 -> "Sorted by newest release in the repository"
            1 -> "All ${topAll.size} apps, alphabetical"
            else -> "Deterministic shuffle of all ${topAll.size} apps"
        }.plus(" · ${topAll.size} apps")
        list.onLoadMore = {
            topLimit += PAGE_SIZE
            applyTopPage(list)
        }
        applyTopPage(list)
        return withBanner(root)
    }

    /** Rebuilds the Top tab so the new sort mode is applied (segmented control callback). */
    private fun setupTopPage() {
        renderCurrent()
    }

    private fun applyTopPage(list: AppListView) {
        list.items = topAll.take(topLimit).map { AppListRow(it, meta(it)) }
        list.hasMore = topAll.size > topLimit
        list.loadMoreLabel = "Load more (${topAll.size - topLimit} more)"
    }

    // ---- Search --------------------------------------------------------------------------

    private fun searchView(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackground(Ui.pinstripe(this@StoreActivity, scale))
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(9f * scale), dp(8f * scale), dp(9f * scale), dp(8f * scale))
        }
        val list = AppListView(this, scale, icons) { repo.repoUrl }
        list.onAppClick = { openDetail(it) }

        var limit = PAGE_SIZE
        fun runFilter(text: String) {
            searchQuery = text
            limit = PAGE_SIZE
            val q = text.trim().lowercase()
            if (q.isEmpty()) {
                list.items = emptyList()
                list.hasMore = false
                list.emptyTitle = "Search Vellum Store"
                list.emptySubtitle = "Search ${repo.catalog.size} apps from the F-Droid repository by name, summary or package name."
                list.requestHeight()
                return
            }
            val results = repo.catalog.filter { matches(it, q) }
            list.items = results.take(limit).map { AppListRow(it, meta(it)) }
            list.hasMore = results.size > limit
            list.loadMoreLabel = "Load more (${results.size - limit} more)"
            if (results.isEmpty()) {
                list.emptyTitle = "No Results"
                list.emptySubtitle = "No apps match “${text.trim()}”. Check the spelling or try a different term."
            } else {
                list.emptyTitle = ""
                list.emptySubtitle = ""
            }
            list.requestHeight()
        }

        val edit = styledEditText("Search apps, summary or package", searchQuery) { text ->
            list.scrollToTop()
            runFilter(text)
        }
        bar.addView(edit, android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(bar, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        list.onLoadMore = { limit += PAGE_SIZE; runFilter(searchQuery) }
        root.addView(list, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        runFilter(searchQuery)
        return withBanner(root)
    }

    // ---- Updates -------------------------------------------------------------------------

    private fun updatesView(): View {
        val updates = computeUpdates()
        lastUpdatesSig = updatesSignature()
        val scroll = ScrollView(this).apply {
            isFillViewport = false
            setBackground(Ui.pinstripe(this@StoreActivity, scale))
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(16f * scale))
        }
        if (updates.isEmpty()) {
            val badge = CheckBadgeView(this, scale)
            val lp = android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.gravity = Gravity.CENTER_HORIZONTAL
            lp.topMargin = dp(44f * scale)
            col.addView(badge, lp)
            val title = TextView(this).apply {
                text = "All Apps Are Up to Date"
                setTextColor(VTheme.label)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, 19f * scale * d)
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                gravity = Gravity.CENTER
                setShadowLayer(0.6f * d, 0f, 1f * d, 0x88FFFFFF.toInt())
                setPadding(dp(16f), dp(14f * scale), dp(16f), dp(6f * scale))
            }
            col.addView(title, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
            val matchedInstalled = repo.catalog.count { installed.containsKey(it.packageName) }
            val sub = TextView(this).apply {
                text = if (matchedInstalled == 0) {
                    "None of the apps installed on this device were found in the F-Droid catalog. Install an app from Vellum Store and its updates will appear here."
                } else {
                    "Checked ${matchedInstalled} ${if (matchedInstalled == 1) "installed app" else "installed apps"} against ${repo.catalog.size} catalog entries. No newer versions were found."
                }
                setTextColor(0xFF3C4350.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_PX, 13.5f * scale * d)
                gravity = Gravity.CENTER
                setLineSpacing(dp(2f).toFloat(), 1f)
                setPadding(dp(26f * scale), 0, dp(26f * scale), dp(10f * scale))
            }
            col.addView(sub, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
            val hint = IosButton(this, "Check for Updates", VButtonStyle.BLUE, scale).apply {
                setOnClickListener { onRefreshClicked() }
            }
            val hlp = android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT)
            hlp.gravity = Gravity.CENTER_HORIZONTAL
            hlp.topMargin = dp(8f * scale)
            col.addView(hint, hlp)
            col.addView(vellumFooter(this, scale, "Updates are compared with the version codes reported by Android's PackageManager and the latest versions in the F-Droid index."),
                android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        } else {
            col.addView(sectionHeaderView(this, scale, "${updates.size} ${if (updates.size == 1) "Update" else "Updates"} Available"),
                android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
            val btnText = if (updateAllActive) "Updating… (${updateQueue.size} left)" else "Update All (${updates.size})"
            val updateAll = IosButton(this, btnText, VButtonStyle.BLUE, scale).apply {
                setOnClickListener { startUpdateAll(computeUpdates()) }
                isEnabled = !updateAllActive
                alpha = if (updateAllActive) 0.85f else 1f
            }
            val ulp = android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT)
            ulp.setMargins(dp(10f * scale), dp(10f * scale), dp(10f * scale), dp(4f * scale))
            col.addView(updateAll, ulp)
            val note = vellumFooter(this, scale, "Updates download from F-Droid and are verified with SHA-256 before Android's installer is invoked.")
            col.addView(note, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
            val list = AppListView(this, scale, icons) { repo.repoUrl }.apply {
                scrollEnabled = false
                items = updates.map { app ->
                    val iv = installed[app.packageName] ?: 0L
                    val st = installer.stateOf(app.packageName)
                    val overline = if (st.isActive) {
                        "${st.label} · installed v$iv → ${app.versionName}"
                    } else {
                        "Installed v$iv → ${app.versionName} (${app.versionCode}) · ${StoreFormat.size(app.size)}"
                    }
                    val trailing = when (st.phase) {
                        InstallManager.Phase.DOWNLOADING -> if (st.update) "Updating…" else "Installing…"
                        InstallManager.Phase.VERIFYING -> "Verifying…"
                        InstallManager.Phase.INSTALLING -> "Installing…"
                        InstallManager.Phase.IDLE -> "Update"
                    }
                    AppListRow(app, overline, trailing)
                }
                onAppClick = { openDetail(it) }
                onTrailingClick = { app -> if (!installer.stateOf(app.packageName).isActive) installOrOpen(app) }
            }
            col.addView(list, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        scroll.addView(col, scrollContentLp())
        return withBanner(scroll)
    }

    companion object {
        private const val KEY_SEARCH = "store_search_query"
        private const val PAGE_SIZE = 100
        private const val SECTION_NEW = 0
        private val TAB_TITLES = arrayOf("Featured", "Categories", "Top", "Search", "Updates")
    }
}

/** Green glossy check badge for the "all up to date" state. */
class CheckBadgeView(context: Context, private val scale: Float) : View(context) {
    private val d = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gloss = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val sz = (78f * scale * d).roundToInt()
        setMeasuredDimension(sz, sz)
    }

    override fun onDraw(canvas: Canvas) {
        val r = min(width, height) / 2f
        val cx = width / 2f; val cy = height / 2f
        fill.shader = LinearGradient(0f, cy - r, 0f, cy + r,
            intArrayOf(0xFF9BDDA8.toInt(), 0xFF4FAE6C.toInt(), 0xFF2D8549.toInt()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, r, fill)
        gloss.shader = LinearGradient(0f, cy - r, 0f, cy, 0x66FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, r, gloss)
        canvas.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = max(1f, 1.5f * d); color = 0xFF1E5A33.toInt() })
        Glyphs.draw(canvas, "check", cx, cy, r * 1.05f, Color.WHITE, r * 0.19f)
    }
}
