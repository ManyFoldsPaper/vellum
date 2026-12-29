package com.vellum.launcher

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.WindowInsets
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.Toast
import com.vellum.design.IconEngine
import com.vellum.design.IosDialogs
import com.vellum.design.TextPainter
import com.vellum.design.Ui
import com.vellum.design.VellumPrefs
import com.vellum.design.VTheme
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Entire SpringBoard-style home screen in one custom-rendered view: pages, dock, folders,
 * jiggle mode, drag and drop, page bounce, Spotlight swipe, and full reflow for phone / tablet
 * and portrait / landscape.
 */
class HomeView(context: Context) : View(context) {
    interface Bridge {
        fun launchRef(ref: AppRef)
        fun openSpotlight()
        fun openQuickAccess()
        fun requestUninstall(ref: AppRef)
        fun showIconOptions(ref: AppRef, dock: Boolean)
    }

    var bridge: Bridge? = null
    val prefs = VellumPrefs.get(context)
    private val tp = TextPainter()
    private val d = resources.displayMetrics.density
    private val handler = Handler(Looper.getMainLooper())

    // Data
    var ws = Workspace()
        private set
    private var appMap: HashMap<String, InstalledApp> = HashMap()
    private var badgeCounts: Map<String, Int> = emptyMap()
    private var iconOverrides: HashMap<String, String> = HashMap()
    private var labelOverrides: HashMap<String, String> = HashMap()
    var gloss: Boolean = true
        private set
    private var labelsEnabled = true
    private var homeScalePref = 1f
    private var reduceMotion = false
    private val iconCache = HashMap<String, Bitmap>()
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

    // Geometry (pixels unless noted)
    var W = 0; var H = 0; private set
    private var topInset = 0; private var bottomInset = 0; private var leftInset = 0; private var rightInset = 0
    private var tablet = false; private var landscape = false
    var scale = 1f; private set
    private var s = 1f
    private var cols = 4; private var rows = 5; private var dockSlots = 4; private var cap = 20
    private var statusH = 0f; private var cellW = 0f; private var cellH = 0f
    private var iconSize = 0f; private var labelGap = 0f; private var labelSize = 0f; private var labelLine = 0f; private var contentH = 0f
    private var dockH = 0f; private var dockIconSize = 0f; private var dockCellW = 0f; private var dockTopPad = 0f
    private var dockShelfTop = 0f; private var dockReflBottom = 0f
    private var gridTop = 0f; private var gridBottom = 0f; private var dotsH = 0f; private var dotsY = 0f
    private var dockGrad: Paint? = null; private var dockGloss: Paint? = null
    // Folder geometry
    private var fIcon = 0f; private var fGapX = 0f; private var fGapY = 0f; private var fPad = 0f
    private var fContentH = 0f; private var fw = 0f; private var fh = 0f; private var fLeft = 0f; private var fTop = 0f
    private var fLabelSize = 0f; private var fLabelGap = 0f; private var fLabelLine = 0f

    // Pages
    private var pageCount = 1
    private var scrollX = 0f
    private var scrollAnim: ValueAnimator? = null
    private val decel = DecelerateInterpolator(VTheme.EASE_DECEL)

    // Interaction state
    private var jiggle = false
    private var folderOpen: AppRef? = null
    private var folderJiggle = false
    private var folderAnim = 0f
    private var folderAnimator: ValueAnimator? = null
    private var mode = MODE_NONE
    private var downX = 0f; private var downY = 0f; private var lastTapStatus = 0L
    private var downHit: Hit? = null
    private var delIndex = -1; private var delDock = false
    private var folderDownIndex = -1
    private var pageStartScroll = 0f
    private var tracker: VelocityTracker? = null
    private var jiggleHintShown = false
    private var optionsShown = false
    private var pressedRef: AppRef? = null
    // SpringBoard zoom-into-icon launch animation (0 = idle, 1 = fully zoomed).
    private var zoomAnim = 0f
    private var zoomAnimator: ValueAnimator? = null
    private var zoomCx = 0f; private var zoomCy = 0f
    private var zoomPending: AppRef? = null
    // Return-from-app animation (1 = just resumed, 0 = settled).
    private var returnAnim = 0f
    private var returnAnimator: ValueAnimator? = null
    private val shadowCache = HashMap<Int, Bitmap>()

    // Drag state
    private var dragRef: AppRef? = null
    private var dragDock = false
    private var dragIndex = -1
    private var grabDx = 0f; private var grabDy = 0f
    private var ghostX = 0f; private var ghostY = 0f
    private var hoverDock = false; private var hoverIndex = -1; private var hoverRef: AppRef? = null
    private var hoverStart = 0L

    private data class Hit(val dock: Boolean, val index: Int, val ref: AppRef, val isDock: Boolean = dock)
    private data class Drop(val dock: Boolean, val index: Int, val occupied: Boolean, val ref: AppRef?)

    init {
        isClickable = true
        isFocusable = true
        reloadPrefsInternal(clearIfChanged = false)
    }

    // ---------------------------------------------------------------------------------------------
    // Data & prefs
    // ---------------------------------------------------------------------------------------------

    fun bindData(workspace: Workspace, installed: List<InstalledApp>, badges: Map<String, Int>) {
        ws = workspace
        appMap = HashMap<String, InstalledApp>().also { m -> installed.forEach { m[it.flatten] = it } }
        badgeCounts = badges
        reloadPrefsInternal(clearIfChanged = true)
        recomputeGeometry()
        invalidate()
    }

    fun refreshDynamic(installed: List<InstalledApp>, badges: Map<String, Int>) {
        appMap = HashMap<String, InstalledApp>().also { m -> installed.forEach { m[it.flatten] = it } }
        badgeCounts = badges
        reloadPrefsInternal(clearIfChanged = true)
        invalidate()
    }

    fun reloadPrefsInternal(clearIfChanged: Boolean) {
        val g = prefs.getBoolean(VellumPrefs.GLOSS, true)
        val l = prefs.getBoolean(VellumPrefs.LABELS, true)
        val hs = prefs.getFloat(VellumPrefs.HOME_SCALE, 1f).coerceIn(0.85f, 1.15f)
        val rm = prefs.getBoolean(VellumPrefs.PAGE_ANIM, true)
        val io = parseMap(prefs.getString(VellumPrefs.ICON_OVERRIDES, "{}"))
        val lo = parseMap(prefs.getString(VellumPrefs.LABEL_OVERRIDES, "{}"))
        val changed = g != gloss || l != labelsEnabled || hs != homeScalePref || io != iconOverrides || lo != labelOverrides || rm == reduceMotion
        gloss = g; labelsEnabled = l; homeScalePref = hs; iconOverrides = io; labelOverrides = lo
        // PAGE_ANIM is "spring" (true = animate). reduceMotion is stored inverted simply for clarity.
        val animate = prefs.getBoolean(VellumPrefs.PAGE_ANIM, true)
        reduceMotion = !animate
        if (clearIfChanged && changed) {
            iconCache.clear()
            recomputeGeometry()
        }
    }

    private fun parseMap(raw: String?): HashMap<String, String> {
        val out = HashMap<String, String>()
        if (raw.isNullOrEmpty()) return out
        try {
            val o = JSONObject(raw); val it = o.keys()
            while (it.hasNext()) { val k = it.next(); out[k] = o.optString(k, "") }
        } catch (_: Throwable) {}
        return out
    }

    private fun saveOverrides() {
        prefs.edit()
            .putString(VellumPrefs.ICON_OVERRIDES, JSONObject(iconOverrides as Map<*, *>).toString())
            .putString(VellumPrefs.LABEL_OVERRIDES, JSONObject(labelOverrides as Map<*, *>).toString())
            .apply()
    }

    fun iconOverrideOf(ref: AppRef): String? = iconOverrides[ref.id]
    fun labelFor(ref: AppRef): String {
        if (ref.type == "folder") return ref.label ?: "Folder"
        labelOverrides[ref.id]?.let { if (it.isNotEmpty()) return it }
        ref.label?.let { return it }
        if (ref.type == "action") return VirtualApps.find(ref.id)?.label ?: ref.id
        val app = appMap[ref.id]
        return app?.label ?: ref.id.substringBefore('/').substringAfterLast('.')
    }

    fun renameRef(ref: AppRef, newName: String) {
        val name = newName.trim()
        if (ref.type == "folder") {
            ref.label = name.ifEmpty { "Folder" }
        } else {
            if (name.isEmpty()) labelOverrides.remove(ref.id) else labelOverrides[ref.id] = name
            saveOverrides()
        }
        ws.save(context); invalidate()
    }

    fun setIconOverride(ref: AppRef, key: String) {
        if (ref.type == "folder") return
        if (key.isEmpty()) iconOverrides.remove(ref.id) else iconOverrides[ref.id] = key
        saveOverrides(); iconCache.clear(); invalidate()
    }

