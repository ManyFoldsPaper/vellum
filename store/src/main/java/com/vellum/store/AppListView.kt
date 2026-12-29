package com.vellum.store

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.OverScroller
import com.vellum.design.TextPainter
import com.vellum.design.Ui
import com.vellum.design.VTheme
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** One row in an [AppListView]. [overline] is a short real-data caption (category, size, versions). */
class AppListRow(val app: StoreApp, val overline: String = "", val trailing: String? = null)

/**
 * Canvas-drawn, virtually scrolling list of apps. Only visible rows are painted and only
 * visible icons are requested, so lists of thousands of entries stay cheap (no per-row Views).
 */
class AppListView(
    context: Context,
    private val scale: Float,
    private val icons: IconLoader,
    private val repoUrl: () -> String
) : View(context) {

    var items: List<AppListRow> = emptyList()
        set(value) { field = value; clampScroll(); if (!scrollEnabled) requestLayout(); invalidate() }

    var onAppClick: ((StoreApp) -> Unit)? = null
    var onTrailingClick: ((StoreApp) -> Unit)? = null

    /** When false the list paints its full content height and lets a parent ScrollView scroll. */
    var scrollEnabled: Boolean = true
        set(value) { field = value; requestLayout() }

    var hasMore: Boolean = false
        set(value) { field = value; if (!scrollEnabled) requestLayout(); invalidate() }

    var loadMoreLabel: String = "Load more"
        set(value) { field = value; invalidate() }

    var onLoadMore: (() -> Unit)? = null

    var emptyTitle: String = ""
        set(value) { field = value; invalidate() }
    var emptySubtitle: String = ""
        set(value) { field = value; invalidate() }

    private val d = resources.displayMetrics.density
    private val s = scale * d
    private val tp = TextPainter()
    private val rowH = 62f * s
    private val footerH = 46f * s
    private val iconSize = 46f * s
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val scroller = OverScroller(context)
    private val onIcon: (Bitmap?) -> Unit = { invalidate() }

    private var scrollY = 0f
    private var pressedIndex = -1
    private var pressedFooter = false
    private var pressedTrailing = false
    private var dragging = false
    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private var velocity: VelocityTracker? = null
    private var flingScheduled = false

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sep = Paint().apply { color = 0xFFB8BEC7.toInt() }
    private val borderTop = Paint().apply { color = 0xFF9DA4AE.toInt() }

    private val flingTask = object : Runnable {
        override fun run() {
            flingScheduled = false
            if (!scroller.computeScrollOffset()) return
            scrollY = scroller.currY.toFloat()
            clampScroll()
            invalidate()
            if (!scroller.isFinished) scheduleFling()
        }
    }

    init {
        setWillNotDraw(false)
        if (scrollEnabled) isClickable = true
    }

    /** Tells the embedded variant to recompute its height after items/state changed. */
    fun requestHeight() = requestLayout()

    fun scrollToTop() {
        scroller.forceFinished(true)
        scrollY = 0f
        invalidate()
    }

    private fun scheduleFling() {
        if (!flingScheduled) { flingScheduled = true; postOnAnimation(flingTask) }
    }

    private fun contentHeight(): Float {
        val rows = items.size * rowH + (if (hasMore) footerH else 0f)
        return if (scrollEnabled) rows else max(rows, 1f)
    }

    private fun maxScroll(): Float = if (!scrollEnabled) 0f else max(0f, contentHeight() - height.toFloat())

    private fun clampScroll() {
        val m = maxScroll()
        if (scrollY > m) scrollY = m
        if (scrollY < 0f) scrollY = 0f
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        if (scrollEnabled) {
            setMeasuredDimension(w, MeasureSpec.getSize(heightMeasureSpec))
        } else {
            setMeasuredDimension(w, contentHeight().roundToInt().coerceAtLeast(1))
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        clampScroll()
    }

    override fun onDetachedFromWindow() {
        scroller.forceFinished(true)
        removeCallbacks(flingTask)
        flingScheduled = false
        super.onDetachedFromWindow()
    }

    // ---------------------------------------------------------------------------------------
    // Touch
    // ---------------------------------------------------------------------------------------

    private fun indexAt(y: Float): Int {
        val contentY = y + scrollY
        if (contentY < 0f) return -1
        val idx = (contentY / rowH).toInt()
        if (idx < items.size) return idx
        if (hasMore && contentY < items.size * rowH + footerH) return items.size
        return -1
    }

    private fun trailingRect(w: Float, top: Float, text: String): RectF {
        val fs = 12.5f * s
        val tw = tp.measure(text, fs, true)
        val pw = max(58f * s, tw + 22f * s)
        val ph = 28f * s
        val right = w - 9f * s
        return RectF(right - pw, top + (rowH - ph) / 2f, right, top + (rowH + ph) / 2f)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (items.isEmpty() && !hasMore) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x; downY = event.y; lastY = event.y
                dragging = false
                scroller.forceFinished(true)
                val idx = indexAt(event.y)
                pressedIndex = idx
                pressedFooter = hasMore && idx == items.size
                pressedTrailing = false
                if (idx in items.indices) {
                    val row = items[idx]
                    if (row.trailing != null) {
                        val r = trailingRect(width.toFloat(), idx * rowH - scrollY, row.trailing!!)
                        pressedTrailing = event.x >= r.left - 6f * s && event.x <= r.right + 6f * s
                    }
                }
                velocity?.recycle()
                velocity = VelocityTracker.obtain().also { it.addMovement(event) }
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(event)
                val dy = event.y - lastY
                if (!dragging && (abs(event.y - downY) > touchSlop || abs(event.x - downX) > touchSlop)) {
                    dragging = true
                    pressedIndex = -1; pressedFooter = false; pressedTrailing = false
                    if (scrollEnabled) parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (dragging && scrollEnabled) {
                    scrollY -= dy
                    clampScroll()
                }
                lastY = event.y
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP -> {
                velocity?.addMovement(event)
                if (!dragging) {
                    val idx = pressedIndex
                    if (idx in items.indices && event.y >= 0f && event.y <= height.toFloat()) {
                        performClick()
                        val row = items[idx]
                        if (pressedTrailing && row.trailing != null) onTrailingClick?.invoke(row.app)
                        else onAppClick?.invoke(row.app)
                    } else if (pressedFooter && event.y >= 0f && event.y <= height.toFloat()) {
                        performClick()
                        onLoadMore?.invoke()
                    }
                } else if (scrollEnabled) {
                    val v = velocity
                    if (v != null) {
                        v.computeCurrentVelocity(1000)
                        val vy = v.yVelocity
                        if (abs(vy) > ViewConfiguration.get(context).scaledMinimumFlingVelocity) {
                            scroller.fling(0, scrollY.toInt(), 0, (-vy).toInt(), 0, 0, 0, maxScroll().toInt().coerceAtLeast(0))
                            scheduleFling()
                        }
                    }
                }
                velocity?.recycle(); velocity = null
                pressedIndex = -1; pressedFooter = false; pressedTrailing = false; dragging = false
                invalidate()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                velocity?.recycle(); velocity = null
                pressedIndex = -1; pressedFooter = false; pressedTrailing = false; dragging = false
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    // ---------------------------------------------------------------------------------------
    // Drawing
    // ---------------------------------------------------------------------------------------

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (items.isEmpty()) {
            if (!hasMore) { drawEmpty(canvas, w, h); return }
        }
        val first = floor(scrollY / rowH).toInt().coerceAtLeast(0)
        val last = min(items.size - 1, ceil((scrollY + h) / rowH).toInt())
        var i = first
        while (i <= last) {
            drawRow(canvas, w, i, i * rowH - scrollY)
            i++
        }
        if (hasMore) {
            val top = items.size * rowH - scrollY
            if (top < h && top + footerH > 0f) drawFooter(canvas, w, top)
        }
        if (scrollY > 0f) canvas.drawRect(0f, 0f, w, 1f * s, Paint().apply { color = 0x33000000 })
    }

    private fun drawEmpty(canvas: Canvas, w: Float, h: Float) {
        if (emptyTitle.isEmpty() && emptySubtitle.isEmpty()) return
        val cx = w / 2f
        var y = h * 0.40f
        if (emptyTitle.isNotEmpty()) {
            tp.draw(canvas, emptyTitle, cx, y, 17f * s, 0xFF3C3C43.toInt(), true, Paint.Align.CENTER, 0f, w - 40f * s)
            y += 24f * s
        }
        if (emptySubtitle.isNotEmpty()) {
            tp.drawWrapped(canvas, emptySubtitle, cx, y, w - 60f * s, 13f * s, 18f * s, 0xFF6B7078.toInt(), false, 6, Paint.Align.CENTER)
        }
    }

    private fun drawRow(canvas: Canvas, w: Float, index: Int, top: Float) {
        val row = items[index]
        val app = row.app
        val pressed = index == pressedIndex
        val bottom = top + rowH
        // Cell background.
        if (pressed) {
            fill.shader = LinearGradient(0f, top, 0f, bottom, intArrayOf(0xFF2F86E8.toInt(), 0xFF0B62CC.toInt()), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        } else {
            fill.shader = LinearGradient(0f, top, 0f, bottom, intArrayOf(VTheme.cellTop, VTheme.cellBottom), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, top, w, bottom, fill)

        // Icon or monogram.
        val iconLeft = 9f * s
        val iconTop = top + (rowH - iconSize) / 2f
        val iconRect = RectF(iconLeft, iconTop, iconLeft + iconSize, iconTop + iconSize)
        val repo = repoUrl()
        val url = RepoUrls.iconUrl(repo, app)
        val bmp = icons.peekIcon(url)
        if (bmp != null) {
            DrawKit.drawIcon(canvas, bmp, iconRect, 10f * s)
        } else {
            DrawKit.drawMonogram(canvas, tp, app.monogram, app.packageName, iconRect, 10f * s)
            if (url != null) icons.requestIcon(repo, app, (iconSize * 1.4f).roundToInt(), onIcon)
        }

        // Text column.
        val textX = 64f * s
        val nameColor = if (pressed) 0xFFFFFFFF.toInt() else VTheme.label
        val summaryColor = if (pressed) 0xFFE0E8F5.toInt() else 0xFF5C6169.toInt()
        val metaColor = if (pressed) 0xFFD6E4F7.toInt() else 0xFF345A8E.toInt()
        var right = w - 10f * s
        val trailing = row.trailing
        if (trailing != null) {
            val r = trailingRect(w, top, trailing)
            DrawKit.drawPill(canvas, r, pressed = pressedTrailing && pressed, green = trailing == "Open")
            val fs = 12.5f * s
            tp.draw(canvas, trailing, r.centerX(), r.centerY() + fs * 0.36f, fs, 0xFFFFFFFF.toInt(), true, Paint.Align.CENTER, 0.6f * s, maxWidth = r.width() - 8f * s)
            right = r.left - 8f * s
        }
        val maxW = (right - textX).coerceAtLeast(20f * s)
        tp.draw(canvas, app.name, textX, top + 19f * s, 15.5f * s, nameColor, true, Paint.Align.LEFT, 0f, maxW)
        tp.draw(canvas, app.summary.ifBlank { app.primaryCategory }, textX, top + 35.5f * s, 12.5f * s, summaryColor, false, Paint.Align.LEFT, 0f, maxW)
        if (row.overline.isNotEmpty()) {
            tp.draw(canvas, row.overline, textX, top + 50.5f * s, 10.5f * s, metaColor, true, Paint.Align.LEFT, 0f, maxW,
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL))
        }

        // Separator.
        canvas.drawRect(textX, bottom - 1f, w, bottom, sep)
    }

    private fun drawFooter(canvas: Canvas, w: Float, top: Float) {
        val bottom = top + footerH
        fill.shader = LinearGradient(0f, top, 0f, bottom,
            if (pressedFooter) intArrayOf(0xFF2F86E8.toInt(), 0xFF0B62CC.toInt())
            else intArrayOf(0xFFF0F2F5.toInt(), 0xFFDDE1E7.toInt()), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, top, w, bottom, fill)
        canvas.drawRect(0f, top, w, top + 1f, borderTop)
        val fs = 14f * s
        tp.draw(canvas, loadMoreLabel, w / 2f, top + footerH / 2f + fs * 0.36f, fs,
            if (pressedFooter) 0xFFFFFFFF.toInt() else 0xFF2A5C9E.toInt(), true, Paint.Align.CENTER, 0f, w - 24f * s)
        canvas.drawRect(0f, bottom - 1f, w, bottom, sep)
    }
}
