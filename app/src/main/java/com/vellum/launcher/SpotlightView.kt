package com.vellum.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import com.vellum.design.Glyphs
import com.vellum.design.IconEngine
import com.vellum.design.TextPainter
import com.vellum.design.Ui
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class SpotlightEntry(
    val type: String,          // "app" | "action"
    val id: String,
    val label: String,
    val sub: String,
    val builtinKey: String?,
    val versionCode: Long = 0L,
    val iconOverride: String? = null
)

class GlyphDrawable(
    private val glyph: String,
    sizePx: Int,
    private val color: Int,
    private val gloss: Boolean = false
) : Drawable() {
    private val size = sizePx

    override fun draw(canvas: Canvas) {
        val b = bounds
        val cx = b.left + (b.width() - size) / 2f + size / 2f
        val cy = b.top + (b.height() - size) / 2f + size / 2f
        if (gloss) {
            val r = RectF(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f)
            Ui.fillRoundGradient(canvas, r, size * 0.24f,
                intArrayOf(0xFFB9D3F5.toInt(), 0xFF4C82C8.toInt(), 0xFF1F4F94.toInt()), floatArrayOf(0f, .5f, 1f))
        }
        Glyphs.draw(canvas, glyph, cx, cy, size * 0.68f, color, size * 0.085f)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    override fun getIntrinsicWidth(): Int = size
    override fun getIntrinsicHeight(): Int = size
}

/** Spotlight overlay: slide-in search for installed applications and built-in actions. */
class SpotlightOverlay(context: Context) : FrameLayout(context) {
    var provider: ((String) -> List<SpotlightEntry>)? = null
    var onLaunch: ((SpotlightEntry) -> Unit)? = null
    var onDismiss: (() -> Unit)? = null

    private val d = resources.displayMetrics.density
    private val edit: EditText
    private val results: ResultsView
    private val handler = Handler(Looper.getMainLooper())
    private val animator = android.animation.ValueAnimator()

    init {
        visibility = GONE
        alpha = 0f
        setBackgroundColor(0xC8101216.toInt())
        clipChildren = false
        edit = EditText(context).apply {
            setSingleLine(true)
            hint = "Search Vellum"
            setTextColor(Color.BLACK)
            setHintTextColor(0xFF7C848F.toInt())
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 17f * d)
            setPadding((34f * d).roundToInt(), (9f * d).roundToInt(), (14f * d).roundToInt(), (9f * d).roundToInt())
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFFFFFFFF.toInt(), 0xFFE9ECF0.toInt())).apply {
                cornerRadius = 11f * d
                setStroke((1.2f * d).roundToInt(), 0xFF3B4656.toInt())
            }
            setCompoundDrawables(GlyphDrawable("search", (17f * d).roundToInt(), 0xFF59616C.toInt()), null, null, null)
            compoundDrawablePadding = (6f * d).roundToInt()
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH or android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            isSingleLine = true
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) { updateResults() }
            })
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
                    val first = results.first()
                    if (first != null) launch(first)
                    true
                } else false
            }
        }
        addView(edit, LayoutParams(LayoutParams.MATCH_PARENT, (42f * d).roundToInt()).apply {
            gravity = Gravity.TOP
            leftMargin = (10f * d).roundToInt(); rightMargin = (10f * d).roundToInt(); topMargin = (30f * d).roundToInt()
        })
        results = ResultsView(context)
        addView(results, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply {
            topMargin = ((30f + 42f + 10f) * d).roundToInt()
        })
        results.onPick = { launch(it) }
        results.onEmptyClick = { dismiss() }
        results.onScroll = { dy -> moveEditWithScroll(dy) }
    }

    private var lastScroll = 0
    private fun moveEditWithScroll(scroll: Int) {
        if (scroll == lastScroll) return
        lastScroll = scroll
        val base = (30f * d)
        edit.translationY = (-scroll.toFloat()).coerceAtLeast(-base + 4f * d + base).let { 0f }
        // Keep the field pinned at the top; results scroll beneath with a mask.
    }

    override fun onApplyWindowInsets(insets: android.view.WindowInsets): android.view.WindowInsets {
        @Suppress("DEPRECATION")
        val top = insets.systemWindowInsetTop
        @Suppress("DEPRECATION")
        val bottom = insets.systemWindowInsetBottom
        val lp = edit.layoutParams as LayoutParams
        val targetTop = top + (7f * d).roundToInt()
        if (lp.topMargin != targetTop) { lp.topMargin = targetTop; edit.layoutParams = lp }
        val rp = results.layoutParams as LayoutParams
        val targetRTop = targetTop + lp.height + (7f * d).roundToInt()
        if (rp.topMargin != targetRTop || rp.bottomMargin != bottom) {
            rp.topMargin = targetRTop; rp.bottomMargin = bottom; results.layoutParams = rp
        }
        return insets
    }

    fun show() {
        if (visibility == VISIBLE) return
        edit.setText("")
        lastScroll = 0
        updateResults()
        visibility = VISIBLE
        translationX = -width * 0.12f
        edit.translationY = 0f
        animator.cancel()
        animator.setFloatValues(0f, 1f)
        animator.duration = if (VellumPrefsAccess.reduceMotion(context)) 1L else 220L
        animator.interpolator = android.view.animation.DecelerateInterpolator(2.0f)
        animator.addUpdateListener {
            val f = it.animatedValue as Float
            alpha = f
            translationX = -(1f - f) * width * 0.12f
        }
        animator.start()
        edit.requestFocus()
        handler.postDelayed({
            try {
                val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT)
            } catch (_: Throwable) {}
        }, 180L)
    }

    fun dismiss(): Boolean {
        if (visibility != VISIBLE) return false
        hideKeyboard()
        animator.cancel()
        animator.setFloatValues(alpha, 0f)
        animator.duration = 160L
        animator.addUpdateListener { alpha = it.animatedValue as Float }
        animator.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) {
                visibility = GONE
                animator.removeAllListeners(); animator.removeAllUpdateListeners()
            }
        })
        animator.start()
        onDismiss?.invoke()
        return true
    }

    fun hideNow() {
        animator.cancel()
        hideKeyboard()
        visibility = GONE
        alpha = 0f
    }

    private fun hideKeyboard() {
        try {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(edit.windowToken, 0)
        } catch (_: Throwable) {}
        edit.clearFocus()
    }

    private fun updateResults() {
        val q = edit.text?.toString()?.trim().orEmpty()
        results.setEntries(provider?.invoke(q) ?: emptyList(), q)
    }

    private fun launch(e: SpotlightEntry) {
        hideKeyboard()
        hideNow()
        onLaunch?.invoke(e)
    }

    private class ResultsView(context: Context) : View(context) {
        var onPick: ((SpotlightEntry) -> Unit)? = null
        var onEmptyClick: (() -> Unit)? = null
        var onScroll: ((Int) -> Unit)? = null
        private val d = resources.displayMetrics.density
        private val tp = TextPainter()
        private var entries: List<SpotlightEntry> = emptyList()
        private var query = ""
        private var scroll = 0f
        private var maxScroll = 0f
        private var downY = 0f
        private var lastY = 0f
        private var downX = 0f
        private var moved = false
        private var pressIndex = -1
        private val bmpPaint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        private val rowH get() = 52f * d

        init {
            isClickable = true
            setWillNotDraw(false)
        }

        fun setEntries(list: List<SpotlightEntry>, q: String) {
            entries = list; query = q; scroll = 0f; pressIndex = -1
            requestLayout(); invalidate()
        }

        fun first(): SpotlightEntry? = entries.firstOrNull()

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            val h = MeasureSpec.getSize(heightMeasureSpec)
            maxScroll = max(0f, entries.size * rowH - h + 10f * d)
            setMeasuredDimension(w, h)
        }

        private fun iconFor(e: SpotlightEntry): Bitmap {
            val px = (34f * d).roundToInt().let { ((it + 15) / 16 * 16).coerceIn(48, 192) }
            val key = e.iconOverride ?: e.builtinKey
            return if (key != null) IconEngine.getBuiltin(context, key, px)
            else IconEngine.getAppIcon(context, e.id.substringBefore('/'), e.id, e.versionCode, null, px, true)
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            if (entries.isEmpty()) {
                val msg = if (query.isEmpty()) "Type to search apps and actions" else "No Results for “$query”"
                tp.draw(canvas, msg, w / 2f, 58f * d, 16f * d, 0xCCFFFFFF.toInt(), true, android.graphics.Paint.Align.CENTER, 1f * d, w - 32f * d)
                tp.draw(canvas, "Apps, built-in actions and shortcuts appear here.", w / 2f, 82f * d, 12.5f * d, 0x99FFFFFF.toInt(), false, android.graphics.Paint.Align.CENTER, 0.6f * d, w - 32f * d)
                return
            }
            // Header like iOS Spotlight section label.
            val label = if (query.isEmpty()) "SUGGESTIONS" else "APPLICATIONS"
            val headerTop = 6f * d - scroll
            if (headerTop > -24f * d) {
                // Glass section strip.
                val r = RectF(0f, headerTop, w, headerTop + 24f * d)
                val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
                p.shader = android.graphics.LinearGradient(0f, r.top, 0f, r.bottom,
                    intArrayOf(0xD86A7380.toInt(), 0xE0434B57.toInt(), 0xE02B313A.toInt()), floatArrayOf(0f, .5f, 1f), android.graphics.Shader.TileMode.CLAMP)
                canvas.drawRect(r, p)
                canvas.drawRect(0f, r.bottom - 1f * d, w, r.bottom, android.graphics.Paint().apply { color = 0xFF000000.toInt() })
                tp.draw(canvas, label, 10f * d, headerTop + 16f * d, 11f * d, 0xFFDDE3EC.toInt(), true, android.graphics.Paint.Align.LEFT, 0.8f * d)
            }
            val listTop = 30f * d
            canvas.save()
            canvas.clipRect(0f, listTop - 2f * d, w, height.toFloat())
            val rowW = w - 12f * d
            for (i in entries.indices) {
                val y = listTop + i * rowH - scroll
                if (y + rowH < 0f || y > height) continue
                val e = entries[i]
                val pressed = i == pressIndex
                val r = RectF(6f * d, y, rowW + 6f * d, y + rowH - 2f * d)
                val bgColors = if (pressed) intArrayOf(0xFF3F7BD8.toInt(), 0xFF2356A8.toInt())
                    else intArrayOf(0xFFF4F6F9.toInt(), 0xFFE2E6EC.toInt(), 0xFFCFD5DE.toInt())
                canvas.drawRoundRect(r, 9f * d, 9f * d, android.graphics.Paint().apply { color = 0x55000000 })
                canvas.drawRoundRect(RectF(r.left, r.top, r.right, r.bottom - 1.2f * d), 9f * d, 9f * d, android.graphics.Paint().apply {
                    shader = android.graphics.LinearGradient(0f, r.top, 0f, r.bottom - 1.2f * d, bgColors,
                        if (pressed) floatArrayOf(0f, 1f) else floatArrayOf(0f, .55f, 1f), android.graphics.Shader.TileMode.CLAMP)
                })
                // border
                canvas.drawRoundRect(r, 9f * d, 9f * d, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    style = android.graphics.Paint.Style.STROKE; strokeWidth = 1f * d
                    color = if (pressed) 0xFF1C4482.toInt() else 0xFF8B929C.toInt()
                })
                // top gloss
                canvas.save(); canvas.clipPath(Ui.roundedPath(r.left, r.top, r.right, r.bottom, 9f * d))
                canvas.drawRect(r.left, r.top, r.right, r.top + r.height() * .5f,
                    android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        shader = android.graphics.LinearGradient(0f, r.top, 0f, r.top + r.height() * .5f, 0x66FFFFFF, 0x00FFFFFF, android.graphics.Shader.TileMode.CLAMP)
                    })
                canvas.restore()
                val iconSize = 34f * d
                val iconLeft = 18f * d
                val top = y + (rowH - 2f * d - iconSize) / 2f
                canvas.drawBitmap(iconFor(e), null, RectF(iconLeft, top, iconLeft + iconSize, top + iconSize), bmpPaint)
                val titleColor = if (pressed) Color.WHITE else 0xFF16191E.toInt()
                tp.draw(canvas, e.label, iconLeft + iconSize + 10f * d, y + (rowH - 2f * d) / 2f + 6.2f * d, 17f * d, titleColor, true,
                    android.graphics.Paint.Align.LEFT, if (pressed) 0f else 0.8f * d, rowW - iconSize - 40f * d)
                tp.draw(canvas, e.sub, rowW - 8f * d, y + (rowH - 2f * d) / 2f + 5.2f * d, 12f * d, if (pressed) 0xFFDCE7F7.toInt() else 0xFF6A727D.toInt(), false, android.graphics.Paint.Align.RIGHT, 0f, 80f * d)
                // Chevron
                Glyphs.draw(canvas, "chevron", rowW - 5f * d, y + (rowH - 2f * d) / 2f, 9f * d, if (pressed) 0xCCFFFFFF.toInt() else 0x99858C96.toInt(), 1.8f * d)
            }
            canvas.restore()
        }

        private fun indexAt(x: Float, y: Float): Int {
            if (y < 30f * d) return -1
            val i = ((y - 30f * d + scroll) / rowH).toInt()
            return if (i in entries.indices) i else -1
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = event.y; lastY = event.y; downX = event.x; moved = false
                    pressIndex = indexAt(event.x, event.y)
                    parent?.requestDisallowInterceptTouchEvent(true)
                    invalidate(); return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = event.y - lastY
                    val total = abs(event.y - downY)
                    if (total > 8f * d || abs(event.x - downX) > 8f * d) {
                        moved = true
                        if (pressIndex != -1) { pressIndex = -1; invalidate() }
                    }
                    if (moved) {
                        scroll = (scroll - dy).coerceIn(0f, maxScroll)
                        onScroll?.invoke(scroll.toInt())
                        invalidate()
                    }
                    lastY = event.y
                }
                MotionEvent.ACTION_UP -> {
                    val idx = pressIndex
                    pressIndex = -1; invalidate()
                    if (!moved && idx >= 0 && idx < entries.size) {
                        performClick(); onPick?.invoke(entries[idx])
                    } else if (!moved) onEmptyClick?.invoke()
                }
                MotionEvent.ACTION_CANCEL -> { pressIndex = -1; invalidate() }
            }
            return true
        }
    }
}

/** Tiny local reader so the overlay does not depend on activity internals. */
object VellumPrefsAccess {
    fun reduceMotion(context: Context): Boolean =
        !com.vellum.design.VellumPrefs.get(context).getBoolean(com.vellum.design.VellumPrefs.PAGE_ANIM, true)
}
