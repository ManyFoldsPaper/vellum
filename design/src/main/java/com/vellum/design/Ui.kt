package com.vellum.design

import android.app.Activity
import android.app.Dialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.telephony.TelephonyManager
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/** Reusable text renderer that avoids allocating Paint objects in onDraw. */
class TextPainter {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val regular: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    private val bold: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
    private val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    private fun configure(p: Paint, size: Float, color: Int, bold: Boolean, align: Paint.Align, letterSpacing: Float, typeface: Typeface?) {
        p.textSize = size
        p.color = color
        p.typeface = typeface ?: if (bold) this.bold else regular
        p.textAlign = align
        p.letterSpacing = letterSpacing
    }

    fun measure(text: String, size: Float, bold: Boolean = false, typeface: Typeface? = null): Float {
        configure(fill, size, Color.BLACK, bold, Paint.Align.LEFT, 0f, typeface)
        return fill.measureText(text)
    }

    fun ellipsize(text: String, size: Float, bold: Boolean, maxWidth: Float): String {
        configure(fill, size, Color.BLACK, bold, Paint.Align.LEFT, 0f, null)
        if (fill.measureText(text) <= maxWidth) return text
        var t = text
        while (t.isNotEmpty() && fill.measureText(t + "…") > maxWidth) t = t.dropLast(1)
        return t.trimEnd() + "…"
    }

    fun draw(
        c: Canvas, text: String, x: Float, baseline: Float, size: Float, color: Int,
        bold: Boolean = false, align: Paint.Align = Paint.Align.LEFT, shadowPx: Float = 0f,
        maxWidth: Float = 0f, letterSpacing: Float = 0f, typeface: Typeface? = null
    ) {
        if (text.isEmpty()) return
        configure(fill, size, color, bold, align, letterSpacing, typeface)
        var t = text
        if (maxWidth > 0f) {
            if (fill.measureText(t) > maxWidth) {
                while (t.isNotEmpty() && fill.measureText(t + "…") > maxWidth) t = t.dropLast(1)
                t = t.trimEnd() + "…"
            }
        }
        if (shadowPx > 0f) {
            shadow.textSize = size; shadow.typeface = fill.typeface; shadow.textAlign = align
            shadow.letterSpacing = letterSpacing; shadow.color = 0xB0000000.toInt()
            c.drawText(t, x, baseline + shadowPx, shadow)
        }
        c.drawText(t, x, baseline, fill)
    }

    fun drawWrapped(
        c: Canvas, text: String, x: Float, firstBaseline: Float, maxWidth: Float, size: Float,
        lineHeight: Float, color: Int, bold: Boolean = false, maxLines: Int = 100,
        align: Paint.Align = Paint.Align.LEFT, shadowPx: Float = 0f, typeface: Typeface? = null
    ): Float {
        val lines = wrap(text, size, maxWidth, bold, maxLines)
        var y = firstBaseline
        for (line in lines) {
            draw(c, line, x, y, size, color, bold, align, shadowPx, 0f, 0f, typeface)
            y += lineHeight
        }
        return y
    }

    fun wrap(text: String, size: Float, maxWidth: Float, bold: Boolean = false, maxLines: Int = 100): List<String> {
        configure(fill, size, Color.BLACK, bold, Paint.Align.LEFT, 0f, null)
        val out = ArrayList<String>()
        for (para in text.replace("\r", "").split("\n")) {
            if (para.isBlank()) { out.add(""); continue }
            val words = para.trim().split(Regex("\\s+"))
            var line = ""
            for (w in words) {
                val candidate = if (line.isEmpty()) w else "$line $w"
                if (fill.measureText(candidate) <= maxWidth || line.isEmpty()) {
                    line = candidate
                } else {
                    out.add(line); line = w
                }
            }
            if (line.isNotEmpty()) out.add(line)
        }
        if (out.size <= maxLines) return out
        val cut = ArrayList(out.subList(0, maxLines))
        var last = cut.last()
        while (last.isNotEmpty() && fill.measureText(last + "…") > maxWidth) last = last.dropLast(1)
        cut[maxLines - 1] = last.trimEnd() + "…"
        return cut
    }
}

object Ui {
    fun dp(context: Context, value: Float): Float = value * context.resources.displayMetrics.density
    fun dpInt(context: Context, value: Float): Int = dp(context, value).roundToInt()
    fun density(context: Context): Float = context.resources.displayMetrics.density
    fun screenWidthDp(context: Context): Float = context.resources.configuration.screenWidthDp.toFloat()
    fun screenHeightDp(context: Context): Float = context.resources.configuration.screenHeightDp.toFloat()

    @Suppress("DEPRECATION")
    fun edgeToEdge(activity: Activity) {
        val w = activity.window
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false)
        } else {
            w.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
        }
        w.statusBarColor = Color.TRANSPARENT
        w.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 28) {
            w.attributes = w.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        if (Build.VERSION.SDK_INT >= 29) {
            @Suppress("DEPRECATION")
            w.isStatusBarContrastEnforced = false
            @Suppress("DEPRECATION")
            w.isNavigationBarContrastEnforced = false
        }
    }

    fun roundedPath(l: Float, t: Float, r: Float, b: Float, rad: Float): Path =
        Path().apply { addRoundRect(RectF(l, t, r, b), rad, rad, Path.Direction.CW) }

    fun gradientPaint(rect: RectF, radius: Float, colors: IntArray, positions: FloatArray? = null): Paint {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, rect.top, 0f, rect.bottom, colors, positions, Shader.TileMode.CLAMP)
        return p
    }

    fun fillRoundGradient(c: Canvas, rect: RectF, radius: Float, colors: IntArray, positions: FloatArray? = null) {
        c.drawRoundRect(rect, radius, radius, gradientPaint(rect, radius, colors, positions))
    }

    fun tableGroupBackground(context: Context, scale: Float): GradientDrawable {
        val r = dp(context, 10f * scale)
        return GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(VTheme.cellTop, VTheme.cellBottom)).apply {
            cornerRadius = r
            setStroke(dpInt(context, 1f), 0x668B919A)
        }
    }

    fun pinstripe(context: Context, scale: Float): Drawable = PinstripeDrawable(dp(context, 28f * scale))

    class PinstripeDrawable(private val step: Float) : Drawable() {
        private val bg = Paint().apply { color = 0xFFC7CFD8.toInt() }
        private val dark = Paint().apply { color = 0x16000000; strokeWidth = 2f }
        private val light = Paint().apply { color = 0x30FFFFFF; strokeWidth = 2f }
        private val shade = Paint()
        override fun draw(canvas: Canvas) {
            val b = bounds
            canvas.drawRect(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), bg)
            var x = b.left + step * 0.25f
            while (x < b.right) {
                canvas.drawLine(x, b.top.toFloat(), x, b.bottom.toFloat(), light)
                canvas.drawLine(x + step * 0.42f, b.top.toFloat(), x + step * 0.42f, b.bottom.toFloat(), dark)
                x += step
            }
            shade.shader = LinearGradient(0f, b.top.toFloat(), 0f, b.bottom.toFloat(),
                intArrayOf(0x10FFFFFF, 0x00000000, 0x14000000), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
            canvas.drawRect(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), shade)
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.OPAQUE
    }

    fun toast(context: Context, text: String) {
        try {
            val tv = TextView(context)
            tv.text = text
            tv.setTextColor(Color.WHITE)
            tv.textSize = 14f
            tv.gravity = Gravity.CENTER
            tv.setPadding(dpInt(context, 18f), dpInt(context, 10f), dpInt(context, 18f), dpInt(context, 10f))
            tv.background = GradientDrawable().apply {
                cornerRadius = dp(context, 12f); setColor(0xE0000000.toInt()); setStroke(dpInt(context, 1f), 0x66FFFFFF)
            }
            val t = Toast(context.applicationContext)
            t.view = tv
            t.duration = Toast.LENGTH_SHORT
            t.show()
        } catch (_: Throwable) {
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        }
    }

    /** Small custom-drawn On/Off switch, modelled on the 79x27pt iOS 4 control. */
    fun drawSwitch(c: Canvas, ctx: Context, scale: Float, x: Float, cy: Float, on: Boolean) {
        val d = density(ctx)
        val w = dp(ctx, 74f * scale); val h = dp(ctx, 27f * scale)
        val r = RectF(x, cy - h / 2f, x + w, cy + h / 2f)
        val radius = h / 2f
        val track = Paint(Paint.ANTI_ALIAS_FLAG)
        if (on) {
            track.shader = LinearGradient(0f, r.top, 0f, r.bottom, intArrayOf(0xFF8FC0F5.toInt(), 0xFF3F7FD8.toInt(), 0xFF1B58B5.toInt()), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
        } else {
            track.shader = LinearGradient(0f, r.top, 0f, r.bottom, intArrayOf(0xFFFFFFFF.toInt(), 0xFFE2E5E9.toInt(), 0xFFC4C8CE.toInt()), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
        }
        c.drawRoundRect(r, radius, radius, track)
        // Inner border.
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = dp(ctx, 1f); color = if (on) 0xFF1D4C92.toInt() else 0xFF959AA2.toInt()
        }
        c.drawRoundRect(RectF(r.left + border.strokeWidth / 2, r.top + border.strokeWidth / 2, r.right - border.strokeWidth / 2, r.bottom - border.strokeWidth / 2), radius, radius, border)
        val tp = UI_TEXT
        val fs = dp(ctx, 11.5f * scale)
        if (on) {
            tp.draw(c, "ON", r.left + w * 0.27f, cy + fs * 0.36f, fs, Color.WHITE, true, Paint.Align.CENTER, dp(ctx, 0.8f))
        } else {
            tp.draw(c, "OFF", r.left + w * 0.70f, cy + fs * 0.36f, fs, 0xFF84888F.toInt(), true, Paint.Align.CENTER, 0f)
        }
        // Knob.
        val kr = h / 2f - dp(ctx, 2.5f)
        val kx = if (on) r.right - h / 2f else r.left + h / 2f
        val sh = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x44000000; setShadowLayer(dp(ctx, 2.5f), 0f, dp(ctx, 1.2f), 0x66000000) }
        c.drawCircle(kx, cy + dp(ctx, 0.5f), kr, sh)
        val knob = Paint(Paint.ANTI_ALIAS_FLAG)
        knob.shader = LinearGradient(0f, cy - kr, 0f, cy + kr, intArrayOf(0xFFFFFFFF.toInt(), 0xFFF3F4F6.toInt(), 0xFFD5D8DD.toInt()), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(kx, cy, kr, knob)
        c.drawCircle(kx, cy, kr, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(ctx, 0.8f); color = 0xFF8A8F97.toInt() })
    }

    val UI_TEXT = TextPainter()
}