    fun moveToNextPage(ref: AppRef) {
        val idx = ws.items.indexOfFirst { it === ref }
        if (idx >= 0) {
            val page = idx / cap
            if (page + 1 >= ws.pageCountFor(cap)) { Ui.toast(context, "Already on the last page"); return }
            ws.items.removeAt(idx)
            val insertAt = min(ws.items.size, (page + 1) * cap)
            ws.items.add(insertAt, ref)
            ws.save(context)
            recomputeGeometry()
            goToPage(page + 1, instant = false)
            return
        }
        val di = ws.dock.indexOfFirst { it === ref }
        if (di >= 0) {
            ws.dock.removeAt(di)
            ws.items.add(ref)
            ws.save(context); recomputeGeometry(); invalidate()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Geometry
    // ---------------------------------------------------------------------------------------------

    @Suppress("DEPRECATION")
    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        val t = insets.systemWindowInsetTop; val b = insets.systemWindowInsetBottom
        val l = insets.systemWindowInsetLeft; val r = insets.systemWindowInsetRight
        if (t != topInset || b != bottomInset || l != leftInset || r != rightInset) {
            topInset = t; bottomInset = b; leftInset = l; rightInset = r
            recomputeGeometry()
        }
        return insets
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        W = w; H = h
        recomputeGeometry()
    }

    private fun recomputeGeometry() {
        if (W == 0 || H == 0) return
        val wDp = W / d; val hDp = H / d
        tablet = VTheme.isTablet(context, wDp, hDp)
        landscape = W > H && !tablet
        scale = VTheme.pageScale(wDp, hDp, tablet)
        s = scale * d
        val landTab = tablet && W > H
        cols = when { tablet -> if (landTab) 5 else 4; landscape -> 5; else -> 4 }
        dockSlots = if (tablet) 6 else 4
        cellW = W.toFloat() / cols
        statusH = max(topInset.toFloat(), VTheme.STATUS_BAR_PT * s)
        labelGap = 2.5f * s
        labelSize = (if (tablet) 13.5f else 11.5f) * (if (tablet) max(scale, 1f) else scale) * d
        labelLine = (labelSize / d) * 1.35f
        dockTopPad = (if (tablet) 10f else 7f) * s
        dockIconSize = iconForDock(wDp, hDp)
        // Icon size depends on layout mode.
        iconSize = when {
            tablet -> 72f * scale * d * homeScalePref
            landscape -> 36f * scale * d * homeScalePref
            else -> cellW * 0.725f * homeScalePref
        }
        iconSize = iconSize.coerceAtLeast(30f * d)
        if (!tablet && !landscape) iconSize = min(iconSize, cellW - 8f * s)
        contentH = iconSize + labelGap + labelLine
        dockH = dockTopPad + dockIconSize + labelGap + labelLine + 6f * s + bottomInset
        // The glass shelf only rises to about the middle of the dock icons, like iOS 4: the top
        // halves of the icons stand proud of the shelf and overlap its rounded upper edge.
        dockShelfTop = H - dockH + dockTopPad + dockIconSize * 0.52f
        dockReflBottom = H - dockH + dockTopPad + dockIconSize
        dockCellW = W.toFloat() / dockSlots
        dotsH = 15f * s
        dotsY = H - dockH - dotsH * 0.55f - 3f * s
        gridTop = statusH + (if (tablet) 16f else 9f) * s
        gridBottom = H - dockH - dotsH - 5f * s
        if (tablet) {
            rows = if (landTab) 4 else 5
        } else if (landscape) {
            rows = 3
        } else {
            val desired = iconSize + labelGap + labelLine + 13f * s
            rows = floor((gridBottom - gridTop) / desired).toInt().coerceIn(3, 6)
        }
        cellH = ((gridBottom - gridTop) / rows).coerceAtLeast(1f)
        cap = cols * rows
        val oldPage = if (W > 0) (scrollX / W).roundToInt() else 0
        val oldCount = pageCount
        pageCount = ws.items.size / cap + 1
        val page = if (oldCount > 1 && oldPage > 0) oldPage.coerceIn(0, pageCount - 1) else 0
        if (scrollAnim == null) scrollX = page * W.toFloat()
        computeFolderGeometry()
        dockGrad = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            // Frosted glass shelf: light at the top edge where light catches it, deep smoke at the base.
            shader = LinearGradient(0f, dockShelfTop, 0f, H.toFloat(),
                intArrayOf(0xE6C6CED8.toInt(), 0xC79BA6B3.toInt(), 0xB6798593.toInt(), 0xC25E6875.toInt(), 0xE03C444F.toInt()),
                floatArrayOf(0f, .16f, .48f, .84f, 1f), Shader.TileMode.CLAMP)
        }
        invalidate()
    }

    private fun iconForDock(wDp: Float, hDp: Float): Float = when {
        tablet -> 68f * scale * d * homeScalePref
        landscape -> 36f * scale * d * homeScalePref
        else -> (W.toFloat() / dockSlots) * 0.725f * homeScalePref
    }

    private fun computeFolderGeometry() {
        fLabelGap = 2f * s
        fLabelSize = 10.5f * s
        fLabelLine = (fLabelSize / d) * 1.32f
        fGapY = 4f * s
        val maxH = H - statusH - bottomInset - 58f * s - 16f * d
        val byHeight = (maxH - 3f * (fLabelGap + fLabelLine) - 2f * fGapY) / 3.4f
        fIcon = min(iconSize * 0.80f, byHeight).coerceAtLeast(34f * d)
        fPad = fIcon * 0.18f
        fGapX = fIcon * 0.16f
        fContentH = fIcon + fLabelGap + fLabelLine
        fw = 3f * fIcon + 2f * fGapX + 2f * fPad
        fh = 3f * fContentH + 2f * fGapY + 2f * fPad
        fLeft = (W - fw) / 2f
        val minTop = statusH + 40f * s
        val maxTop = max(minTop, H - bottomInset - 14f * d - fh)
        fTop = (H * 0.45f - fh / 2f).coerceIn(minTop, maxTop)
    }

    private fun pageOf(index: Int) = index / cap
    private fun pageIndex(): Int = if (W == 0) 0 else (scrollX / W).roundToInt().coerceIn(0, pageCount - 1)

    // ---------------------------------------------------------------------------------------------
    // Drawing
    // ---------------------------------------------------------------------------------------------

    private fun cp(row: Int, col: Int): FloatArray {
        return floatArrayOf(col * cellW, gridTop + row * cellH)
    }

    private fun gridIconLeft(col: Int) = col * cellW + (cellW - iconSize) / 2f
    private fun gridIconTop(row: Int): Float {
        val cellTop = gridTop + row * cellH
        val spare = (cellH - contentH).coerceAtLeast(0f)
        return cellTop + spare * 0.38f
    }
    private fun dockIconLeft(slot: Int) = slot * dockCellW + (dockCellW - dockIconSize) / 2f
    private fun dockIconTop() = H - dockH + dockTopPad

    override fun onDraw(canvas: Canvas) {
        if (W == 0 || H == 0) return
        val w = W.toFloat(); val h = H.toFloat()
        val zoom = zoomAnim.coerceIn(0f, 1f)
        val back = returnAnim.coerceIn(0f, 1f)
        val spring = zoom > 0.001f || back > 0.001f
        var springLayer = false
        if (spring) {
            // Launch: the whole SpringBoard dives into the tapped icon while fading out.
            // Return: the Home screen eases back out from slightly enlarged and dimmed, as if the
            // app window had shrunk back into its icon.
            val a = zoom * zoom * (3f - 2f * zoom)
            val sc = when {
                zoom > 0.001f -> 1f + 1.65f * a
                else -> 1f + 0.22f * back
            }
            val tx = (w / 2f - zoomCx) * a
            val ty = (h / 2f - zoomCy) * a
            canvas.save()
            val layerAlpha = when {
                zoom > 0.001f -> (255f * (1f - 0.90f * zoom)).roundToInt().coerceIn(0, 255)
                else -> (255f * (1f - 0.55f * back)).roundToInt().coerceIn(0, 255)
            }
            springLayer = layerAlpha < 255
            if (springLayer) canvas.saveLayerAlpha(null, layerAlpha)
            canvas.translate(tx, ty)
            if (zoom > 0.001f) canvas.scale(sc, sc, zoomCx, zoomCy) else canvas.scale(sc, sc, w / 2f, h / 2f)
        }
        val first = max(0, floor(scrollX / W).toInt())
        val last = min(pageCount - 1, ceil((scrollX + W) / W).toInt())
        for (p in first..last) {
            val ox = p * W - scrollX
            canvas.save(); canvas.translate(ox, 0f)
            drawPage(canvas, p)
            canvas.restore()
        }
        if (pageCount > 1) drawPageDots(canvas)
        drawDock(canvas)
        if (spring) { canvas.restore(); if (springLayer) canvas.restore() }
        if (zoom > 0.001f || back > 0.001f) invalidate()
        if (folderOpen == null) {
            dragRef?.let { if (mode == MODE_DRAG) drawFloating(canvas, it, ghostX, ghostY, dockIconOrGridSize()) }
        } else {
            drawFolderOverlay(canvas)
            dragRef?.let { if (mode == MODE_FOLDER_DRAG) drawFloating(canvas, it, ghostX, ghostY, fIcon) }
        }
        if (jiggle || (folderOpen != null && folderJiggle)) postInvalidateOnAnimation()
    }

    private fun dockIconOrGridSize(): Float = iconSize

    private fun drawPage(c: Canvas, page: Int) {
        val start = page * cap
        if (start >= ws.items.size) return
        val end = min(ws.items.size, start + cap)
        val time = System.currentTimeMillis()
        for (i in start until end) {
            val ref = ws.items[i]
            if (mode == MODE_DRAG && dragRef === ref) continue
            val pos = i - start
            val row = pos / cols; val col = pos % cols
            val left = gridIconLeft(col); val top = gridIconTop(row)
            if (jiggle) drawJiggling(c, ref, left, top, iconSize, labelSize, labelGap, labelLine, cellW, time, i, badge = badgeFor(ref), deletable = true)
            else drawItem(c, ref, left, top, iconSize, labelSize, labelGap, labelLine, cellW, badge = badgeFor(ref))
        }
    }

