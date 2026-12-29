package com.vellum.launcher

import android.app.Activity
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import com.vellum.design.IconEngine
import com.vellum.design.IosDialogs
import com.vellum.design.IosStatusBarView
import com.vellum.design.TextPainter
import com.vellum.design.Ui
import com.vellum.design.VellumPrefs
import com.vellum.design.VTheme
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class LauncherActivity : Activity(), HomeView.Bridge {
    private lateinit var root: FrameLayout
    private lateinit var home: HomeView
    private lateinit var statusBar: IosStatusBarView
    private lateinit var spotlight: SpotlightOverlay
    private lateinit var lock: LockView
    private val handler = Handler(Looper.getMainLooper())

    private var installed: List<InstalledApp> = emptyList()
    private lateinit var ws: Workspace
    private var badges: Map<String, Int> = emptyMap()
    private var pendingUninstall: AppRef? = null
    private var shouldLock = false
    private var screenOffAt = 0L
    private var firstResume = true
    private var dataDirty = false
    private var receiverRegistered = false
    private var wasPaused = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            when (i?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    if (isAutoLockEnabled()) {
                        screenOffAt = SystemClock.elapsedRealtime()
                        // "Immediately" locks on every screen-off; longer intervals are checked on resume.
                        if (lockTimeoutSec() <= 0) shouldLock = true
                    }
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> maybeLockNow()
            }
        }
    }

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            // Ignore our own replacement to avoid unnecessary work while on screen.
            dataDirty = true
            handler.removeCallbacks(reloadRunnable)
            handler.postDelayed(reloadRunnable, 350L)
        }
    }

    private val reloadRunnable = Runnable {
        if (dataDirty) { dataDirty = false; reloadApps(keepWorkspace = true) }
    }

    private val settingsReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            if (i?.action == VellumPrefs.ACTION_CHANGED) handleExternalSettingsChange()
        }
    }

    private val badgeReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            if (i?.action == ACTION_BADGES) {
                badges = BadgeService.readCounts(this@LauncherActivity)
                home.refreshDynamic(installed, badges)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.edgeToEdge(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        if (Build.VERSION.SDK_INT >= 29) {
            @Suppress("DEPRECATION")
            window.isStatusBarContrastEnforced = false
            @Suppress("DEPRECATION")
            window.isNavigationBarContrastEnforced = false
        }
        root = FrameLayout(this)
        home = HomeView(this)
        home.bridge = this
        root.addView(home, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        spotlight = SpotlightOverlay(this)
        spotlight.provider = { q -> buildSpotlightEntries(q) }
        spotlight.onLaunch = { e -> launchSpotlightEntry(e) }
        root.addView(spotlight, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        lock = LockView(this)
        lock.onUnlocked = { onLockUnlocked() }
        root.addView(lock, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        statusBar = IosStatusBarView(this)
        val dm = resources.displayMetrics
        val wDp = dm.widthPixels / dm.density
        val hDp = dm.heightPixels / dm.density
        statusBar.scale = VTheme.scale(wDp, VTheme.isTablet(this, wDp, hDp)).coerceIn(0.9f, 1.15f)
        statusBar.elevation = 0f
        root.addView(statusBar, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        setContentView(root)

        reloadApps(keepWorkspace = false, initial = true)

        val sf = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT)
        }
        register(screenReceiver, sf, exported = true)
        val pf = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED); addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        register(packageReceiver, pf, exported = true)
        val cf = IntentFilter(VellumPrefs.ACTION_CHANGED)
        register(settingsReceiver, cf, exported = false)
        val bf = IntentFilter(ACTION_BADGES)
        register(badgeReceiver, bf, exported = false)
        receiverRegistered = true

        if (intent?.getBooleanExtra(EXTRA_LOCK, false) == true) shouldLock = true
    }

    private fun register(r: BroadcastReceiver, f: IntentFilter, exported: Boolean) {
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(r, f, if (exported) Context.RECEIVER_EXPORTED else Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                registerReceiver(r, f)
            }
        } catch (_: Throwable) {}
    }

    private fun isAutoLockEnabled(): Boolean = VellumPrefs.get(this).getBoolean(VellumPrefs.LOCK_ENABLED, true)

    private fun lockTimeoutSec(): Int = VellumPrefs.get(this).getInt(VellumPrefs.LOCK_TIMEOUT, 60).coerceAtLeast(0)

    // ---------------------------------------------------------------------------------------------
    // Data
    // ---------------------------------------------------------------------------------------------

    private fun reloadApps(keepWorkspace: Boolean, initial: Boolean = false) {
        if (keepWorkspace) home.closeFolderIfOpen()
        installed = AppRepository.load(this)
        badges = BadgeService.readCounts(this)
        if (keepWorkspace && !initial) {
            ws.reconcile(this, installed)
            ws.save(this)
        } else {
            ws = Workspace.loadOrCreate(this, installed)
        }
        home.bindData(ws, installed, badges)
        if (!initial && spotlight.visibility == View.VISIBLE) spotlight.hideNow()
    }

    private fun handleExternalSettingsChange() {
        home.reloadPrefsInternal(true)
        val lockOn = isAutoLockEnabled()
        if (!lockOn && lock.isLocked()) {
            lock.hide(unlocked = false); shouldLock = false
        }
        // Re-read the workspace because Settings may have reset the layout or restored a backup.
        installed = AppRepository.load(this)
        ws = Workspace.loadOrCreate(this, installed)
        badges = BadgeService.readCounts(this)
        home.bindData(ws, installed, badges)
        statusBar.invalidate()
    }

    private fun buildSpotlightEntries(q: String): List<SpotlightEntry> {
        val query = q.trim().lowercase()
        val out = ArrayList<SpotlightEntry>()
        for (v in VirtualApps.all) {
            val a = v.action
            val label = home.labelFor(AppRef("action", a))
            if (query.isEmpty() || label.lowercase().contains(query) || v.label.lowercase().contains(query)) {
                out.add(SpotlightEntry("action", a, label, "Shortcut", home.iconOverrideOf(AppRef("action", a)) ?: v.iconKey))
            }
        }
        for (app in installed) {
            val ref = AppRef("app", app.flatten)
            val label = home.labelFor(ref)
            if (query.isEmpty() || label.lowercase().contains(query) || app.pkg.lowercase().contains(query)) {
                out.add(SpotlightEntry("app", app.flatten, label, "Application", app.builtinKey, app.versionCode, home.iconOverrideOf(ref)))
            } else if (app.builtinKey != null && IconEngine.prettyName(app.builtinKey).lowercase().contains(query)) {
                out.add(SpotlightEntry("app", app.flatten, label, "Application", app.builtinKey, app.versionCode, home.iconOverrideOf(ref)))
            }
        }
        if (query.isEmpty()) {
            // Suggestions: actions first, then a handful of apps.
            return out.take(10)
        }
        out.sortWith(compareBy<SpotlightEntry> { if (it.label.lowercase().startsWith(query)) 0 else 1 }.thenBy { it.label.lowercase() })
        return out.take(60)
    }

    private fun launchSpotlightEntry(e: SpotlightEntry) {
        if (e.type == "action") launchAction(e.id) else launchAppById(e.id)
    }

    // ---------------------------------------------------------------------------------------------
    // Lifecycle
    // ---------------------------------------------------------------------------------------------

    override fun onResume() {
        super.onResume()
        if (firstResume) {
            firstResume = false
            if (isAutoLockEnabled()) shouldLock = true
        }
        if (dataDirty) { dataDirty = false; reloadApps(keepWorkspace = true) }
        badges = BadgeService.readCounts(this)
        home.refreshDynamic(installed, badges)
        maybeLockNow()
        if (wasPaused && !lock.isLocked()) home.playReturnFromApp()
    }

    override fun onPause() {
        super.onPause()
        wasPaused = true
        home.saveIfNeededForPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_LOCK, false)) {
            shouldLock = true
            maybeLockNow()
            return
        }
        if (lock.isLocked()) return
        // HOME key while Vellum is already in front: dismiss transient UI / return to page 1.
        if (spotlight.dismiss()) return
        home.onHomePressed()
    }

    override fun onDestroy() {
        if (receiverRegistered) {
            for (r in listOf(screenReceiver, packageReceiver, settingsReceiver, badgeReceiver)) {
                try { unregisterReceiver(r) } catch (_: Throwable) {}
            }
            receiverRegistered = false
        }
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun maybeLockNow() {
        if (lock.isLocked() || !isAutoLockEnabled()) return
        val timeout = lockTimeoutSec()
        val elapsed = if (screenOffAt > 0L) SystemClock.elapsedRealtime() - screenOffAt else 0L
        val due = shouldLock || (screenOffAt > 0L && elapsed >= timeout * 1000L)
        if (due) {
            spotlight.hideNow()
            lock.show()
        }
    }

    private fun onLockUnlocked() {
        shouldLock = false
        screenOffAt = 0L
        // Refresh app data in case the device rotated or packages changed while away.
        if (dataDirty) { dataDirty = false; reloadApps(keepWorkspace = true) }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (lock.isLocked()) { lock.onBackPressed(); return }
        if (spotlight.dismiss()) return
        home.onHomePressed()
        // On the root Home screen, Back intentionally does nothing (the launcher is a home app).
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_UNINSTALL) {
            val ref = pendingUninstall ?: return
            pendingUninstall = null
            if (resultCode == RESULT_OK) {
                // The package-removed broadcast will reconcile; remove immediately for instant feedback.
                ws.items.remove(ref)
                ws.dock.remove(ref)
                for (item in ws.allAppRefs()) item.children?.remove(ref)
                val hidden = Workspace.loadHidden(this)
                hidden.add(ref.id); hidden.add(ref.id.substringBefore('/'))
                Workspace.saveHidden(this, hidden)
                ws.items.removeAll { it.type == "folder" && it.children.isNullOrEmpty() }
                ws.save(this)
                reloadApps(keepWorkspace = true)
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // HomeView.Bridge
    // ---------------------------------------------------------------------------------------------

    override fun launchRef(ref: AppRef) {
        if (ref.type == "action") { launchAction(ref.id); return }
        if (ref.type == "app") launchAppById(ref.id)
    }

    private fun launchAction(action: String) {
        val virt = VirtualApps.find(action)
        if (virt?.component != null) {
            val pkg = virt.component.substringBefore('/')
            val cls = virt.component.substringAfter('/').removePrefix(".")
            launchCompanion(pkg, if (cls.startsWith(pkg)) cls else "$pkg.$cls", virt.label)
            return
        }
        when (action) {
            "dial" -> {
                try {
                    startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:")))
                    zoomTransition()
                } catch (_: Throwable) { Ui.toast(this, "No Phone app is installed") }
            }
            "mail" -> {
                try {
                    startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")))
                    zoomTransition()
                } catch (_: Throwable) { Ui.toast(this, "No email app is installed") }
            }
            "music" -> {
                val attempts = listOf(
                    Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC),
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC),
                    Intent("android.intent.action.MUSIC_PLAYER")
                )
                var launched = false
                for (i in attempts) {
                    try { startActivity(i); launched = true; break } catch (_: Throwable) {}
                }
                if (launched) zoomTransition() else Ui.toast(this, "No music app is installed")
            }
            else -> Ui.toast(this, "Unknown shortcut: $action")
        }
    }

    private fun launchCompanion(pkg: String, cls: String, label: String) {
        try {
            startActivity(Intent().setComponent(ComponentName(pkg, cls)))
            zoomTransition()
        } catch (_: Throwable) {
            Ui.toast(this, "$label is not installed. Install the Vellum companion APK from the release page.")
        }
    }

    private fun launchAppById(flatten: String) {
        try {
            val cn = ComponentName.unflattenFromString(flatten)
            if (cn == null) { Ui.toast(this, "This app is no longer installed"); return }
            val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(cn)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            startActivity(i)
            zoomTransition()
        } catch (_: ActivityNotFoundException) {
            Ui.toast(this, "This app is no longer installed")
            dataDirty = true; handler.postDelayed(reloadRunnable, 200L)
        } catch (_: Throwable) {
            Ui.toast(this, "Could not open this app")
        }
    }

    @Suppress("DEPRECATION")
    private fun zoomTransition() {
        try { overridePendingTransition(R.anim.app_zoom_in, R.anim.app_zoom_out) } catch (_: Throwable) {}
    }

    override fun openSpotlight() {
        if (lock.isLocked()) return
        spotlight.show()
    }

    override fun openQuickAccess() {
        if (lock.isLocked()) return
        try {
            startActivity(Intent(this, QuickAccessActivity::class.java))
            @Suppress("DEPRECATION")
            overridePendingTransition(R.anim.sheet_up, R.anim.sheet_down)
        } catch (_: Throwable) { Ui.toast(this, "Quick Access is unavailable") }
    }

    override fun requestUninstall(ref: AppRef) {
        val pkg = ref.id.substringBefore('/')
        try {
            pendingUninstall = ref
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")), REQ_UNINSTALL)
        } catch (_: Throwable) {
            pendingUninstall = null
            Ui.toast(this, "Android's package installer is unavailable")
        }
    }

    override fun showIconOptions(ref: AppRef, dock: Boolean) {
        val title = home.labelFor(ref)
        val items = ArrayList<Pair<String, () -> Unit>>()
        items.add("Rename" to {
            IosDialogs.prompt(this, "Rename “$title”", title, "Name", "OK") { newName ->
                home.renameRef(ref, newName.ifBlank { title })
            }
        })
        if (ref.type != "folder") {
            items.add("Change Icon…" to { showIconPicker(ref) })
            items.add("Move to Next Page" to { home.moveToNextPage(ref) })
        }
        if (ref.type == "app") {
            items.add("Uninstall" to { requestUninstall(ref) })
        } else if (ref.type == "folder") {
            items.add("Delete Folder" to {
                IosDialogs.alert(this, "Delete Folder?", "The apps inside “$title” will return to your Home screen.", listOf(
                    "Cancel" to null,
                    "Delete Folder" to {
                        ws.items.remove(ref)
                        ref.children?.forEach { ws.items.add(it) }
                        ws.save(this); home.bindData(ws, installed, badges)
                    }
                ))
            })
        }
        items.add("Remove from Home Screen" to {
            IosDialogs.alert(this, "Remove “$title”?", if (ref.type == "folder") "The apps inside will return to the Home screen." else "You can restore it later from Vellum Settings or Spotlight.", listOf(
                "Cancel" to null,
                "Remove" to {
                    if (dock) ws.dock.remove(ref) else ws.items.remove(ref)
                    if (ref.type == "folder") ref.children?.forEach { ws.items.add(it) }
                    val hidden = Workspace.loadHidden(this)
                    if (ref.type == "action") hidden.add(ref.id)
                    if (ref.type == "app") hidden.add(ref.id)
                    Workspace.saveHidden(this, hidden)
                    ws.save(this)
                    home.bindData(ws, installed, badges)
                }
            ))
        })
        items.add("Cancel" to {})
        IosDialogs.actionSheet(this, title, items)
    }

    private fun showIconPicker(ref: AppRef) {
        val keys = ArrayList<String>()
        keys.add("default")
        keys.addAll(IconEngine.BUILTIN_KEYS)
        val picker = IconPickerView(this, keys, home.iconOverrideOf(ref) ?: "default") { key ->
            home.setIconOverride(ref, if (key == "default") "" else key)
        }
        val d = resources.displayMetrics.density
        val dialog = Dialog(this, android.R.style.Theme_Translucent_NoTitleBar)
        dialog.setContentView(picker)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            val maxW = (resources.displayMetrics.widthPixels - 28 * d).toInt()
            setLayout(min(maxW, (340f * d).toInt()), WindowManager.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.CENTER)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            attributes = attributes.apply { dimAmount = 0.45f }
        }
        picker.onPicked = { key ->
            home.setIconOverride(ref, if (key == "default") "" else key)
            dialog.dismiss()
        }
        picker.onClose = { dialog.dismiss() }
        dialog.show()
    }

    companion object {
        const val ACTION_BADGES = "com.vellum.launcher.BADGES_CHANGED"
        const val EXTRA_LOCK = "vellum.lock_now"
        private const val REQ_UNINSTALL = 101
    }
}