// ------------------------------------------------------------------------------------------------
// Status bar
// ------------------------------------------------------------------------------------------------

class IosStatusBarView(context: Context) : View(context) {
    var scale = 1f
    private var topInset = 0
    private var batteryPct = 100
    private var charging = false
    private var wifi = false
    private var carrier = "No SIM"
    private val tp = TextPainter()
    private val timeFmt = SimpleDateFormat("h:mm a", Locale.US)
    private var barPaint: Paint? = null
    private var time = ""
    private var receiver: BroadcastReceiver? = null

    private val clockTick = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            time = timeFmt.format(Date())
            if (i?.action == Intent.ACTION_BATTERY_CHANGED) {
                val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scaleB = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                batteryPct = if (level >= 0) (level * 100 / scaleB.coerceAtLeast(1)) else 100
                val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
            }
            invalidate()
        }
    }

    init {
        setWillNotDraw(false)
        time = timeFmt.format(Date())
    }

    @Suppress("DEPRECATION")
    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        val t = insets.systemWindowInsetTop
        if (t != topInset) { topInset = t; requestLayout() }
        return insets
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val f = IntentFilter().apply { addAction(Intent.ACTION_TIME_TICK); addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED); addAction(Intent.ACTION_BATTERY_CHANGED) }
        receiver = clockTick
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(clockTick, f, Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(clockTick, f)
        }
        refreshRadio()
    }

    override fun onDetachedFromWindow() {
        receiver?.let { try { context.unregisterReceiver(it) } catch (_: Throwable) {} }
        receiver = null
        super.onDetachedFromWindow()
    }

    private fun refreshRadio() {
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val net = cm?.activeNetwork
            val caps = if (net != null) cm.getNetworkCapabilities(net) else null
            wifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        } catch (_: Throwable) { wifi = false }
        try {
            val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            val name = tm?.simOperatorName?.trim().orEmpty()
            carrier = when {
                !context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_TELEPHONY) -> "Vellum"
                name.isNotEmpty() -> name
                else -> "No SIM"
            }
        } catch (_: Throwable) { carrier = "No SIM" }
        invalidate()
    }

    private fun height(): Int {
        val d = context.resources.displayMetrics.density
        return max(topInset, (VTheme.STATUS_BAR_PT * scale * d).roundToInt())
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), height())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, h.toFloat(),
                intArrayOf(0xFF7B8794.toInt(), 0xFF3D4753.toInt(), 0xFF1B222B.toInt(), 0xFF04060A.toInt()),
                floatArrayOf(0f, .26f, .62f, 1f), Shader.TileMode.CLAMP)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val d = context.resources.displayMetrics.density
        val s = scale * d
        val bar = barPaint ?: Paint().also {
            barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(0xFF7B8794.toInt(), 0xFF3D4753.toInt(), 0xFF1B222B.toInt(), 0xFF04060A.toInt()), floatArrayOf(0f, .26f, .62f, 1f), Shader.TileMode.CLAMP)
            }
        }
        canvas.drawRect(0f, 0f, w, h, bar)
        // Gloss highlight near the top, signature of the iOS 4 black status bar.
        val gloss = Paint(Paint.ANTI_ALIAS_FLAG)
        gloss.shader = LinearGradient(0f, 0f, 0f, h * 0.5f, 0x33FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h * 0.5f, gloss)
        canvas.drawRect(0f, h - 1f, w, h, Paint().apply { color = 0xFF000000.toInt() })

        val cy = h / 2f + (if (topInset > 20 * scale * d) (20 * scale * d) / 2f else 0f) - (if (topInset > 20 * scale * d) h / 2f else 0f)
        // Time is always centered in the whole bar; on tall cutouts it remains in the safe bar center.
        val textY = h / 2f + 4.2f * s + (if (topInset > 20 * scale * d) 0f else 0f)
        val fs = 12.5f * s
        // Left: carrier, signal bars and Wi-Fi.
        var x = 5f * s
        val carrierMax = 56f * s
        val carrierW = minOf(tp.measure(carrier, fs, true), carrierMax)
        tp.draw(canvas, carrier, x, textY, fs, Color.WHITE, true, Paint.Align.LEFT, 0.8f * s, carrierMax)
        x += carrierW + 4.5f * s
        // Signal bars.
        for (i in 0 until 4) {
            val bh = (3f + i * 1.4f) * s
            val color = if (carrier == "No SIM") 0x66FFFFFF else 0xFFFFFFFF.toInt()
            canvas.drawRoundRect(RectF(x + i * 3.4f * s, cy + 4f * s - bh, x + i * 3.4f * s + 2.2f * s, cy + 4f * s), 0.5f * s, 0.5f * s, Paint().apply { this.color = color })
        }
        x += 17f * s
        if (wifi) Glyphs.draw(canvas, "wifi", x + 7f * s, cy - 0.5f * s, 13f * s, Color.WHITE, 1.6f * s)
        // Center: time.
        tp.draw(canvas, time, w / 2f, textY, fs, Color.WHITE, true, Paint.Align.CENTER, 0.8f * s)
        // Right: battery + percentage.
        val pct = "$batteryPct%"
        tp.draw(canvas, pct, w - 4f * s, textY, fs, Color.WHITE, true, Paint.Align.RIGHT, 0.8f * s)
        val pctW = tp.measure(pct, fs, true)
        val bx = w - 7f * s - pctW - 26f * s; val by = cy - 5.5f * s
        val bw = 23f * s; val bh = 11f * s
        val body = RectF(bx, by, bx + bw, by + bh)
        canvas.drawRoundRect(body, 2.5f * s, 2.5f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f * s; color = 0xCCFFFFFF.toInt() })
        canvas.drawRoundRect(RectF(bx + bw + 0.5f * s, cy - 2.2f * s, bx + bw + 2.3f * s, cy + 2.2f * s), 1f * s, 1f * s, Paint().apply { color = 0xCCFFFFFF.toInt() })
        val fillW = (bw - 3.5f * s) * (batteryPct / 100f).coerceIn(0f, 1f)
        if (fillW > 0f) {
            canvas.drawRoundRect(RectF(bx + 1.75f * s, by + 1.75f * s, bx + 1.75f * s + fillW, by + bh - 1.75f * s), 1.2f * s, 1.2f * s,
                Paint().apply { color = if (charging) 0xFF5BE05B.toInt() else Color.WHITE })
        }
        if (charging) {
            val bolt = Path().apply {
                moveTo(bx + bw * .58f, by + bh * .12f); lineTo(bx + bw * .32f, by + bh * .55f); lineTo(bx + bw * .50f, by + bh * .55f)
                lineTo(bx + bw * .42f, by + bh * .88f); lineTo(bx + bw * .70f, by + bh * .43f); lineTo(bx + bw * .51f, by + bh * .43f); close()
            }
            canvas.drawPath(bolt, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF143A14.toInt() })
        }
    }
}

