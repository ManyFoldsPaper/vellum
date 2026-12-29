package com.vellum.launcher

import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import com.vellum.design.Glyphs
import com.vellum.design.Passcode
import com.vellum.design.TextPainter
import com.vellum.design.Ui
import com.vellum.design.VellumPrefs
import com.vellum.design.VellumWallpapers
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * In-launcher lock experience (not a system keyguard replacement). It shows over the home
 * screen when the display turns off or the user chooses Lock in Quick Access.
 */
class LockView(context: Context) : View(context) {
    var onUnlocked: (() -> Unit)? = null

    private val d = resources.displayMetrics.density
    private val tp = TextPainter()
    private val prefs = VellumPrefs.get(context)
    private val handler = Handler(Looper.getMainLooper())
    private val timeFmt = SimpleDateFormat("H:mm", Locale.getDefault())
    private val dateFmt = SimpleDateFormat("EEEE, MMMM d", Locale.getDefault())

    private var W = 0; private var H = 0
    private var topInset = 0; private var bottomInset = 0
    private var mode = MODE_SLIDE
    private var slideProgress = 0f
    private var dragging = false
    private var dragOffsetX = 0f
    private var downX = 0f; private var downY = 0f
    private var slideAnim: ValueAnimator? = null

    private var entered = ""
    private var passError = false
    private var errorTime = 0L
    private var pressKey = -1
    private var pressStart = 0L

    private var batteryPct = 100
    private var charging = false
    private var clock = ""
    private var date = ""
    private var wallpaper: Drawable? = null
    private var fallbackBmp: Bitmap? = null
    private var shadePaint: Paint? = null
    private var receiver: BroadcastReceiver? = null
    private var isShown = false

    init {
        setWillNotDraw(false)
        isClickable = true
        isFocusable = true
    }

    private val ticker = object : Runnable {
        override fun run() {
            refreshClock()
            if (isShown) handler.postDelayed(this, 15_000L)
        }
    }

