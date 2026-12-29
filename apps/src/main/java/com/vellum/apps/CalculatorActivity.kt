package com.vellum.apps

import android.app.Activity
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import com.vellum.design.TextPainter
import com.vellum.design.Ui
import java.text.DecimalFormat
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * iOS 4-style calculator with immediate-execution arithmetic. Pure local computation: no
 * permissions, no network, no history stored.
 */
class CalculatorActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.edgeToEdge(this)
        setContentView(CalculatorView(this))
    }
}

class CalculatorView(context: android.content.Context) : View(context) {
    private val d = resources.displayMetrics.density
    private val tp = TextPainter()
    private val keys = arrayOf(
        arrayOf("C", "\u00B1", "%", "\u00F7"),
        arrayOf("7", "8", "9", "\u00D7"),
        arrayOf("4", "5", "6", "\u2212"),
        arrayOf("1", "2", "3", "+"),
        arrayOf("0", ".", "=")
    )
    private val buttonRect = RectF()
    private var pressed: String? = null
    private var downKey: String? = null

    private var display = "0"
    private var accumulator = 0.0
    private var pending: Char? = null
    private var fresh = true          // next digit starts a new entry
    private var lastOp: Char? = null
    private var lastOperand = 0.0
    private var suffix = ""           // pending operator shown in the display, e.g. "12 +"
    private var error = false
    private var topInset = 0

    init { isClickable = true }

    @Suppress("DEPRECATION")
    override fun onApplyWindowInsets(insets: android.view.WindowInsets): android.view.WindowInsets {
        topInset = insets.systemWindowInsetTop
        return super.onApplyWindowInsets(insets)
    }

    private fun fmt(v: Double): String {
        if (v.isNaN() || v.isInfinite()) return "Error"
        if (v == 0.0) return "0"
        val a = kotlin.math.abs(v)
        return if (a >= 1e12 || (a < 1e-6 && a > 0)) {
            DecimalFormat("0.######E0").format(v)
        } else {
            val df = DecimalFormat("#,##0.##########")
            df.format(v).replace(",", "")
        }
    }

    private fun inputDigit(digit: String) {
        if (error) clearAll()
        if (fresh) { display = if (digit == ".") "0." else digit; fresh = false; suffix = ""; return }
        if (digit == "." && display.contains('.')) return
        if (display == "0" && digit != ".") display = digit
        else if (display.length < 14) display += digit
    }

    private fun setDisplay(v: Double) {
        display = fmt(v)
        if (display == "Error") { error = true; pending = null; fresh = true; suffix = "" }
    }

    private fun clearAll() {
        display = "0"; accumulator = 0.0; pending = null; fresh = true; lastOp = null; lastOperand = 0.0; suffix = ""; error = false
    }

    private fun applyOp(a: Double, op: Char, b: Double): Double = when (op) {
        '+' -> a + b
        '\u2212' -> a - b
        '\u00D7' -> a * b
        '\u00F7' -> if (b == 0.0) Double.NaN else a / b
        else -> b
    }

    private fun operator(op: Char) {
        if (error) return
        val value = display.toDoubleOrNull() ?: 0.0
        if (pending != null && !fresh) {
            val r = applyOp(accumulator, pending!!, value)
            accumulator = r
            setDisplay(r)
            if (error) return
        } else if (pending == null || fresh) {
            accumulator = value
        }
        pending = op
        fresh = true
        suffix = "${fmt(accumulator)} $op"
        lastOp = null
    }

    private fun equals() {
        if (error) return
        if (pending != null) {
            val value = if (fresh) accumulator else (display.toDoubleOrNull() ?: 0.0)
            lastOp = pending; lastOperand = value
            val r = applyOp(accumulator, pending!!, value)
            setDisplay(r)
            suffix = ""
            pending = null
            fresh = true
        } else if (lastOp != null) {
            val base = display.toDoubleOrNull() ?: 0.0
            val r = applyOp(base, lastOp!!, lastOperand)
            setDisplay(r)
            fresh = true
        }
    }

    private fun press(key: String) {
        when (key) {
            "0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "." -> inputDigit(key)
            "C" -> { if (display != "0" && !fresh && !error) { display = "0"; fresh = true; suffix = "" } else clearAll() }
            "\u00B1" -> {
                if (error || fresh) return
                display = if (display.startsWith("-")) display.drop(1) else "0" + display
                if (display == "-0") display = "-0"
                display = display.replace("-.", "-0.")
            }
            "%" -> {
                if (error) return
                val v = display.toDoubleOrNull() ?: 0.0
                val r = if (pending != null) accumulator * v / 100.0 else v / 100.0
                display = fmt(r); fresh = false
            }
            "+", "\u2212", "\u00D7", "\u00F7" -> operator(key[0])
            "=" -> equals()
        }
        invalidate()
    }