// ------------------------------------------------------------------------------------------------
// Navigation bar
// ------------------------------------------------------------------------------------------------

class IosNavBar(context: Context) : View(context) {
    var scale = 1f
    var title: String = ""
        set(v) { field = v; invalidate() }
    private var backTitle: String = "Back"
    private var rightTitle: String? = null
    private var showBackButton = false
    var onBack: (() -> Unit)? = null
    var onRight: (() -> Unit)? = null
    private val tp = TextPainter()
    private var pressed: Int = 0
    private var barPaint: Paint? = null
    private var downX = 0f; private var downY = 0f
    private val d get() = resources.displayMetrics.density
    private val u get() = scale * d

    init { isClickable = true }

    fun setBack(label: String = "Back", visible: Boolean = true, action: (() -> Unit)? = null) {
        backTitle = label; showBackButton = visible; onBack = action; invalidate()
    }

    fun setBack(label: String = "Back", action: (() -> Unit)?) {
        backTitle = label; showBackButton = true; onBack = action; invalidate()
    }

    fun setRight(label: String?, action: (() -> Unit)?) {
        rightTitle = label; onRight = action; invalidate()
    }

    private fun heightPx(): Int = (VTheme.NAV_BAR_PT * scale * d).roundToInt()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), heightPx())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        // One continuous metallic-blue gradient, like the iOS 4 UINavigationBar. The previous
        // hard-edged gloss band has been removed: it created a harsh two-tone stripe through the title.
        barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, h.toFloat(),
                intArrayOf(0xFFBCC9DA.toInt(), 0xFFA6B9D1.toInt(), 0xFF8DA5C2.toInt(), 0xFF7892B1.toInt(), 0xFF6984A4.toInt(), 0xFF607A9A.toInt()),
                floatArrayOf(0f, .16f, .40f, .66f, .88f, 1f), Shader.TileMode.CLAMP)
        }
    }

    private fun buttonMetrics(label: String, extraSide: Float = 0f): FloatArray {
        // Returns [textWidth, buttonWidth, buttonHeight, top, textSize].
        val s = u
        val fs = 12.5f * s
        val tw = tp.measure(label, fs, true)
        val bh = 29f * s
        val bw = tw + 22f * s + extraSide
        return floatArrayOf(tw, bw, bh, 0f, fs)
    }

    private fun backGeometry(): FloatArray {
        val s = u
        val fs = 12.5f * s
        val tw = tp.measure(backTitle, fs, true)
        val bh = 29f * s
        val top = (height.toFloat() - bh) / 2f
        val left = 7f * s
        val tip = 12f * s
        val bw = tw + 24f * s + tip
        return floatArrayOf(left, top, bw, bh, tip, tw, fs)
    }

    private fun rightGeometry(): FloatArray {
        val s = u
        val rt = rightTitle ?: return FloatArray(0)
        val fs = 12.5f * s
        val tw = tp.measure(rt, fs, true)
        val bw = tw + 22f * s
        val bh = 29f * s
        val top = (height.toFloat() - bh) / 2f
        val right = width.toFloat() - 7f * s
        return floatArrayOf(right - bw, top, bw, bh, fs, tw)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val s = u
        val p = barPaint
        if (p != null) canvas.drawRect(0f, 0f, w, h, p)
        // Fine bevel: light hairline at the top, dark hairline at the bottom. No band across the middle.
        canvas.drawRect(0f, 0f, w, max(1f, 1f * s), Paint().apply { color = 0x66FFFFFF })
        canvas.drawRect(0f, max(0f, h - 1.2f * s), w, h, Paint().apply { color = 0x80000000.toInt() })
        canvas.drawRect(0f, 0f, w, 2.4f * s, Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, 2.4f * s, 0x33000000, 0x00000000, Shader.TileMode.CLAMP)
        })

        // Title: centred, white, bold, with the soft drop shadow of the period.
        val titleFs = 20f * s
        val sideReserve = 104f * s
        val titleMax = (w - sideReserve * 2f).coerceAtLeast(80f * s)
        tp.draw(canvas, title, w / 2f, h / 2f + titleFs * 0.35f, titleFs, Color.WHITE, true, Paint.Align.CENTER, 1.15f * s, titleMax)

        // Back button: pointed, glossy blue pill.
        if (showBackButton) {
            val g = backGeometry()
            val left = g[0]; val top = g[1]; val bw = g[2]; val bh = g[3]; val tip = g[4]; val tw = g[5]; val fs = g[6]
            val rad = 6f * s
            val path = Path().apply {
                moveTo(left, top + bh * .5f)
                lineTo(left + tip * .86f, top + 0.5f * s)
                lineTo(left + bw - rad, top)
                quadTo(left + bw, top, left + bw, top + rad)
                lineTo(left + bw, top + bh - rad)
                quadTo(left + bw, top + bh, left + bw - rad, top + bh)
                lineTo(left + tip * .86f, top + bh - 0.5f * s)
                close()
            }
            val press = pressed == 1
            val grad = Paint(Paint.ANTI_ALIAS_FLAG)
            grad.shader = LinearGradient(0f, top, 0f, top + bh,
                if (press) intArrayOf(0xFF376099.toInt(), 0xFF2A4E81.toInt())
                else intArrayOf(0xFFA8C8EF.toInt(), 0xFF7DA7DE.toInt(), 0xFF4E80C2.toInt(), 0xFF3C6EB1.toInt()),
                if (press) floatArrayOf(0f, 1f) else floatArrayOf(0f, .42f, .86f, 1f), Shader.TileMode.CLAMP)
            // Soft shadow under the button.
            canvas.save(); canvas.translate(0f, 0.8f * s)
            canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33000000 }); canvas.restore()
            canvas.drawPath(path, grad)
            canvas.save(); canvas.clipPath(path)
            if (!press) {
                glShader(canvas, left, top, left + bw, top + bh * .48f, 0x66FFFFFF, 0x00FFFFFF)
            }
            canvas.restore()
            canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = max(1f, 1f * s); color = 0xFF2A4B7D.toInt(); strokeJoin = Paint.Join.ROUND
            })
            tp.draw(canvas, backTitle, left + tip + (bw - tip) / 2f, top + bh / 2f + fs * 0.35f, fs, Color.WHITE, true, Paint.Align.CENTER, 0.8f * s)
        }

        // Right button: rounded glossy blue pill, inset evenly inside the bar.
        val rt = rightTitle
        if (!rt.isNullOrEmpty()) {
            val g = rightGeometry()
            val left = g[0]; val top = g[1]; val bw = g[2]; val bh = g[3]; val fs = g[4]
            val rad = 6f * s
            val rect = RectF(left, top, left + bw, top + bh)
            val press = pressed == 2
            val grad = Paint(Paint.ANTI_ALIAS_FLAG)
            grad.shader = LinearGradient(0f, top, 0f, top + bh,
                if (press) intArrayOf(0xFF376099.toInt(), 0xFF2A4E81.toInt())
                else intArrayOf(0xFFA8C8EF.toInt(), 0xFF7DA7DE.toInt(), 0xFF4E80C2.toInt(), 0xFF3C6EB1.toInt()),
                if (press) floatArrayOf(0f, 1f) else floatArrayOf(0f, .42f, .86f, 1f), Shader.TileMode.CLAMP)
            canvas.drawRoundRect(RectF(rect.left, rect.top + 0.8f * s, rect.right, rect.bottom + 0.8f * s), rad, rad, Paint().apply { color = 0x33000000 })
            canvas.drawRoundRect(rect, rad, rad, grad)
            canvas.save(); canvas.clipPath(Ui.roundedPath(rect.left, rect.top, rect.right, rect.bottom, rad))
            if (!press) glShader(canvas, rect.left, rect.top, rect.right, rect.top + bh * .48f, 0x66FFFFFF, 0x00FFFFFF)
            canvas.restore()
            canvas.drawRoundRect(RectF(rect.left + 0.5f * s, rect.top + 0.5f * s, rect.right - 0.5f * s, rect.bottom - 0.5f * s), rad, rad,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = max(1f, 1f * s); color = 0xFF2A4B7D.toInt() })
            tp.draw(canvas, rt, rect.centerX(), top + bh / 2f + fs * 0.35f, fs, Color.WHITE, true, Paint.Align.CENTER, 0.8f * s, bw - 8f * s)
        }
    }

    /** Small helper for the top sheen on bar buttons. */
    private fun glShader(canvas: Canvas, l: Float, t: Float, r: Float, b: Float, top: Int, bottom: Int) {
        canvas.drawRect(l, t, r, b, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, t, 0f, b, top, bottom, Shader.TileMode.CLAMP)
        })
    }

    private fun backHit(x: Float, y: Float): Boolean {
        if (!showBackButton) return false
        val g = backGeometry()
        val s = u
        return x >= 0f && x <= g[0] + g[2] + 5f * s && y >= 0f && y <= height.toFloat()
    }

    private fun rightHit(x: Float, y: Float): Boolean {
        if (rightTitle.isNullOrEmpty()) return false
        val g = rightGeometry()
        val s = u
        return x >= g[0] - 5f * s && x <= width.toFloat() && y >= 0f && y <= height.toFloat()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x; downY = event.y
                pressed = when { backHit(event.x, event.y) -> 1; rightHit(event.x, event.y) -> 2; else -> 0 }
                invalidate(); return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (pressed != 0 && (kotlin.math.abs(event.x - downX) > 20 * scale * d || kotlin.math.abs(event.y - downY) > 20 * scale * d)) {
                    pressed = 0; invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                val p = pressed; pressed = 0
                if (p == 1 && backHit(event.x, event.y)) { performClick(); onBack?.invoke() }
                else if (p == 2 && rightHit(event.x, event.y)) { performClick(); onRight?.invoke() }
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { pressed = 0; invalidate() }
        }
        return true
    }
}

