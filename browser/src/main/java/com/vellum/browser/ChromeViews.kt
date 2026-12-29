package com.vellum.browser

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import com.vellum.design.Glyphs
import com.vellum.design.IosStatusBarView
import com.vellum.design.TextPainter
import com.vellum.design.VTheme
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** Bottom navigation inset, excluding the IME (which only resizes the content area). */
internal fun navBarBottomInset(insets: WindowInsets): Int = if (Build.VERSION.SDK_INT >= 30) {
    insets.getInsets(WindowInsets.Type.navigationBars()).bottom
} else {
    @Suppress("DEPRECATION")
    insets.stableInsetBottom
}

internal fun Int.blend(other: Int, t: Float): Int = Color.argb(
    (Color.alpha(this) + (Color.alpha(other) - Color.alpha(this)) * t).roundToInt(),
    (Color.red(this) + (Color.red(other) - Color.red(this)) * t).roundToInt(),
    (Color.green(this) + (Color.green(other) - Color.green(this)) * t).roundToInt(),
    (Color.blue(this) + (Color.blue(other) - Color.blue(this)) * t).roundToInt()
)

/**
 * Root layout for the browser chrome. Lays out the black iOS-style status bar, the glossy URL
 * strip, the single reusable WebView host and the bottom Safari toolbar. It also consumes the
 * window insets itself (edge-to-edge) so the status bar can sit under the display cutout.
 */
class BrowserRootLayout(context: Context, scale: Float) : FrameLayout(context) {
    val statusBar = IosStatusBarView(context)
    val urlStrip = UrlStripView(context, scale)
    val contentHost = FrameLayout(context)
    val toolbar = BrowserToolbarView(context, scale)
    var scale = scale
        set(v) {
            field = v
            statusBar.scale = v
            urlStrip.scale = v
            toolbar.scale = v
            requestLayout()
        }

    init {
        setBackgroundColor(Color.BLACK)
        addView(statusBar)
        addView(urlStrip)
        addView(contentHost)
        addView(toolbar)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val ws = MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY)
        val us = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        statusBar.measure(ws, us)
        urlStrip.measure(ws, us)
        toolbar.measure(ws, us)
        val ch = (h - statusBar.measuredHeight - urlStrip.measuredHeight - toolbar.measuredHeight).coerceAtLeast(0)
        contentHost.measure(ws, MeasureSpec.makeMeasureSpec(ch, MeasureSpec.EXACTLY))
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val w = right - left
        val h = bottom - top
        var y = 0
        statusBar.layout(0, y, w, y + statusBar.measuredHeight)
        y += statusBar.measuredHeight
        urlStrip.layout(0, y, w, y + urlStrip.measuredHeight)
        y += urlStrip.measuredHeight
        val ty = max(y, h - toolbar.measuredHeight)
        toolbar.layout(0, ty, w, max(ty, h))
        contentHost.layout(0, y, w, max(y, ty))
    }
}

/**
 * Glossy Safari-style URL / search strip. Shows the lock glyph and the page address (or a hint on
 * the start page) with reload/stop at the right; tapping it turns the field into an editable
 * address box with a clear button and Cancel, and the IME "Go" key submits the query.
 */
class UrlStripView(context: Context, scale: Float) : FrameLayout(context) {
    var scale = scale
        set(v) {
            field = v
            applyEditMetrics()
            requestLayout()
            invalidate()
        }
    private val d get() = resources.displayMetrics.density
    private val s get() = scale * d
    private val tp = TextPainter()
    private val edit = EditText(context)

    private var pageUrl = ""
    private var loading = false
    private var progress = 0
    private var hasPage = false

    var onSearch: ((String) -> Unit)? = null
    var onReload: (() -> Unit)? = null
    var onStop: (() -> Unit)? = null
    var onEditStateChanged: ((Boolean) -> Unit)? = null

    var isEditing = false
        private set

    // 0 none, 1 field, 2 reload/stop, 3 clear, 4 cancel
    private var pressed = 0
    private var suppressFocusExit = false