    private val battReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            i ?: return
            val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (level >= 0) batteryPct = (level * 100 / max(1, scale)).coerceIn(0, 100)
            val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
            invalidate()
        }
    }

    private fun refreshClock() {
        val now = Date()
        clock = timeFmt.format(now)
        date = dateFmt.format(now)
        invalidate()
    }

    @Suppress("DEPRECATION")
    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        val t = insets.systemWindowInsetTop
        val b = insets.systemWindowInsetBottom
        if (t != topInset || b != bottomInset) { topInset = t; bottomInset = b; invalidate() }
        return insets
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        W = w; H = h
        if (isShown) loadWallpaper()
        shadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, h.toFloat(),
                intArrayOf(0x22000000, 0x00000000, 0x22000000, 0xAA000000.toInt()),
                floatArrayOf(0f, .32f, .62f, 1f), Shader.TileMode.CLAMP)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val f = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        receiver = battReceiver
        val sticky = if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(battReceiver, f, Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(battReceiver, f)
        }
        sticky?.let { battReceiver.onReceive(context, it) }
    }

    override fun onDetachedFromWindow() {
        receiver?.let { try { context.unregisterReceiver(it) } catch (_: Throwable) {} }
        receiver = null
        handler.removeCallbacksAndMessages(null)
        slideAnim?.cancel()
        super.onDetachedFromWindow()
    }

    fun isLocked(): Boolean = isShown

    fun show() {
        if (isShown) return
        isShown = true
        visibility = VISIBLE
        mode = MODE_SLIDE
        slideProgress = 0f; entered = ""; passError = false; pressKey = -1
        refreshClock()
        loadWallpaper()
        translationY = 0f
        alpha = 0f
        animate().alpha(1f).setDuration(180L).start()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
        invalidate()
    }

    fun hide(unlocked: Boolean) {
        if (!isShown) return
        handler.removeCallbacks(ticker)
        if (unlocked) {
            isShown = false
            val h = H.coerceAtLeast(1).toFloat()
            animate().alpha(0f).translationY(-h * 0.06f).setDuration(240L)
                .setInterpolator(AccelerateInterpolator(1.6f))
                .withEndAction {
                    visibility = GONE
                    translationY = 0f
                    alpha = 1f
                }.start()
        } else {
            isShown = false
            animate().cancel()
            visibility = GONE
            alpha = 1f
        }
    }

    private fun loadWallpaper() {
        wallpaper = try { VellumWallpapers.systemWallpaper(context) } catch (_: Throwable) { null }
        if (wallpaper == null && W > 0 && H > 0) {
            val id = prefs.getString(VellumPrefs.WALLPAPER_ID, "droplets") ?: "droplets"
            fallbackBmp = VellumWallpapers.render(context, id, max(1, W / 2), max(1, H / 2))
        } else fallbackBmp = null
    }

    fun onBackPressed(): Boolean {
        if (!isShown) return false
        if (mode == MODE_PASSCODE) {
            mode = MODE_SLIDE; entered = ""; passError = false; invalidate(); return true
        }
        return true
    }

    // ---------------------------------------------------------------------------------------------
    // Drawing
    // ---------------------------------------------------------------------------------------------

    private fun clockCenterY(): Float = H * (if (H > W) 0.255f else 0.30f)
    private fun clockSize(): Float = min(W * (if (H > W) 0.27f else 0.16f), (if (W > 720 * d) 100f else 78f) * d)

    override fun onDraw(canvas: Canvas) {
        if (W == 0 || H == 0) return
        val w = W.toFloat(); val h = H.toFloat()
        val wp = wallpaper
        if (wp != null) {
            try { VellumWallpapers.drawCenterCrop(canvas, wp, W, H) } catch (_: Throwable) {
                canvas.drawColor(0xFF102030.toInt()); drawFallback(canvas)
            }
        } else drawFallback(canvas)
        shadePaint?.let { canvas.drawRect(0f, 0f, w, h, it) }

        // Soft glow behind the clock for legibility over any wallpaper.
        val glow = Paint(Paint.ANTI_ALIAS_FLAG)
        glow.shader = RadialGradient(w / 2f, clockCenterY(), w * 0.62f, 0x33000000, 0x00000000, Shader.TileMode.CLAMP)
        canvas.drawCircle(w / 2f, clockCenterY(), w * 0.62f, glow)

        // Big lock-screen clock (thin weight, like iOS 4).
        val cs = clockSize()
        val clockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt(); textSize = cs; textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            setShadowLayer(5f * d, 0f, 2f * d, 0x99000000.toInt())
        }
        canvas.drawText(clock, w / 2f, clockCenterY(), clockPaint)
        val ds = min(W * 0.052f, 22f * d)
        val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt(); textSize = ds; textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            setShadowLayer(3f * d, 0f, 1.5f * d, 0x99000000.toInt())
        }
        canvas.drawText(date, w / 2f, clockCenterY() + cs * 0.44f, datePaint)
        if (charging) {
            // Charging line under date.
            val bs = ds * 0.82f
            val label = "Charging  $batteryPct%"
            val cy = clockCenterY() + cs * 0.44f + ds * 1.55f
            val tw = tp.measure(label, bs, true)
            val total = tw + 20f * d
            val startX = w / 2f - total / 2f
            val bolt = Path().apply {
                moveTo(startX + 6f * d, cy - 6f * d); lineTo(startX - 1f * d, cy + 1f * d); lineTo(startX + 3.4f * d, cy + 1f * d)
                lineTo(startX + 1.2f * d, cy + 7f * d); lineTo(startX + 8f * d, cy - 0.5f * d); lineTo(startX + 3.6f * d, cy - 0.5f * d); close()
            }
            canvas.drawPath(bolt, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() })
            tp.draw(canvas, label, startX + 18f * d, cy + bs * 0.34f, bs, 0xFFFFFFFF.toInt(), true, Paint.Align.LEFT, 1.2f * d)
        }

        if (mode == MODE_PASSCODE) drawPasscode(canvas, w, h) else drawSlide(canvas, w, h)

        // "Not the real keyguard" note is placed only in settings; lock stays clean.
    }

    private fun drawFallback(canvas: Canvas) {
        val bmp = fallbackBmp
        if (bmp != null) canvas.drawBitmap(bmp, null, RectF(0f, 0f, W.toFloat(), H.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
        else canvas.drawColor(0xFF1A2636.toInt())
    }

    private fun slideTrackRect(w: Float, h: Float): RectF {
        val tw = min(w * 0.86f, 430f * d)
        val th = 52f * d
        val bottom = h - bottomInset - 26f * d
        return RectF((w - tw) / 2f, bottom - th, (w + tw) / 2f, bottom)
    }

    private fun knobRect(track: RectF, progress: Float): RectF {
        val ks = track.height() - 6f * d
        val left = track.left + 3f * d + (track.width() - 6f * d - ks) * progress
        return RectF(left, track.top + 3f * d, left + ks, track.bottom - 3f * d)
    }

    private fun drawSlide(canvas: Canvas, w: Float, h: Float) {
        val track = slideTrackRect(w, h)
        val radius = track.height() / 2f
        // Track body.
        val body = Paint(Paint.ANTI_ALIAS_FLAG)
        body.shader = LinearGradient(0f, track.top, 0f, track.bottom,
            intArrayOf(0x77000000, 0x55000000, 0x88000000.toInt()), floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(track, radius, radius, body)
        canvas.drawRoundRect(track, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1.4f * d; color = 0x88FFFFFF.toInt()
        })
        canvas.save(); canvas.clipPath(Ui.roundedPath(track.left, track.top, track.right, track.bottom, radius))
        canvas.drawRect(track.left, track.top, track.right, track.top + track.height() * .5f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, track.top, 0f, track.top + track.height() * .5f, 0x33FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        })
        canvas.restore()

        // Text with moving shimmer.
        val fs = 19.5f * d
        val text = "slide to unlock"
        val textX = track.centerX() + track.height() * 0.15f
        val baseY = track.centerY() + fs * 0.34f
        val shimmer = (System.currentTimeMillis() % 3200L) / 3200f
        canvas.save(); canvas.clipPath(Ui.roundedPath(track.left, track.top, track.right, track.bottom, radius))
        val tpPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = fs; textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        canvas.drawText(text, textX, baseY, tpPaint.apply { color = 0x66000000; setShadowLayer(0f, 0f, 0f, 0) })
        val sx = track.left + (track.width() + 120f * d) * shimmer - 60f * d
        tpPaint.shader = LinearGradient(sx - 70f * d, 0f, sx + 70f * d, 0f,
            intArrayOf(0x66FFFFFF, 0xFFFFFFFF.toInt(), 0x66FFFFFF), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
        canvas.drawText(text, textX, baseY, tpPaint)
        canvas.restore()

        // Knob.
        val knob = knobRect(track, slideProgress)
        val kr = knob.height() / 2f
        val kx = knob.centerX(); val ky = knob.centerY()
        canvas.drawCircle(kx, ky + 1.5f * d, kr, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x77000000; setShadowLayer(5f * d, 0f, 2f * d, 0x99000000.toInt()) })
        val kp = Paint(Paint.ANTI_ALIAS_FLAG)
        kp.shader = LinearGradient(0f, knob.top, 0f, knob.bottom,
            intArrayOf(0xFFFFFFFF.toInt(), 0xFFF2F4F7.toInt(), 0xFFC6CCD4.toInt(), 0xFFE7EAEE.toInt()),
            floatArrayOf(0f, .45f, .80f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(kx, ky, kr, kp)
        canvas.drawCircle(kx, ky, kr, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f * d; color = 0xFF7E8792.toInt() })
        val pulse = 1f + 0.08f * kotlin.math.sin(System.currentTimeMillis() / 260.0).toFloat()
        Glyphs.draw(canvas, "forward", kx + 1.5f * d, ky, 20f * d * pulse, 0xFF5C6570.toInt(), 3.2f * d)
    }

    // ---------------------------------------------------------------------------------------------
    // Passcode keypad
    // ---------------------------------------------------------------------------------------------

    private data class Key(val label: String, val row: Int, val col: Int, val kind: Int) // 0 digit, 1 blank, 2 delete

    private val keys = listOf(
        Key("1", 0, 0, 0), Key("2", 0, 1, 0), Key("3", 0, 2, 0),
        Key("4", 1, 0, 0), Key("5", 1, 1, 0), Key("6", 1, 2, 0),
        Key("7", 2, 0, 0), Key("8", 2, 1, 0), Key("9", 2, 2, 0),
        Key("", 3, 0, 1), Key("0", 3, 1, 0), Key("del", 3, 2, 2)
    )

    private fun padGeom(w: Float, h: Float): FloatArray {
        // returns [cx0, gapX, cy0, gapY, radius]
        val availTop = h * 0.40f
        val availBottom = h - bottomInset - 12f * d
        val gapY = (availBottom - availTop) / 4f
        val cy0 = availTop + gapY / 2f
        val gapX = min(w * 0.245f, 94f * d)
        val radius = min(min(gapX * 0.42f, gapY * 0.38f), 37f * d)
        return floatArrayOf(w / 2f, gapX, cy0, gapY, radius)
    }

    private fun drawPasscode(canvas: Canvas, w: Float, h: Float) {
        val g = padGeom(w, h)
        val gapX = g[1]; val cy0 = g[2]; val gapY = g[3]; val r = g[4]

        // Dots.
        val dotsY = h * 0.345f
        val dotR = 7.5f * d
        val dotGap = 25f * d
        val shake = if (passError) kotlin.math.sin((System.currentTimeMillis() - errorTime) / 28.0).toFloat() * 9f * d * (1f - ((System.currentTimeMillis() - errorTime) / 380f).coerceIn(0f, 1f)) else 0f
        if (System.currentTimeMillis() - errorTime > 420L && passError) { passError = false; postInvalidateOnAnimation() }
        for (i in 0 until 4) {
            val cx = w / 2f + (i - 1.5f) * dotGap + shake
            val cy = dotsY
            val filled = i < entered.length
            val fillCol = if (passError) 0xFFFF5A4A.toInt() else 0xFFFFFFFF.toInt()
            if (filled) {
                canvas.drawCircle(cx, cy, dotR + 1.2f * d, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x88000000.toInt() })
                canvas.drawCircle(cx, cy, dotR, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillCol })
            } else {
                canvas.drawCircle(cx, cy, dotR, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE; strokeWidth = 1.8f * d; color = 0xCCFFFFFF.toInt()
                })
            }
        }
        tp.draw(canvas, if (passError) "Try again" else "Enter Passcode", w / 2f, dotsY + 44f * d, 16f * d,
            if (passError) 0xFFFFB0A8.toInt() else 0xFFFFFFFF.toInt(), true, Paint.Align.CENTER, 1.2f * d)

        // Keypad.
        for (key in keys) {
            if (key.kind == 1) continue
            val cx = w / 2f + (key.col - 1) * gapX
            val cy = cy0 + key.row * gapY
            val pressed = pressKey == keys.indexOf(key)
            val rect = RectF(cx - r, cy - r, cx + r, cy + r)
            // Outer glass disc.
            if (!pressed) {
                canvas.drawCircle(cx, cy + 1.5f * d, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000; setShadowLayer(4f * d, 0f, 2f * d, 0x88000000.toInt()) })
                canvas.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(cx, cy - r * 0.35f, r * 1.5f,
                        intArrayOf(0xCCFFFFFF.toInt(), 0x995B6572.toInt(), 0xCC262C35.toInt()),
                        floatArrayOf(0f, .62f, 1f), Shader.TileMode.CLAMP)
                })
                canvas.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE; strokeWidth = 1.2f * d; color = 0x99FFFFFF.toInt()
                })
                // Inner circle.
                canvas.drawCircle(cx, cy, r * 0.84f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE; strokeWidth = 1f * d; color = 0x44FFFFFF
                })
            } else {
                canvas.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(cx, cy - r * 0.3f, r * 1.6f,
                        intArrayOf(0xCC8A94A2.toInt(), 0xCC303741.toInt()),
                        floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
                })
            }
            if (key.kind == 0) {
                val fs = r * 1.02f
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFFFFFFFF.toInt(); textSize = fs; textAlign = Paint.Align.CENTER
                    typeface = Typeface.create("sans-serif", Typeface.NORMAL)
                    setShadowLayer(1.5f * d, 0f, 1f * d, 0xAA000000.toInt())
                }
                canvas.drawText(key.label, cx, cy + fs * 0.35f, p)
                if (key.label.length == 1 && key.label[0] in '2'..'9') {
                    val letters = when (key.label[0]) {
                        '2' -> "ABC"; '3' -> "DEF"; '4' -> "GHI"; '5' -> "JKL"; '6' -> "MNO"
                        '7' -> "PQRS"; '8' -> "TUV"; else -> "WXYZ"
                    }
                    val lfs = 8.5f * d
                    val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = 0xCCFFFFFF.toInt(); textSize = lfs; textAlign = Paint.Align.CENTER
                        typeface = Typeface.create("sans-serif", Typeface.BOLD); letterSpacing = 0.12f
                    }
                    canvas.drawText(letters, cx, cy + r * 0.56f, lp)
                }
            } else {
                // Delete key: backspace glyph.
                Glyphs.draw(canvas, "backspace", cx, cy, r * 0.78f, 0xFFFFFFFF.toInt(), 2.2f * d)
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Touch
    // ---------------------------------------------------------------------------------------------

    private val slop by lazy { android.view.ViewConfiguration.get(context).scaledTouchSlop.toFloat() }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isShown) return false
        if (mode == MODE_PASSCODE) return handlePasscodeTouch(event)
        val track = slideTrackRect(W.toFloat(), H.toFloat())
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val knob = knobRect(track, slideProgress)
                if (event.x >= knob.left - 16f * d && event.x <= knob.right + 16f * d && event.y >= track.top - 20f * d && event.y <= track.bottom + 20f * d) {
                    dragging = true; downX = event.x; dragOffsetX = event.x - knob.left
                    slideAnim?.cancel()
                } else if (event.y >= track.top - 10f * d && event.x >= track.left && event.x <= track.right && slideProgress < 0.05f) {
                    // Allow grabbing the track anywhere as a convenience.
                    dragging = true; downX = event.x; dragOffsetX = (event.x - track.left - 3f * d).coerceAtLeast(0f)
                    slideAnim?.cancel()
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragging) {
                    val ks = track.height() - 6f * d
                    val maxLeft = track.width() - 6f * d - ks
                    val left = (event.x - dragOffsetX - track.left - 3f * d).coerceIn(0f, maxLeft)
                    slideProgress = if (maxLeft <= 0f) 0f else left / maxLeft
                    if (slideProgress >= 0.985f) { slideProgress = 1f; dragging = false; completeSlide() }
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    dragging = false
                    if (slideProgress >= 0.62f) completeSlide() else animateSlideBack()
                }
                return true
            }
        }
        return true
    }

    private fun animateSlideBack() {
        slideAnim?.cancel()
        slideAnim = ValueAnimator.ofFloat(slideProgress, 0f).setDuration(240L)
        slideAnim?.interpolator = DecelerateInterpolator(1.6f)
        slideAnim?.addUpdateListener { slideProgress = it.animatedValue as Float; invalidate() }
        slideAnim?.start()
    }

    private fun animateSlideToComplete() {
        slideAnim?.cancel()
        slideAnim = ValueAnimator.ofFloat(slideProgress, 1f).setDuration(170L)
        slideAnim?.interpolator = DecelerateInterpolator(1.4f)
        slideAnim?.addUpdateListener { slideProgress = it.animatedValue as Float; invalidate() }
        slideAnim?.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) { completeSlide() }
        })
        slideAnim?.start()
    }

    private var completing = false
    private fun completeSlide() {
        if (completing) return
        if (Passcode.isEnabledLocal(context)) {
            mode = MODE_PASSCODE
            entered = ""; passError = false; slideProgress = 0f
            invalidate()
            return
        }
        completing = true
        slideProgress = 1f; invalidate()
        postDelayed({
            completing = false
            hide(unlocked = true)
            onUnlocked?.invoke()
        }, 140L)
    }

    private fun handlePasscodeTouch(event: MotionEvent): Boolean {
        val g = padGeom(W.toFloat(), H.toFloat())
        val gapX = g[1]; val cy0 = g[2]; val gapY = g[3]; val r = g[4]
        fun keyAt(x: Float, y: Float): Int {
            for ((i, key) in keys.withIndex()) {
                if (key.kind == 1) continue
                val cx = W / 2f + (key.col - 1) * gapX
                val cy = cy0 + key.row * gapY
                if (hypot((x - cx).toDouble(), (y - cy).toDouble()) <= r * 1.18) return i
            }
            return -1
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressKey = keyAt(event.x, event.y); pressStart = System.currentTimeMillis(); invalidate(); return true
            }
            MotionEvent.ACTION_MOVE -> {
                val k = keyAt(event.x, event.y)
                if (k != pressKey) { pressKey = k; invalidate() }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val idx = pressKey; pressKey = -1
                if (idx >= 0 && idx < keys.size) {
                    val key = keys[idx]
                    performClick()
                    if (key.kind == 0) onDigit(key.label) else if (key.kind == 2) { if (entered.isNotEmpty()) entered = entered.dropLast(1) }
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> { pressKey = -1; invalidate(); return true }
        }
        return true
    }

    private fun onDigit(d: String) {
        if (passError) { entered = ""; passError = false }
        if (entered.length >= 4) return
        entered += d
        if (entered.length == 4) {
            val code = entered
            postDelayed({
                if (Passcode.verifyLocal(context, code)) {
                    entered = ""; passError = false
                    hide(unlocked = true)
                    onUnlocked?.invoke()
                } else {
                    passError = true; errorTime = System.currentTimeMillis(); entered = ""
                    try { performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS) } catch (_: Throwable) {}
                    invalidate()
                }
            }, 90L)
        }
    }

    companion object {
        private const val MODE_SLIDE = 0
        private const val MODE_PASSCODE = 1
    }
}