// ------------------------------------------------------------------------------------------------
// Tab bar
// ------------------------------------------------------------------------------------------------

data class TabItem(val glyph: String, val title: String)

class IosTabBar(context: Context) : View(context) {
    var scale = 1f
    var items: List<TabItem> = emptyList()
    var selected = 0
    var onSelect: ((Int) -> Unit)? = null
    private var bottomInset = 0
    private val tp = TextPainter()
    private var barPaint: Paint? = null
    private val d get() = resources.displayMetrics.density

    init { isClickable = true }

    @Suppress("DEPRECATION")
    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        val b = insets.systemWindowInsetBottom
        if (b != bottomInset) { bottomInset = b; requestLayout() }
        return insets
    }

    private fun barHeight(): Int = (VTheme.TAB_BAR_PT * scale * d).roundToInt()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), barHeight() + bottomInset)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val bh = barHeight().toFloat()
        barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, bh, intArrayOf(0xFF6B6E75.toInt(), 0xFF393B41.toInt(), 0xFF141518.toInt(), 0xFF050506.toInt()),
                floatArrayOf(0f, .32f, .7f, 1f), Shader.TileMode.CLAMP)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val bh = barHeight().toFloat(); val s = scale * d
        canvas.drawRect(0f, 0f, w, height.toFloat(), Paint().apply { color = 0xFF000000.toInt() })
        val p = barPaint
        if (p != null) {
            canvas.save(); canvas.translate(0f, 0f); canvas.clipRect(0f, 0f, w, bh)
            // barPaint shader was built for bh, so translate does not alter it.
            canvas.drawRect(0f, 0f, w, bh, p); canvas.restore()
        }
        // Top sheen and separator.
        canvas.drawRect(0f, 0f, w, 1.2f * s, Paint().apply { color = 0x66FFFFFF })
        canvas.drawRect(0f, 1.2f * s, w, 2.2f * s, Paint().apply { color = 0x66000000 })
        if (items.isEmpty()) return
        val n = items.size
        val cell = w / n
        for (i in 0 until n) {
            val cx = cell * (i + .5f)
            val sel = i == selected
            // Subtle selected glow.
            if (sel) {
                val glow = Paint(Paint.ANTI_ALIAS_FLAG)
                glow.shader = android.graphics.RadialGradient(cx, bh * .42f, cell * .55f, 0x2AFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
                canvas.drawRect(cell * i, 0f, cell * (i + 1), bh, glow)
            }
            val tint = if (sel) Color.WHITE else 0xFF9EA1A8.toInt()
            val iconSize = 24f * scale * d
            Glyphs.draw(canvas, items[i].glyph, cx, bh * 0.36f, iconSize, tint, iconSize * 0.10f)
            val fs = 10.5f * scale * d
            tp.draw(canvas, items[i].title, cx, bh * 0.82f, fs, tint, true, Paint.Align.CENTER, if (sel) 0.8f * s else 0f,
                maxWidth = cell - 4f * s)
            // Separator.
            if (i > 0) canvas.drawRect(cell * i, bh * 0.12f, cell * i + 1f * s, bh * 0.9f, Paint().apply { color = 0x33000000 })
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (items.isEmpty()) return false
        val bh = barHeight().toFloat()
        when (event.actionMasked) {
            MotionEvent.ACTION_UP -> {
                if (event.y <= bh && event.y >= 0f) {
                    val idx = (event.x / width * items.size).toInt().coerceIn(0, items.size - 1)
                    if (idx != selected) { selected = idx; invalidate(); performClick(); onSelect?.invoke(idx) }
                }
            }
        }
        return true
    }
}