    private fun layout(h: Float, w: Float): Float {
        // Reserve about 26% of height for the display; the rest is a 4x5 keypad.
        val displayH = max(72f * d, h * 0.26f)
        return displayH
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val u = d
        // Brushed dark metal background.
        val bg = Paint(Paint.ANTI_ALIAS_FLAG)
        bg.shader = LinearGradient(0f, 0f, 0f, h, 0xFF2B2E33.toInt(), 0xFF0C0D10.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, bg)
        canvas.drawRect(0f, 0f, w, topInset.toFloat(), bg)
        val grain = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x0AFFFFFF; strokeWidth = max(1f, u) }
        var y = 0f
        while (y < h) { canvas.drawLine(0f, y, w, y, grain); y += 3f * u }

        val pad = 8f * u
        val displayH = layout(h, w)
        // Display well: recessed dark glass with a hairline bevel.
        val well = RectF(pad, topInset + 6f * u + displayH * 0.10f, w - pad, displayH)
        val wp = Paint(Paint.ANTI_ALIAS_FLAG)
        wp.shader = LinearGradient(0f, well.top, 0f, well.bottom, 0xFF1A1C1F.toInt(), 0xFF060708.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(well, 8f * u, 8f * u, wp)
        canvas.drawRoundRect(well, 8f * u, 8f * u, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = max(1f, u); color = 0xFF3B4047.toInt()
        })
        canvas.save(); canvas.clipRect(well)
        val glass = Paint(Paint.ANTI_ALIAS_FLAG)
        glass.shader = LinearGradient(0f, well.top, 0f, well.centerY(), 0x14FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawRect(well, glass)
        canvas.restore()

        val showSmall = if (pending != null && suffix.isNotEmpty()) suffix else if (pending != null) pending.toString() else ""
        val topPad = 6f * u
        // Main readout, right-aligned, auto-shrinking to fit.
        var fs = displayH * 0.52f
        val maxW = well.width() - 24f * u
        tp.measure(display, fs, false) // warm cache
        while (fs > 18f * u && textWidth(display, fs) > maxW) fs -= 2f * u
        tp.draw(canvas, display, well.right - 12f * u, well.bottom - 14f * u, fs, if (error) 0xFFFF6B5E.toInt() else 0xFFFFFFFF.toInt(), false, Paint.Align.RIGHT)
        if (showSmall.isNotEmpty()) {
            tp.draw(canvas, showSmall, well.left + 12f * u, well.top + 22f * u, 15f * u, 0xFFB9C2CC.toInt(), false, Paint.Align.LEFT)
        }

        // Keypad.
        val keyTop = displayH + 10f * u + topInset * 0f
        val bottomPad = 12f * u
        val availH = h - keyTop - bottomPad
        val rows = 5; val cols = 4
        val gap = 7f * u
        val cellW = (w - pad * 2 - gap * (cols - 1)) / cols
        val cellH = (availH - gap * (rows - 1)) / rows
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val row = keys[r]
                if (r == 4 && c == 1) continue // column 1 is covered by the wide zero key
                val key = if (r == 4) (if (c == 0) "0" else if (c == 2) "." else "=") else row[c]
                val left: Float; val right: Float
                if (r == 4 && c == 0) { left = pad; right = pad + cellW * 2 + gap }
                else if (c == 3) { left = pad + c * (cellW + gap); right = left + cellW }
                else if (r == 4) { left = pad + 2 * (cellW + gap); right = left + cellW }
                else { left = pad + c * (cellW + gap); right = left + cellW }
                val top = keyTop + r * (cellH + gap)
                val rect = RectF(left, top, right, top + cellH)
                drawKey(canvas, rect, key, u, r == 4 && c == 0)
            }
        }
    }

    private fun textWidth(t: String, size: Float): Float {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; typeface = Typeface.create("sans-serif", Typeface.NORMAL) }
        return p.measureText(t)
    }

    private fun drawKey(canvas: Canvas, r: RectF, key: String, u: Float, wide: Boolean) {
        val isOp = key == "\u00F7" || key == "\u00D7" || key == "\u2212" || key == "+" || key == "="
        val isFunc = key == "C" || key == "\u00B1" || key == "%"
        val isPressed = pressed == key
        val rad = min(r.width(), r.height()) * 0.22f
        // Soft drop shadow.
        canvas.drawRoundRect(RectF(r.left, r.top + 2f * u, r.right, r.bottom + 2f * u), rad, rad, Paint().apply { color = 0x99000000.toInt() })
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val top = if (isPressed) r.top + 1.5f * u else r.top
        val bot = if (isPressed) r.bottom + 1.5f * u else r.bottom
        val rr = RectF(r.left, top, r.right, bot)
        p.shader = when {
            isPressed && isOp -> LinearGradient(0f, rr.top, 0f, rr.bottom, 0xFFFFB86B.toInt(), 0xFFE07412.toInt(), Shader.TileMode.CLAMP)
            isPressed -> LinearGradient(0f, rr.top, 0f, rr.bottom, 0xFF8D949D.toInt(), 0xFF5A6068.toInt(), Shader.TileMode.CLAMP)
            isOp -> LinearGradient(0f, rr.top, 0f, rr.bottom, 0xFFF7A24A.toInt(), 0xFFD86E10.toInt(), Shader.TileMode.CLAMP)
            isFunc -> LinearGradient(0f, rr.top, 0f, rr.bottom, 0xFFC4CAD2.toInt(), 0xFF99A1AB.toInt(), Shader.TileMode.CLAMP)
            else -> LinearGradient(0f, rr.top, 0f, rr.bottom, 0xFF6E747C.toInt(), 0xFF3E434A.toInt(), Shader.TileMode.CLAMP)
        }
        canvas.drawRoundRect(rr, rad, rad, p)
        // Glossy top half.
        canvas.save()
        canvas.clipPath(Ui.roundedPath(rr.left, rr.top, rr.right, rr.bottom, rad))
        val hl = Paint(Paint.ANTI_ALIAS_FLAG)
        hl.shader = LinearGradient(0f, rr.top, 0f, rr.centerY(), 0x40FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawRect(rr.left, rr.top, rr.right, rr.centerY(), hl)
        canvas.drawRect(rr.left, rr.top, rr.right, rr.top + max(1f, u), Paint().apply { color = 0x55FFFFFF })
        canvas.restore()

        val activeOp = isOp && key != "=" && pending != null && pending.toString() == key && fresh
        val label = when (key) {
            "\u00F7" -> "\u00F7"; "\u00D7" -> "\u00D7"; "\u2212" -> "\u2212"; "\u00B1" -> "\u00B1"; else -> key
        }
        val col = when {
            isOp -> 0xFFFFFFFF.toInt()
            isFunc -> 0xFF16191D.toInt()
            else -> 0xFFFFFFFF.toInt()
        }
        val fs = min(r.height() * 0.48f, 28f * u) * (if (key == "%" || key == "\u00B1" || key == "C") 0.86f else 1f)
        tp.draw(canvas, label, if (wide) r.left + r.width() * 0.28f else rr.centerX(), rr.centerY() + fs * 0.35f, fs, col, !isFunc, if (wide) Paint.Align.CENTER else Paint.Align.CENTER, if (isOp || !isFunc) 1f * u else 0f)
        if (activeOp) {
            canvas.drawRoundRect(rr, rad, rad, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = 2f * u; color = 0xFFFFF2D0.toInt()
            })
        }
    }

    private fun hitKey(x: Float, y: Float): String? {
        val w = width.toFloat(); val h = height.toFloat(); val u = d
        val pad = 8f * u
        val displayH = layout(h, w)
        val keyTop = displayH + 10f * u
        val bottomPad = 12f * u
        val availH = h - keyTop - bottomPad
        val gap = 7f * u
        val cellW = (w - pad * 2 - gap * 3) / 4f
        val cellH = (availH - gap * 4) / 5f
        if (y < keyTop) return null
        val r = ((y - keyTop) / (cellH + gap)).toInt().coerceIn(0, 4)
        val c = ((x - pad) / (cellW + gap)).toInt().coerceIn(0, 3)
        if (r == 4) {
            if (y > keyTop + 4 * (cellH + gap) + cellH) return null
            if (x < pad + 2 * cellW + gap) return "0"
            if (c == 1) return null
            return if (c == 2) "." else "="
        }
        return keys[r][c]
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downKey = hitKey(event.x, event.y); pressed = downKey; invalidate(); return true
            }
            MotionEvent.ACTION_MOVE -> {
                val k = hitKey(event.x, event.y)
                if (k != pressed) { pressed = k; invalidate() }
            }
            MotionEvent.ACTION_UP -> {
                val k = pressed; pressed = null; downKey = null
                if (k != null) press(k)
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { pressed = null; invalidate() }
        }
        return true
    }
}
