package com.vellum.keyboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.SoundEffectConstants
import android.view.View
import android.view.inputmethod.EditorInfo
import com.vellum.design.Glyphs
import com.vellum.design.TextPainter
import com.vellum.design.Ui
import com.vellum.design.VellumPrefs
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Vellum Keyboard: an original iOS 4-inspired soft keyboard drawn entirely with Canvas primitives.
 * The view owns page/shift state and reports semantic actions to [KeyboardService] through the
 * onCommit / onBackspace / onEnter / onPaste callbacks. It never touches an InputConnection itself.
 */
class KeyboardView(context: Context) : View(context) {

    enum class Page { LETTERS, NUMBERS, SYMBOLS, EMOJI }
    enum class KeyType { CHAR, NUM, SHIFT, BACKSPACE, TO_NUMBERS, TO_SYMBOLS, TO_LETTERS, TO_EMOJI, SPACE, RETURN, EMOJI_CHAR }
    private enum class ShiftState { OFF, ON, LOCKED }

    private class Key(
        val type: KeyType,
        val label: String = "",
        val output: String = "",
        val weight: Float = 1f,
        val special: Boolean = false
    ) {
        val rect = RectF()
    }

    var onCommit: ((String) -> Unit)? = null
    var onBackspace: (() -> Unit)? = null
    var onEnter: (() -> Unit)? = null
    var onPaste: (() -> Boolean)? = null

    private var scale = 1f
    private val d get() = resources.displayMetrics.density
    private val s get() = scale * d

    private var page = Page.LETTERS
    private var shiftState = ShiftState.OFF
    private var autoCap = false
    private var lastShiftTap = 0L
    private var enterLabel = "return"

    private var layoutName = "qwerty"
    private var appliedLayout = ""
    private var soundEnabled = true
    private var hapticsEnabled = true
    private var popupEnabled = true

    private val rows = ArrayList<ArrayList<Key>>()
    private val rowUnits = ArrayList<Float>()

    private var activePointerId = -1
    private var pressedKey: Key? = null
    private var popupKey: Key? = null
    private var longPressFired = false

    private val handler = Handler(Looper.getMainLooper())
    private var backspaceRepeating = false

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val gloss = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = TextPainter()

    init {
        isClickable = true
        isFocusable = false
        scale = computeScale()
    }

    // ---------------------------------------------------------------------------------------------
    // Configuration / prefs
    // ---------------------------------------------------------------------------------------------

    private fun computeScale(): Float {
        val dm = resources.displayMetrics
        val wDp = dm.widthPixels / dm.density
        val hDp = dm.heightPixels / dm.density
        val minDp = min(wDp, hDp)
        return if (minDp >= 600f) (minDp / 600f).coerceIn(1f, 1.45f)
        else (wDp / 320f).coerceIn(0.85f, 1f)
    }

    private fun keyboardHeightPx(): Int {
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val baseDp = if (landscape) 198f else 224f
        return (baseDp * scale * d).roundToInt()
    }

    fun onConfigChanged() {
        scale = computeScale()
        requestLayout()
        layoutKeys()
        invalidate()
    }

    fun readPrefs(ctx: Context) {
        val layout = KeyboardPrefs.getString(ctx, VellumPrefs.KB_LAYOUT, "qwerty").lowercase(Locale.US)
        layoutName = when (layout) {
            "azerty" -> "azerty"
            "qwertz" -> "qwertz"
            else -> "qwerty"
        }
        soundEnabled = KeyboardPrefs.getBoolean(ctx, VellumPrefs.KB_SOUND, true)
        hapticsEnabled = KeyboardPrefs.getBoolean(ctx, VellumPrefs.KB_HAPTICS, true)
        popupEnabled = KeyboardPrefs.getBoolean(ctx, VellumPrefs.KB_POPUP, true)
        if (layoutName != appliedLayout) {
            appliedLayout = layoutName
            buildPage()
            layoutKeys()
        }
        invalidate()
    }

    fun setEnterLabel(label: String) {
        if (enterLabel != label) {
            enterLabel = label
            invalidate()
        }
    }