// ------------------------------------------------------------------------------------------------
// Scaffold: status bar + nav bar + content + optional bottom bar
// ------------------------------------------------------------------------------------------------

class IosScaffold(context: Context) : FrameLayout(context) {
    val statusBar = IosStatusBarView(context)
    val navBar = IosNavBar(context)
    val content = FrameLayout(context)
    private var bottomBar: View? = null
    private var bottomInset = 0
    var scale = 1f

    init {
        addView(statusBar)
        addView(navBar)
        addView(content)
    }

    fun applyScale(value: Float) {
        scale = value; statusBar.scale = value; navBar.scale = value
        (bottomBar as? IosTabBar)?.scale = value
        requestLayout()
    }

    fun setContent(v: View) {
        content.removeAllViews()
        content.addView(v, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun setBottomBar(v: View?) {
        bottomBar?.let { removeView(it) }
        bottomBar = v
        if (v != null) {
            addView(v)
            if (v is IosTabBar) v.scale = scale
        }
        requestLayout()
    }

    fun setChromeVisible(visible: Boolean) {
        statusBar.visibility = if (visible) View.VISIBLE else View.GONE
        navBar.visibility = if (visible) View.VISIBLE else View.GONE
        requestLayout()
    }

    @Suppress("DEPRECATION")
    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        bottomInset = insets.systemWindowInsetBottom
        requestLayout()
        return super.onApplyWindowInsets(insets)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        statusBar.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        if (navBar.visibility == View.VISIBLE) navBar.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        bottomBar?.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val sh = if (statusBar.visibility == View.VISIBLE) statusBar.measuredHeight else 0
        val nh = if (navBar.visibility == View.VISIBLE) navBar.measuredHeight else 0
        val bh = bottomBar?.measuredHeight ?: bottomInset
        content.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(max(0, h - sh - nh - bh), MeasureSpec.EXACTLY))
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val w = right - left; val h = bottom - top
        var y = 0
        if (statusBar.visibility == View.VISIBLE) {
            statusBar.layout(0, 0, w, statusBar.measuredHeight); y += statusBar.measuredHeight
        }
        if (navBar.visibility == View.VISIBLE) {
            navBar.layout(0, y, w, y + navBar.measuredHeight); y += navBar.measuredHeight
        }
        var bottomY = h
        bottomBar?.let {
            bottomY = h - it.measuredHeight
            it.layout(0, bottomY, w, h)
        }
        if (bottomBar == null) bottomY = h - bottomInset
        content.layout(0, y, w, max(y, bottomY))
    }
}

// ------------------------------------------------------------------------------------------------
// Table row / group / button
// ------------------------------------------------------------------------------------------------

class IosRowView(context: Context, val scale: Float) : View(context) {
    companion object {
        const val ACCESSORY_NONE = 0
        const val ACCESSORY_CHEVRON = 1
        const val ACCESSORY_SWITCH = 2
        const val ACCESSORY_CHECK = 3
        const val ACCESSORY_DETAIL = 4
    }

    var title: CharSequence = ""
        set(v) { field = v; contentDescription = v; invalidate() }
    var subtitle: String? = null
        set(v) { field = v; requestLayout(); invalidate() }
    var detail: String? = null
        set(v) { field = v; invalidate() }
    var iconKey: String? = null
        set(v) { field = v; invalidate() }
    var tileColor: Int? = null
    var glyph: String? = null
    var accessory: Int = ACCESSORY_NONE
        set(v) { field = v; invalidate() }
    var switchOn: Boolean = false
    var enabledRow: Boolean = true
        set(v) { field = v; alpha = if (v) 1f else 0.45f; invalidate() }
    var last: Boolean = false
    var checked: Boolean = false
    var onClick: (() -> Unit)? = null
    var onSwitch: ((Boolean) -> Boolean)? = null
    private val tp = TextPainter()
    private val d get() = resources.displayMetrics.density
    private val s get() = scale * d

    init { isClickable = true; isFocusable = true }

    fun setSwitch(value: Boolean, listener: ((Boolean) -> Boolean)? = null) {
        switchOn = value; accessory = ACCESSORY_SWITCH; onSwitch = listener; invalidate()
    }

    private fun rowHeight(): Int {
        val base = if (subtitle != null) 56f * scale * d else VTheme.CELL_HEIGHT_PT * s
        return base.roundToInt()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), rowHeight())
    }

    private fun switchRect(w: Float, h: Float): RectF {
        val sw = 74f * s; val sh = 27f * s
        return RectF(w - 10f * s - sw, (h - sh) / 2f, w - 10f * s, (h + sh) / 2f)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val pressed = isPressed && accessory != ACCESSORY_SWITCH && enabledRow
        val titleX = if (iconKey != null || glyph != null) 48f * s else 11f * s
        val titleColor = if (pressed) Color.WHITE else VTheme.label
        val detailColor = if (pressed) 0xFFE0E8F5.toInt() else 0xFF3C3C43.toInt()
        if (pressed) canvas.drawRect(0f, 0f, w, h, Paint().apply { color = VTheme.selection })
        // Icon.
        if (iconKey != null) {
            val px = (28f * s).roundToInt()
            val bmp = IconEngine.getBuiltin(context, iconKey!!, px)
            val top = (h - 28f * s) / 2f
            canvas.drawBitmap(bmp, null, RectF(10f * s, top, 10f * s + 28f * s, top + 28f * s), Paint(Paint.FILTER_BITMAP_FLAG))
        } else if (glyph != null) {
            val size = 28f * s
            val rect = RectF(10f * s, (h - size) / 2f, 10f * s + size, (h + size) / 2f)
            val col = tileColor ?: 0xFF7C8794.toInt()
            Ui.fillRoundGradient(canvas, rect, 6f * s, intArrayOf(lighten(col, 1.25f), col, darken(col, .8f)), floatArrayOf(0f, .5f, 1f))
            Glyphs.draw(canvas, glyph!!, rect.centerX(), rect.centerY(), 17f * s, Color.WHITE, 2f * s)
        }
        // Accessory reservation.
        var rightReserve = 10f * s
        if (accessory == ACCESSORY_CHEVRON) rightReserve = 26f * s
        if (accessory == ACCESSORY_SWITCH) rightReserve = 86f * s
        if (accessory == ACCESSORY_CHECK) rightReserve = 30f * s
        var detailRight = w - rightReserve
        val detailText = detail
        val hasDetail = !detailText.isNullOrEmpty()
        val fs = 16.5f * scale * d
        val detailFs = 15.5f * scale * d
        var titleMax = w - titleX - rightReserve
        if (hasDetail) {
            val dw = tp.measure(detailText!!, detailFs) + 8f * s
            tp.draw(canvas, detailText, detailRight, h / 2f + detailFs * 0.36f + (if (subtitle != null) -8f * s else 0f), detailFs, detailColor, false, Paint.Align.RIGHT, 0f, w - titleX)
            detailRight -= dw
            titleMax = w - titleX - rightReserve - dw
        }
        if (subtitle == null) {
            tp.draw(canvas, title.toString(), titleX, h / 2f + fs * 0.36f, fs, titleColor, false, Paint.Align.LEFT,
                0f, titleMax, typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL))
        } else {
            tp.draw(canvas, title.toString(), titleX, h / 2f - 3f * s, fs, titleColor, false, Paint.Align.LEFT, 0f, titleMax)
            tp.draw(canvas, subtitle!!, titleX, h / 2f + 14f * s, 12.5f * scale * d, if (pressed) 0xFFE0E8F5.toInt() else 0xFF6B7078.toInt(), false, Paint.Align.LEFT, 0f, titleMax)
        }
        when (accessory) {
            ACCESSORY_CHEVRON -> Glyphs.draw(canvas, "chevron", w - 16f * s, h / 2f, 12f * s, 0xFF8B9098.toInt(), 2.2f * s)
            ACCESSORY_CHECK -> if (checked) Glyphs.draw(canvas, "check", w - 18f * s, h / 2f, 14f * s, VTheme.blue, 2.6f * s)
            ACCESSORY_SWITCH -> {
                val r = switchRect(w, h)
                Ui.drawSwitch(canvas, context, scale, r.left, r.centerY(), switchOn)
            }
        }
        if (!last) canvas.drawRect(0f, h - 1f, w, h, Paint().apply { color = 0x55A0A5AE })
    }

    private fun lighten(c: Int, f: Float): Int = Color.argb(255, (Color.red(c) * f).toInt().coerceAtMost(255), (Color.green(c) * f).toInt().coerceAtMost(255), (Color.blue(c) * f).toInt().coerceAtMost(255))
    private fun darken(c: Int, f: Float): Int = Color.argb(255, (Color.red(c) * f).toInt().coerceIn(0, 255), (Color.green(c) * f).toInt().coerceIn(0, 255), (Color.blue(c) * f).toInt().coerceIn(0, 255))

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!enabledRow) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { setPressed(true); return true }
            MotionEvent.ACTION_CANCEL -> { setPressed(false) }
            MotionEvent.ACTION_UP -> {
                val wasPressed = isPressed
                setPressed(false)
                if (wasPressed && event.x >= 0 && event.x <= width && event.y >= 0 && event.y <= height) {
                    performClick()
                    if (accessory == ACCESSORY_SWITCH) {
                        val next = !switchOn
                        val ok = onSwitch?.invoke(next) ?: false
                        if (ok) { switchOn = next; invalidate() }
                    } else onClick?.invoke()
                }
            }
        }
        return true
    }
}

