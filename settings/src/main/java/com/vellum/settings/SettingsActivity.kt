package com.vellum.settings

import android.app.Activity
import android.app.WallpaperManager
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.vellum.design.IosButton
import com.vellum.design.IosDialogs
import com.vellum.design.IosGroup
import com.vellum.design.IosRowView
import com.vellum.design.IosScaffold
import com.vellum.design.Passcode
import com.vellum.design.SettingsClient
import com.vellum.design.TextPainter
import com.vellum.design.Ui
import com.vellum.design.VButtonStyle
import com.vellum.design.VTheme
import com.vellum.design.VellumPrefs
import com.vellum.design.VellumWallpapers
import com.vellum.design.vellumFooter
import com.vellum.design.vellumGroup
import com.vellum.design.vellumHeader
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Vellum Settings — the iOS 4-style grouped table Settings app.
 *
 * Everything writes through [SettingsClient]/[Settingz] to the launcher's signature-protected
 * provider, which broadcasts invalidation so the running Home screen updates instantly. When the
 * launcher isn't installed the provider layer keeps values in a local fallback file.
 */
class SettingsActivity : Activity() {

    private lateinit var scaffold: IosScaffold
    private var scale = 1f
    private var density = 1f
    private var page = PAGE_ROOT
    private var firstResume = true

    // Passcode flows
    private var passPending: String? = null
    private var passCurrentOk = false

    // Root detection
    private var rootRunning = false
    private var rootState = ""
    private var rootDetail = "Root access has not been checked yet. Vellum never requires root; detection is a local check for an su binary and runs only when you ask."

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.edgeToEdge(this)
        density = resources.displayMetrics.density
        val dm = resources.displayMetrics
        val wDp = dm.widthPixels / density
        val hDp = dm.heightPixels / density
        val tablet = VTheme.isTablet(this, wDp, hDp)
        scale = VTheme.pageScale(wDp, hDp, tablet).coerceIn(0.85f, 1.4f)

        scaffold = IosScaffold(this)
        scaffold.applyScale(scale)
        scaffold.content.setBackgroundDrawable(Ui.pinstripe(this, scale))
        setContentView(scaffold)