    private fun badgeFor(ref: AppRef): Int {
        if (ref.type != "app") return 0
        val pkg = ref.id.substringBefore('/')
        return badgeCounts[pkg] ?: 0
    }

    private fun drawItem(c: Canvas, ref: AppRef, left: Float, top: Float, size: Float, lSize: Float, lGap: Float, lLine: Float, maxW: Float, badge: Int) {
        val pressed = ref === pressedRef && (mode == MODE_ICON_DOWN || mode == MODE_JIGGLE_DOWN)
        if (ref.type == "folder") drawFolderIcon(c, ref, left, top, size) else drawIconBitmap(c, ref, left, top, size, 255)
        if (pressed) dimIcon(c, left, top, size)
        if (labelsEnabled) {
            val label = labelFor(ref)
            tp.draw(c, label, left + size / 2f, top + size + lGap + lSize * 0.82f, lSize, if (pressed) 0xCCFFFFFF.toInt() else 0xFFFFFFFF.toInt(), true, Paint.Align.CENTER,
                1.1f * (lSize / (11.5f * s)).coerceAtLeast(.6f) * 1.0f, maxW - 8f * s)
        }
        if (badge > 0) drawBadge(c, left + size - 2f * s, top + 2f * s, size, badge)
    }

    /** iOS 4 darkens the icon while a finger rests on it. */
    private fun dimIcon(c: Canvas, left: Float, top: Float, size: Float) {
        val r = size * 0.185f
        c.drawRoundRect(RectF(left, top, left + size, top + size), r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x42000000 })
    }

    /** Pre-rendered soft drop shadow for an icon of the given pixel size. */
    private fun iconShadow(size: Float, alpha: Int): Bitmap {
        val px = ((size + 15f) / 16f * 16f).coerceIn(32f, 320f).toInt()
        val key = (px shl 8) or alpha
        shadowCache[key]?.let { return it }
        val pad = (px * 0.14f).toInt().coerceAtLeast(3)
        val target = px + pad * 2
        val bmp = Bitmap.createBitmap(target, target, Bitmap.Config.ARGB_8888)
        val cc = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color_argb(alpha, 0, 0, 0)
        p.maskFilter = BlurMaskFilter(max(1.6f, px * 0.048f), BlurMaskFilter.Blur.NORMAL)
        val rr = RectF(pad.toFloat(), pad.toFloat(), pad + px.toFloat(), pad + px.toFloat())
        val rad = px * 0.185f
        cc.drawRoundRect(rr, rad, rad, p)
        if (shadowCache.size > 24) shadowCache.clear()
        shadowCache[key] = bmp
        return bmp
    }

    private fun Color_argb(a: Int, r: Int, g: Int, b: Int): Int = (a shl 24) or (r shl 16) or (g shl 8) or b

    private fun drawIconBitmap(c: Canvas, ref: AppRef, left: Float, top: Float, size: Float, alpha: Int, shadow: Boolean = true) {
        val px = ((size + 31f) / 32f * 32f).coerceIn(64f, 256f).toInt()
        val bmp = iconFor(ref, px)
        val rect = RectF(left, top, left + size, top + size)
        if (shadow && alpha >= 200) {
            // Restrained iOS 4 shadow: sits just below the icon, soft edges, never heavy.
            val sh = iconShadow(size, 128)
            val pad = (sh.width.toFloat() - size) / 2f
            val p = Paint(Paint.FILTER_BITMAP_FLAG)
            p.alpha = if (alpha < 255) (alpha * 0.85f).toInt() else 255
            c.drawBitmap(sh, null, RectF(left - pad, top - pad + size * 0.048f, left + size + pad, top + size + pad + size * 0.048f), p)
        }
        if (alpha < 255) {
            val p = Paint(bitmapPaint); p.alpha = alpha
            c.drawBitmap(bmp, null, rect, p)
        } else c.drawBitmap(bmp, null, rect, bitmapPaint)
    }

    private fun drawJiggling(
        c: Canvas, ref: AppRef, left: Float, top: Float, size: Float, lSize: Float, lGap: Float, lLine: Float,
        maxW: Float, time: Long, seed: Int, badge: Int, deletable: Boolean, alpha: Int = 255
    ) {
        val angle = sin((time % 260L) / 260.0 * Math.PI * 2.0 + seed * 1.7) * 1.8
        val cx = left + size / 2f; val cy = top + size / 2f
        c.save(); c.rotate(angle.toFloat(), cx, cy)
        if (ref.type == "folder") drawFolderIcon(c, ref, left, top, size) else drawIconBitmap(c, ref, left, top, size, alpha)
        if (labelsEnabled) {
            tp.draw(c, labelFor(ref), cx, top + size + lGap + lSize * 0.82f, lSize, if (alpha == 255) 0xFFFFFFFF.toInt() else 0xCCFFFFFF.toInt(), true, Paint.Align.CENTER,
                    1f * s, maxW - 8f * s)
        }
        if (badge > 0) drawBadge(c, left + size - 2f * s, top + 2f * s, size, badge)
        c.restore()
        if (deletable) drawDeleteBadge(c, left + 1.5f * s, top + 1.5f * s)
    }

    private fun drawFolderIcon(c: Canvas, folder: AppRef, left: Float, top: Float, size: Float) {
        val rect = RectF(left, top, left + size, top + size)
        val r = size * 0.185f
        val bg = Paint(Paint.ANTI_ALIAS_FLAG)
        bg.shader = LinearGradient(0f, top, 0f, top + size, intArrayOf(0xB84B525E.toInt(), 0x9E1A1E25.toInt()), null, Shader.TileMode.CLAMP)
        c.drawRoundRect(rect, r, r, bg)
        // Linen-like faint lines.
        c.save(); c.clipPath(Ui.roundedPath(left, top, left + size, top + size, r))
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x10FFFFFF; strokeWidth = 1f }
        var yy = top + 3f * s
        while (yy < top + size) { c.drawLine(left, yy, left + size, yy, line); yy += 4f * s }
        c.drawRoundRect(rect, r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1.2f * s; color = 0x66FFFFFF
        })
        c.restore()
        val children = folder.children ?: return
        val colsN = 3
        val content = size * 0.76f
        val pad = (size - content) / 2f
        val gap = content * 0.045f
        val mini = (content - 2 * gap) / 3f
        for (i in 0 until min(9, children.size)) {
            val rI = i / colsN; val cI = i % colsN
            val x = left + pad + cI * (mini + gap); val y = top + pad + rI * (mini + gap)
            drawIconBitmap(c, children[i], x, y, mini, 255, shadow = false)
        }
    }

    private fun drawBadge(c: Canvas, cx: Float, cy: Float, iconSize: Float, count: Int) {
        val r = max(9f * s, iconSize * 0.145f)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.setShadowLayer(2f * s, 0f, 1f * s, 0x66000000)
        p.color = 0xFFE62B24.toInt()
        c.drawCircle(cx, cy, r, p)
        p.clearShadowLayer()
        p.shader = LinearGradient(0f, cy - r, 0f, cy + r, intArrayOf(0xFFFF7A70.toInt(), 0xFFE62B24.toInt(), 0xFFB0120D.toInt()), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, p)
        c.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f * s; color = 0xAAFFFFFF.toInt() })
        val text = if (count > 99) "99+" else count.toString()
        val fs = if (text.length > 2) r * 0.90f else r * 1.18f
        tp.draw(c, text, cx, cy + fs * 0.36f, fs, 0xFFFFFFFF.toInt(), true, Paint.Align.CENTER, 0.6f * s)
    }

    private fun drawDeleteBadge(c: Canvas, cx: Float, cy: Float) {
        val r = 10.5f * s
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.setShadowLayer(2f * s, 0f, 1f * s, 0x77000000)
        p.color = 0xFF30343A.toInt()
        c.drawCircle(cx, cy, r, p)
        p.clearShadowLayer()
        p.shader = LinearGradient(0f, cy - r, 0f, cy + r, intArrayOf(0xFF7E858F.toInt(), 0xFF30353C.toInt(), 0xFF121418.toInt()), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, p)
        c.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f * s; color = 0xCCFFFFFF.toInt() })
        val xp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color_WHITE; strokeWidth = 2.2f * s; strokeCap = Paint.Cap.ROUND }
        val k = r * 0.36f
        c.drawLine(cx - k, cy - k, cx + k, cy + k, xp)
        c.drawLine(cx + k, cy - k, cx - k, cy + k, xp)
    }

    private val Color_WHITE = 0xFFFFFFFF.toInt()

    private fun drawPageDots(c: Canvas) {
        val active = pageIndex()
        val spacing = if (pageCount <= 11) 9f * s else min(9f * s, (W - 28f * s) / (pageCount - 1))
        val total = spacing * (pageCount - 1)
        val start = W / 2f - total / 2f
        val r = 3.1f * s
        for (i in 0 until pageCount) {
            val cx = start + i * spacing
            c.drawCircle(cx, dotsY, r + 0.6f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55000000 })
            c.drawCircle(cx, dotsY, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (i == active) 0xFFFFFFFF.toInt() else 0x77000000 })
        }
    }

    private fun drawDock(c: Canvas) {
        val top = dockShelfTop
        val rad = 10f * s
        // Frosted glass shelf with softly rounded upper corners, starting part-way up the icons.
        val path = Path().apply {
            moveTo(0f, H.toFloat()); lineTo(0f, top + rad); quadTo(0f, top, rad, top)
            lineTo(W - rad, top); quadTo(W.toFloat(), top, W.toFloat(), top + rad); lineTo(W.toFloat(), H.toFloat()); close()
        }
        dockGrad?.let { c.drawPath(path, it) }
        c.save(); c.clipPath(path)

        // Soft vertical glass streaks for a frosted, reflective material.
        val streak = Paint(Paint.ANTI_ALIAS_FLAG)
        streak.shader = LinearGradient(0f, top, 0f, H.toFloat(), 0x14FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawRect(0f, top, W.toFloat(), top + (H - top) * 0.42f, streak)

        // Mirrored reflections of the dock icons fade out toward the bottom of the shelf.
        if (ws.dock.isNotEmpty()) {
            val axis = dockReflBottom + 2f * s
            for (i in 0 until min(ws.dock.size, dockSlots)) {
                val ref = ws.dock[i]
                if (mode == MODE_DRAG && dragRef === ref) continue
                val left = dockIconLeft(i)
                c.save()
                c.translate(0f, axis)
                c.scale(1f, -0.62f)
                val reflPaint = Paint(bitmapPaint)
                reflPaint.alpha = 92
                if (ref.type == "folder") drawFolderIcon(c, ref, left, axis - dockIconSize, dockIconSize)
                else {
                    val bmp = iconFor(ref, ((dockIconSize + 31f) / 32f * 32f).coerceIn(64f, 256f).toInt())
                    c.drawBitmap(bmp, null, RectF(left, axis - dockIconSize, left + dockIconSize, axis), reflPaint)
                }
                c.restore()
            }
            // Wash the reflections out with the shelf colour as they approach the bottom edge.
            val fade = Paint(Paint.ANTI_ALIAS_FLAG)
            fade.shader = LinearGradient(0f, axis - dockIconSize * 0.55f, 0f, H.toFloat(),
                intArrayOf(0x00404752, 0x8C38404B.toInt(), 0xE62E353F.toInt()), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
            c.save(); c.clipRect(0f, axis, W.toFloat(), H.toFloat())
            c.drawRect(0f, axis, W.toFloat(), H.toFloat(), fade)
            c.restore()
        }

        // Crisp bright lip along the top edge with a hairline dark seam underneath.
        c.drawRect(0f, top, W.toFloat(), top + 1.6f * s, Paint().apply { color = 0xD9FFFFFF.toInt() })
        c.drawRect(0f, top + 1.6f * s, W.toFloat(), top + 3.2f * s, Paint().apply { color = 0x40000000 })
        c.restore()

        // Dock icons, shadows and labels on top of the shelf.
        val time = System.currentTimeMillis()
        val dockY = dockIconTop()
        for (i in 0 until min(ws.dock.size, dockSlots)) {
            val ref = ws.dock[i]
            if (mode == MODE_DRAG && dragRef === ref) continue
            val left = dockIconLeft(i)
            if (jiggle) drawJiggling(c, ref, left, dockY, dockIconSize, labelSize, labelGap, labelLine, dockCellW, time, 100 + i, badgeFor(ref), deletable = false)
            else drawItem(c, ref, left, dockY, dockIconSize, labelSize, labelGap, labelLine, dockCellW, badgeFor(ref))
        }
    }

    private fun drawFloating(c: Canvas, ref: AppRef, cx: Float, cy: Float, size: Float) {
        val left = cx - size / 2f; val top = cy - size / 2f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000; setShadowLayer(10f * s, 0f, 6f * s, 0x88000000.toInt()) }
        c.drawRoundRect(RectF(left + 2f * s, top + 4f * s, left + size + 2f * s, top + size + 4f * s), size * 0.2f, size * 0.2f, p)
        if (ref.type == "folder") drawFolderIcon(c, ref, left, top, size) else drawIconBitmap(c, ref, left, top, size, 235)
    }

    private fun texC(c: Canvas, text: String, x: Float, y: Float, fs: Float, color: Int, bold: Boolean, align: Paint.Align, shadow: Float, maxW: Float) =
        tp.draw(c, text, x, y, fs, color, bold, align, shadow, maxW)

    private fun drawFolderOverlay(c: Canvas) {
        val folder = folderOpen ?: return
        val rawAnim = folderAnim
        val anim = rawAnim.coerceIn(0f, 1f)
        // Dim the SpringBoard behind the folder panel.
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), Paint().apply { color = ((0.52f * anim * 255).toInt() shl 24) })
        val scaled = rawAnim < 0.995f
        val fadeA = (255 * (0.25f + 0.75f * anim)).toInt().coerceIn(0, 255)
        if (scaled && fadeA < 255) c.saveLayerAlpha(null, fadeA) else c.save()
        val cx = W / 2f; val cy = fTop + fh / 2f
        val sc = 0.55f + 0.45f * rawAnim
        c.translate(cx, cy); c.scale(sc, sc); c.translate(-cx, -cy)
        // Folder title above the panel.
        val title = folder.label ?: "Folder"
        texC(c, title, cx, fTop - 13f * s, 18f * scale * d, 0xFFFFFFFF.toInt(), true, Paint.Align.CENTER, 1.2f * s, W - 40f * d)
        // Panel shadow + glass background.
        val radius = 20f * s
        val sh = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55000000; setShadowLayer(18f * s, 0f, 8f * s, 0x99000000.toInt()) }
        c.drawRoundRect(RectF(fLeft + 2f * s, fTop + 5f * s, fLeft + fw + 2f * s, fTop + fh + 5f * s), radius, radius, sh)
        val panel = Paint(Paint.ANTI_ALIAS_FLAG)
        panel.shader = LinearGradient(0f, fTop, 0f, fTop + fh,
            intArrayOf(0xE09AA4B2.toInt(), 0xD8626D7C.toInt(), 0xD83C4553.toInt(), 0xE01F252E.toInt()),
            floatArrayOf(0f, .28f, .58f, 1f), Shader.TileMode.CLAMP)
        c.drawRoundRect(RectF(fLeft, fTop, fLeft + fw, fTop + fh), radius, radius, panel)
        c.save(); c.clipPath(Ui.roundedPath(fLeft, fTop, fLeft + fw, fTop + fh, radius))
        // Fine linen weave.
        val ln = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1f }
        var y = fTop + 3f * s
        var row = 0
        while (y < fTop + fh) {
            ln.color = if (row % 2 == 0) 0x12FFFFFF else 0x0C000000
            c.drawLine(fLeft, y, fLeft + fw, y, ln); y += 3.5f * s; row++
        }
        var x = fLeft + 2f * s
        while (x < fLeft + fw) { ln.color = 0x08FFFFFF; c.drawLine(x, fTop, x, fTop + fh, ln); x += 3.5f * s }
        // Top gloss.
        val gl = Paint(Paint.ANTI_ALIAS_FLAG)
        gl.shader = LinearGradient(0f, fTop, 0f, fTop + fh * .5f, 0x44FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawRect(fLeft, fTop, fLeft + fw, fTop + fh * .5f, gl)
        c.restore()
        c.drawRoundRect(RectF(fLeft, fTop, fLeft + fw, fTop + fh), radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1.2f * s; color = 0x66FFFFFF
        })
        // Children in a 3x3 grid.
        val children = folder.children ?: emptyList()
        val time = System.currentTimeMillis()
        for (i in 0 until min(9, children.size)) {
            val ref = children[i]
            if (mode == MODE_FOLDER_DRAG && folderDragRef === ref) continue
            val rI = i / 3; val cI = i % 3
            val left = fLeft + fPad + cI * (fIcon + fGapX)
            val top = fTop + fPad + rI * (fContentH + fGapY)
            if (folderJiggle) {
                // inline jiggle for folder children
                val angle = sin((time % 260L) / 260.0 * Math.PI * 2.0 + i * 1.4) * 1.6
                c.save(); c.rotate(angle.toFloat(), left + fIcon / 2f, top + fIcon / 2f)
                drawIconBitmap(c, ref, left, top, fIcon, 255)
                if (labelsEnabled) texC(c, labelFor(ref), left + fIcon / 2f, top + fIcon + fLabelGap + fLabelSize * 0.82f, fLabelSize, 0xFFFFFFFF.toInt(), true, Paint.Align.CENTER, 1f * s, fIcon + fGapX - 4f * s)
                val b = badgeFor(ref); if (b > 0) drawBadge(c, left + fIcon - 1f * s, top + 1f * s, fIcon, b)
                c.restore()
                drawDeleteBadge(c, left + 1f * s, top + 1f * s)
            } else {
                drawIconBitmap(c, ref, left, top, fIcon, 255)
                if (labelsEnabled) texC(c, labelFor(ref), left + fIcon / 2f, top + fIcon + fLabelGap + fLabelSize * 0.82f, fLabelSize, 0xFFFFFFFF.toInt(), true, Paint.Align.CENTER, 1f * s, fIcon + fGapX - 4f * s)
                val b = badgeFor(ref); if (b > 0) drawBadge(c, left + fIcon - 1f * s, top + 1f * s, fIcon, b)
            }
        }
        c.restore()
    }

    // ---------------------------------------------------------------------------------------------
    // Icons
    // ---------------------------------------------------------------------------------------------

    private fun iconFor(ref: AppRef, px: Int): Bitmap {
        val target = (((px + 31) / 32) * 32).coerceIn(64, 256)
        val key = when (ref.type) {
            "action" -> "a:${ref.id}:${iconOverrides[ref.id] ?: ""}:$target"
            "app" -> {
                val app = appMap[ref.id]
                val auto = app?.builtinKey ?: ""
                "x:${ref.id}:${app?.versionCode ?: 0}:${iconOverrides[ref.id] ?: ""}:$auto:$gloss:$target"
            }
            else -> "d:$target"
        }
        iconCache[key]?.let { return it }
        val bmp = when (ref.type) {
            "action" -> {
                val k = iconOverrides[ref.id] ?: VirtualApps.find(ref.id)?.iconKey ?: "settings"
                IconEngine.getBuiltin(context, k, target)
            }
            "app" -> {
                val app = appMap[ref.id]
                val override = iconOverrides[ref.id]
                when {
                    override != null -> IconEngine.getBuiltin(context, override, target)
                    app?.builtinKey != null -> IconEngine.getBuiltin(context, app.builtinKey, target)
                    app != null -> IconEngine.getAppIcon(context, app.pkg, app.component, app.versionCode, null, target, gloss)
                    else -> {
                        val pkg = ref.id.substringBefore('/')
                        IconEngine.getAppIcon(context, pkg, ref.id, 0L, null, target, gloss)
                    }
                }
            }
            else -> IconEngine.getBuiltin(context, "folder", target)
        }
        if (iconCache.size > 180) iconCache.clear()
        iconCache[key] = bmp
        return bmp
    }

    // ---------------------------------------------------------------------------------------------
    // Hit testing
    // ---------------------------------------------------------------------------------------------

    private fun hitIcon(x: Float, y: Float, page: Int, dock: Boolean, onlyIcons: Boolean = true): Hit? {
        if (dock) {
            if (y < H - dockH || y > H - bottomInset + 8f * d) return null
            for (i in 0 until min(ws.dock.size, dockSlots)) {
                val left = dockIconLeft(i); val top = dockIconTop()
                if (x >= left - 6f * s && x <= left + dockIconSize + 6f * s && y >= top - 6f * s && y <= top + dockIconSize + labelGap + labelLine + 6f * s) {
                    return Hit(true, i, ws.dock[i])
                }
            }
            return null
        }
        if (y < gridTop - 4f * s || y > gridBottom + 2f * s) return null
        val row = floor((y - gridTop) / cellH).toInt(); val col = floor(x / cellW).toInt()
        if (row !in 0 until rows || col !in 0 until cols) return null
        val idx = page * cap + row * cols + col
        val ref = ws.items.getOrNull(idx) ?: return null
        if (onlyIcons) {
            val left = gridIconLeft(col); val top = gridIconTop(row)
            if (x < left - 7f * s || x > left + iconSize + 7f * s) return null
            if (y < top - 6f * s || y > top + contentH + 6f * s) return null
        }
        return Hit(false, idx, ref)
    }

    private fun hitDelete(x: Float, y: Float, page: Int): Hit? {
        if (!jiggle) return null
        val r = 14f * s
        for (row in 0 until rows) for (col in 0 until cols) {
            val idx = page * cap + row * cols + col
            val ref = ws.items.getOrNull(idx) ?: continue
            val cx = gridIconLeft(col) + 1.5f * s; val cy = gridIconTop(row) + 1.5f * s
            if (abs(x - cx) <= r && abs(y - cy) <= r) return Hit(false, idx, ref)
        }
        return null
    }

    private fun folderChildAt(x: Float, y: Float): Int {
        val folder = folderOpen ?: return -1
        val children = folder.children ?: return -1
        for (i in 0 until min(9, children.size)) {
            val rI = i / 3; val cI = i % 3
            val left = fLeft + fPad + cI * (fIcon + fGapX)
            val top = fTop + fPad + rI * (fContentH + fGapY)
            if (x >= left - 4f * s && x <= left + fIcon + fGapX * 0.6f && y >= top - 4f * s && y <= top + fContentH + 4f * s) return i
        }
        return -1
    }

    private fun folderDeleteHit(x: Float, y: Float): Int {
        if (!folderJiggle) return -1
        val folder = folderOpen ?: return -1
        val children = folder.children ?: return -1
        val r = 14f * s
        for (i in 0 until min(9, children.size)) {
            val rI = i / 3; val cI = i % 3
            val cx = fLeft + fPad + cI * (fIcon + fGapX) + 1f * s
            val cy = fTop + fPad + rI * (fContentH + fGapY) + 1f * s
            if (abs(x - cx) <= r && abs(y - cy) <= r) return i
        }
        return -1
    }

    private fun inPanel(x: Float, y: Float): Boolean = x >= fLeft && x <= fLeft + fw && y >= fTop && y <= fTop + fh

    // ---------------------------------------------------------------------------------------------
    // Touch handling
    // ---------------------------------------------------------------------------------------------

    private val slop by lazy { android.view.ViewConfiguration.get(context).scaledTouchSlop.toFloat() }

    private val longPressRunnable = Runnable {
        when (mode) {
            MODE_ICON_DOWN, MODE_JIGGLE_DOWN -> {
                val hit = downHit ?: return@Runnable
                if (mode == MODE_ICON_DOWN) {
                    jiggle = true
                    jiggleHintShown = true
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    startDrag(hit, downX, downY)
                } else {
                    optionsShown = true
                    bridge?.showIconOptions(hit.ref, hit.dock)
                    mode = MODE_NONE
                }
            }
            MODE_FOLDER_ICON_DOWN -> {
                folderJiggle = true
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                if (!jiggleHintShown) { jiggleHintShown = true; Ui.toast(context, "Drag to arrange. Tap × to remove from folder.") }
                mode = MODE_FOLDER_JIGGLE_DOWN
                hoverStart = System.currentTimeMillis()
                invalidate()
            }
            MODE_FOLDER_JIGGLE_DOWN -> {
                val folder = folderOpen
                val idx = folderDownIndex
                if (folder != null && idx >= 0) {
                    val child = folder.children?.getOrNull(idx)
                    if (child != null) { optionsShown = true; bridge?.showIconOptions(child, false) }
                    mode = MODE_NONE
                }
            }
        }
    }

    private val dwellRunnable = Runnable {
        if (mode == MODE_DRAG && dragRef != null && hoverIndex >= 0) {
            val target = hoverRef ?: return@Runnable
            val dragged = dragRef ?: return@Runnable
            if (hoverDock) return@Runnable
            if (target.type == "folder") {
                val ch = target.children
                if (ch != null && ch.size < 9 && dragged.type != "folder") {
                    val removed = removeFromCurrentLocation()
                    if (removed) ch.add(dragged)
                    endDrag()
                    ws.save(context); recomputeGeometry(); invalidate()
                } else if (ch != null && ch.size >= 9) {
                    Ui.toast(context, "Folder is full")
                    hoverIndex = -1; hoverRef = null
                }
            } else if (dragged.type != "folder" && target.type != "folder") {
                // Hovering another app creates a folder, iOS 4 style.
                createFolder(dragged, target)
            }
        }
    }

    private fun startDrag(hit: Hit, x: Float, y: Float) {
        dragRef = hit.ref; dragDock = hit.dock; dragIndex = hit.index
        val (left, top, size) = itemRect(hit)
        grabDx = left + size / 2f - x; grabDy = top + size / 2f - y
        ghostX = x + grabDx; ghostY = y + grabDy
        hoverIndex = -1; hoverRef = null
        mode = MODE_DRAG
        scrollAnim?.cancel()
        invalidate()
    }

    private fun itemRect(hit: Hit): Triple<Float, Float, Float> {
        return if (hit.dock) {
            Triple(dockIconLeft(hit.index), dockIconTop(), dockIconSize)
        } else {
            val page = pageOf(hit.index); val pos = hit.index - page * cap
            Triple(gridIconLeft(pos % cols), gridIconTop(pos / cols), iconSize)
        }
    }

    private fun removeFromCurrentLocation(): Boolean {
        val ref = dragRef ?: return false
        return if (dragDock) ws.dock.remove(ref) else ws.items.remove(ref)
    }

    private fun createFolder(dragged: AppRef, target: AppRef) {
        val targetIdx = ws.items.indexOfFirst { it === target }
        if (targetIdx < 0) { endDrag(); return }
        ws.items.remove(dragged)
        val tIdx = ws.items.indexOfFirst { it === target }
        ws.items.removeAt(tIdx)
        val folder = AppRef("folder", "folder_${System.currentTimeMillis()}", "Folder", mutableListOf(target, dragged))
        ws.items.add(tIdx.coerceIn(0, ws.items.size), folder)
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        endDrag()
        ws.save(context); recomputeGeometry(); invalidate()
        Ui.toast(context, "Folder created. Tap it to open, or hold its icon again to rename.")
    }

    private fun endDrag() {
        dragRef = null; dragIndex = -1; hoverIndex = -1; hoverRef = null
        handler.removeCallbacks(dwellRunnable)
        mode = MODE_NONE
        invalidate()
    }

    private fun dropTargetAt(x: Float, y: Float): Drop? {
        val page = pageIndex()
        if (y >= H - dockH && y <= H - bottomInset + 10f * d) {
            val slot = floor(x / dockCellW).toInt().coerceIn(0, dockSlots - 1)
            val ref = ws.dock.getOrNull(slot)
            val idx = if (ref != null) slot else min(slot, ws.dock.size)
            return Drop(true, idx, ref != null, ref)
        }
        if (y >= gridTop - 10f * s && y <= gridBottom + 8f * s) {
            val col = floor(x / cellW).toInt().coerceIn(0, cols - 1)
            val row = floor((y - gridTop) / cellH).toInt().coerceIn(0, rows - 1)
            val raw = page * cap + row * cols + col
            val ref = ws.items.getOrNull(raw)
            val idx = if (ref != null) raw else min(raw, ws.items.size)
            return Drop(false, idx, ref != null, ref)
        }
        return null
    }

    private fun updateDrag(x: Float, y: Float) {
        ghostX = x + grabDx; ghostY = y + grabDy
        val ref = dragRef ?: return
        val target = dropTargetAt(ghostX, ghostY)
        if (target == null) { handler.removeCallbacks(dwellRunnable); hoverIndex = -1; hoverRef = null; invalidate(); return }
        if (target.ref === ref) { handler.removeCallbacks(dwellRunnable); hoverIndex = -1; hoverRef = null; invalidate(); return }
        // Same position?
        if (target.dock == dragDock && target.index == dragIndex) { hoverIndex = -1; hoverRef = null; return }
        val now = System.currentTimeMillis()
        val occupiedOther = target.occupied && target.ref != null && target.ref !== ref
        if (occupiedOther && !target.dock) {
            // Hover on another icon: wait for dwell to create folder or add to folder; otherwise reorder.
            if (hoverIndex != target.index || hoverDock != target.dock) {
                hoverDock = target.dock; hoverIndex = target.index; hoverRef = target.ref
                hoverStart = now
                handler.removeCallbacks(dwellRunnable)
                if (ref.type != "folder" || target.ref?.type == "folder") handler.postDelayed(dwellRunnable, 650L)
                invalidate()
            }
            return
        }
        handler.removeCallbacks(dwellRunnable); hoverIndex = -1; hoverRef = null
        // Live reorder / move.
        var toDock = target.dock
        var toIdx = target.index
        if (toDock) toIdx = toIdx.coerceIn(0, min(dockSlots - 1, ws.dock.size))
        when {
            dragDock && toDock -> {
                if (toIdx > dragIndex) toIdx--
                toIdx = toIdx.coerceIn(0, ws.dock.size - 1)
                if (dragIndex in ws.dock.indices && ws.dock.removeAt(dragIndex) === ref) {
                    ws.dock.add(toIdx.coerceIn(0, ws.dock.size), ref)
                    dragIndex = ws.dock.indexOfFirst { it === ref }
                }
            }
            !dragDock && !toDock -> {
                if (dragIndex in ws.items.indices) {
                    ws.items.removeAt(dragIndex)
                    if (toIdx > dragIndex) toIdx--
                    toIdx = toIdx.coerceIn(0, ws.items.size)
                    ws.items.add(toIdx, ref)
                    dragIndex = ws.items.indexOfFirst { it === ref }
                }
            }
            !dragDock && toDock -> {
                if (dragIndex in ws.items.indices && toIdx in 0..dockSlots) {
                    ws.items.removeAt(dragIndex)
                    toIdx = toIdx.coerceIn(0, ws.dock.size)
                    if (ws.dock.size >= dockSlots) {
                        val evicted = ws.dock.removeAt(toIdx.coerceAtMost(ws.dock.size - 1))
                        ws.items.add(dragIndex.coerceAtMost(ws.items.size), evicted)
                    }
                    ws.dock.add(toIdx, ref)
                    dragDock = true; dragIndex = ws.dock.indexOfFirst { it === ref }
                }
            }
            dragDock && !toDock -> {
                if (dragIndex in ws.dock.indices) {
                    ws.dock.removeAt(dragIndex)
                    toIdx = toIdx.coerceIn(0, ws.items.size)
                    ws.items.add(toIdx, ref)
                    dragDock = false; dragIndex = ws.items.indexOfFirst { it === ref }
                }
            }
        }
        updatePageCountDuringDrag()
        invalidate()
    }

    private fun updatePageCountDuringDrag() {
        val old = pageCount
        pageCount = ws.items.size / cap + 1
        if (pageCount != old) {
            val p = pageIndex().coerceIn(0, pageCount - 1)
            scrollX = p * W.toFloat()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (W == 0 || H == 0) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> onDown(event)
            MotionEvent.ACTION_MOVE -> onMove(event)
            MotionEvent.ACTION_UP -> onUp(event)
            MotionEvent.ACTION_CANCEL -> onCancel()
        }
        return true
    }

    private fun onDown(e: MotionEvent) {
        scrollAnim?.cancel(); scrollAnim = null
        downX = e.x; downY = e.y
        optionsShown = false
        tracker?.recycle(); tracker = VelocityTracker.obtain(); tracker?.addMovement(e)
        handler.removeCallbacks(longPressRunnable); handler.removeCallbacks(dwellRunnable)
        if (folderOpen != null) { folderDown(e); return }
        val page = pageIndex()
        if (jiggle) {
            val del = hitDelete(e.x, e.y, page)
            if (del != null) { mode = MODE_DELETE; downHit = del; return }
        }
        val hit = hitIcon(e.x, e.y, page, false) ?: hitIcon(e.x, e.y, page, true)
        pressedRef = hit?.ref
        if (hit != null) {
            downHit = hit
            if (jiggle) {
                mode = MODE_JIGGLE_DOWN
                handler.postDelayed(longPressRunnable, 460L)
            } else {
                mode = MODE_ICON_DOWN
                handler.postDelayed(longPressRunnable, 500L)
            }
        } else {
            downHit = null
            mode = MODE_ICON_DOWN
        }
        invalidate()
    }

    private fun folderDown(e: MotionEvent) {
        val x = e.x; val y = e.y
        if (folderJiggle) {
            val del = folderDeleteHit(x, y)
            if (del >= 0) { mode = MODE_FOLDER_DELETE; folderDownIndex = del; return }
        }
        if (inPanel(x, y)) {
            val idx = folderChildAt(x, y)
            if (idx >= 0) {
                folderDownIndex = idx
                mode = if (folderJiggle) MODE_FOLDER_JIGGLE_DOWN else MODE_FOLDER_ICON_DOWN
                handler.postDelayed(longPressRunnable, 480L)
                return
            }
        }
        folderDownIndex = -1
        mode = MODE_FOLDER_OUTSIDE
    }

    private fun onMove(e: MotionEvent) {
        tracker?.addMovement(e)
        val dx = e.x - downX; val dy = e.y - downY
        val dist = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
        when (mode) {
            MODE_ICON_DOWN, MODE_JIGGLE_DOWN -> {
                val hit = downHit
                if (hit == null) {
                    // Background: swipe down from status bar opens Quick Access; horizontal = pages.
                    if (downY <= statusH && dy > slop * 1.6f && abs(dy) > abs(dx) * 1.4f) {
                        mode = MODE_NONE; bridge?.openQuickAccess(); return
                    }
                    if (dist > slop && abs(dx) > abs(dy) * 1.15f) {
                        handler.removeCallbacks(longPressRunnable)
                        mode = MODE_PAGE; pageStartScroll = scrollX
                    } else if (dist > slop) {
                        handler.removeCallbacks(longPressRunnable); mode = MODE_NONE
                    }
                } else {
                    if (mode == MODE_JIGGLE_DOWN) {
                        if (dist > 4f * d) {
                            handler.removeCallbacks(longPressRunnable)
                            startDrag(hit, e.x, e.y)
                            updateDrag(e.x, e.y)
                        }
                    } else if (dist > slop) {
                        handler.removeCallbacks(longPressRunnable)
                        if (abs(dx) > abs(dy) * 1.15f) { mode = MODE_PAGE; pageStartScroll = scrollX }
                        else mode = MODE_NONE
                    }
                }
            }
            MODE_PAGE -> {
                val target = pageStartScroll - (e.x - downX)
                val minX = -W * 0.34f; val maxX = (pageCount - 1) * W + W * 0.34f
                scrollX = target.coerceIn(minX, maxX)
                invalidate()
            }
            MODE_DRAG -> updateDrag(e.x, e.y)
            MODE_DELETE -> if (dist > slop) mode = MODE_NONE
            MODE_FOLDER_ICON_DOWN -> {
                if (dist > slop) { handler.removeCallbacks(longPressRunnable); mode = MODE_FOLDER_OUTSIDE }
            }
            MODE_FOLDER_OUTSIDE -> { if (dist > slop * 2) mode = MODE_NONE }
            MODE_FOLDER_JIGGLE_DOWN -> {
                if (dist > 4f * d) {
                    handler.removeCallbacks(longPressRunnable)
                    val folder = folderOpen ?: return
                    val child = folder.children?.getOrNull(folderDownIndex) ?: return
                    // start folder drag
                    handler.removeCallbacks(dwellRunnable)
                    folderDragRef = child; folderDragIndex = folderDownIndex
                    val rI = folderDownIndex / 3; val cI = folderDownIndex % 3
                    val il = fLeft + fPad + cI * (fIcon + fGapX); val it = fTop + fPad + rI * (fContentH + fGapY)
                    grabDx = il + fIcon / 2f - downX; grabDy = it + fIcon / 2f - downY
                    ghostX = e.x + grabDx; ghostY = e.y + grabDy
                    mode = MODE_FOLDER_DRAG
                    updateFolderDrag(e.x, e.y)
                }
            }
            MODE_FOLDER_DRAG -> updateFolderDrag(e.x, e.y)
            MODE_FOLDER_DELETE -> if (dist > slop) mode = MODE_FOLDER_OUTSIDE
        }
    }

    private fun onUp(e: MotionEvent) {
        val dt = System.currentTimeMillis()
        val wasPressed = pressedRef
        pressedRef = null
        handler.removeCallbacks(longPressRunnable)
        when (mode) {
            MODE_ICON_DOWN -> {
                val dx = e.x - downX; val dy = e.y - downY
                val moved = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
                val hit = downHit
                if (hit != null && moved <= slop) {
                    launchWithZoom(hit.ref)
                } else if (hit == null && moved <= slop) {
                    if (downY <= statusH) {
                        if (dt - lastTapStatus < 380L) { lastTapStatus = 0L; bridge?.openQuickAccess() } else lastTapStatus = dt
                    } else if (downY >= dotsY - 18f * s && downY <= dotsY + 18f * s) {
                        val active = pageIndex()
                        val target = if (e.x >= W / 2f) active + 1 else active - 1
                        if (target in 0 until pageCount) goToPage(target, instant = reduceMotion)
                    }
                }
                mode = MODE_NONE
            }
            MODE_JIGGLE_DOWN -> {
                val moved = kotlin.math.hypot((e.x - downX).toDouble(), (e.y - downY).toDouble()).toFloat()
                if (!optionsShown && moved <= slop) {
                    val hit = downHit
                    if (hit != null) launchWithZoom(hit.ref)
                }
                mode = MODE_NONE
            }
            MODE_DELETE -> {
                val hit = downHit
                if (hit != null) { triggerDelete(hit.ref, hit.dock, false) }
                mode = MODE_NONE
            }
            MODE_PAGE -> {
                val vx = tracker?.let { it.computeCurrentVelocity(1000); it.xVelocity } ?: 0f
                settlePage(vx)
                tracker?.recycle(); tracker = null
            }
            MODE_DRAG -> finishDrag(e.x, e.y)
            MODE_FOLDER_ICON_DOWN, MODE_FOLDER_JIGGLE_DOWN -> {
                val moved = kotlin.math.hypot((e.x - downX).toDouble(), (e.y - downY).toDouble()).toFloat()
                if (!optionsShown && moved <= slop) {
                    val folder = folderOpen
                    val child = folder?.children?.getOrNull(folderDownIndex)
                    if (child != null) {
                        val rI = folderDownIndex / 3; val cI = folderDownIndex % 3
                        val il = fLeft + fPad + cI * (fIcon + fGapX); val it = fTop + fPad + rI * (fContentH + fGapY)
                        folderZoomLaunch(child, il + fIcon / 2f, it + fIcon / 2f)
                    }
                }
                mode = MODE_NONE
            }
            MODE_FOLDER_OUTSIDE -> { closeFolder(); mode = MODE_NONE }
            MODE_FOLDER_DRAG -> finishFolderDrag()
            MODE_FOLDER_DELETE -> {
                val child = folderOpen?.children?.getOrNull(folderDownIndex)
                if (child != null) triggerDelete(child, false, true)
                mode = MODE_NONE
            }
            else -> mode = MODE_NONE
        }
    }

    private fun onCancel() {
        handler.removeCallbacks(longPressRunnable); handler.removeCallbacks(dwellRunnable)
        when (mode) {
            MODE_PAGE -> { settlePage(0f) }
            MODE_DRAG -> { endDrag(); ws.save(context); recomputeGeometry() }
            MODE_FOLDER_DRAG -> { folderDragRef = null; folderDragIndex = -1 }
            else -> {}
        }
        if (mode != MODE_PAGE) mode = MODE_NONE
        if (pressedRef != null) { pressedRef = null; invalidate() }
    }

    private fun finishDrag(x: Float, y: Float) {
        val ref = dragRef
        handler.removeCallbacks(dwellRunnable)
        if (ref != null && hoverIndex >= 0 && !hoverDock) {
            val target = hoverRef
            val targetDrop = dropTargetAt(ghostX, ghostY)
            if (target != null && targetDrop != null && targetDrop.ref === target) {
                // Released before dwell: treat as a normal move/swap to that location.
                val toIdx = targetDrop.index
                if (!dragDock) {
                    if (dragIndex in ws.items.indices) {
                        ws.items.removeAt(dragIndex)
                        var t = toIdx
                        if (t > dragIndex) t--
                        ws.items.add(t.coerceIn(0, ws.items.size), ref)
                    }
                } else if (dragIndex in ws.dock.indices) {
                    val r = ws.dock.removeAt(dragIndex)
                    ws.items.add(toIdx.coerceIn(0, ws.items.size), r)
                }
            }
        }
        dragRef = null; dragIndex = -1; hoverIndex = -1; hoverRef = null
        mode = MODE_NONE
        ws.save(context)
        recomputeGeometry()
        invalidate()
    }

    // Folder dragging ----------------------------------------------------------------
    private var folderDragRef: AppRef? = null
    private var folderDragIndex = -1

    private fun updateFolderDrag(x: Float, y: Float) {
        ghostX = x + grabDx; ghostY = y + grabDy
        val folder = folderOpen ?: return
        val children = folder.children ?: return
        if (!inPanel(ghostX, ghostY)) { invalidate(); return }
        val cI = floor((ghostX - (fLeft + fPad)) / (fIcon + fGapX)).toInt().coerceIn(0, 2)
        val rI = floor((ghostY - (fTop + fPad)) / (fContentH + fGapY)).toInt().coerceIn(0, 2)
        val target = (rI * 3 + cI).coerceAtMost(children.size - 1)
        if (target != folderDragIndex && folderDragIndex in children.indices) {
            val ref = children.removeAt(folderDragIndex)
            children.add(target.coerceIn(0, children.size), ref)
            folderDragIndex = target
        }
        invalidate()
    }

    private fun finishFolderDrag() {
        val folder = folderOpen
        val ref = folderDragRef
        handler.removeCallbacks(dwellRunnable)
        if (folder != null && ref != null && !inPanel(ghostX, ghostY)) {
            val ch = folder.children ?: mutableListOf()
            ch.remove(ref)
            ws.items.add(ref) // returning to the Home screen appends it after the current icons
            dragRef = null
            ws.save(context)
            if (ch.isEmpty()) {
                ws.items.remove(folder)
                closeFolder(animate = false)
            } else {
                folderJiggle = true
                recomputeGeometry()
                Ui.toast(context, "${labelFor(ref)} moved out of the folder")
            }
        }
        folderDragRef = null; folderDragIndex = -1
        mode = MODE_NONE
        ws.save(context)
        invalidate()
    }

    // Folder open/close --------------------------------------------------------------
    private fun openFolder(ref: AppRef) {
        if (ref.type != "folder") return
        folderOpen = ref
        folderJiggle = false
        folderAnim = 0f
        folderAnimator?.cancel()
        folderAnimator = ValueAnimator.ofFloat(0f, 1f).setDuration(if (reduceMotion) 1L else 250L)
        folderAnimator?.interpolator = OvershootInterpolator(1.15f)
        folderAnimator?.addUpdateListener { folderAnim = it.animatedValue as Float; invalidate() }
        folderAnimator?.start()
        invalidate()
    }

    private fun closeFolder(animate: Boolean = true) {
        val f = folderOpen
        if (f == null) return
        handler.removeCallbacks(longPressRunnable); handler.removeCallbacks(dwellRunnable)
        folderDragRef = null; folderDragIndex = -1; dragRef = null
        mode = MODE_NONE
        folderAnimator?.cancel()
        if (!animate || reduceMotion) {
            folderOpen = null; folderJiggle = false; folderAnim = 0f; invalidate(); return
        }
        folderAnimator = ValueAnimator.ofFloat(folderAnim.coerceAtMost(1f), 0f).setDuration(190L)
        folderAnimator?.interpolator = AccelerateInterpolator(1.7f)
        folderAnimator?.addUpdateListener { folderAnim = it.animatedValue as Float; invalidate() }
        folderAnimator?.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) {
                if (folderOpen === f) { folderOpen = null; folderJiggle = false; folderAnim = 0f; invalidate() }
            }
            override fun onAnimationCancel(animation: android.animation.Animator) {
                if (folderOpen === f) { folderOpen = null; folderJiggle = false; folderAnim = 0f; invalidate() }
            }
        })
        folderAnimator?.start()
    }

    // Launch / return animations ------------------------------------------------------

    /** iOS 4 app launch: the tapped icon springs forward and swallows the screen. */
    private fun launchWithZoom(ref: AppRef) {
        if (reduceMotion || ref.type == "folder") {
            if (ref.type == "folder") openFolder(ref) else bridge?.launchRef(ref)
            return
        }
        var cx = W / 2f; var cy = H / 2f
        val idx = ws.items.indexOfFirst { it === ref }
        if (idx >= 0) {
            val page = pageOf(idx); val pos = idx - page * cap
            cx = gridIconLeft(pos % cols) + iconSize / 2f - (page * W - scrollX)
            cy = gridIconTop(pos / cols) + iconSize / 2f
        } else {
            val di = ws.dock.indexOfFirst { it === ref }
            if (di >= 0) { cx = dockIconLeft(di) + dockIconSize / 2f; cy = dockIconTop() + dockIconSize / 2f }
        }
        zoomCx = cx; zoomCy = cy; zoomPending = ref
        zoomAnimator?.cancel()
        zoomAnimator = ValueAnimator.ofFloat(0f, 1f).setDuration(240L)
        zoomAnimator?.interpolator = AccelerateInterpolator(1.8f)
        zoomAnimator?.addUpdateListener { zoomAnim = it.animatedValue as Float; invalidate() }
        zoomAnimator?.addListener(object : AnimatorListenerAdapter() {
            private var done = false
            override fun onAnimationEnd(animation: Animator) {
                if (done) return
                done = true
                zoomAnim = 0f; zoomAnimator = null
                val pending = zoomPending ?: return
                zoomPending = null
                invalidate()
                if (pending.type == "folder") openFolder(pending) else bridge?.launchRef(pending)
            }
            override fun onAnimationCancel(animation: Animator) {
                if (done) return
                done = true
                zoomAnim = 0f; zoomAnimator = null; zoomPending = null
                invalidate()
            }
        })
        zoomAnimator?.start()
        invalidate()
    }

    private fun folderZoomLaunch(ref: AppRef, cx: Float, cy: Float) {
        if (reduceMotion) { bridge?.launchRef(ref); return }
        folderAnimator?.cancel()
        folderAnimator = ValueAnimator.ofFloat(folderAnim.coerceAtMost(1f), 0f).setDuration(170L)
        folderAnimator?.interpolator = AccelerateInterpolator(1.8f)
        folderAnimator?.addUpdateListener { folderAnim = it.animatedValue as Float; invalidate() }
        folderAnimator?.addListener(object : AnimatorListenerAdapter() {
            private var done = false
            override fun onAnimationEnd(animation: Animator) {
                if (done) return
                done = true
                folderOpen = null; folderJiggle = false; folderAnim = 0f
                invalidate()
                launchWithZoomForced(ref)
            }
            override fun onAnimationCancel(animation: Animator) { done = true }
        })
        folderAnimator?.start()
    }

    private fun launchWithZoomForced(ref: AppRef) {
        zoomCx = W / 2f; zoomCy = H / 2f; zoomPending = ref
        if (reduceMotion) { bridge?.launchRef(ref); return }
        zoomAnimator?.cancel()
        zoomAnimator = ValueAnimator.ofFloat(0f, 1f).setDuration(200L)
        zoomAnimator?.interpolator = AccelerateInterpolator(1.6f)
        zoomAnimator?.addUpdateListener { zoomAnim = it.animatedValue as Float; invalidate() }
        zoomAnimator?.addListener(object : AnimatorListenerAdapter() {
            private var done = false
            override fun onAnimationEnd(animation: Animator) {
                if (done) return
                done = true
                zoomAnim = 0f; zoomAnimator = null
                val pending = zoomPending; zoomPending = null
                invalidate()
                if (pending != null) bridge?.launchRef(pending)
            }
            override fun onAnimationCancel(animation: Animator) { done = true }
        })
        zoomAnimator?.start()
    }

    /** Called when the launcher resumes after an app closes: eases Home back out like iOS 4. */
    fun playReturnFromApp() {
        if (reduceMotion) return
        if (zoomAnimator != null) { zoomAnimator?.cancel(); zoomAnimator = null; zoomAnim = 0f; zoomPending = null }
        returnAnimator?.cancel()
        returnAnim = 1f
        returnAnimator = ValueAnimator.ofFloat(1f, 0f).setDuration(280L)
        returnAnimator?.interpolator = DecelerateInterpolator(2.4f)
        returnAnimator?.addUpdateListener { returnAnim = it.animatedValue as Float; invalidate() }
        returnAnimator?.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) { returnAnim = 0f; returnAnimator = null; invalidate() }
        })
        returnAnimator?.start()
        invalidate()
    }

    // Paging -------------------------------------------------------------------------
    private fun settlePage(vx: Float) {
        val maxScroll = (pageCount - 1) * W.toFloat()
        if (scrollX < -W * 0.27f) {
            // Pull-to-Spotlight.
            animateScroll(0f, 220L, onEnd = { bridge?.openSpotlight() })
            return
        }
        // Rubber-band release: pages bounce back into bounds with the period spring feel.
        if (scrollX < 0f) { animateScroll(0f, 300L, interpolator = OvershootInterpolator(0.9f)); return }
        if (scrollX > maxScroll) { animateScroll(maxScroll, 300L, interpolator = OvershootInterpolator(0.9f)); return }
        var targetPage = if (abs(vx) > 380f * d) {
            if (vx < 0) floor((scrollX / W) + 0.96f).toInt() else ceil((scrollX / W) - 0.96f).toInt()
        } else {
            (scrollX / W).roundToInt()
        }
        targetPage = targetPage.coerceIn(0, pageCount - 1)
        animateScroll(targetPage * W.toFloat(), 300L)
    }

    private fun animateScroll(target: Float, duration: Long, onEnd: (() -> Unit)? = null, interpolator: android.animation.TimeInterpolator? = null) {
        scrollAnim?.cancel()
        if (reduceMotion || abs(target - scrollX) < 0.5f) {
            scrollX = target; invalidate(); onEnd?.invoke(); return
        }
        scrollAnim = ValueAnimator.ofFloat(scrollX, target).setDuration(duration)
        scrollAnim?.interpolator = interpolator ?: decel
        scrollAnim?.addUpdateListener { scrollX = it.animatedValue as Float; invalidate() }
        scrollAnim?.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) { scrollAnim = null; onEnd?.invoke() }
            override fun onAnimationCancel(animation: android.animation.Animator) { scrollAnim = null }
        })
        scrollAnim?.start()
    }

    fun goToPage(page: Int, instant: Boolean = false) {
        val target = page.coerceIn(0, pageCount - 1) * W.toFloat()
        if (instant) { scrollAnim?.cancel(); scrollX = target; invalidate() } else animateScroll(target, 300L)
    }

    // Deletion -----------------------------------------------------------------------
    private fun triggerDelete(ref: AppRef, dock: Boolean, fromFolder: Boolean) {
        when {
            ref.type == "app" -> bridge?.requestUninstall(ref)
            ref.type == "folder" -> {
                IosDialogs.alert(context, "Delete Folder?", "“${ref.label ?: "Folder"}” will be removed. The apps inside return to the Home screen.", listOf(
                    "Cancel" to null,
                    "Delete Folder" to {
                        ws.items.remove(ref)
                        ref.children?.forEach { ws.items.add(it) }
                        ws.save(context); recomputeGeometry(); invalidate()
                    }
                ))
            }
            else -> {
                val label = labelFor(ref)
                if (fromFolder) {
                    IosDialogs.alert(context, "Remove “$label”?", "This shortcut will be removed from the folder.", listOf("Cancel" to null, "Remove" to {
                        val folder = folderOpen
                        val ch = folder?.children
                        ch?.remove(ref)
                        if (ch != null && ch.isEmpty() && folder != null) { ws.items.remove(folder); closeFolder(animate = false) }
                        ws.save(context); invalidate()
                    }))
                } else {
                    IosDialogs.alert(context, "Remove “$label”?", "This shortcut will be removed from the Home screen. You can restore the default layout from Vellum Settings.", listOf("Cancel" to null, "Remove" to {
                        if (dock) ws.dock.remove(ref) else ws.items.remove(ref)
                        val hidden = Workspace.loadHidden(context)
                        if (ref.type == "action") hidden.add(ref.id)
                        Workspace.saveHidden(context, hidden)
                        ws.save(context); recomputeGeometry(); invalidate()
                    }))
                }
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Public navigation helpers (Home button, lock, etc.)
    // ---------------------------------------------------------------------------------------------

    /** Returns true when the Home press was consumed by closing something; false means already at root. */
    fun onHomePressed(): Boolean {
        handler.removeCallbacks(longPressRunnable); handler.removeCallbacks(dwellRunnable)
        if (mode == MODE_DRAG) { endDrag(); ws.save(context); return true }
        if (folderOpen != null) { closeFolder(animate = false); return true }
        if (jiggle) { jiggle = false; mode = MODE_NONE; ws.save(context); invalidate(); return true }
        if (pageIndex() != 0) { goToPage(0); return true }
        return false
    }

    fun saveIfNeededForPause() {
        if (mode == MODE_DRAG) { endDrag(); ws.save(context) }
        if (mode == MODE_FOLDER_DRAG) { finishFolderDrag() }
    }

    fun isJiggle(): Boolean = jiggle
    fun closeFolderIfOpen(): Boolean { if (folderOpen != null) { closeFolder(false); return true }; return false }

    override fun onDetachedFromWindow() {
        handler.removeCallbacksAndMessages(null)
        scrollAnim?.cancel(); folderAnimator?.cancel(); zoomAnimator?.cancel(); returnAnimator?.cancel()
        zoomAnimator = null; returnAnimator = null; zoomPending = null
        super.onDetachedFromWindow()
    }

    companion object {
        private const val MODE_NONE = 0
        private const val MODE_ICON_DOWN = 1
        private const val MODE_JIGGLE_DOWN = 2
        private const val MODE_DRAG = 3
        private const val MODE_PAGE = 4
        private const val MODE_DELETE = 5
        private const val MODE_FOLDER_ICON_DOWN = 6
        private const val MODE_FOLDER_JIGGLE_DOWN = 7
        private const val MODE_FOLDER_DRAG = 8
        private const val MODE_FOLDER_DELETE = 9
        private const val MODE_FOLDER_OUTSIDE = 10
    }
}