class IosGroup(context: Context, scale: Float) : LinearLayout(context) {
    init {
        orientation = VERTICAL
        background = Ui.tableGroupBackground(context, scale)
        clipToOutline = true
    }
}

/** Builds a grouped table from pre-configured rows (sets separators). */
fun vellumGroup(context: Context, scale: Float, rows: List<IosRowView>): IosGroup {
    val g = IosGroup(context, scale)
    rows.forEachIndexed { i, r ->
        r.last = i == rows.size - 1
        g.addView(r, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }
    return g
}

fun vellumHeader(context: Context, scale: Float, text: String): TextView = TextView(context).apply {
    this.text = text.uppercase(Locale.US)
    setTextColor(VTheme.headerText)
    setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 11.5f * scale * Ui.density(context))
    typeface = Typeface.create("sans-serif", Typeface.BOLD)
    setShadowLayer(0.8f * Ui.density(context), 0f, 1f * Ui.density(context), 0x55FFFFFF)
    setPadding(Ui.dpInt(context, 12f * scale), Ui.dpInt(context, 15f * scale), Ui.dpInt(context, 12f * scale), Ui.dpInt(context, 6f * scale))
}

fun vellumFooter(context: Context, scale: Float, text: String): TextView = TextView(context).apply {
    this.text = text
    setTextColor(0xFF4C566C.toInt())
    setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 12f * scale * Ui.density(context))
    setShadowLayer(0.6f * Ui.density(context), 0f, 1f * Ui.density(context), 0x66FFFFFF)
    gravity = Gravity.CENTER
    setPadding(Ui.dpInt(context, 14f * scale), Ui.dpInt(context, 8f * scale), Ui.dpInt(context, 14f * scale), Ui.dpInt(context, 8f * scale))
}

enum class VButtonStyle { BLUE, GRAY, RED, WHITE }

class IosButton(context: Context, text: String, val style: VButtonStyle = VButtonStyle.BLUE, scale: Float = 1f) : TextView(context) {
    init {
        this.text = text
        gravity = Gravity.CENTER
        includeFontPadding = false
        isClickable = true
        isFocusable = true
        val d = resources.displayMetrics.density
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 16.5f * scale * d)
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        setTextColor(if (style == VButtonStyle.GRAY || style == VButtonStyle.WHITE) 0xFF2C2C2C.toInt() else Color.WHITE)
        setPadding((14f * scale * d).roundToInt(), (10f * scale * d).roundToInt(), (14f * scale * d).roundToInt(), (10f * scale * d).roundToInt())
        minHeight = (36f * scale * d).roundToInt()
        background = buttonBackground(style, 9f * scale * d, d)
        if (style != VButtonStyle.GRAY && style != VButtonStyle.WHITE) {
            setShadowLayer(0.8f * d, 0f, 1f * d, 0x66000000)
        }
    }

    companion object {
        fun buttonBackground(style: VButtonStyle, radiusPx: Float, d: Float): StateListDrawable {
            fun make(pressed: Boolean): GradientDrawable {
                val colors: IntArray = when (style) {
                    VButtonStyle.BLUE -> if (pressed) intArrayOf(0xFF2F5B95.toInt(), 0xFF244A7D.toInt()) else intArrayOf(0xFFA9C8EE.toInt(), 0xFF6996D0.toInt(), 0xFF3B6CAF.toInt())
                    VButtonStyle.GRAY -> if (pressed) intArrayOf(0xFFB5BAC2.toInt(), 0xFFA3A8B0.toInt()) else intArrayOf(0xFFFFFFFF.toInt(), 0xFFE4E6E9.toInt(), 0xFFC4C8CE.toInt())
                    VButtonStyle.RED -> if (pressed) intArrayOf(0xFF9C221C.toInt(), 0xFF7D1713.toInt()) else intArrayOf(0xFFF0A19B.toInt(), 0xFFD8574E.toInt(), 0xFFB52B23.toInt())
                    VButtonStyle.WHITE -> if (pressed) intArrayOf(0xFFD4D7DB.toInt(), 0xFFC2C6CC.toInt()) else intArrayOf(0xFFFFFFFF.toInt(), 0xFFF1F2F4.toInt(), 0xFFDADDE1.toInt())
                }
                return GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors).apply {
                    cornerRadius = radiusPx
                    setStroke(max(1, (d * 1.0f).toInt()), when (style) {
                        VButtonStyle.BLUE -> 0xFF2A4F80.toInt()
                        VButtonStyle.GRAY, VButtonStyle.WHITE -> 0xFF878C94.toInt()
                        VButtonStyle.RED -> 0xFF7E1A15.toInt()
                    })
                }
            }
            return StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_pressed), make(true))
                addState(intArrayOf(), make(false))
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------
// Alerts, prompts, action sheets
// ------------------------------------------------------------------------------------------------

object IosDialogs {
    private val tp = TextPainter()