/** 5x5 icon chooser covering the 24 original built-in icons plus a "Default" slot. */
class IconPickerView(
    context: Context,
    private val keys: List<String>,
    private val current: String,
    private val onPreview: (String) -> Unit
) : View(context) {
    var onPicked: ((String) -> Unit)? = null
    var onClose: (() -> Unit)? = null
    private val d = resources.displayMetrics.density
    private val tp = TextPainter()
    private val cols = 5
    private val rows = ((keys.size + cols - 1) / cols)
    private val headerH = 42f * d
    private val labelH = 15f * d
    private val pad = 8f * d
    private var pressedKey: String? = null
    private var downX = 0f; private var downY = 0f
    private var cellW = 0f; private var cellH = 0f; private var iconSize = 0f

    init { isClickable = true }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        cellW = (w - pad * 2) / cols
        // Fit within 64% of screen height on short/landscape displays.
        val availH = resources.displayMetrics.heightPixels * 0.72f - headerH
        val byH = availH / rows - labelH - 6f * d
        val byW = cellW - 8f * d
        iconSize = min(byW, byH).coerceIn(28f * d, 58f * d)
        cellH = iconSize + labelH + 10f * d
        setMeasuredDimension(w, (headerH + rows * cellH + pad * 2).toInt())
    }

    private fun cellRect(i: Int): RectF {
        val r = i / cols; val c = i % cols
        return RectF(pad + c * cellW, headerH + pad + r * cellH, pad + (c + 1) * cellW, headerH + pad + (r + 1) * cellH)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val radius = 13f * d
        // Panel.
        canvas.drawRoundRect(RectF(3f * d, 4f * d, w - 3f * d, h - 1f * d), radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x77000000; setShadowLayer(10f * d, 0f, 4f * d, 0x99000000.toInt()) })
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(0xFFCBD7E6.toInt(), 0xFF94ADCC.toInt(), 0xFF5B7AA3.toInt()), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(RectF(0f, 0f, w, h), radius, radius, p)
        canvas.save(); canvas.clipPath(Ui.roundedPath(0f, 0f, w, h, radius))
        val gl = Paint(Paint.ANTI_ALIAS_FLAG); gl.shader = LinearGradient(0f, 0f, 0f, h * .5f, 0x55FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h * .5f, gl)
        canvas.restore()
        canvas.drawRoundRect(RectF(0.5f * d, 0.5f * d, w - 0.5f * d, h - 0.5f * d), radius, radius,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f * d; color = 0x99000000.toInt() })
        // Header.
        tp.draw(canvas, "Choose Icon", w / 2f, 27f * d, 16.5f * d, Color.WHITE, true, Paint.Align.CENTER, 1.1f * d)
        // Close.
        val close = RectF(w - 58f * d, 9f * d, w - 9f * d, 33f * d)
        val cp = Paint(Paint.ANTI_ALIAS_FLAG); cp.shader = LinearGradient(0f, close.top, 0f, close.bottom, 0xFF9CB8DF.toInt(), 0xFF3F6CA5.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(close, 7f * d, 7f * d, cp)
        canvas.drawRoundRect(close, 7f * d, 7f * d, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f * d; color = 0xFF24456F.toInt() })
        tp.draw(canvas, "Done", close.centerX(), close.centerY() + 4.2f * d, 11.5f * d, Color.WHITE, true, Paint.Align.CENTER, 0.7f * d)
        // Cells.
        for (i in keys.indices) {
            val r = cellRect(i)
            val key = keys[i]
            val selected = key == current
            val pressed = pressedKey == key
            if (pressed || selected) {
                val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (pressed) 0x553A6FBF else 0x332A5CA8 }
                canvas.drawRoundRect(RectF(r.left + 2f * d, r.top + 1f * d, r.right - 2f * d, r.bottom - 2f * d), 8f * d, 8f * d, bg)
            }
            val left = r.left + (cellW - iconSize) / 2f
            val top = r.top + 4f * d
            val bmp = iconBitmap(key, iconSize)
            canvas.drawBitmap(bmp, null, RectF(left, top, left + iconSize, top + iconSize), Paint(Paint.FILTER_BITMAP_FLAG))
            val label = if (key == "default") "Default" else IconEngine.prettyName(key)
            val fs = 9.5f * d
            tp.draw(canvas, label, r.centerX(), top + iconSize + 11f * d, fs, if (selected) 0xFFFFFF99.toInt() else Color.WHITE, true, Paint.Align.CENTER, 0.7f * d, cellW - 4f * d)
        }
    }

    private val bmpCache = HashMap<String, Bitmap>()
    private fun iconBitmap(key: String, size: Float): Bitmap {
        val px = (((size + 15) / 16) * 16).toInt().coerceIn(48, 160)
        val k = "$key:$px"
        bmpCache[k]?.let { return it }
        val bmp = if (key == "default") {
            val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            val rr = RectF(0f, 0f, px.toFloat(), px.toFloat())
            c.drawRoundRect(rr, px * .22f, px * .22f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE8ECF1.toInt() })
            c.drawRoundRect(rr, px * .22f, px * .22f, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = px * .04f; color = 0xFF93A0B0.toInt() })
            val tp2 = TextPainter()
            tp2.draw(c, "A", px / 2f, px * .68f, px * .48f, 0xFF7C8794.toInt(), true, Paint.Align.CENTER)
            b
        } else IconEngine.getBuiltin(context, key, px)
        bmpCache[k] = bmp
        return bmp
    }

    private fun indexAt(x: Float, y: Float): Int {
        if (y < headerH) return -1
        val c = ((x - pad) / cellW).toInt(); val r = ((y - headerH - pad) / cellH).toInt()
        if (c !in 0 until cols || r !in 0 until rows) return -1
        val i = r * cols + c
        return if (i in keys.indices) i else -1
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x; downY = event.y
                if (event.y <= headerH && event.x >= width - 68f * d) { pressedKey = "__close__"; invalidate(); return true }
                val i = indexAt(event.x, event.y)
                pressedKey = if (i >= 0) keys[i] else null
                invalidate(); return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (pressedKey == "__close__") return true
                val i = indexAt(event.x, event.y)
                val k = if (i >= 0) keys[i] else null
                if (k != pressedKey) { pressedKey = k; invalidate() }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val pressed = pressedKey; pressedKey = null; invalidate()
                if (pressed == "__close__") { if (event.y <= headerH && event.x >= width - 68f * d) { performClick(); onClose?.invoke() } }
                else if (pressed != null) {
                    val i = indexAt(event.x, event.y)
                    if (i >= 0 && keys[i] == pressed) { performClick(); onPicked?.invoke(pressed) }
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> { pressedKey = null; invalidate() }
        }
        return true
    }
}