    fun configureForEditor(info: EditorInfo?) {
        val inputType = info?.inputType ?: InputType.TYPE_CLASS_TEXT
        val cls = inputType and InputType.TYPE_MASK_CLASS
        val flags = inputType and InputType.TYPE_MASK_FLAGS
        autoCap = cls == InputType.TYPE_CLASS_TEXT &&
            (flags and (InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_CAP_WORDS)) != 0
        shiftState = when {
            cls == InputType.TYPE_CLASS_TEXT && (flags and InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS) != 0 -> ShiftState.LOCKED
            autoCap -> ShiftState.ON
            else -> ShiftState.OFF
        }
        lastShiftTap = 0L
        cancelTouch()
        if (page != Page.LETTERS) {
            page = Page.LETTERS
            buildPage()
            layoutKeys()
        }
        invalidate()
    }

    fun resetForFinish() {
        cancelTouch()
        shiftState = ShiftState.OFF
        lastShiftTap = 0L
        if (page != Page.LETTERS) {
            page = Page.LETTERS
            buildPage()
            layoutKeys()
        }
        invalidate()
    }

    fun release() {
        cancelTouch()
    }

    /** Stops any in-flight repeat / long-press work when the IME window is hidden. */
    fun cancelInput() {
        cancelTouch()
        invalidate()
    }

    private fun cancelTouch() {
        handler.removeCallbacks(backspaceRunnable)
        handler.removeCallbacks(spaceLongPressRunnable)
        backspaceRepeating = false
        longPressFired = false
        activePointerId = -1
        pressedKey = null
        popupKey = null
    }

    override fun onDetachedFromWindow() {
        cancelTouch()
        super.onDetachedFromWindow()
    }