    init {
        setWillNotDraw(false)
        isClickable = true
        edit.visibility = GONE
        edit.background = null
        edit.isSingleLine = true
        edit.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        edit.imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        edit.setPadding(0, 0, 0, 0)
        edit.includeFontPadding = false
        edit.gravity = Gravity.CENTER_VERTICAL or Gravity.START
        edit.hint = "Search or enter address"
        edit.setHintTextColor(0xFF8B949F.toInt())
        edit.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE ||
                actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_SEND
            ) {
                submitEdit(); true
            } else false
        }
        addView(edit)
        applyEditMetrics()
    }

    private fun applyEditMetrics() {
        edit.setTextSize(TypedValue.COMPLEX_UNIT_PX, 15.5f * s)
        edit.setTextColor(0xFF11161C.toInt())
    }

    /** Updates the displayed page. Ignored for the drawn text while the user is typing. */
    fun setPage(url: String, loading: Boolean, progress: Int, hasPage: Boolean) {
        pageUrl = url
        this.loading = loading
        this.progress = progress
        this.hasPage = hasPage
        invalidate()
    }

    fun setProgress(p: Int) {
        if (progress != p) {
            progress = p
            invalidate()
        }
    }

    fun hasPage(): Boolean = hasPage

    // ---------------------------------------------------------------------------------------------
    // Geometry
    // ---------------------------------------------------------------------------------------------

    private fun stripHeight(): Int = (50f * s).roundToInt()

    private fun cancelWidth(): Float = 54f * s

    private fun fieldRect(w: Float, h: Float): RectF {
        // While editing the field takes the full width (minus Cancel); idle it shares the bar with
        // the separate Google search box on the right, as in the iOS 4 Safari reference.
        val left = 6f * s
        val right = if (isEditing) w - 6f * s - cancelWidth() else max(left + 40f * s, w * 0.705f)
        return RectF(left, 6.5f * s, right, h - 6.5f * s)
    }

    private fun searchRect(w: Float, h: Float): RectF {
        val left = w * 0.725f
        return RectF(left, 6.5f * s, w - 6f * s, h - 6.5f * s)
    }

    private fun clearCenter(f: RectF) = Pair(f.right - 16f * s, f.centerY())

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), stripHeight())
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val w = (right - left).toFloat()
        val h = (bottom - top).toFloat()
        val f = fieldRect(w, h)
        val textLeft = if (isEditing) f.left + 12f * s else f.left
        val textRight = if (isEditing) f.right - 28f * s else f.right
        edit.layout(
            textLeft.roundToInt(), (f.top + 1f * s).roundToInt(),
            max(textLeft + 20f, textRight).roundToInt(), (f.bottom - 1f * s).roundToInt()
        )
    }

    // ---------------------------------------------------------------------------------------------
    // Editing
    // ---------------------------------------------------------------------------------------------

    fun startEdit() {
        if (isEditing) return
        isEditing = true
        pressed = 0
        suppressFocusExit = false
        edit.visibility = VISIBLE
        edit.setText(if (hasPage) pageUrl else "")
        edit.setSelection(edit.text.length)
        requestLayout()
        edit.requestFocus()
        invalidate()
        edit.post {
            if (!isEditing) return@post
            try {
                edit.selectAll()
                val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT)
            } catch (_: Throwable) { }
        }
        onEditStateChanged?.invoke(true)
    }

    fun cancelEdit() {
        finishEdit()
    }

    /** Reads the typed text, closes editing and reports it through [onSearch]. */
    fun submitEdit() {
        if (!isEditing) return
        val text = edit.text.toString().trim()
        finishEdit()
        if (text.isNotEmpty()) onSearch?.invoke(text)
    }

    private fun finishEdit() {
        if (!isEditing) return
        isEditing = false
        pressed = 0
        suppressFocusExit = true
        try {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(edit.windowToken, 0)
        } catch (_: Throwable) { }
        edit.clearFocus()
        edit.visibility = GONE
        suppressFocusExit = false
        requestLayout()
        invalidate()
        onEditStateChanged?.invoke(false)
    }

    // ---------------------------------------------------------------------------------------------
    // Drawing
    // ---------------------------------------------------------------------------------------------

    private fun displayUrl(): String {
        val u = pageUrl
        if (u.isEmpty()) return ""
        var v = u.removePrefix("https://").removePrefix("http://")
        if (v.startsWith("www.")) v = v.removePrefix("www.")
        if (v.endsWith("/") && v.count { it == '/' } == 1) v = v.dropLast(1)
        return v
    }

    private fun isSecure(): Boolean = pageUrl.startsWith("https://", true)

    private fun inField(x: Float, y: Float): Boolean {
        val w = width.toFloat(); val h = height.toFloat()
        if (x < 0f || x > width || y < 0f || y > height) return false
        if (isEditing) return fieldRect(w, h).contains(x, y)
        if (searchRect(w, h).contains(x, y)) return true
        val f = fieldRect(w, h)
        if (hasPage && x >= f.right - 32f * s) return false
        return f.contains(x, y)
    }

    private fun inReload(x: Float, y: Float): Boolean {
        if (!hasPage || isEditing) return false
        val f = fieldRect(width.toFloat(), height.toFloat())
        return x in (f.right - 32f * s)..(f.right + 2f * s) && y >= f.top && y <= f.bottom
    }

    private fun inClear(x: Float, y: Float): Boolean {
        if (!isEditing) return false
        val f = fieldRect(width.toFloat(), height.toFloat())
        val (cx, cy) = clearCenter(f)
        return x >= cx - 14f * s && x <= f.right && abs(y - cy) <= 20f * s
    }

    private fun inCancel(x: Float, y: Float): Boolean {
        if (!isEditing) return false
        val f = fieldRect(width.toFloat(), height.toFloat())
        return x >= f.right && x <= width && y >= 0f && y <= height
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()

        // Strip background: the steel-blue Safari toolbar material from the iOS 4 reference.
        val bg = Paint(Paint.ANTI_ALIAS_FLAG)
        bg.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(0xFFC8D0D9.toInt(), 0xFFB3C0D2.toInt(), 0xFF9EB1CB.toInt(), 0xFF90A4C1.toInt(), 0xFF879BB9.toInt(), 0xFF7B90AF.toInt()),
            floatArrayOf(0f, .12f, .38f, .64f, .86f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, bg)
        // Soft top bevel and the dark seam at the bottom of the bar.
        canvas.drawRect(0f, 0f, w, max(1f, 1f * s), Paint().apply { color = 0x99FFFFFF.toInt() })
        canvas.drawRect(0f, 1.2f * s, w, 2.6f * s, Paint().apply { color = 0x22000000 })
        canvas.drawRect(0f, h - 2.2f * s, w, h, Paint().apply {
            shader = LinearGradient(0f, h - 2.2f * s, 0f, h, 0x00000000, 0x66000000, Shader.TileMode.CLAMP)
        })
        canvas.drawRect(0f, h - 1.1f * s, w, h, Paint().apply { color = 0xFF43566E.toInt() })

        // Thin blue progress bar hugging the bottom of the strip.
        if (progress in 1..99 && !isEditing) {
            val pw = w * progress / 100f
            val pr = Paint(Paint.ANTI_ALIAS_FLAG)
            pr.shader = LinearGradient(
                0f, h - 3.4f * s, 0f, h - 1.2f * s,
                intArrayOf(0xFFB8DCFF.toInt(), 0xFF4F97EE.toInt(), 0xFF2368CE.toInt()),
                floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, h - 3.4f * s, pw, h - 1.2f * s, pr)
        }

        val f = fieldRect(w, h)
        val rad = 8.5f * s
        if (isEditing) drawEditing(canvas, f, rad, w, h) else drawIdle(canvas, f, rad, h, w)
    }

    /** White rounded field used both for the address and the Google search box. */
    private fun drawWhiteField(canvas: Canvas, f: RectF, rad: Float, pressed: Boolean) {
        canvas.drawRoundRect(RectF(f.left, f.top + 0.7f * s, f.right, f.bottom + 0.7f * s), rad, rad, Paint().apply { color = 0x33000000 })
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        fill.shader = LinearGradient(0f, f.top, 0f, f.bottom,
            intArrayOf(0xFFFFFFFF.toInt(), 0xFFFBFCFD.toInt(), 0xFFF2F4F7.toInt()),
            floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(f, rad, rad, fill)
        canvas.save()
        canvas.clipPath(android.graphics.Path().apply { addRoundRect(f, rad, rad, android.graphics.Path.Direction.CW) })
        // Faint inset shading along the top edge, then the specular lift of the reference field.
        val topShade = Paint(Paint.ANTI_ALIAS_FLAG)
        topShade.shader = LinearGradient(0f, f.top, 0f, f.top + 5f * s, 0x33000000, 0x00000000, Shader.TileMode.CLAMP)
        canvas.drawRect(f.left, f.top, f.right, f.top + 5f * s, topShade)
        val glass = Paint(Paint.ANTI_ALIAS_FLAG)
        glass.shader = LinearGradient(0f, f.top, 0f, f.centerY(), 0x55FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawRect(f.left, f.top, f.right, f.centerY(), glass)
        if (pressed) canvas.drawRect(f.left, f.top, f.right, f.bottom, Paint().apply { color = 0x1A000000 })
        canvas.restore()
        canvas.drawRoundRect(f, rad, rad, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = max(1f, 1.1f * s); color = 0xFF4F627A.toInt()
        })
    }

    private fun drawIdle(canvas: Canvas, f: RectF, rad: Float, h: Float, w: Float) {
        drawWhiteField(canvas, f, rad, pressed == 1)

        val cy = f.centerY()
        val textX: Float
        if (pageUrl.isEmpty()) {
            textX = f.left + 14f * s
            tp.draw(canvas, "Search or enter address", textX, cy + 5.2f * s, 15.5f * s, 0xFF7C8794.toInt(), false, Paint.Align.LEFT, 0f, f.right - 40f * s - textX)
        } else {
            var lx = f.left + 12f * s
            if (isSecure()) {
                Glyphs.draw(canvas, "lock", f.left + 13f * s, cy - 0.5f * s, 11.5f * s, 0xFF475568.toInt(), 1.6f * s)
                lx = f.left + 25f * s
            }
            val rightLimit = f.right - (if (hasPage) 32f * s else 10f * s)
            tp.draw(canvas, displayUrl(), lx, cy + 5.4f * s, 16f * s, 0xFF343A42.toInt(), false, Paint.Align.LEFT, 0f, rightLimit - lx)
        }

        if (hasPage) {
            val rx = f.right - 16f * s
            if (pressed == 2) {
                canvas.drawCircle(rx, cy, 13f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x26000000 })
            }
            if (loading) {
                Glyphs.draw(canvas, "stop", rx, cy, 15f * s, 0xFF5A6675.toInt(), 2.2f * s)
            } else {
                Glyphs.draw(canvas, "reload", rx, cy, 15.5f * s, 0xFF5A6675.toInt(), 1.8f * s)
            }
        }

        // Separate Google search box on the right side of the bar (iOS 4 Safari reference).
        val sr = searchRect(w, h)
        drawWhiteField(canvas, sr, rad, pressed == 1 && false)
        tp.draw(canvas, "Google", sr.centerX(), sr.centerY() + 5.2f * s, 15.5f * s, 0xFFA3AAB3.toInt(), false, Paint.Align.CENTER, 0f, sr.width() - 10f * s)
    }

    private fun drawEditing(canvas: Canvas, f: RectF, rad: Float, w: Float, h: Float) {
        // Focus glow + white field.
        canvas.drawRoundRect(RectF(f.left - 1.5f * s, f.top - 1.5f * s, f.right + 1.5f * s, f.bottom + 1.5f * s), rad + 2f * s, rad + 2f * s,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x664C7FCC.toInt() })
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        fill.shader = LinearGradient(0f, f.top, 0f, f.bottom, intArrayOf(0xFFFFFFFF.toInt(), 0xFFF1F4F8.toInt()), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(f, rad, rad, fill)
        canvas.drawRoundRect(f, rad, rad, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1.6f * s; color = 0xFF2F6FD8.toInt()
        })

        // Clear button.
        val (cx, cy) = clearCenter(f)
        val clearCol = if (pressed == 3) 0xFF7A838E.toInt() else 0xFFAEB6C0.toInt()
        canvas.drawCircle(cx, cy, 8.6f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = clearCol })
        Glyphs.draw(canvas, "x", cx, cy, 8.5f * s, Color.WHITE, 1.5f * s)

        // Cancel button: bold white label sitting directly on the toolbar, as in Safari.
        val cancelCol = if (pressed == 4) 0xFFDDE6F2.toInt() else 0xFFFFFFFF.toInt()
        tp.draw(canvas, "Cancel", f.right + cancelWidth() / 2f - 4f * s, f.centerY() + 4.8f * s, 14f * s, cancelCol, true, Paint.Align.CENTER, 0.9f * s, cancelWidth() - 4f * s)
    }

    // ---------------------------------------------------------------------------------------------
    // Touch (the EditText handles its own area while editing)
    // ---------------------------------------------------------------------------------------------

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        if (isEditing) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pressed = when {
                        inClear(x, y) -> 3
                        inCancel(x, y) -> 4
                        else -> 0
                    }
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val np = when {
                        inClear(x, y) -> 3
                        inCancel(x, y) -> 4
                        else -> 0
                    }
                    if (np != pressed) { pressed = np; invalidate() }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    val p = pressed
                    pressed = 0
                    invalidate()
                    if (p == 3 && inClear(x, y)) {
                        edit.setText("")
                        edit.requestFocus()
                        edit.post {
                            if (isEditing) {
                                try {
                                    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                                    imm?.showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT)
                                } catch (_: Throwable) { }
                            }
                        }
                    } else if (p == 4 && inCancel(x, y)) {
                        performClick()
                        cancelEdit()
                    }
                    return true
                }
                MotionEvent.ACTION_CANCEL -> { pressed = 0; invalidate(); return true }
            }
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressed = when {
                    inReload(x, y) -> 2
                    inField(x, y) -> 1
                    else -> 0
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val np = when {
                    inReload(x, y) -> 2
                    inField(x, y) -> 1
                    else -> 0
                }
                if (np != pressed) { pressed = np; invalidate() }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val p = pressed
                pressed = 0
                invalidate()
                if (p == 1 && inField(x, y)) {
                    performClick()
                    startEdit()
                } else if (p == 2 && inReload(x, y)) {
                    performClick()
                    if (loading) onStop?.invoke() else onReload?.invoke()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> { pressed = 0; invalidate(); return true }
        }
        return true
    }
}

