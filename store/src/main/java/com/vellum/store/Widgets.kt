package com.vellum.store

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.vellum.design.Glyphs
import com.vellum.design.TextPainter
import com.vellum.design.Ui
import com.vellum.design.VTheme
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Spinning iOS-style activity indicator (12 fading spokes). */
class ActivityIndicatorView(context: Context, private val scale: Float) : View(context) {
    private val d = resources.displayMetrics.density
    private var angle = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val task = object : Runnable {
        override fun run() {
            angle = (angle + 10f) % 360f
            invalidate()
            postOnAnimation(this)
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); postOnAnimation(task) }
    override fun onDetachedFromWindow() { removeCallbacks(task); super.onDetachedFromWindow() }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val sz = (34f * scale * d).roundToInt()
        setMeasuredDimension(sz, sz)
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val r = min(cx, cy)
        paint.strokeWidth = r * 0.22f
        for (i in 0 until 12) {
            val a = Math.toRadians((angle + i * 30f).toDouble())
            val alpha = 30 + (i * 20).coerceAtMost(225)
            paint.color = Color.argb(alpha, 70, 78, 90)
            val cs = Math.cos(a).toFloat(); val sn = Math.sin(a).toFloat()
            canvas.drawLine(cx + cs * r * 0.42f, cy + sn * r * 0.42f, cx + cs * r * 0.86f, cy + sn * r * 0.86f, paint)
        }
    }
}

/** iOS 4 segmented control. */
class SegmentedView(context: Context, scale: Float, labels: List<String>) : View(context) {
    private val d = resources.displayMetrics.density
    private val s = scale * d
    private val tp = TextPainter()
    val labels: List<String> = labels
    var selected: Int = 0
        set(value) { field = value.coerceIn(0, labels.size - 1); invalidate() }
    var onSelect: ((Int) -> Unit)? = null
    private val segH = 30f * s
    private val padV = 7f * s
    private val padH = 9f * s
    private val tapSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f

    init { isClickable = true }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (segH + padV * 2).roundToInt())
    }

    private fun left(w: Float): Float = padH
    private fun right(w: Float): Float = w - padH

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val top = padV
        val rect = RectF(left(w), top, right(w), top + segH)
        val r = 8f * s
        val track = Paint(Paint.ANTI_ALIAS_FLAG)
        track.shader = LinearGradient(0f, rect.top, 0f, rect.bottom, intArrayOf(0xFFEDEFF2.toInt(), 0xFFD3D7DD.toInt()), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, r, r, track)
        canvas.drawRoundRect(rect, r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f * s; color = 0xFF8B929C.toInt() })
        val n = labels.size
        if (n == 0) return
        val cell = rect.width() / n
        for (i in 0 until n) {
            val cr = RectF(rect.left + i * cell + 2f * s, rect.top + 2f * s, rect.left + (i + 1) * cell - 2f * s, rect.bottom - 2f * s)
            if (i == selected) {
                DrawKit.drawPill(canvas, cr, radius = 6f * s)
                tp.draw(canvas, labels[i], cr.centerX(), cr.centerY() + 12.5f * s * 0.36f, 12.5f * s, Color.WHITE, true, Paint.Align.CENTER, 0.6f * s, cr.width() - 6f * s)
            } else {
                tp.draw(canvas, labels[i], cr.centerX(), cr.centerY() + 12.5f * s * 0.36f, 12.5f * s, 0xFF3C3C43.toInt(), true, Paint.Align.CENTER, 0f, cr.width() - 6f * s)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = event.x; downY = event.y; return true }
            MotionEvent.ACTION_UP -> {
                if (abs(event.x - downX) <= tapSlop && abs(event.y - downY) <= tapSlop && event.y <= height) {
                    val rectLeft = left(width.toFloat()); val cell = (right(width.toFloat()) - rectLeft) / labels.size
                    val idx = ((event.x - rectLeft) / cell).toInt().coerceIn(0, labels.size - 1)
                    if (idx != selected) {
                        performClick()
                        selected = idx
                        onSelect?.invoke(idx)
                    }
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> return true
        }
        return super.onTouchEvent(event)
    }
}