    /** Classic rounded iOS 4 alert. Each button is label -> callback (null callback just dismisses). */
    fun alert(context: Context, title: String, message: String, buttons: List<Pair<String, (() -> Unit)?>>, cancelable: Boolean = true): Dialog {
        val view = AlertView(context, title, message, buttons)
        val dialog = Dialog(context, android.R.style.Theme_Translucent_NoTitleBar)
        dialog.setContentView(view)
        dialog.setCanceledOnTouchOutside(cancelable)
        dialog.setCancelable(cancelable)
        view.dialog = dialog
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.CENTER)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            attributes = attributes.apply { dimAmount = 0.45f }
        }
        dialog.show()
        // iOS 4 alerts pop in from slightly enlarged and transparent.
        view.alpha = 0f
        view.scaleX = 1.12f; view.scaleY = 1.12f
        view.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180L)
            .setInterpolator(android.view.animation.DecelerateInterpolator(1.8f)).start()
        return dialog
    }

    private class AlertView(
        context: Context, private val titleText: String, private val messageText: String,
        private val buttons: List<Pair<String, (() -> Unit)?>>
    ) : View(context) {
        var dialog: Dialog? = null
        private val d = resources.displayMetrics.density
        private val s = 1.25f * d
        private val titleSize = 17.5f * s; private val msgSize = 13.5f * s; private val btnSize = 16.5f * s
        private val padH = 18f * s; private val padTop = 18f * s; private val padBottom = 16f * s
        private val btnH = 43f * s; private val btnGap = 9f * s; private var panelW = 0
        private var titleLines: List<String> = emptyList()
        private var messageLines: List<String> = emptyList()
        private var pressed = -1
        private fun lineH(fs: Float) = fs * 1.26f
        private fun titleBlockH() = titleLines.size * lineH(titleSize)
        private fun msgBlockH() = if (messageLines.isEmpty()) 0f else messageLines.size * lineH(msgSize) + 9f * s
        private fun buttonsH() = if (buttons.isEmpty()) 0f else 15f * s + buttons.size * btnH + (buttons.size - 1) * btnGap

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val maxW = resources.displayMetrics.widthPixels - (42f * d).toInt()
            panelW = minOf((274f * s).toInt(), maxW)
            val textW = panelW - 2 * padH
            titleLines = if (titleText.isBlank()) emptyList() else tp.wrap(titleText, titleSize, textW, true, 4)
            messageLines = if (messageText.isBlank()) emptyList() else tp.wrap(messageText, msgSize, textW, false, 12)
            val h = padTop + titleBlockH() + msgBlockH() + buttonsH() + padBottom
            setMeasuredDimension(panelW, h.roundToInt())
        }

        private fun buttonRect(i: Int, w: Float, h: Float): RectF {
            val total = buttonsH()
            val top = h - padBottom - total + 15f * s + i * (btnH + btnGap)
            return RectF(padH, top, w - padH, top + btnH)
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            val radius = 12f * s
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.setShadowLayer(14f * d, 0f, 5f * d, 0x99000000)
            p.shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(0xFFCCD8E7.toInt(), 0xFF91AACB.toInt(), 0xFF6C89AF.toInt(), 0xFF4C6E99.toInt()),
                floatArrayOf(0f, .40f, .62f, 1f), Shader.TileMode.CLAMP)
            // Shadow requires a non-transparent base color to be visible; draw shadow layer first.
            val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000; setShadowLayer(12f * d, 0f, 4f * d, 0x99000000) }
            canvas.drawRoundRect(RectF(4f * d, 4f * d, w - 4f * d, h - 2f * d), radius, radius, shadowPaint)
            canvas.drawRoundRect(RectF(0f, 0f, w, h), radius, radius, p)
            // Top gloss.
            canvas.save(); canvas.clipPath(Ui.roundedPath(0f, 0f, w, h, radius))
            val g = Paint(Paint.ANTI_ALIAS_FLAG)
            g.shader = LinearGradient(0f, 0f, 0f, h * .55f, 0x50FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w, h * .55f, g)
            canvas.restore()
            canvas.drawRoundRect(RectF(0.5f * d, 0.5f * d, w - 0.5f * d, h - 0.5f * d), radius, radius,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f * d; color = 0x80000000.toInt() })
            var y = padTop + titleSize * 0.86f
            for (line in titleLines) {
                tp.draw(canvas, line, w / 2f, y, titleSize, Color.WHITE, true, Paint.Align.CENTER, 1f * s, w - 2 * padH)
                y += lineH(titleSize)
            }
            if (messageLines.isNotEmpty()) {
                y += 9f * s
                for (line in messageLines) {
                    tp.draw(canvas, line, w / 2f, y, msgSize, 0xFFF4F7FB.toInt(), false, Paint.Align.CENTER, 0.8f * s, w - 2 * padH)
                    y += lineH(msgSize)
                }
            }
            for (i in buttons.indices) {
                val r = buttonRect(i, w, h)
                val pressedNow = pressed == i
                val grad = Paint(Paint.ANTI_ALIAS_FLAG)
                grad.shader = LinearGradient(0f, r.top, 0f, r.bottom,
                    if (pressedNow) intArrayOf(0xFF2D578E.toInt(), 0xFF214570.toInt())
                    else intArrayOf(0xFFA9C8EE.toInt(), 0xFF6996D0.toInt(), 0xFF3B6CAF.toInt()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
                // Shadow line under button.
                canvas.drawRoundRect(RectF(r.left, r.top + 1.5f * s, r.right, r.bottom + 1.5f * s), 8f * s, 8f * s, Paint().apply { color = 0x55000000 })
                canvas.drawRoundRect(r, 8f * s, 8f * s, grad)
                canvas.save(); canvas.clipPath(Ui.roundedPath(r.left, r.top, r.right, r.bottom, 8f * s))
                val bg = Paint(Paint.ANTI_ALIAS_FLAG); bg.shader = LinearGradient(0f, r.top, 0f, r.top + r.height() * .55f, 0x66FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
                canvas.drawRect(r.left, r.top, r.right, r.top + r.height() * .55f, bg)
                canvas.restore()
                canvas.drawRoundRect(r, 8f * s, 8f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f * s; color = 0xFF284A77.toInt() })
                tp.draw(canvas, buttons[i].first, r.centerX(), r.centerY() + btnSize * 0.36f, btnSize, Color.WHITE, true, Paint.Align.CENTER, 1f * s, r.width() - 14f * s)
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { pressed = hit(event.x, event.y); invalidate(); return true }
                MotionEvent.ACTION_MOVE -> { val p = hit(event.x, event.y); if (p != pressed) { pressed = p; invalidate() } }
                MotionEvent.ACTION_UP -> {
                    val i = hit(event.x, event.y); pressed = -1; invalidate()
                    if (i >= 0) { performClick(); dialog?.dismiss(); buttons[i].second?.invoke() }
                }
                MotionEvent.ACTION_CANCEL -> { pressed = -1; invalidate() }
            }
            return true
        }

        private fun hit(x: Float, y: Float): Int {
            for (i in buttons.indices) if (buttonRect(i, width.toFloat(), height.toFloat()).contains(x, y)) return i
            return -1
        }
    }

    /** Styled single-line text prompt. */
    fun prompt(context: Context, title: String, initial: String, hint: String, okLabel: String = "OK", onOk: (String) -> Unit): Dialog {
        val d = context.resources.displayMetrics.density
        val s = 1.2f * d
        val dialog = Dialog(context, android.R.style.Theme_Translucent_NoTitleBar)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((18f * s).roundToInt(), (16f * s).roundToInt(), (18f * s).roundToInt(), (16f * s).roundToInt())
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFFCBD7E6.toInt(), 0xFF91AACB.toInt(), 0xFF54739E.toInt())).apply { cornerRadius = 13f * s }
            clipToOutline = true
        }
        val titleView = TextView(context).apply {
            text = title; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 17.5f * s); typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setShadowLayer(1f * d, 0f, 1f * d, 0x99000000.toInt())
        }
        root.addView(titleView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = (12f * s).roundToInt() })
        val edit = EditText(context).apply {
            setSingleLine(true)
            this.hint = hint
            setText(initial)
            selectAll()
            setTextColor(Color.BLACK)
            setHintTextColor(0xFF9A9FA6.toInt())
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 17f * s)
            setPadding((10f * s).roundToInt(), (9f * s).roundToInt(), (10f * s).roundToInt(), (9f * s).roundToInt())
            background = GradientDrawable().apply { cornerRadius = 7f * s; setColor(Color.WHITE); setStroke((1.2f * d).roundToInt(), 0xFF6F7F95.toInt()) }
            imeOptions = EditorInfo.IME_ACTION_DONE
            inputType = InputType.TYPE_CLASS_TEXT
        }
        root.addView(edit, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = (14f * s).roundToInt() })
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val cancel = IosButton(context, "Cancel", VButtonStyle.GRAY, 1.05f)
        val ok = IosButton(context, okLabel, VButtonStyle.BLUE, 1.05f)
        val lp1 = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = (9f * s).roundToInt() }
        row.addView(cancel, lp1)
        row.addView(ok, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        dialog.setContentView(root)
        cancel.setOnClickListener { dialog.dismiss() }
        ok.setOnClickListener { val t = edit.text.toString(); dialog.dismiss(); onOk(t) }
        edit.setOnEditorActionListener { _, actionId, _ -> if (actionId == EditorInfo.IME_ACTION_DONE) { val t = edit.text.toString(); dialog.dismiss(); onOk(t); true } else false }
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout((296f * s).toInt().coerceAtMost((context.resources.displayMetrics.widthPixels - 28 * d).toInt()), WindowManager.LayoutParams.WRAP_CONTENT)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            attributes = attributes.apply { dimAmount = 0.45f }
        }
        dialog.show()
        edit.requestFocus()
        dialog.window?.decorView?.let { dv ->
            dv.alpha = 0f; dv.scaleX = 1.06f; dv.scaleY = 1.06f
            dv.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(170L)
                .setInterpolator(android.view.animation.DecelerateInterpolator(1.8f)).start()
        }
        return dialog
    }

    /** iOS 4-style bottom action sheet. */
    fun actionSheet(context: Context, title: String?, items: List<Pair<String, () -> Unit>>): Dialog {
        val view = ActionSheetView(context, title, items)
        val dialog = Dialog(context, android.R.style.Theme_Translucent_NoTitleBar)
        dialog.setContentView(view)
        view.dialog = dialog
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            attributes = attributes.apply { dimAmount = 0.42f }
        }
        dialog.show()
        // Action sheets rise from the bottom edge, as in iOS 4.
        view.post {
            val h = view.height.toFloat().coerceAtLeast(120f)
            view.translationY = h
            view.animate().translationY(0f).setDuration(240L)
                .setInterpolator(android.view.animation.DecelerateInterpolator(2.0f)).start()
        }
        return dialog
    }

    private class ActionSheetView(context: Context, private val sheetTitle: String?, private val items: List<Pair<String, () -> Unit>>) : View(context) {
        var dialog: Dialog? = null
        private val d = resources.displayMetrics.density
        private val s = 1.2f * d
        private val btnH = 43f * s; private val gap = 8f * s; private val pad = 8f * s; private val bottomInset: Int
        private var pressed = -1
        private var bottomBar = 0
        init {
            val dm = resources.displayMetrics
            bottomInset = 0
            // Use navigation bar inset if dispatched.
        }
        @Suppress("DEPRECATION")
        override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets { bottomBar = insets.systemWindowInsetBottom; requestLayout(); return insets }
        private fun titleH(): Float = if (sheetTitle.isNullOrBlank()) 0f else 36f * s
        private fun totalH(): Float = pad + titleH() + items.size * btnH + (items.size - 1) * 1.2f * s + (if (sheetTitle.isNullOrBlank()) 0f else 0f) + bottomBar + pad
        override fun onMeasure(widthSpec: Int, heightSpec: Int) = setMeasuredDimension(MeasureSpec.getSize(widthSpec), totalH().roundToInt())
        private fun btnRect(i: Int, w: Float, h: Float): RectF {
            val top = pad + titleH() + i * (btnH + 1.2f * s)
            return RectF(pad, top, w - pad, top + btnH)
        }
        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            val panelH = h - bottomBar
            // Panel background.
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(0f, 0f, 0f, panelH, intArrayOf(0xF23B4655.toInt(), 0xF2262F3D.toInt(), 0xF2171D27.toInt()), floatArrayOf(0f, .4f, 1f), Shader.TileMode.CLAMP)
            }
            canvas.drawRect(0f, 0f, w, panelH, bg)
            canvas.drawRect(pad, 0f, w - pad, 1.2f * s, Paint().apply { color = 0x55FFFFFF })
            canvas.drawRect(0f, panelH - 1.2f * s, w, panelH, Paint().apply { color = 0xFF000000.toInt() })
            canvas.drawRect(0f, panelH, w, h, Paint().apply { color = 0xFF000000.toInt() })
            if (!sheetTitle.isNullOrBlank()) {
                tpDraw(canvas, sheetTitle ?: "", w / 2f, pad + 22f * s, 13.5f * s, 0xFFFFFFFF.toInt(), true, Paint.Align.CENTER, 1f * s, w - 4 * pad)
            }
            for (i in items.indices) {
                val r = btnRect(i, w, panelH)
                val pr = pressed == i
                val grad = Paint(Paint.ANTI_ALIAS_FLAG)
                grad.shader = LinearGradient(0f, r.top, 0f, r.bottom,
                    if (pr) intArrayOf(0xFF3F6CA6.toInt(), 0xFF2B5184.toInt()) else intArrayOf(0xFFE1E6ED.toInt(), 0xFFB7C0CC.toInt(), 0xFF8E9AAA.toInt()),
                    floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
                canvas.drawRoundRect(r, 8f * s, 8f * s, grad)
                canvas.save(); canvas.clipPath(Ui.roundedPath(r.left, r.top, r.right, r.bottom, 8f * s))
                val gl = Paint(Paint.ANTI_ALIAS_FLAG); gl.shader = LinearGradient(0f, r.top, 0f, r.top + r.height() * .55f, 0x66FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
                canvas.drawRect(r.left, r.top, r.right, r.top + r.height() * .55f, gl)
                canvas.restore()
                tpDraw(canvas, items[i].first, r.centerX(), r.centerY() + 5.6f * s, 16.5f * s, if (pr) Color.WHITE else 0xFF1E232A.toInt(), true, Paint.Align.CENTER, if (pr) 0.8f * s else 0f, r.width() - 16f * s)
            }
        }
        private fun tpDraw(c: Canvas, t: String, x: Float, y: Float, fs: Float, col: Int, bold: Boolean, align: Paint.Align, shadow: Float, maxW: Float) {
            // Local helper to keep drawing independent from object initialization order.
            val p = Paint(Paint.ANTI_ALIAS_FLAG); p.textSize = fs; p.color = col; p.textAlign = align
            p.typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
            if (shadow > 0f && col == Color.WHITE) {
                val sp = Paint(p); sp.color = 0x99000000.toInt(); c.drawText(t, x, y + shadow, sp)
            }
            c.drawText(t, x, y, p)
        }
        override fun onTouchEvent(event: MotionEvent): Boolean {
            val panelH = height.toFloat() - bottomBar
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { pressed = hit(event.x, event.y, panelH); invalidate(); return true }
                MotionEvent.ACTION_MOVE -> { val p = hit(event.x, event.y, panelH); if (p != pressed) { pressed = p; invalidate() } }
                MotionEvent.ACTION_UP -> { val i = hit(event.x, event.y, panelH); pressed = -1; invalidate(); if (i >= 0) { performClick(); dialog?.dismiss(); items[i].second() } }
                MotionEvent.ACTION_CANCEL -> { pressed = -1; invalidate() }
            }
            return true
        }
        private fun hit(x: Float, y: Float, panelH: Float): Int {
            for (i in items.indices) if (btnRect(i, width.toFloat(), panelH).contains(x, y)) return i
            return -1
        }
    }
}