        if (savedInstanceState != null) {
            page = savedInstanceState.getString("page", PAGE_ROOT)
            rootState = savedInstanceState.getString("root_state", "")
            rootDetail = savedInstanceState.getString("root_detail", rootDetail)
        }
        showPage(page)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("page", page)
        outState.putString("root_state", rootState)
        outState.putString("root_detail", rootDetail)
    }

    override fun onResume() {
        super.onResume()
        // Pick up edits made by the launcher or other companion apps (e.g. passcode changed).
        if (firstResume) { firstResume = false; return }
        // Don't rebuild underneath an open system picker/dialog. Re-render list pages lightly.
        if (page == PAGE_ROOT || page == PAGE_BACKUP || page == PAGE_ABOUT) showPage(page)
    }

    override fun onBackPressed() {
        if (page != PAGE_ROOT) { showPage(PAGE_ROOT); return }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_WALLPAPER_IMAGE -> if (resultCode == RESULT_OK && data?.data != null) applyImageWallpaper(data.data!!)
            REQ_BACKUP_SAVE -> if (resultCode == RESULT_OK && data?.data != null) saveBackup(data.data!!)
            REQ_BACKUP_OPEN -> if (resultCode == RESULT_OK && data?.data != null) restoreBackup(data.data!!)
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Page plumbing
    // ---------------------------------------------------------------------------------------------

    /** +1 = push (root -> detail), -1 = pop (detail -> root), 0 = redraw in place. */
    private var pendingNav = 0

    private fun showPage(id: String) {
        val prev = page
        pendingNav = when {
            prev == PAGE_ROOT && id != PAGE_ROOT -> 1
            prev != PAGE_ROOT && id == PAGE_ROOT -> -1
            else -> 0
        }
        page = id
        when (id) {
            PAGE_WALLPAPER -> buildWallpaper()
            PAGE_ICONS -> buildIcons()
            PAGE_HOME -> buildHome()
            PAGE_LOCK -> buildLock()
            PAGE_KEYBOARD -> buildKeyboard()
            PAGE_BROWSER -> buildBrowser()
            PAGE_STORE -> buildStore()
            PAGE_ROOT_ACCESS -> buildRootAccess()
            PAGE_BACKUP -> buildBackup()
            PAGE_ABOUT -> buildAbout()
            else -> buildRootPage()
        }
    }

    private fun setTitle(title: String, showBack: Boolean = true) {
        scaffold.navBar.title = title
        if (showBack) scaffold.navBar.setBack("Settings") { showPage(PAGE_ROOT) }
        else scaffold.navBar.setBack("", visible = false, action = null)
        scaffold.navBar.setRight(null, null)
    }

    private class PageBox(val root: View, val list: LinearLayout)

    private fun newPage(): PageBox {
        val d = density
        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, (6f * scale * d).roundToInt(), 0, (28f * scale * d).roundToInt())
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_ALWAYS
            isVerticalScrollBarEnabled = false
            clipToPadding = false
        }
        val wrap = FrameLayout(this)
        scroll.addView(wrap, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // Cap table width on tablets / landscape like an iPad grouped settings pane.
        val dm = resources.displayMetrics
        val side = (12f * scale * d).roundToInt()
        val maxW = (660f * scale * d).roundToInt()
        val w = min(dm.widthPixels - side * 2, maxW)
        wrap.addView(inner, FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
        return PageBox(scroll, inner)
    }

    private fun PageBox.install() = installPage(root)

    /**
     * iOS 4 navigation-controller style page transition: pushing slides the detail in from the
     * right while the root page slides a little to the left and dims; popping reverses it.
     */
    private fun installPage(view: View) {
        val dir = pendingNav
        pendingNav = 0
        val old = scaffold.content.getChildAt(0)
        scaffold.setContent(view)
        if (dir == 0 || old == null || !Settingz.bool(this, VellumPrefs.PAGE_ANIM, true)) return
        val w = resources.displayMetrics.widthPixels.toFloat().coerceAtLeast(1f)
        val shift = w * 0.30f
        old.animate().cancel()
        view.animate().cancel()
        if (dir > 0) {
            view.translationX = w
            old.translationX = 0f
            old.alpha = 1f
            view.animate().translationX(0f).setDuration(300L).setInterpolator(android.view.animation.DecelerateInterpolator(2f)).start()
            old.animate().translationX(-shift).alpha(0.72f).setDuration(300L).setInterpolator(android.view.animation.DecelerateInterpolator(2f))
                .withEndAction { scaffold.content.removeView(old) }.start()
        } else {
            view.translationX = -shift
            view.alpha = 0.72f
            old.translationX = 0f
            old.alpha = 1f
            view.animate().translationX(0f).alpha(1f).setDuration(280L).setInterpolator(android.view.animation.DecelerateInterpolator(2f)).start()
            old.animate().translationX(w).setDuration(280L).setInterpolator(android.view.animation.DecelerateInterpolator(1.6f))
                .withEndAction { scaffold.content.removeView(old) }.start()
        }
    }

    private fun LinearLayout.header(text: String) { addView(vellumHeader(this@SettingsActivity, scale, text)) }
    private fun LinearLayout.footer(text: String) { addView(vellumFooter(this@SettingsActivity, scale, text)) }
    private fun LinearLayout.group(rows: List<IosRowView>) {
        val g = vellumGroup(this@SettingsActivity, scale, rows)
        addView(g)
    }
    private fun LinearLayout.customGroup(build: (IosGroup) -> Unit): IosGroup {
        val g = IosGroup(this@SettingsActivity, scale)
        build(g)
        addView(g)
        return g
    }
    private fun LinearLayout.button(text: String, style: VButtonStyle, onClick: () -> Unit) {
        val b = IosButton(this@SettingsActivity, text, style, scale)
        b.setOnClickListener { onClick() }
        val d = density
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = (12f * scale * d).roundToInt()
        lp.leftMargin = (10f * scale * d).roundToInt()
        lp.rightMargin = (10f * scale * d).roundToInt()
        addView(b, lp)
    }
    private fun LinearLayout.spacer(heightDp: Float) {
        val v = View(this@SettingsActivity)
        addView(v, LinearLayout.LayoutParams(1, (heightDp * density).roundToInt()))
    }

    // Rows ----------------------------------------------------------------------------------------

    private fun row(
        title: String,
        subtitle: String? = null,
        detail: String? = null,
        glyph: String? = null,
        tileColor: Int? = null,
        accessory: Int = IosRowView.ACCESSORY_NONE,
        onClick: (() -> Unit)? = null
    ): IosRowView {
        val r = IosRowView(this, scale)
        r.title = title
        r.subtitle = subtitle
        r.detail = detail
        r.glyph = glyph
        r.tileColor = tileColor
        r.accessory = accessory
        r.onClick = onClick
        return r
    }

    private fun linkRow(
        title: String,
        detail: String? = null,
        subtitle: String? = null,
        glyph: String? = null,
        tileColor: Int? = null,
        onClick: () -> Unit
    ) = row(title, subtitle, detail, glyph, tileColor, IosRowView.ACCESSORY_CHEVRON, onClick)

    private fun switchRow(
        title: String,
        key: String,
        def: Boolean,
        subtitle: String? = null,
        glyph: String? = null,
        tileColor: Int? = null,
        onChange: ((Boolean) -> Unit)? = null
    ): IosRowView {
        val r = row(title, subtitle, null, glyph, tileColor)
        r.setSwitch(Settingz.bool(this, key, def)) { v ->
            Settingz.put(this, key, v)
            onChange?.invoke(v)
            true
        }
        return r
    }

    private fun choiceRow(title: String, selected: Boolean, subtitle: String? = null, onClick: () -> Unit): IosRowView {
        val r = row(title, subtitle = subtitle, accessory = if (selected) IosRowView.ACCESSORY_CHECK else IosRowView.ACCESSORY_NONE, onClick = onClick)
        r.checked = selected
        return r
    }

    // Tile colors (iOS 4 Settings palette).
    private val tileBlue = 0xFF4C7DBE.toInt()
    private val tileGray = 0xFF8A929D.toInt()
    private val tileGreen = 0xFF57A05C.toInt()
    private val tileOrange = 0xFFD28A3C.toInt()
    private val tilePurple = 0xFF7C6AB8.toInt()
    private val tileRed = 0xFFCF5B52.toInt()

    // ---------------------------------------------------------------------------------------------
    // Root page
    // ---------------------------------------------------------------------------------------------

    private fun buildRootPage() {
        setTitle("Settings", showBack = false)
        val p = newPage()
        val installed = launcherInstalled()

        p.list.header("Appearance")
        p.list.group(listOf(
            linkRow("Wallpaper", detail = currentWallpaperTitle(), glyph = "compass", tileColor = tileBlue) { showPage(PAGE_WALLPAPER) },
            linkRow("Icons & Labels", detail = if (Settingz.bool(this, VellumPrefs.GLOSS, true)) "Gloss on" else "Gloss off", glyph = "edit", tileColor = tileBlue) { showPage(PAGE_ICONS) },
            linkRow("Home Screen", detail = tabletModeLabel(), glyph = "folder", tileColor = tileBlue) { showPage(PAGE_HOME) }
        ))

        p.list.header("Lock & Security")
        p.list.group(listOf(
            linkRow("Lock Screen & Passcode",
                detail = when {
                    !Settingz.bool(this, VellumPrefs.LOCK_ENABLED, true) -> "Off"
                    Settingz.bool(this, VellumPrefs.PASSCODE_ENABLED, false) -> "Passcode on"
                    else -> "On"
                },
                glyph = "lock", tileColor = tileGray) { showPage(PAGE_LOCK) },
            linkRow("Root Access", detail = if (Settingz.bool(this, VellumPrefs.ROOT_ENABLED, false)) "Optional, on" else "Not required",
                glyph = "gear", tileColor = tileGray) { showPage(PAGE_ROOT_ACCESS) }
        ))

        p.list.header("Apps & Services")
        p.list.group(listOf(
            linkRow("Keyboard", detail = "Vellum Keyboard", glyph = "grid", tileColor = tilePurple) { showPage(PAGE_KEYBOARD) },
            linkRow("Browser", detail = searchEngineLabel(), glyph = "compass", tileColor = tileGreen) { showPage(PAGE_BROWSER) },
            linkRow("Vellum Store", detail = "F-Droid catalog", glyph = "download", tileColor = tileOrange) { showPage(PAGE_STORE) }
        ))

        p.list.header("System")
        p.list.group(listOf(
            linkRow("Backup & Restore", glyph = "updates", tileColor = tileOrange) { showPage(PAGE_BACKUP) },
            linkRow("About", glyph = "info", tileColor = tileGray) { showPage(PAGE_ABOUT) }
        ))

        p.list.footer(
            if (installed) "Changes save straight to the Vellum launcher and appear immediately on the Home screen."
            else "The Vellum launcher isn't installed on this device. Settings are saved locally and used by the Vellum companion apps."
        )
        p.install()
    }

    private fun launcherInstalled(): Boolean = try {
        @Suppress("DEPRECATION")
        packageManager.getPackageInfo("com.vellum.launcher", 0) != null
    } catch (_: Throwable) { false }

    private fun providerAvailable(): Boolean = try {
        contentResolver.call(Uri.parse("content://${VellumPrefs.AUTHORITY}"), "getAll", null, null) != null
    } catch (_: Throwable) { false }

    private fun currentWallpaperTitle(): String {
        val id = Settingz.str(this, VellumPrefs.WALLPAPER_ID, "droplets") ?: "droplets"
        return VellumWallpapers.presets.firstOrNull { it.id == id }?.title ?: "Custom image"
    }

    private fun tabletModeLabel(): String = when (Settingz.str(this, VellumPrefs.TABLET_MODE, "auto")) {
        "phone" -> "Phone grid"
        "tablet" -> "Tablet grid"
        else -> "Automatic"
    }

    private fun searchEngineLabel(): String = when (Settingz.str(this, VellumPrefs.BROWSER_SEARCH, "google")) {
        "duckduckgo" -> "DuckDuckGo"
        "bing" -> "Bing"
        "brave" -> "Brave Search"
        else -> "Google"
    }

    // ---------------------------------------------------------------------------------------------
    // Wallpaper
    // ---------------------------------------------------------------------------------------------

    private fun buildWallpaper() {
        setTitle("Wallpaper")
        val p = newPage()
        val preview = WallpaperPreviewView(this, scale)
        preview.refresh()
        val d = density
        val plp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        plp.topMargin = (6f * scale * d).roundToInt()
        plp.leftMargin = (4f * scale * d).roundToInt()
        plp.rightMargin = (4f * scale * d).roundToInt()
        p.list.addView(preview, plp)

        p.list.group(listOf(
            switchRow("Same on Lock Screen", VellumPrefs.WALLPAPER_LOCK_SAME, true) { v ->
                // Applies to the next wallpaper change; if the current one is a Vellum preset,
                // re-apply so the change is visible right away.
                val id = Settingz.str(this, VellumPrefs.WALLPAPER_ID, "") ?: ""
                if (id in VellumWallpapers.presets.map { it.id }) {
                    VellumWallpapers.applyPreset(this, id, includeLock = v) { Settingz.put(this, VellumPrefs.WALLPAPER_ID, id) }
                }
            }
        ))

        p.list.header("Presets")
        val currentId = Settingz.str(this, VellumPrefs.WALLPAPER_ID, "droplets") ?: "droplets"
        p.list.customGroup { g ->
            VellumWallpapers.presets.forEachIndexed { i, preset ->
                val r = WallpaperRowView(this, preset.id, scale, selected = preset.id == currentId)
                r.onClick = { applyPreset(preset.id) }
                r.setLast(i == VellumWallpapers.presets.lastIndex)
                g.addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
        }

        p.list.header("Your Photos")
        p.list.group(listOf(
            linkRow("Choose Image…", subtitle = "Pick a picture from this device", glyph = "folder", tileColor = tileGreen) { pickImageWallpaper() }
        ))

        p.list.footer(
            "Presets are original artwork generated on this device by Vellum and applied through Android's WallpaperManager. " +
                "With \u201cSame on Lock Screen\u201d on, the wallpaper is set for both Home and Lock on Android 7.0 and later. " +
                "Lock-screen clock and slide-to-unlock artwork are drawn by Vellum on top of this wallpaper."
        )
        p.install()
    }

    private fun applyPreset(id: String) {
        val includeLock = Settingz.bool(this, VellumPrefs.WALLPAPER_LOCK_SAME, true)
        val ok = VellumWallpapers.applyPreset(this, id, includeLock) { Settingz.put(this, VellumPrefs.WALLPAPER_ID, id) }
        if (ok) {
            Ui.toast(this, "Wallpaper set to ${VellumWallpapers.title(id)}")
            showPage(PAGE_WALLPAPER)
        } else {
            Ui.toast(this, "Android did not allow changing the wallpaper")
        }
    }

    private fun pickImageWallpaper() {
        try {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
            @Suppress("DEPRECATION")
            startActivityForResult(i, REQ_WALLPAPER_IMAGE)
        } catch (_: Throwable) {
            Ui.toast(this, "No document picker is available on this device")
        }
    }

    private fun applyImageWallpaper(uri: Uri) {
        try {
            val input = contentResolver.openInputStream(uri) ?: throw IllegalStateException("Could not open the chosen image")
            input.use { stream ->
                val wm = WallpaperManager.getInstance(this)
                val includeLock = Settingz.bool(this, VellumPrefs.WALLPAPER_LOCK_SAME, true)
                if (Build.VERSION.SDK_INT >= 24) {
                    val flags = WallpaperManager.FLAG_SYSTEM or if (includeLock) WallpaperManager.FLAG_LOCK else 0
                    wm.setStream(stream, null, true, flags)
                } else {
                    wm.setStream(stream)
                }
            }
            Settingz.put(this, VellumPrefs.WALLPAPER_ID, "custom")
            Ui.toast(this, "Wallpaper set to the chosen image")
            showPage(PAGE_WALLPAPER)
        } catch (t: Throwable) {
            Ui.toast(this, "Could not set wallpaper: ${t.message ?: "unsupported image"}")
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Icons & Labels
    // ---------------------------------------------------------------------------------------------

    private fun buildIcons() {
        setTitle("Icons & Labels")
        val p = newPage()
        p.list.header("Home Screen Icons")
        p.list.group(listOf(
            switchRow("Icon Gloss", VellumPrefs.GLOSS, true, subtitle = "Glossy glass highlight on Home icons"),
            switchRow("Icon Labels", VellumPrefs.LABELS, true, subtitle = "Show app names under icons")
        ))
        p.list.footer(
            "Vellum's built-in icons for Settings, Browser, Store, Phone, Mail, Music and the other shortcuts are original " +
                "procedural artwork drawn at runtime. Installed apps' icons are read from each app on this device; Vellum never " +
                "modifies or replaces those files. Rename an icon or pick a different built-in artwork on the Home screen by " +
                "touching and holding it."
        )
        p.install()
    }

    // ---------------------------------------------------------------------------------------------
    // Home Screen
    // ---------------------------------------------------------------------------------------------

    private fun buildHome() {
        setTitle("Home Screen")
        val p = newPage()
        val d = density
        val slider = ScaleSliderView(this, scale, "Icon Size", Settingz.flt(this, VellumPrefs.HOME_SCALE, 1f), 0.85f, 1.15f) { v ->
            Settingz.put(this, VellumPrefs.HOME_SCALE, v)
        }
        val slp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        slp.topMargin = (10f * scale * d).roundToInt()
        p.list.addView(slider, slp)

        val mode = Settingz.str(this, VellumPrefs.TABLET_MODE, "auto") ?: "auto"
        p.list.header("Layout")
        p.list.group(listOf(
            choiceRow("Automatic", mode == "auto", subtitle = "iPad grid on tablets (smallest width 600 dp or more)") { Settingz.put(this, VellumPrefs.TABLET_MODE, "auto"); showPage(PAGE_HOME) },
            choiceRow("Phone", mode == "phone", subtitle = "4 columns, 4-icon dock") { Settingz.put(this, VellumPrefs.TABLET_MODE, "phone"); showPage(PAGE_HOME) },
            choiceRow("Tablet", mode == "tablet", subtitle = "4 \u00d7 5 portrait grid, up to 6-icon dock") { Settingz.put(this, VellumPrefs.TABLET_MODE, "tablet"); showPage(PAGE_HOME) }
        ))
        p.list.footer("In landscape, pages keep the same row count and the dock grows to fit wider screens.")

        p.list.header("Behaviour")
        p.list.group(listOf(
            switchRow("Page Animation", VellumPrefs.PAGE_ANIM, true, subtitle = "Slide and snap between Home pages"),
            switchRow("Icon Jiggle", VellumPrefs.JIGGLE, true, subtitle = "Springy motion while rearranging icons")
        ))

        p.list.header("Reset")
        val hiddenCount = hiddenItemsCount()
        p.list.button(if (hiddenCount > 0) "Restore Hidden Items ($hiddenCount)" else "Restore Hidden Items", VButtonStyle.GRAY) {
            if (hiddenCount == 0) { Ui.toast(this, "No hidden items to restore") }
            else {
                Settingz.put(this, VellumPrefs.HIDDEN_ITEMS, "[]")
                Ui.toast(this, "Restored $hiddenCount hidden item${if (hiddenCount == 1) "" else "s"}")
                showPage(PAGE_HOME)
            }
        }
        p.list.button("Reset Home Layout", VButtonStyle.RED) {
            IosDialogs.alert(this, "Reset Home Layout?",
                "Pages, folders, the dock and icon positions are rebuilt from your installed apps. Hidden items and custom folders are cleared.",
                listOf("Cancel" to null, "Reset Layout" to {
                    Settingz.put(this, VellumPrefs.LAYOUT, "")
                    Settingz.put(this, VellumPrefs.HIDDEN_ITEMS, "[]")
                    Ui.toast(this, "Home layout reset")
                    showPage(PAGE_HOME)
                }))
        }
        p.list.footer(
            "Resetting keeps your icon gloss, label, size and tablet choices, but rebuilds the pages and dock. " +
                "Changes to the layout are normally made directly on the Home screen: touch and hold an icon, then drag it, make a folder by dropping it onto another icon, or tap its badge to rename, change its icon, hide it or uninstall it."
        )
        p.install()
    }

    private fun hiddenItemsCount(): Int = try {
        val arr = JSONArray(Settingz.str(this, VellumPrefs.HIDDEN_ITEMS, "[]") ?: "[]")
        arr.length()
    } catch (_: Throwable) { 0 }

    // ---------------------------------------------------------------------------------------------
    // Lock Screen & Passcode
    // ---------------------------------------------------------------------------------------------

    private fun lockTimeoutLabel(sec: Int): String = when (sec) {
        0 -> "Immediately"
        30 -> "After 30 Seconds"
        60 -> "After 1 Minute"
        300 -> "After 5 Minutes"
        900 -> "After 15 Minutes"
        3600 -> "After 1 Hour"
        else -> "After 1 Minute"
    }

    private fun buildLock() {
        setTitle("Lock Screen & Passcode")
        val p = newPage()
        val lockOn = Settingz.bool(this, VellumPrefs.LOCK_ENABLED, true)
        val passOn = Settingz.bool(this, VellumPrefs.PASSCODE_ENABLED, false)
        val timeout = Settingz.int(this, VellumPrefs.LOCK_TIMEOUT, 60)

        p.list.header("Lock Screen")
        p.list.group(listOf(
            switchRow("Lock Screen", VellumPrefs.LOCK_ENABLED, true, subtitle = "Slide-to-unlock screen inside Vellum") { showPage(PAGE_LOCK) },
            row("Require Unlock", detail = lockTimeoutLabel(timeout), accessory = IosRowView.ACCESSORY_CHEVRON, onClick = {
                val opts = listOf(0, 30, 60, 300, 900, 3600)
                val items = opts.map { sec -> lockTimeoutLabel(sec) to {
                    Settingz.put(this, VellumPrefs.LOCK_TIMEOUT, sec); showPage(PAGE_LOCK)
                } } + ("Cancel" to {})
                IosDialogs.actionSheet(this, "Require Unlock", items)
            }).also { it.enabledRow = lockOn },
            switchRow("Show Clock", VellumPrefs.LOCK_SHOW_CLOCK, true, subtitle = "Large clock and date on the lock screen")
                .also { it.enabledRow = lockOn }
        ))

        p.list.header("Passcode")
        val passRow = row("Passcode", subtitle = if (passOn) "Required after sliding to unlock" else "Off \u2014 slide to unlock only")
        passRow.enabledRow = lockOn
        passRow.setSwitch(passOn) { enable ->
            if (enable) startSetPasscode(fromSwitch = true)
            else {
                IosDialogs.alert(this, "Turn Off Passcode?",
                    "The lock screen will open with just a slide. Your saved passcode will be deleted.",
                    listOf("Cancel" to { showPage(PAGE_LOCK) }, "Turn Off" to {
                        Settingz.put(this, VellumPrefs.PASSCODE_ENABLED, false)
                        Settingz.put(this, VellumPrefs.PASSCODE_HASH, "")
                        Settingz.put(this, VellumPrefs.PASSCODE_SALT, "")
                        Ui.toast(this, "Passcode turned off")
                        showPage(PAGE_LOCK)
                    }))
            }
            false // The UI re-renders after the dialog flow completes.
        }
        val changeRow = row("Change Passcode", accessory = IosRowView.ACCESSORY_CHEVRON, onClick = { startChangePasscode() })
        changeRow.enabledRow = lockOn && passOn
        p.list.group(listOf(passRow, changeRow))

        p.list.footer(
            "Vellum's lock screen is a launcher overlay, not a replacement for Android's system keyguard. Android's own PIN, pattern, password or biometrics still protect the device at boot and whenever you leave Vellum; no app can safely disable them. " +
                "The optional 4-digit Vellum passcode is stored only as a salted SHA-256 hash in the launcher's private settings and is checked after you slide to unlock. " +
                "\u201cRequire Unlock\u201d controls how long after the screen turns off the lock screen is shown: if you come back to Vellum before that time, it opens straight to the Home screen."
        )
        p.install()
    }

    private fun savePasscode(code: String) {
        val salt = Passcode.newSalt()
        Settingz.put(this, VellumPrefs.PASSCODE_SALT, salt)
        Settingz.put(this, VellumPrefs.PASSCODE_HASH, Passcode.hash(code, salt))
        Settingz.put(this, VellumPrefs.PASSCODE_ENABLED, true)
    }

    /** Asks for a new passcode twice. [after] runs once the flow ends (saved or cancelled). */
    private fun promptNewPasscode(after: () -> Unit) {
        passPending = null
        val first = PasscodePrompt.show(this, scale, "New Passcode", "Enter a 4-digit passcode") { code ->
            passPending = code
            true
        }
        first.setOnDismissListener {
            val p = passPending
            passPending = null
            if (p == null) { after(); return@setOnDismissListener }
            val second = PasscodePrompt.show(this, scale, "Re-enter Passcode", "Confirm your new passcode") { again ->
                if (again == p) {
                    savePasscode(p)
                    Ui.toast(this, "Passcode saved")
                } else {
                    Ui.toast(this, "Passcodes did not match \u2014 nothing changed")
                }
                true
            }
            second.setOnDismissListener { after() }
        }
    }

    private fun startSetPasscode(fromSwitch: Boolean) {
        promptNewPasscode {
            // If the user cancelled the switch flow, the pref stays false and the row redraws off.
            showPage(PAGE_LOCK)
        }
    }

    private fun startChangePasscode() {
        if (!Settingz.bool(this, VellumPrefs.PASSCODE_ENABLED, false)) { Ui.toast(this, "No passcode is set"); return }
        passCurrentOk = false
        val verify = PasscodePrompt.show(this, scale, "Current Passcode", "Enter your existing passcode") { code ->
            val ok = Passcode.verifyClient(this, code)
            passCurrentOk = ok
            ok
        }
        verify.setOnDismissListener {
            if (passCurrentOk) promptNewPasscode { showPage(PAGE_LOCK) }
            else showPage(PAGE_LOCK)
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Keyboard
    // ---------------------------------------------------------------------------------------------

    private fun buildKeyboard() {
        setTitle("Keyboard")
        val p = newPage()
        val layout = Settingz.str(this, VellumPrefs.KB_LAYOUT, "qwerty") ?: "qwerty"
        p.list.header("Layout")
        p.list.group(listOf(
            choiceRow("QWERTY", layout == "qwerty", subtitle = "English and most Latin-script keyboards") { Settingz.put(this, VellumPrefs.KB_LAYOUT, "qwerty"); showPage(PAGE_KEYBOARD) },
            choiceRow("AZERTY", layout == "azerty", subtitle = "Français") { Settingz.put(this, VellumPrefs.KB_LAYOUT, "azerty"); showPage(PAGE_KEYBOARD) },
            choiceRow("QWERTZ", layout == "qwertz", subtitle = "Deutsch, Čeština, Magyar") { Settingz.put(this, VellumPrefs.KB_LAYOUT, "qwertz"); showPage(PAGE_KEYBOARD) }
        ))

        p.list.header("Typing")
        p.list.group(listOf(
            switchRow("Key Sound", VellumPrefs.KB_SOUND, true, subtitle = "Play the system key click when available"),
            switchRow("Haptics", VellumPrefs.KB_HAPTICS, true, subtitle = "Short vibration for each key"),
            switchRow("Key Popup", VellumPrefs.KB_POPUP, true, subtitle = "Magnified letter bubble above the touched key")
        ))

        p.list.header("Vellum Keyboard")
        p.list.group(listOf(
            linkRow("Enable & Test Keyboard", subtitle = "Turn on the IME and try it in a text field", glyph = "grid", tileColor = tilePurple) {
                if (!startCompanion("com.vellum.keyboard", "com.vellum.keyboard.KeyboardSetupActivity"))
                    Ui.toast(this, "Vellum Keyboard is not installed. Install its APK from the Vellum release page.")
            }
        ))
        p.list.footer(
            "Vellum Keyboard is a separate input method (IME). After enabling it in Android's keyboard settings and choosing it as the current keyboard, " +
                "it reads these preferences each time it appears. It never logs or transmits keystrokes, requests no Internet permission, and only reads the clipboard when you long-press the space bar to paste."
        )
        p.install()
    }

    // ---------------------------------------------------------------------------------------------
    // Browser
    // ---------------------------------------------------------------------------------------------

    private fun buildBrowser() {
        setTitle("Browser")
        val p = newPage()
        val home = Settingz.str(this, VellumPrefs.BROWSER_HOME, "") ?: ""
        val engine = Settingz.str(this, VellumPrefs.BROWSER_SEARCH, "google") ?: "google"
        p.list.header("General")
        p.list.group(listOf(
            linkRow("Home Page", detail = if (home.isBlank()) "Start Page" else prettyHost(home), subtitle = if (home.isBlank()) "Vellum's built-in start page with bookmarks and history" else home) {
                IosDialogs.prompt(this, "Home Page", home, "https://example.com (leave blank for Start Page)", "Save") { text ->
                    var v = text.trim()
                    if (v.isNotEmpty() && !v.startsWith("http://", true) && !v.startsWith("https://", true)) v = "https://$v"
                    if (v.isNotEmpty() && !v.startsWith("http://", true) && !v.startsWith("https://", true)) Ui.toast(this, "Enter an http:// or https:// address")
                    else {
                        Settingz.put(this, VellumPrefs.BROWSER_HOME, v)
                        Ui.toast(this, if (v.isBlank()) "Start Page restored" else "Home page saved")
                        showPage(PAGE_BROWSER)
                    }
                }
            }
        ))

        p.list.header("Search Engine")
        val engines = listOf("google" to "Google", "duckduckgo" to "DuckDuckGo", "bing" to "Bing", "brave" to "Brave Search")
        p.list.group(engines.map { (id, label) ->
            choiceRow(label, engine == id) { Settingz.put(this, VellumPrefs.BROWSER_SEARCH, id); showPage(PAGE_BROWSER) }
        })
        p.list.footer(
            "Search queries are sent straight to the selected engine; Vellum Browser keeps no search log and no analytics. " +
                "Invalid HTTPS certificates always show an error and are never bypassed. Bookmarks are stored in Vellum's shared settings. " +
                "Tap the page-title field to type an address or search, use the book glyph for bookmarks and the overlapping-squares glyph for tabs."
        )

        p.list.header("Vellum Browser")
        p.list.group(listOf(
            linkRow("Open Browser", subtitle = "Launch Vellum Browser", glyph = "compass", tileColor = tileGreen) {
                if (!startCompanion("com.vellum.browser", "com.vellum.browser.BrowserActivity"))
                    Ui.toast(this, "Vellum Browser is not installed. Install its APK from the Vellum release page.")
            }
        ))
        p.install()
    }

    private fun prettyHost(url: String): String = try {
        val u = Uri.parse(url)
        u.host ?: url
    } catch (_: Throwable) { url }

    // ---------------------------------------------------------------------------------------------
    // Store
    // ---------------------------------------------------------------------------------------------

    private fun buildStore() {
        setTitle("Vellum Store")
        val p = newPage()
        val repo = Settingz.str(this, VellumPrefs.STORE_REPO, "https://f-droid.org/repo") ?: "https://f-droid.org/repo"
        val last = Settingz.lng(this, VellumPrefs.STORE_LAST_SYNC, 0L)
        val lastText = if (last <= 0L) "Never" else SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(last))

        p.list.header("Catalog")
        p.list.group(listOf(
            linkRow("Repository", detail = prettyHost(repo), subtitle = repo) {
                IosDialogs.prompt(this, "F-Droid Repository", repo, "https://f-droid.org/repo", "Save") { text ->
                    var v = text.trim().trimEnd('/')
                    if (!v.startsWith("http://", true) && !v.startsWith("https://", true)) v = "https://$v"
                    if (!v.startsWith("http://", true) && !v.startsWith("https://", true)) { Ui.toast(this, "Enter an http:// or https:// repository address"); return@prompt }
                    Settingz.put(this, VellumPrefs.STORE_REPO, v)
                    Ui.toast(this, "Repository saved \u2014 refresh the catalog in Vellum Store")
                    showPage(PAGE_STORE)
                }
            },
            row("Last Catalog Sync", detail = lastText),
            switchRow("Wi-Fi Only", VellumPrefs.STORE_WIFI_ONLY, false, subtitle = "Only update the catalog on an unmetered connection")
        ))
        p.list.footer(
            "Vellum Store reads the public, signed catalog published by the F-Droid project at the repository above; it is independent of Google Play. " +
                "Catalog entries, icons, screenshots and APKs come from that repository. Every APK is verified against the SHA-256 hash in the signed index before Android's package installer is asked to install it. " +
                "F-Droid publishes no star ratings, so Vellum Store does not show any."
        )

        p.list.header("Vellum Store")
        p.list.group(listOf(
            linkRow("Open Store", subtitle = "Browse, search and install apps", glyph = "download", tileColor = tileOrange) {
                if (!startCompanion("com.vellum.store", "com.vellum.store.StoreActivity"))
                    Ui.toast(this, "Vellum Store is not installed. Install its APK from the Vellum release page.")
            }
        ))
        p.install()
    }

    // ---------------------------------------------------------------------------------------------
    // Root Access
    // ---------------------------------------------------------------------------------------------

    private fun buildRootAccess() {
        setTitle("Root Access")
        val p = newPage()
        val enabled = Settingz.bool(this, VellumPrefs.ROOT_ENABLED, false)
        val stateText = when {
            rootRunning -> "Checking\u2026"
            rootState.isNotEmpty() -> rootState
            enabled -> "On"
            else -> "Not checked"
        }
        p.list.header("Status")
        p.list.group(listOf(
            row("Root Access", subtitle = "Optional \u2014 never required by Vellum", detail = stateText),
            switchRow("Use Root When Available", VellumPrefs.ROOT_ENABLED, false, subtitle = "Preference for optional root helpers")
        ))
        p.list.button(if (rootRunning) "Checking\u2026" else "Detect Root Access", VButtonStyle.BLUE) {
            if (!rootRunning) detectRoot()
        }
        p.list.footer(rootDetail)
        p.list.header("How Vellum Handles Root")
        p.list.footer(
            "Vellum is fully functional without root. Detection checks common su locations, then runs a local 'su -c id' command; " +
                "if your root manager asks for permission you can deny it and nothing leaves the device. This settings app does not grant " +
                "itself or other apps root permissions, does not modify system partitions and does not hide root. When no optional root helper is active, " +
                "all features use standard, documented Android APIs with the permissions Android shows you."
        )
        p.install()
    }

    private fun detectRoot() {
        if (rootRunning) return
        rootRunning = true
        rootState = "Checking\u2026"
        showPage(PAGE_ROOT_ACCESS)
        Thread({
            val (state, detail) = RootUtil.detect()
            runOnUiThread {
                rootRunning = false
                rootState = when (state) { "available" -> "Available"; "denied" -> "Denied"; else -> "Not found" }
                rootDetail = detail
                if (!isFinishing) showPage(PAGE_ROOT_ACCESS)
            }
        }, "vellum-root-detect").start()
    }

    // ---------------------------------------------------------------------------------------------
    // Backup & Restore
    // ---------------------------------------------------------------------------------------------

    private fun buildBackup() {
        setTitle("Backup & Restore")
        val p = newPage()
        p.list.header("Settings Backup")
        p.list.group(listOf(
            linkRow("Back Up Settings\u2026", subtitle = "Save appearance, layout, lock, keyboard, browser and store preferences to a JSON file", glyph = "updates", tileColor = tileOrange) { startBackupSave() },
            linkRow("Restore from Backup\u2026", subtitle = "Load a Vellum backup JSON file from this device", glyph = "download", tileColor = tileGreen) { startBackupOpen() }
        ))

        p.list.header("Reset")
        p.list.button("Erase All Settings & Layout", VButtonStyle.RED) {
            IosDialogs.alert(this, "Erase All Settings?",
                "Appearance, layout, lock, keyboard, browser and store settings return to their defaults and the Home screen layout is rebuilt. Installed apps, your Android wallpaper and saved backup files are not deleted.",
                listOf("Cancel" to null, "Erase Settings" to {
                    BackupManager.resetAll(this)
                    SettingsClient.invalidate()
                    Ui.toast(this, "Settings reset to defaults")
                    showPage(PAGE_BACKUP)
                }))
        }
        p.list.footer(
            "Backups are plain JSON saved wherever you choose using Android's document picker \u2014 no storage permission is needed and nothing is uploaded. " +
                "Layout, hidden items, icon and label overrides, wallpaper choice, lock and passcode settings, keyboard, browser bookmarks/home and store preferences are included. " +
                "Installed apps, app data, browsing history, cached catalog files and downloaded APKs are not included. Restoring replaces the included settings with the file's values."
        )
        p.install()
    }

    private fun startBackupSave() {
        try {
            val i = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json")
                .putExtra(Intent.EXTRA_TITLE, BackupManager.defaultFilename())
            @Suppress("DEPRECATION")
            startActivityForResult(i, REQ_BACKUP_SAVE)
        } catch (_: Throwable) { Ui.toast(this, "No document picker is available on this device") }
    }

    private fun saveBackup(uri: Uri) {
        try {
            val text = BackupManager.build(this)
            val out = contentResolver.openOutputStream(uri, "wt") ?: throw IllegalStateException("Could not open the chosen file")
            out.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            Ui.toast(this, "Backup saved (${text.length / 1024 + 1} KB)")
        } catch (t: Throwable) {
            Ui.toast(this, "Could not save backup: ${t.message ?: "write failed"}")
        }
    }

    private fun startBackupOpen() {
        try {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/json", "text/plain", "application/octet-stream"))
            @Suppress("DEPRECATION")
            startActivityForResult(i, REQ_BACKUP_OPEN)
        } catch (_: Throwable) { Ui.toast(this, "No document picker is available on this device") }
    }

    private fun restoreBackup(uri: Uri) {
        try {
            val input = contentResolver.openInputStream(uri) ?: throw IllegalStateException("Could not open the chosen file")
            val bytes = input.use { stream ->
                val buf = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val n = stream.read(chunk)
                    if (n <= 0) break
                    total += n
                    if (total > 2_000_000) throw IllegalStateException("Backup file is too large (2 MB limit)")
                    buf.write(chunk, 0, n)
                }
                buf.toByteArray()
            }
            val text = String(bytes, Charsets.UTF_8)
            val (count, warning) = BackupManager.restore(this, text)
            SettingsClient.invalidate()
            if (count == 0) {
                IosDialogs.alert(this, "Restore Failed", warning ?: "No valid settings were found in the backup.", listOf("OK" to null))
            } else {
                val msg = "Restored $count setting${if (count == 1) "" else "s"}." + (warning?.let { " $it" } ?: "")
                IosDialogs.alert(this, "Backup Restored", msg, listOf("OK" to { showPage(PAGE_BACKUP) }))
            }
        } catch (t: Throwable) {
            IosDialogs.alert(this, "Restore Failed", t.message ?: "Could not read the backup file.", listOf("OK" to null))
        }
    }

    // ---------------------------------------------------------------------------------------------
    // About
    // ---------------------------------------------------------------------------------------------

    private fun buildAbout() {
        setTitle("About")
        val p = newPage()
        val versionName = try {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0.0"
        } catch (_: Throwable) { "1.0.0" }
        var launcherState = "Not installed"
        if (launcherInstalled()) launcherState = if (providerAvailable()) "Installed \u2014 connected" else "Installed \u2014 settings unavailable"

        p.list.header("Vellum")
        p.list.group(listOf(
            row("Version", detail = versionName),
            row("Package", detail = "com.vellum.settings"),
            row("Vellum Launcher", detail = launcherState),
            row("Settings Provider", detail = if (providerAvailable()) "Signature-protected" else "Not connected")
        ))

        p.list.header("Licences & Credits")
        p.list.group(listOf(
            linkRow("Open-Source Licences") {
                IosDialogs.alert(this, "Open-Source Licences",
                    "Vellum is free software released under the GNU General Public License v3.0.\n\n" +
                        "Bundled runtime: Kotlin standard library 2.0.21 \u2014 Apache License 2.0.\n\n" +
                        "All Vellum wallpapers, built-in icons, glyphs, keyboard keys, dialogs and other interface artwork are original procedural drawings created for this project and distributed under the project licence. No third-party icon packs, themes or firmware assets are bundled.\n\n" +
                        "Vellum Store reads catalog metadata from public F-Droid repositories. F-Droid is an independent project and is not affiliated with Vellum.",
                    listOf("OK" to null))
            },
            linkRow("Source Code", subtitle = "github.com/ManyFoldsPaper/vellum", glyph = "book", tileColor = tileGray) {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/ManyFoldsPaper/vellum")))
                } catch (_: Throwable) { Ui.toast(this, "No browser is available to open the project page") }
            }
        ))

        p.list.footer(
            "Vellum is an independent, fan-made homage to the iOS 4 visual style, built from scratch for Android. It is not affiliated with, endorsed by or sponsored by Apple Inc. Apple, iPhone, iPad, iPod touch, Safari and App Store are trademarks of Apple Inc. No Apple code, images, fonts or other assets are included or downloaded."
        )
        p.list.footer("Made for people who miss when phones had personality. \u00b7 2010\u2013forever")
        p.install()
    }

    private fun startCompanion(pkg: String, cls: String): Boolean {
        return try {
            startActivity(Intent().setClassName(pkg, cls))
            true
        } catch (_: Throwable) { false }
    }

    companion object {
        private const val PAGE_ROOT = "root"
        private const val PAGE_WALLPAPER = "wallpaper"
        private const val PAGE_ICONS = "icons"
        private const val PAGE_HOME = "home"
        private const val PAGE_LOCK = "lock"
        private const val PAGE_KEYBOARD = "keyboard"
        private const val PAGE_BROWSER = "browser"
        private const val PAGE_STORE = "store"
        private const val PAGE_ROOT_ACCESS = "root_access"
        private const val PAGE_BACKUP = "backup"
        private const val PAGE_ABOUT = "about"

        private const val REQ_WALLPAPER_IMAGE = 301
        private const val REQ_BACKUP_SAVE = 302
        private const val REQ_BACKUP_OPEN = 303
    }
}

/** Canvas-drawn value slider used for the Home icon size preference. */
class ScaleSliderView(
    context: android.content.Context,
    private val scale: Float,
    private val label: String,
    initial: Float,
    private val minValue: Float,
    private val maxValue: Float,
    private val onCommit: (Float) -> Unit
) : View(context) {
    private val d = resources.displayMetrics.density
    private val s = scale * d
    private val tp = TextPainter()
    private var value = initial.coerceIn(minValue, maxValue)
    private var dragging = false
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = VTheme.blue }
    private val knobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val knobEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.2f * d; color = 0xFF8A9099.toInt()
    }

    init { isClickable = true; isFocusable = true }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (64f * s).roundToInt())
    }

    private val padH = 14f * s
    private val trackY get() = 46f * s
    private val trackHalf = 3.5f * s

    private fun fraction(v: Float = value) = ((v - minValue) / (maxValue - minValue)).coerceIn(0f, 1f)

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val rect = RectF(10f * s, 4f * s, w - 10f * s, trackY + 12f * s)
        // White rounded card like a grouped row.
        canvas.drawRoundRect(rect, 10f * s, 10f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF7F7F7.toInt() })
        canvas.drawRoundRect(rect, 10f * s, 10f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1f * d; color = 0x66000000
        })
        val pct = "${(value * 100f).roundToInt()}%"
        tp.draw(canvas, label, 22f * s, 25f * s, 16.5f * scale * d, Color.BLACK, false, Paint.Align.LEFT)
        tp.draw(canvas, pct, w - 22f * s, 25f * s, 15.5f * scale * d, 0xFF3C3C43.toInt(), false, Paint.Align.RIGHT)

        val left = padH + 6f * s
        val right = w - padH - 6f * s
        val top = trackY - trackHalf; val bottom = trackY + trackHalf
        canvas.drawRoundRect(RectF(left, top, right, bottom), trackHalf, trackHalf, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFC9CED6.toInt() })
        val f = fraction()
        val kx = left + (right - left) * f
        if (kx > left + trackHalf) {
            fillPaint.shader = android.graphics.LinearGradient(0f, top, 0f, bottom, 0xFF8BB4E8.toInt(), 0xFF2F6FD8.toInt(), android.graphics.Shader.TileMode.CLAMP)
            canvas.drawRoundRect(RectF(left, top, kx, bottom), trackHalf, trackHalf, fillPaint)
        }
        val kr = 11.5f * s
        canvas.drawCircle(kx, trackY + 1.2f * d, kr, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55000000; setShadowLayer(3f * d, 0f, 1.5f * d, 0x66000000) })
        knobPaint.shader = android.graphics.LinearGradient(kx - kr, trackY - kr, kx + kr, trackY + kr, 0xFFFFFFFF.toInt(), 0xFFE1E5EA.toInt(), android.graphics.Shader.TileMode.CLAMP)
        canvas.drawCircle(kx, trackY, kr, knobPaint)
        canvas.drawCircle(kx, trackY, kr, knobEdge)
    }

    private fun updateFromX(x: Float) {
        val w = width.toFloat()
        val left = padH + 6f * s
        val right = w - padH - 6f * s
        val f = ((x - left) / max(1f, right - left)).coerceIn(0f, 1f)
        value = (minValue + f * (maxValue - minValue)).coerceIn(minValue, maxValue)
        invalidate()
    }

    private fun roundedValue(): Float = (Math.round(value * 100f) / 100f).coerceIn(minValue, maxValue)

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { dragging = true; parent?.requestDisallowInterceptTouchEvent(true); updateFromX(event.x); return true }
            MotionEvent.ACTION_MOVE -> if (dragging) { updateFromX(event.x); return true }
            MotionEvent.ACTION_UP -> {
                if (dragging) {
                    dragging = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    updateFromX(event.x)
                    performClick()
                    onCommit(roundedValue())
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> { dragging = false; parent?.requestDisallowInterceptTouchEvent(false); return true }
        }
        return super.onTouchEvent(event)
    }
}