/** Non-scrolling category table that lives inside a ScrollView. */
class CategoryRowsView(context: Context, private val scale: Float) : View(context) {
    private val d = resources.displayMetrics.density
    private val s = scale * d
    private val tp = TextPainter()
    private val rowH = 46f * s
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sep = Paint().apply { color = 0xFFB8BEC7.toInt() }

    var rows: List<Pair<String, Int>> = emptyList()
        set(value) { field = value; requestLayout(); invalidate() }
    var onCategory: ((String) -> Unit)? = null

    private var pressed = -1
    private var downY = 0f
    private var downX = 0f

    init { setWillNotDraw(false) }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (rows.size * rowH).roundToInt().coerceAtLeast(1))
    }

    private fun indexAt(y: Float): Int {
        val i = (y / rowH).toInt()
        return if (i in rows.indices) i else -1
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        for (i in rows.indices) {
            val top = i * rowH; val bottom = top + rowH
            val isPressed = i == pressed
            if (isPressed) fill.shader = LinearGradient(0f, top, 0f, bottom, intArrayOf(0xFF2F86E8.toInt(), 0xFF0B62CC.toInt()), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
            else fill.shader = LinearGradient(0f, top, 0f, bottom, intArrayOf(VTheme.cellTop, VTheme.cellBottom), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, top, w, bottom, fill)
            val tile = RectF(10f * s, top + (rowH - 28f * s) / 2f, 10f * s + 28f * s, top + (rowH + 28f * s) / 2f)
            DrawKit.drawPill(canvas, tile, pressed = isPressed, radius = 6f * s)
            Glyphs.draw(canvas, "folder", tile.centerX(), tile.centerY(), 15f * s, 0xFFFFFFFF.toInt(), 1.8f * s)
            val count = rows[i].second.toString()
            tp.draw(canvas, count, w - 26f * s, top + rowH / 2f + 12f * s * 0.36f, 12.5f * s,
                if (isPressed) 0xFFE0E8F5.toInt() else 0xFF6B7078.toInt(), false, Paint.Align.RIGHT)
            tp.draw(canvas, rows[i].first, 48f * s, top + rowH / 2f + 15.5f * s * 0.36f, 15.5f * s,
                if (isPressed) Color.WHITE else VTheme.label, true, Paint.Align.LEFT, 0f, w - 48f * s - 52f * s)
            Glyphs.draw(canvas, "chevron", w - 15f * s, top + rowH / 2f, 11f * s, if (isPressed) Color.WHITE else 0xFF8B9098.toInt(), 2f * s)
            canvas.drawRect(48f * s, bottom - 1f, w, bottom, sep)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downY = event.y; downX = event.x
                pressed = indexAt(event.y)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (pressed >= 0 && (abs(event.y - downY) > touchSlop || abs(event.x - downX) > touchSlop)) {
                    pressed = -1; invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val p = pressed; pressed = -1; invalidate()
                if (p in rows.indices && event.y >= 0f && event.y <= height) {
                    performClick()
                    onCategory?.invoke(rows[p].first)
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> { pressed = -1; invalidate(); return true }
        }
        return super.onTouchEvent(event)
    }
}

/** Horizontally draggable strip of category chips used on the Featured tab. */
class CategoryStripView(context: Context, private val scale: Float) : View(context) {
    private val d = resources.displayMetrics.density
    private val s = scale * d
    private val tp = TextPainter()
    private val chipH = 32f * s
    private val padV = 9f * s
    private val padH = 9f * s
    private val gap = 8f * s
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f * s }

    var rows: List<Pair<String, Int>> = emptyList()
        set(value) { field = value; labels = value.map { "${it.first} (${it.second})" }; widths = labels.map { tp.measure(it, 12.5f * s, true) + 26f * s }; scrollX = 0f; clamp(); invalidate() }
    var onCategory: ((String) -> Unit)? = null

    private var labels: List<String> = emptyList()
    private var widths: List<Float> = emptyList()
    private var scrollX = 0f
    private var pressedIndex = -1
    private var pressedScroll = 0f
    private var dragging = false
    private var downX = 0f
    private var lastX = 0f

    init { setWillNotDraw(false); isClickable = true }

    private fun totalWidth(): Float {
        var t = padH
        for (w in widths) t += w + gap
        return t + padH - gap
    }

    private fun maxScroll(): Float = max(0f, totalWidth() - width.toFloat())

    private fun clamp() {
        val m = maxScroll()
        if (scrollX > m) scrollX = m
        if (scrollX < 0f) scrollX = 0f
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (chipH + padV * 2).roundToInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        clamp()
    }

    private fun chipRect(i: Int): RectF {
        var x = padH
        for (j in 0 until i) x += widths[j] + gap
        return RectF(x - scrollX, padV, x - scrollX + widths[i], padV + chipH)
    }

    private fun indexAt(x: Float): Int {
        var left = padH
        for (i in widths.indices) {
            val l = left - scrollX; val r = l + widths[i]
            if (x >= l && x <= r) return i
            left += widths[i] + gap
        }
        return -1
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        for (i in labels.indices) {
            val r = chipRect(i)
            if (r.right < 0f || r.left > w) continue
            val pressed = i == pressedIndex && !dragging
            fill.shader = if (pressed) LinearGradient(0f, r.top, 0f, r.bottom, intArrayOf(0xFF2F86E8.toInt(), 0xFF0B62CC.toInt()), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
            else LinearGradient(0f, r.top, 0f, r.bottom, intArrayOf(0xFFFFFFFF.toInt(), 0xFFE6E9ED.toInt(), 0xFFCFD4DB.toInt()), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            canvas.drawRoundRect(r, chipH / 2f, chipH / 2f, fill)
            stroke.color = if (pressed) 0xFF1D4C92.toInt() else 0xFF8A919B.toInt()
            canvas.drawRoundRect(r, chipH / 2f, chipH / 2f, stroke)
            tp.draw(canvas, labels[i], r.centerX(), r.centerY() + 12.5f * s * 0.36f, 12.5f * s,
                if (pressed) Color.WHITE else 0xFF234E8C.toInt(), true, Paint.Align.CENTER, 0f, r.width() - 10f * s)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (labels.isEmpty()) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x; lastX = event.x; dragging = false
                pressedIndex = indexAt(event.x); pressedScroll = scrollX
                invalidate(); return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - lastX
                if (!dragging && abs(event.x - downX) > touchSlop) { dragging = true; pressedIndex = -1 }
                if (dragging) { scrollX -= dx; clamp() }
                lastX = event.x
                invalidate(); return true
            }
            MotionEvent.ACTION_UP -> {
                val p = pressedIndex
                val wasDragging = dragging
                pressedIndex = -1; dragging = false
                if (!wasDragging && p in labels.indices && event.y >= 0f && event.y <= height) {
                    performClick(); onCategory?.invoke(rows[p].first)
                }
                invalidate(); return true
            }
            MotionEvent.ACTION_CANCEL -> { pressedIndex = -1; dragging = false; invalidate(); return true }
        }
        return super.onTouchEvent(event)
    }
}

/**
 * Rotating featured card: deterministic pick of real catalog apps, auto-advances every 6 s,
 * supports swipe left/right and tap to open the detail page.
 */
class HeroView(
    context: Context,
    private val scale: Float,
    private val icons: IconLoader,
    private val repoUrl: () -> String
) : View(context) {
    private val d = resources.displayMetrics.density
    private val s = scale * d
    private val tp = TextPainter()
    private val handler = Handler(Looper.getMainLooper())
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val onIcon: (Bitmap?) -> Unit = { invalidate() }
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gloss = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private var apps: List<StoreApp> = emptyList()
    private var index = 0
    private var downX = 0f; private var downY = 0f; private var dragging = false
    private var autoScheduled = false

    var onOpen: ((StoreApp) -> Unit)? = null

    private val autoTask = object : Runnable {
        override fun run() {
            autoScheduled = false
            if (apps.size > 1) { index = (index + 1) % apps.size; invalidate() }
            scheduleAuto()
        }
    }

    init { setWillNotDraw(false); isClickable = true }

    fun setApps(list: List<StoreApp>) {
        apps = list
        index = 0
        invalidate()
    }

    private fun scheduleAuto() {
        if (autoScheduled || apps.size <= 1) return
        autoScheduled = true
        handler.postDelayed(autoTask, 6000L)
    }

    private fun cancelAuto() {
        handler.removeCallbacks(autoTask)
        autoScheduled = false
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); scheduleAuto() }
    override fun onDetachedFromWindow() { cancelAuto(); super.onDetachedFromWindow() }

    private fun cardH(): Float = 178f * s
    private fun dotsH(): Float = 22f * s

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (cardH() + dotsH()).roundToInt())
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val card = RectF(9f * s, 8f * s, w - 9f * s, cardH() - 2f * s)
        val radius = 12f * s
        val app = apps.getOrNull(index)
        bg.shader = LinearGradient(0f, card.top, 0f, card.bottom,
            intArrayOf(0xFF6F8FBA.toInt(), 0xFF3E5F8E.toInt(), 0xFF243F66.toInt()),
            floatArrayOf(0f, 0.52f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(card, radius, radius, bg)
        val save = canvas.save()
        canvas.clipPath(Ui.roundedPath(card.left, card.top, card.right, card.bottom, radius))
        gloss.shader = LinearGradient(0f, card.top, 0f, card.top + card.height() * 0.5f, 0x55FFFFFF, 0x08FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawRect(card.left, card.top, card.right, card.top + card.height() * 0.5f, gloss)
        canvas.restoreToCount(save)
        stroke.strokeWidth = 1f * s; stroke.color = 0xFF1C3354.toInt()
        canvas.drawRoundRect(card, radius, radius, stroke)

        if (app == null) {
            tp.draw(canvas, "No featured apps available", card.centerX(), card.centerY(), 14f * s, 0xFFE0E8F5.toInt(), true, Paint.Align.CENTER)
            return
        }

        // Icon on the right.
        val iconSize = 80f * s
        val iconRect = RectF(card.right - 14f * s - iconSize, card.top + (card.height() - iconSize) / 2f - 4f * s,
            card.right - 14f * s, card.top + (card.height() + iconSize) / 2f - 4f * s)
        val repo = repoUrl()
        val url = RepoUrls.iconUrl(repo, app)
        val bmp = icons.peekIcon(url)
        if (bmp != null) DrawKit.drawIcon(canvas, bmp, iconRect, 15f * s)
        else {
            DrawKit.drawMonogram(canvas, tp, app.monogram, app.packageName, iconRect, 15f * s)
            if (url != null) icons.requestIcon(repo, app, (iconSize * 1.5f).roundToInt(), onIcon)
        }

        // Text block on the left.
        val textX = card.left + 14f * s
        val textW = iconRect.left - 12f * s - textX
        tp.draw(canvas, "FEATURED · ${app.primaryCategory.uppercase()}", textX, card.top + 22f * s, 10f * s, 0xFFC9DCF3.toInt(), true,
            Paint.Align.LEFT, 0f, textW, 0.8f * s)
        tp.draw(canvas, app.name, textX, card.top + 46f * s, 19f * s, Color.WHITE, true, Paint.Align.LEFT, 1f * s, textW)
        tp.drawWrapped(canvas, app.summary.ifBlank { "No summary provided." }, textX, card.top + 67f * s, textW, 12.5f * s, 16.5f * s,
            0xFFE6EEF9.toInt(), false, 3)
        // Small glossy "View" pill.
        val pill = RectF(textX, card.bottom - 38f * s, textX + 62f * s, card.bottom - 12f * s)
        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        pillPaint.shader = LinearGradient(0f, pill.top, 0f, pill.bottom, intArrayOf(0xFFFFFFFF.toInt(), 0xFFDCE3EC.toInt()), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(pill, pill.height() / 2f, pill.height() / 2f, pillPaint)
        stroke.strokeWidth = 1f * s; stroke.color = 0xAA1C3354.toInt()
        canvas.drawRoundRect(pill, pill.height() / 2f, pill.height() / 2f, stroke)
        tp.draw(canvas, "View", pill.centerX(), pill.centerY() + 12.5f * s * 0.36f, 12.5f * s, 0xFF1F3F6B.toInt(), true, Paint.Align.CENTER)

        // Page dots.
        val n = apps.size
        if (n > 1) {
            val spacing = 13f * s
            val total = (n - 1) * spacing
            var x = w / 2f - total / 2f
            val cy = cardH() + 8f * s
            for (i in 0 until n) {
                val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (i == index) 0xFF2F6FD8.toInt() else 0xFFB4BCC8.toInt() }
                canvas.drawCircle(x, cy, 3.2f * s, dot)
                x += spacing
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (apps.isEmpty()) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x; downY = event.y; dragging = false
                cancelAuto()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(event.x - downX) > touchSlop && abs(event.x - downX) > abs(event.y - downY)) dragging = true
                return true
            }
            MotionEvent.ACTION_UP -> {
                val dx = event.x - downX
                val wasDragging = dragging
                dragging = false
                if (!wasDragging) {
                    if (event.y <= cardH() + dotsH()) {
                        performClick()
                        if (event.y > cardH() && apps.size > 1) {
                            val n = apps.size
                            val step = 13f * s
                            val startX = width / 2f - (n - 1) * step / 2f
                            val tapped = ((event.x - startX) / step).roundToInt().coerceIn(0, n - 1)
                            if (abs(event.x - (startX + tapped * step)) <= 12f * s) index = tapped
                        } else {
                            apps.getOrNull(index)?.let { onOpen?.invoke(it) }
                        }
                    }
                } else if (dx < -width * 0.18f) {
                    index = (index + 1) % apps.size
                } else if (dx > width * 0.18f) {
                    index = (index - 1 + apps.size) % apps.size
                }
                invalidate()
                scheduleAuto()
                return true
            }
            MotionEvent.ACTION_CANCEL -> { dragging = false; scheduleAuto(); return true }
        }
        return super.onTouchEvent(event)
    }
}

/** Rounded iOS-style panel background for a LinearLayout (detail header etc.). */
fun panelBackground(context: Context, scale: Float, radiusPt: Float = 10f): android.graphics.drawable.GradientDrawable {
    val d = context.resources.displayMetrics.density
    return android.graphics.drawable.GradientDrawable(
        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(VTheme.cellTop, VTheme.cellBottom)
    ).apply {
        cornerRadius = radiusPt * scale * d
        setStroke(max(1, (1f * d).toInt()), 0xFF8B919A.toInt())
    }
}

/** Thin pinstripe-styled section header bar used above embedded lists. */
fun sectionHeaderView(context: Context, scale: Float, text: String): android.widget.TextView {
    val d = context.resources.displayMetrics.density
    return android.widget.TextView(context).apply {
        this.text = text
        setTextColor(0xFF2E3A4E.toInt())
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 13.5f * scale * d)
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        setShadowLayer(0.6f * d, 0f, 1f * d, 0x88FFFFFF.toInt())
        gravity = android.view.Gravity.CENTER_VERTICAL
        setPadding((12f * scale * d).roundToInt(), (8f * scale * d).roundToInt(), (12f * scale * d).roundToInt(), (8f * scale * d).roundToInt())
        background = object : android.graphics.drawable.Drawable() {
            private val bg = Paint().apply { color = 0xFFC7CFD8.toInt() }
            private val dark = Paint().apply { color = 0x16000000; strokeWidth = max(1f, 1f * d) }
            private val light = Paint().apply { color = 0x30FFFFFF; strokeWidth = max(1f, 1f * d) }
            private val shade = Paint()
            override fun draw(canvas: Canvas) {
                val b = bounds
                canvas.drawRect(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), bg)
                val step = 7f * d
                var x = b.left + 2f * d
                while (x < b.right) {
                    canvas.drawLine(x, b.top.toFloat(), x, b.bottom.toFloat(), light)
                    canvas.drawLine(x + step * 0.42f, b.top.toFloat(), x + step * 0.42f, b.bottom.toFloat(), dark)
                    x += step
                }
                shade.shader = LinearGradient(0f, b.top.toFloat(), 0f, b.bottom.toFloat(), intArrayOf(0x22FFFFFF, 0x00000000, 0x18000000), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
                canvas.drawRect(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), shade)
            }
            override fun setAlpha(alpha: Int) {}
            override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
            @Deprecated("Deprecated in Java")
            override fun getOpacity(): Int = android.graphics.PixelFormat.OPAQUE
        }
    }
}
