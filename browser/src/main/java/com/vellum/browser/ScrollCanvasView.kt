package com.vellum.browser

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.OverScroller
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A custom-drawn view with built-in vertical drag scrolling and fling. Subclasses draw their
 * content in content coordinates (the canvas is already translated by -scrollY) and register
 * tappable regions through [hits] while drawing.
 */
abstract class ScrollCanvasView(context: Context) : View(context) {
    protected class Hit(val rect: RectF, val action: () -> Unit)

    protected var scrollY = 0f
        private set
    protected var maxScroll = 0f
    private var contentHeight = 0f

    /** Tap regions in content coordinates. Cleared at the start of every draw. */
    protected val hits = ArrayList<Hit>()

    private val scroller = OverScroller(context)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFling = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private val maxFling = ViewConfiguration.get(context).scaledMaximumFlingVelocity
    private var velocity: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private var dragging = false
    private var pressedIndex = -1

    init {
        setWillNotDraw(false)
        isClickable = true
    }

    /** Computes [contentHeight] and fills [hits]; called right before [onDrawContent]. */
    protected abstract fun layoutContent(width: Int, height: Int)

    /** Draws everything in content coordinates. */
    protected abstract fun onDrawContent(canvas: Canvas)

    protected fun setContentHeight(value: Float) {
        contentHeight = value
    }

    protected fun resetScroll() {
        scroller.forceFinished(true)
        scrollY = 0f
    }

    protected fun currentScroll(): Float = scrollY

    override fun onDraw(canvas: Canvas) {
        hits.clear()
        layoutContent(width, height)
        maxScroll = (contentHeight - height).coerceAtLeast(0f)
        if (scrollY > maxScroll) scrollY = maxScroll
        if (scrollY < 0f) scrollY = 0f
        canvas.save()
        canvas.translate(0f, -scrollY)
        onDrawContent(canvas)
        canvas.restore()
        drawScrollIndicator(canvas)
    }

    private fun drawScrollIndicator(canvas: Canvas) {
        if (maxScroll <= 1f || height <= 0) return
        val vh = height.toFloat()
        val barH = (vh * vh / (vh + maxScroll)).coerceAtLeast(28f * resources.displayMetrics.density)
        val y = (vh - barH) * (scrollY / maxScroll)
        val w = 3f * resources.displayMetrics.density
        canvas.drawRoundRect(RectF(width - w * 3f, y + 2f, width - w, y + barH - 2f), w, w,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66FFFFFF })
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                scroller.forceFinished(true)
                velocity?.recycle()
                velocity = VelocityTracker.obtain().also { it.addMovement(event) }
                downX = event.x
                downY = event.y
                lastY = event.y
                dragging = false
                val contentY = event.y + scrollY
                pressedIndex = hits.indexOfFirst { it.rect.contains(event.x, contentY) }
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(event)
                val dy = event.y - lastY
                val totalY = event.y - downY
                val totalX = event.x - downX
                if (!dragging && abs(totalY) > slop && abs(totalY) > abs(totalX)) {
                    dragging = true
                    pressedIndex = -1
                }
                if (dragging && maxScroll > 0f) {
                    scrollY = (scrollY - dy).coerceIn(0f, maxScroll)
                    invalidate()
                }
                lastY = event.y
                return true
            }
            MotionEvent.ACTION_UP -> {
                velocity?.addMovement(event)
                if (dragging) {
                    val vt = velocity
                    if (vt != null) {
                        vt.computeCurrentVelocity(1000, maxFling.toFloat())
                        val vy = vt.yVelocity
                        if (abs(vy) > minFling && maxScroll > 0f) {
                            scroller.fling(0, scrollY.roundToInt(), 0, (-vy).roundToInt(), 0, 0, 0, maxScroll.roundToInt())
                            postInvalidateOnAnimation()
                        }
                    }
                } else {
                    val idx = pressedIndex
                    val contentY = event.y + scrollY
                    if (idx >= 0 && idx < hits.size && hits[idx].rect.contains(event.x, contentY) &&
                        event.y >= 0f && event.y <= height.toFloat() && event.x >= 0f && event.x <= width.toFloat()
                    ) {
                        val action = hits[idx].action
                        pressedIndex = -1
                        performClick()
                        action.invoke()
                        velocity?.recycle()
                        velocity = null
                        dragging = false
                        invalidate()
                        return true
                    }
                }
                pressedIndex = -1
                dragging = false
                velocity?.recycle()
                velocity = null
                invalidate()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                pressedIndex = -1
                dragging = false
                velocity?.recycle()
                velocity = null
                invalidate()
                return true
            }
        }
        return true
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollY = scroller.currY.toFloat()
            postInvalidateOnAnimation()
        }
    }
}