    // ---------------------------------------------------------------------------------------------
    // Measurement / layout
    // ---------------------------------------------------------------------------------------------

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), keyboardHeightPx())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutKeys()
    }

    private fun charKey(ch: String) = Key(KeyType.CHAR, label = ch, output = ch)

    private fun numKey(ch: String) = Key(KeyType.NUM, label = ch, output = ch)

    private fun bottomRow(leftLabel: String, leftType: KeyType): ArrayList<Key> {
        val r = ArrayList<Key>()
        r.add(Key(leftType, label = leftLabel, weight = 1.35f, special = true))
        r.add(Key(KeyType.TO_EMOJI, weight = 1.0f, special = true))
        r.add(Key(KeyType.SPACE, label = "space", weight = 2.85f))
        r.add(Key(KeyType.RETURN, label = enterLabel, weight = 1.35f, special = true))
        return r
    }

    private fun addRow(keys: List<Key>, units: Float = 1f) {
        rows.add(ArrayList(keys))
        rowUnits.add(units)
    }

    private fun buildPage() {
        rows.clear()
        rowUnits.clear()
        when (page) {
            Page.LETTERS -> {
                val first: String
                val second: String
                val third: String
                when (layoutName) {
                    "azerty" -> { first = "AZERTYUIOP"; second = "QSDFGHJKLM"; third = "WXCVBN" }
                    "qwertz" -> { first = "QWERTZUIOP"; second = "ASDFGHJKL"; third = "YXCVBNM" }
                    else -> { first = "QWERTYUIOP"; second = "ASDFGHJKL"; third = "ZXCVBNM" }
                }
                // Dedicated number row (requested addition to the classic layout).
                addRow("1234567890".map { numKey(it.toString()) }, units = 0.84f)
                addRow(first.map { charKey(it.toString()) })
                addRow(second.map { charKey(it.toString()) })
                val r3 = ArrayList<Key>()
                r3.add(Key(KeyType.SHIFT, weight = 1.35f, special = true))
                for (c in third) r3.add(charKey(c.toString()))
                r3.add(Key(KeyType.BACKSPACE, weight = 1.35f, special = true))
                addRow(r3)
                addRow(bottomRow(".?123", KeyType.TO_NUMBERS))
            }
            Page.NUMBERS -> {
                // Classic iOS 4 numbers/punctuation page (digits now live on the letter keyboard).
                addRow("-/:;()$&@\"".map { charKey(it.toString()) })
                val r2 = ArrayList<Key>()
                r2.add(Key(KeyType.TO_SYMBOLS, label = "#+=", weight = 1.45f, special = true))
                for (c in ".,?!'") r2.add(charKey(c.toString()))
                r2.add(Key(KeyType.BACKSPACE, weight = 1.45f, special = true))
                addRow(r2)
                addRow(bottomRow("ABC", KeyType.TO_LETTERS))
            }
            Page.SYMBOLS -> {
                addRow("[ ] { } # % ^ * + =".split(" ").map { charKey(it) })
                addRow("_ \\ | ~ < > € £ ¥ •".split(" ").map { charKey(it) })
                val r3 = ArrayList<Key>()
                r3.add(Key(KeyType.TO_NUMBERS, label = "123", weight = 1.45f, special = true))
                for (c in ".,?!'") r3.add(charKey(c.toString()))
                r3.add(Key(KeyType.BACKSPACE, weight = 1.45f, special = true))
                addRow(r3)
                addRow(bottomRow("ABC", KeyType.TO_LETTERS))
            }
            Page.EMOJI -> {
                for (r in 0 until 6) {
                    val row = ArrayList<Key>()
                    for (c in 0 until 8) {
                        val idx = r * 8 + c
                        if (idx < EMOJI.size) row.add(Key(KeyType.EMOJI_CHAR, label = EMOJI[idx], output = EMOJI[idx]))
                    }
                    addRow(row, units = 0.5f)
                }
                val bottom = ArrayList<Key>()
                bottom.add(Key(KeyType.TO_LETTERS, label = "ABC", weight = 1.45f, special = true))
                bottom.add(Key(KeyType.SPACE, label = "space", weight = 4.6f))
                bottom.add(Key(KeyType.BACKSPACE, weight = 1.45f, special = true))
                addRow(bottom)
            }
        }
    }

    private fun layoutKeys() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f || rows.isEmpty()) return
        val u = s
        val emoji = page == Page.EMOJI
        val side = (if (emoji) 4f else 4f) * u
        val gapX = (if (emoji) 2f else 6f) * u
        val topPad = min(5f * u, h * 0.024f)
        val bottomPad = min(4.5f * u, h * 0.022f)
        val gapY = if (emoji) 3.5f * u else min(9f * u, h * 0.042f)
        val n = rows.size
        var totalUnits = 0f
        for (v in rowUnits) totalUnits += v
        val availH = h - topPad - bottomPad - gapY * (n - 1)
        val unitH = availH / totalUnits
        var y = topPad
        for (ri in 0 until n) {
            val row = rows[ri]
            if (row.isEmpty()) continue
            val rh = unitH * rowUnits[ri]
            var sumW = 0f
            for (k in row) sumW += k.weight
            var inset = side
            // Centre the 9-key home row under the 10-key QWERTY row by half a key on each side.
            if (page == Page.LETTERS && ri == 2 && row.size == 9 && rows.size >= 3 && rows[1].size == 10) {
                val first = rows[1]
                var firstW = 0f
                for (k in first) firstW += k.weight
                val kw = (w - 2 * side - gapX * (first.size - 1)) / firstW
                inset = side + (kw + gapX) * 0.5f
            }
            val usable = w - 2 * inset - gapX * (row.size - 1)
            val unitW = usable / sumW
            var x = inset
            for (k in row) {
                val kw = unitW * k.weight
                k.rect.set(x, y, x + kw, y + rh)
                x += kw + gapX
            }
            y += rh + gapY
        }
    }

    private fun keyAt(x: Float, y: Float): Key? {
        for (row in rows) {
            for (k in row) {
                if (k.rect.contains(x, y)) return k
            }
        }
        return null
    }

    // ---------------------------------------------------------------------------------------------
    // Touch handling
    // ---------------------------------------------------------------------------------------------

    private val backspaceRunnable = object : Runnable {
        override fun run() {
            if (!backspaceRepeating) return
            val k = pressedKey
            if (k == null || k.type != KeyType.BACKSPACE) {
                backspaceRepeating = false
                return
            }
            onBackspace?.invoke()
            feedback()
            handler.postDelayed(this, 70L)
        }
    }

    private val spaceLongPressRunnable = object : Runnable {
        override fun run() {
            val k = pressedKey
            if (k == null || k.type != KeyType.SPACE) return
            longPressFired = true
            popupKey = null
            onPaste?.invoke()
            invalidate()
        }
    }

    private fun feedback() {
        if (soundEnabled) {
            try {
                playSoundEffect(SoundEffectConstants.CLICK)
            } catch (_: Throwable) {
            }
        }
        if (hapticsEnabled) {
            try {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            } catch (_: Throwable) {
            }
        }
    }

    private fun popupEligible(k: Key?): Boolean =
        k != null && (k.type == KeyType.CHAR || k.type == KeyType.NUM || k.type == KeyType.EMOJI_CHAR)

    private fun toggleShift() {
        val now = SystemClock.uptimeMillis()
        shiftState = when (shiftState) {
            ShiftState.OFF -> {
                lastShiftTap = now
                ShiftState.ON
            }
            ShiftState.ON -> if (now - lastShiftTap <= 350L) ShiftState.LOCKED else ShiftState.OFF
            ShiftState.LOCKED -> ShiftState.OFF
        }
    }

    private fun switchPage(p: Page) {
        if (page == p) return
        page = p
        buildPage()
        layoutKeys()
    }

    private fun commitChar(text: String) {
        val out = if (shiftState != ShiftState.OFF) text.uppercase(Locale.US) else text.lowercase(Locale.US)
        onCommit?.invoke(out)
        if (shiftState == ShiftState.ON) shiftState = ShiftState.OFF
        if (autoCap && shiftState == ShiftState.OFF && (out == "." || out == "!" || out == "?")) {
            shiftState = ShiftState.ON
        }
    }

    private fun commitSpace() {
        onCommit?.invoke(" ")
        if (autoCap && shiftState == ShiftState.OFF) shiftState = ShiftState.ON
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (activePointerId != -1) return true // ignore secondary pointers
                activePointerId = event.getPointerId(0)
                val k = keyAt(event.x, event.y)
                pressedKey = k
                popupKey = null
                longPressFired = false
                if (k != null) {
                    feedback()
                    when (k.type) {
                        KeyType.CHAR, KeyType.NUM, KeyType.EMOJI_CHAR -> if (popupEnabled) popupKey = k
                        KeyType.SHIFT -> toggleShift()
                        KeyType.BACKSPACE -> {
                            onBackspace?.invoke()
                            backspaceRepeating = true
                            handler.postDelayed(backspaceRunnable, 450L)
                        }
                        KeyType.SPACE -> handler.postDelayed(spaceLongPressRunnable, 450L)
                        else -> {}
                    }
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (activePointerId == -1) return true
                val pi = event.findPointerIndex(activePointerId)
                if (pi < 0) return true
                val k = keyAt(event.getX(pi), event.getY(pi))
                if (k !== pressedKey) {
                    handler.removeCallbacks(backspaceRunnable)
                    backspaceRepeating = false
                    handler.removeCallbacks(spaceLongPressRunnable)
                    pressedKey = k
                    popupKey = if (popupEnabled && popupEligible(k)) k else null
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (activePointerId == -1) return true
                val pi = event.findPointerIndex(activePointerId)
                if (pi < 0) {
                    cancelTouch()
                    invalidate()
                    return true
                }
                val k = keyAt(event.getX(pi), event.getY(pi))
                val wasPressed = pressedKey
                val wasLong = longPressFired
                handler.removeCallbacks(backspaceRunnable)
                handler.removeCallbacks(spaceLongPressRunnable)
                backspaceRepeating = false
                longPressFired = false
                activePointerId = -1
                pressedKey = null
                popupKey = null
                if (k != null && k === wasPressed) {
                    when (k.type) {
                        KeyType.CHAR -> commitChar(k.output)
                        KeyType.NUM -> onCommit?.invoke(k.output)
                        KeyType.EMOJI_CHAR -> onCommit?.invoke(k.output)
                        KeyType.SPACE -> if (!wasLong) commitSpace()
                        KeyType.RETURN -> {
                            onEnter?.invoke()
                            if (autoCap && shiftState == ShiftState.OFF) shiftState = ShiftState.ON
                        }
                        KeyType.TO_NUMBERS -> switchPage(Page.NUMBERS)
                        KeyType.TO_SYMBOLS -> switchPage(Page.SYMBOLS)
                        KeyType.TO_LETTERS -> switchPage(Page.LETTERS)
                        KeyType.TO_EMOJI -> switchPage(Page.EMOJI)
                        KeyType.SHIFT, KeyType.BACKSPACE -> {}
                    }
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelTouch()
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    // ---------------------------------------------------------------------------------------------
    // Drawing
    // ---------------------------------------------------------------------------------------------

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val u = s
        // Slate-blue brushed metal well: the signature iOS 4 keyboard background.
        fill.style = Paint.Style.FILL
        fill.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(0xFF98A1AF.toInt(), 0xFF8D97A7.toInt(), 0xFF7C8696.toInt(), 0xFF626C7C.toInt(), 0xFF525B6C.toInt()),
            floatArrayOf(0f, 0.16f, 0.48f, 0.84f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, fill)
        fill.shader = null

        // Faint vertical pinstripes, like the fine texture of the original keyboard backdrop.
        val stripeW = 7f * u
        var sx = stripeW
        while (sx < w) {
            fill.color = 0x0DFFFFFF
            canvas.drawRect(sx, 0f, sx + 1.1f * u, h, fill)
            fill.color = 0x0A000000
            canvas.drawRect(sx + 1.1f * u, 0f, sx + 2.1f * u, h, fill)
            sx += stripeW
        }

        // Top edge: a hairline of light and a soft shadow cast onto the backdrop.
        gloss.shader = LinearGradient(0f, 0f, 0f, 6f * u, 0x66000000, 0x00000000, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, 6f * u, gloss)
        gloss.shader = null
        fill.color = 0x66E4E9F0.toInt()
        canvas.drawRect(0f, 0f, w, max(1f, 1f * u), fill)
        fill.color = 0x33000000
        canvas.drawRect(0f, max(1f, 1f * u), w, 2.2f * u, fill)

        for (row in rows) {
            for (k in row) {
                if (k.type == KeyType.EMOJI_CHAR) drawEmojiKey(canvas, k, k === pressedKey)
                else drawKey(canvas, k, k === pressedKey)
            }
        }
        val pk = popupKey
        if (pk != null && popupEnabled) drawPopup(canvas, pk)
    }

    private fun drawKey(canvas: Canvas, k: Key, pressed: Boolean) {
        val u = s
        val r = k.rect
        val lip = 1.5f * u
        val main = RectF(r.left, r.top, r.right, r.bottom - lip)
        val rad = (if (k.type == KeyType.SPACE) 5.4f else 5.0f) * u
        val isReturn = k.type == KeyType.RETURN
        val isShift = k.type == KeyType.SHIFT
        val shiftActive = isShift && shiftState != ShiftState.OFF
        val special = k.special || isReturn || isShift || k.type == KeyType.BACKSPACE

        val colors: IntArray
        val positions: FloatArray
        val outline: Int
        val skirt: Int
        when {
            shiftActive -> {
                outline = 0xFF2B4B7E.toInt()
                skirt = 0xFF1B3359.toInt()
                if (pressed) {
                    colors = intArrayOf(0xFFC4D2E8.toInt(), 0xFFA8BCDC.toInt())
                    positions = floatArrayOf(0f, 1f)
                } else {
                    colors = intArrayOf(0xFFB9D2F3.toInt(), 0xFF82ACE0.toInt(), 0xFF4B7EC4.toInt(), 0xFF416FB0.toInt())
                    positions = floatArrayOf(0f, 0.45f, 0.9f, 1f)
                }
            }
            special -> {
                // Shift, delete, .?123, return: medium slate keys with white legends.
                outline = 0xFF3E4551.toInt()
                skirt = 0xFF2E3440.toInt()
                if (pressed) {
                    colors = intArrayOf(0xFF5F6978.toInt(), 0xFF4F5867.toInt())
                    positions = floatArrayOf(0f, 1f)
                } else {
                    colors = intArrayOf(0xFFA9B1C0.toInt(), 0xFF8F98A8.toInt(), 0xFF778192.toInt(), 0xFF6A7486.toInt())
                    positions = floatArrayOf(0f, 0.4f, 0.9f, 1f)
                }
            }
            k.type == KeyType.SPACE -> {
                // Space bar: a slightly darker, softer silver than the letter keys.
                outline = 0xFF666D77.toInt()
                skirt = 0xFF3C424C.toInt()
                if (pressed) {
                    colors = intArrayOf(0xFFC5CAD1.toInt(), 0xFFB3B9C1.toInt())
                    positions = floatArrayOf(0f, 1f)
                } else {
                    colors = intArrayOf(0xFFF4F5F7.toInt(), 0xFFE6E8EB.toInt(), 0xFFCED2D7.toInt(), 0xFFC3C8CE.toInt())
                    positions = floatArrayOf(0f, 0.4f, 0.9f, 1f)
                }
            }
            else -> {
                // Letter and number keys: bright silver-white with near-black legends.
                outline = 0xFF676D77.toInt()
                skirt = 0xFF3C424C.toInt()
                if (pressed) {
                    colors = intArrayOf(0xFFC7CCD3.toInt(), 0xFFB4BAC2.toInt())
                    positions = floatArrayOf(0f, 1f)
                } else {
                    colors = intArrayOf(0xFFFFFFFF.toInt(), 0xFFF5F6F8.toInt(), 0xFFE0E3E7.toInt(), 0xFFD2D6DC.toInt())
                    positions = floatArrayOf(0f, 0.4f, 0.9f, 1f)
                }
            }
        }

        // Soft contact shadow underneath the key.
        fill.style = Paint.Style.FILL
        fill.shader = null
        fill.color = 0x38000000
        canvas.drawRoundRect(RectF(r.left + 0.3f * u, r.top + 1.2f * u, r.right - 0.3f * u, r.bottom + 0.9f * u), rad, rad, fill)

        // Dark bottom lip gives the keycap its thickness.
        fill.color = skirt
        canvas.drawRoundRect(RectF(r.left, r.top + lip, r.right, r.bottom), rad, rad, fill)

        // Main key body.
        fill.shader = LinearGradient(0f, main.top, 0f, main.bottom, colors, positions, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(main, rad, rad, fill)
        fill.shader = null

        // Soft top sheen clipped to the keycap; no hard gloss line.
        canvas.save()
        canvas.clipPath(Ui.roundedPath(main.left, main.top, main.right, main.bottom, rad))
        val sheen = if (special && !shiftActive) 0x2EFFFFFF else 0x5AFFFFFF
        gloss.shader = LinearGradient(0f, main.top, 0f, main.top + main.height() * 0.46f, sheen, 0x00FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawRect(main.left, main.top, main.right, main.top + main.height() * 0.46f, gloss)
        gloss.shader = null
        canvas.restore()

        // 1px outline.
        val sw = max(1f, 0.9f * u)
        stroke.style = Paint.Style.STROKE
        stroke.shader = null
        stroke.color = outline
        stroke.strokeWidth = sw
        canvas.drawRoundRect(
            RectF(main.left + sw / 2f, main.top + sw / 2f, main.right - sw / 2f, main.bottom - sw / 2f),
            rad, rad, stroke
        )

        val cx = main.centerX()
        val cy = main.centerY()
        val white = 0xFFF8F9FB.toInt()
        val black = 0xFF0A0B0D.toInt()
        when (k.type) {
            KeyType.SHIFT -> drawShiftGlyph(canvas, cx, cy, 21f * u, shiftActive, shiftState == ShiftState.LOCKED)
            KeyType.BACKSPACE -> Glyphs.draw(canvas, "backspace", cx, cy, 22.5f * u, white, 1.9f * u)
            KeyType.TO_EMOJI -> drawSmiley(canvas, cx, cy, 20.5f * u, white)
            KeyType.RETURN -> {
                val fs = min(17f * u, main.height() * 0.52f)
                tp.draw(canvas, enterLabel, cx, cy + fs * 0.36f, fs, white, true, Paint.Align.CENTER, 0.9f * u, main.width() - 6f * u)
            }
            KeyType.SPACE -> {
                val fs = min(15.5f * u, main.height() * 0.48f)
                tp.draw(canvas, "space", cx, cy + fs * 0.36f, fs, 0xFF4E545D.toInt(), false, Paint.Align.CENTER, 0.5f * u, main.width() - 8f * u)
            }
            KeyType.CHAR -> {
                val fs = min(23f * u, main.height() * 0.72f)
                tp.draw(canvas, k.label, cx, cy + fs * 0.36f, fs, black, false, Paint.Align.CENTER)
            }
            KeyType.NUM -> {
                val fs = min(20.5f * u, main.height() * 0.68f)
                tp.draw(canvas, k.label, cx, cy + fs * 0.36f, fs, black, false, Paint.Align.CENTER)
            }
            else -> {
                val fs = min(16.5f * u, main.height() * 0.52f)
                val heavy = k.label.length <= 3
                tp.draw(canvas, k.label, cx, cy + fs * 0.36f, fs, white, heavy, Paint.Align.CENTER, 0.8f * u, main.width() - 6f * u)
            }
        }
    }

    private fun drawShiftGlyph(canvas: Canvas, cx: Float, cy: Float, size: Float, active: Boolean, locked: Boolean) {
        val u = s
        val h = size / 2f
        val p = Path()
        val top = cy - h * 0.98f
        val midY = cy + h * 0.02f
        val botY = cy + h * 0.50f
        p.moveTo(cx, top)
        p.lineTo(cx + h * 0.95f, midY)
        p.lineTo(cx + h * 0.45f, midY)
        p.lineTo(cx + h * 0.45f, botY)
        p.lineTo(cx - h * 0.45f, botY)
        p.lineTo(cx - h * 0.45f, midY)
        p.lineTo(cx - h * 0.95f, midY)
        p.close()
        if (active) {
            fill.shader = null
            fill.style = Paint.Style.FILL
            fill.color = 0xFFF8F9FB.toInt()
            canvas.drawPath(p, fill)
        } else {
            stroke.style = Paint.Style.STROKE
            stroke.shader = null
            stroke.color = 0xFFF8F9FB.toInt()
            stroke.strokeWidth = 1.8f * u
            stroke.strokeJoin = Paint.Join.ROUND
            stroke.strokeCap = Paint.Cap.ROUND
            canvas.drawPath(p, stroke)
        }
        if (locked) {
            fill.shader = null
            fill.style = Paint.Style.FILL
            fill.color = 0xFFF8F9FB.toInt()
            canvas.drawRoundRect(
                RectF(cx - h * 0.55f, cy + h * 0.76f, cx + h * 0.55f, cy + h * 0.76f + 2.3f * u),
                1.1f * u, 1.1f * u, fill
            )
        }
    }

    private fun drawSmiley(canvas: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        val u = s
        val h = size / 2f
        stroke.style = Paint.Style.STROKE
        stroke.shader = null
        stroke.color = color
        stroke.strokeWidth = 1.7f * u
        stroke.strokeCap = Paint.Cap.ROUND
        canvas.drawCircle(cx, cy, h * 0.9f, stroke)
        fill.shader = null
        fill.style = Paint.Style.FILL
        fill.color = color
        canvas.drawCircle(cx - h * 0.32f, cy - h * 0.2f, h * 0.11f, fill)
        canvas.drawCircle(cx + h * 0.32f, cy - h * 0.2f, h * 0.11f, fill)
        val smile = RectF(cx - h * 0.48f, cy - h * 0.3f, cx + h * 0.48f, cy + h * 0.5f)
        canvas.drawArc(smile, 25f, 130f, false, stroke)
    }

    private fun drawEmojiKey(canvas: Canvas, k: Key, pressed: Boolean) {
        val u = s
        val r = k.rect
        if (pressed) {
            fill.shader = null
            fill.style = Paint.Style.FILL
            fill.color = 0x55FFFFFF
            canvas.drawRoundRect(r, 5f * u, 5f * u, fill)
        }
        val fs = min(r.height() * 0.72f, r.width() * 0.72f)
        tp.draw(canvas, k.label, r.centerX(), r.centerY() + fs * 0.36f, fs, 0xFFFFFFFF.toInt(), false, Paint.Align.CENTER)
    }

    private fun drawPopup(canvas: Canvas, k: Key) {
        val u = s
        val r = k.rect
        val bw = max(r.width() * 1.28f, 42f * u)
        val bh = 38f * u + r.height() * 0.62f
        val cx = r.centerX().coerceIn(bw / 2f + 3f * u, max(bw / 2f + 3f * u, width - bw / 2f - 3f * u))
        val bottom = r.top - 8f * u
        val top = max(3f * u, bottom - bh)
        val rect = RectF(cx - bw / 2f, top, cx + bw / 2f, top + bh)
        val rad = 8f * u

        // Soft drop shadow.
        fill.style = Paint.Style.FILL
        fill.shader = null
        fill.color = 0x55000000
        canvas.drawRoundRect(RectF(rect.left + 0.5f * u, rect.top + 3f * u, rect.right + 0.5f * u, rect.bottom + 4f * u), rad, rad, fill)

        // Pointer: a short tail linking the bubble to the key that is being pressed.
        val tipX = r.centerX().coerceIn(rect.left + rad + 7f * u, rect.right - rad - 7f * u)
        val tipY = min(bottom + 8f * u, r.top + 1f * u)
        val tri = Path()
        tri.moveTo(tipX - 7.5f * u, rect.bottom - 4f * u)
        tri.lineTo(tipX, tipY)
        tri.lineTo(tipX + 7.5f * u, rect.bottom - 4f * u)
        tri.close()
        fill.color = 0xFFC9CDD4.toInt()
        canvas.drawPath(tri, fill)

        // Light silver bubble, matching the keycaps instead of a dark tooltip.
        fill.shader = LinearGradient(
            0f, rect.top, 0f, rect.bottom,
            intArrayOf(0xFFFFFFFF.toInt(), 0xFFF2F3F5.toInt(), 0xFFD9DCE1.toInt(), 0xFFC7CBD2.toInt()),
            floatArrayOf(0f, 0.4f, 0.86f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(rect, rad, rad, fill)
        fill.shader = null

        canvas.save()
        canvas.clipPath(Ui.roundedPath(rect.left, rect.top, rect.right, rect.bottom, rad))
        gloss.shader = LinearGradient(0f, rect.top, 0f, rect.top + bh * 0.46f, 0x88FFFFFF.toInt(), 0x00FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawRect(rect.left, rect.top, rect.right, rect.top + bh * 0.46f, gloss)
        gloss.shader = null
        canvas.restore()

        // Outline for the bubble and the two sides of the tail.
        val sw = max(1f, 0.9f * u)
        stroke.style = Paint.Style.STROKE
        stroke.shader = null
        stroke.color = 0xFF555C67.toInt()
        stroke.strokeWidth = sw
        stroke.strokeJoin = Paint.Join.ROUND
        canvas.drawRoundRect(RectF(rect.left + sw / 2f, rect.top + sw / 2f, rect.right - sw / 2f, rect.bottom - sw / 2f), rad, rad, stroke)
        val sides = Path()
        sides.moveTo(tipX - 7.5f * u, rect.bottom - 1.2f * u)
        sides.lineTo(tipX, tipY)
        sides.lineTo(tipX + 7.5f * u, rect.bottom - 1.2f * u)
        canvas.drawPath(sides, stroke)

        val fs = if (k.type == KeyType.EMOJI_CHAR) 30f * u else min(31f * u, bh * 0.56f)
        tp.draw(canvas, k.label, rect.centerX(), rect.centerY() + fs * 0.36f, fs, 0xFF0A0B0D.toInt(), false, Paint.Align.CENTER)
    }

    companion object {
        private val EMOJI = listOf(
            "😀", "😁", "😂", "😃", "😄", "😅", "😆", "😉",
            "😊", "😋", "😎", "😍", "😘", "😗", "😙", "😚",
            "🙂", "🤗", "🤔", "😐", "😑", "😶", "🙄", "😏",
            "😣", "😥", "😮", "🤐", "😯", "😪", "😫", "😴",
            "😌", "😛", "😜", "😝", "🤤", "😒", "😓", "😔",
            "😕", "🙃", "🤑", "😲", "🙁", "😖", "😞", "😟"
        )
    }
}