/**
 * Bottom Safari-style toolbar: back, forward, share, bookmarks, tabs and a menu button on a glossy
 * black gradient that extends under the navigation bar inset.
 */
class BrowserToolbarView(context: Context, scale: Float) : View(context) {
    var scale = scale
        set(v) { field = v; requestLayout(); invalidate() }
    private val d get() = resources.displayMetrics.density
    private val s get() = scale * d
    private val tp = TextPainter()
    private var bottomInset = 0
    private var canBack = false
    private var canForward = false
    private var tabCount = 1
    private var loading = false
    private var pressed = -1
    var onAction: ((String) -> Unit)? = null

    private val keys = arrayOf("back", "forward", "share", "book", "tabs", "more")

    init {
        isClickable = true
        setWillNotDraw(false)
    }

    fun setState(canBack: Boolean, canForward: Boolean, tabCount: Int, loading: Boolean) {
        if (this.canBack == canBack && this.canForward == canForward && this.tabCount == tabCount && this.loading == loading) return
        this.canBack = canBack
        this.canForward = canForward
        this.tabCount = tabCount
        this.loading = loading
        invalidate()
    }

    @Suppress("DEPRECATION")
    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        val b = navBarBottomInset(insets)
        if (b != bottomInset) { bottomInset = b; requestLayout() }
        return insets
    }

    private fun barHeight(): Int = (VTheme.TAB_BAR_PT * s).roundToInt()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), barHeight() + bottomInset)
    }

    private fun enabledAt(i: Int): Boolean = when (i) {
        0 -> canBack
        1 -> canForward
        else -> true
    }

    private fun cellAt(x: Float, y: Float): Int {
        val w = width.toFloat()
        if (w <= 0f || y < 0f || y > barHeight().toFloat()) return -1
        val i = (x / (w / keys.size)).toInt().coerceIn(0, keys.size - 1)
        return if (enabledAt(i)) i else -1
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val bh = barHeight().toFloat()
        // Below the bar (gesture inset): deep slate matching the toolbar seam.
        canvas.drawRect(0f, bh, w, height.toFloat(), Paint().apply { color = 0xFF2B3848.toInt() })
        val bar = Paint(Paint.ANTI_ALIAS_FLAG)
        bar.shader = LinearGradient(
            0f, 0f, 0f, bh,
            intArrayOf(0xFFC4CDD6.toInt(), 0xFFA9B7C9.toInt(), 0xFF95A8C2.toInt(), 0xFF879BB8.toInt(), 0xFF7B90AF.toInt()),
            floatArrayOf(0f, .14f, .42f, .76f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, bh, bar)
        canvas.drawRect(0f, 0f, w, max(1f, 1f * s), Paint().apply { color = 0x99FFFFFF.toInt() })
        // Dark lower border, matching the Safari toolbar reference.
        canvas.drawRect(0f, bh - 2.2f * s, w, bh, Paint().apply {
            shader = LinearGradient(0f, bh - 2.2f * s, 0f, bh, 0x00000000, 0x55000000, Shader.TileMode.CLAMP)
        })
        canvas.drawRect(0f, bh - 1.1f * s, w, bh, Paint().apply { color = 0xFF3B4C61.toInt() })

        val n = keys.size
        val cell = w / n
        val cy = bh * 0.5f
        val icon = 23f * s
        for (i in 0 until n) {
            val cx = cell * (i + .5f)
            val enabled = enabledAt(i)
            if (pressed == i) {
                val r = RectF(cx - cell * .36f, cy - 18f * s, cx + cell * .36f, cy + 18f * s)
                canvas.drawRoundRect(r, 8f * s, 8f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF })
            }
            val tint = when {
                !enabled -> 0x59FFFFFF
                pressed == i -> 0xFFD6E8FF.toInt()
                else -> 0xFFF8FAFC.toInt()
            }
            // Hairline drop shadow under the white glyphs.
            Glyphs.draw(canvas, keys[i], cx, cy + 0.9f * s, icon, 0x66000000, icon * 0.105f)
            Glyphs.draw(canvas, keys[i], cx, cy, icon, tint, icon * 0.105f)
            if (i == 4 && tabCount > 1) {
                // Overlapping-pages count badge.
                val bx = cx + 12f * s
                val by = cy - 9f * s
                val br = 7.5f * s
                canvas.drawCircle(bx, by, br, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE04B3A.toInt() })
                canvas.drawCircle(bx, by, br, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE; strokeWidth = 1f * s; color = 0x88000000.toInt()
                })
                tp.draw(canvas, tabCount.toString(), bx, by + 3.2f * s, 9.5f * s, Color.WHITE, true, Paint.Align.CENTER)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressed = cellAt(event.x, event.y)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val np = cellAt(event.x, event.y)
                if (np != pressed) { pressed = np; invalidate() }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val p = pressed
                pressed = -1
                invalidate()
                if (p >= 0 && cellAt(event.x, event.y) == p) {
                    performClick()
                    onAction?.invoke(keys[p])
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> { pressed = -1; invalidate(); return true }
        }
        return true
    }
}
