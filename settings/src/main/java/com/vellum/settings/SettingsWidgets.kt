package com.vellum.settings

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.vellum.design.Glyphs
import com.vellum.design.IconEngine
import com.vellum.design.Passcode
import com.vellum.design.SettingsClient
import com.vellum.design.TextPainter
import com.vellum.design.Ui
import com.vellum.design.VellumPrefs
import com.vellum.design.VellumWallpapers
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Small typed access layer around SettingsClient used by the Settings UI. */
object Settingz {
    fun bool(c: Context, key: String, def: Boolean) = SettingsClient.getBoolean(c, key, def)
    fun str(c: Context, key: String, def: String? = null) = SettingsClient.getString(c, key, def)
    fun int(c: Context, key: String, def: Int) = SettingsClient.getInt(c, key, def)
    fun flt(c: Context, key: String, def: Float) = SettingsClient.getFloat(c, key, def)
    fun lng(c: Context, key: String, def: Long) = SettingsClient.getLong(c, key, def)

    /** Writes through the launcher provider (automatic local fallback if launcher is missing). */
    fun put(c: Context, key: String, value: Any): Boolean {
        val ok = SettingsClient.put(c, key, value)
        if (!ok) {
            // SettingsClient already persisted a local fallback; let the UI reflect it and note it.
            val installed = try { SettingsClient.launcherInstalled(c) } catch (_: Throwable) { false }
            if (!installed) Ui.toast(c, "Vellum launcher not installed — saved locally for now")
        }
        return true
    }

    fun providerAvailable(c: Context): Boolean = try {
        SettingsClient.snapshot(c, 0).getBoolean("_provider", false)
    } catch (_: Throwable) { false }
}

// ------------------------------------------------------------------------------------------------
// Wallpaper preview and preset rows
// ------------------------------------------------------------------------------------------------

/** Live system-wallpaper preview with a miniature lock-screen clock. */
class WallpaperPreviewView(context: Context, private val scale: Float) : View(context) {
    private val d = resources.displayMetrics.density
    private val tp = TextPainter()
    private var wallpaper: Drawable? = null
    private var fallback: Bitmap? = null

    fun refresh() {
        wallpaper = try { VellumWallpapers.systemWallpaper(context) } catch (_: Throwable) { null }
        fallback = null
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, (206f * min(scale, 1.2f) * d).roundToInt())
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val inset = 10f * d
        val rect = RectF(inset, 4f * d, w - inset, h - 4f * d)
        val radius = 9f * d
        // Shadow.
        canvas.drawRoundRect(RectF(rect.left + 1f * d, rect.top + 3f * d, rect.right + 1f * d, rect.bottom + 3f * d), radius, radius,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000; setShadowLayer(6f * d, 0f, 2f * d, 0x99000000.toInt()) })
        canvas.save(); canvas.clipPath(Ui.roundedPath(rect.left, rect.top, rect.right, rect.bottom, radius))
        val wp = wallpaper
        var drawn = false
        if (wp != null) {
            try { VellumWallpapers.drawCenterCrop(canvas, wp, rect.width().roundToInt(), rect.height().roundToInt()); canvas.translate(rect.left, rect.top); drawn = true } catch (_: Throwable) { drawn = false }
        }
        if (!drawn) {
            canvas.translate(rect.left, rect.top)
            val id = Settingz.str(context, VellumPrefs.WALLPAPER_ID, "droplets") ?: "droplets"
            val bmp = fallback ?: VellumWallpapers.render(context, id, 360, 520).also { fallback = it }
            canvas.drawBitmap(bmp, null, RectF(0f, 0f, rect.width(), rect.height()), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        // Miniature clock.
        val rw = rect.width(); val rh = rect.height()
        val clockSize = rh * 0.21f
        val cp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textAlign = Paint.Align.CENTER; textSize = clockSize
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            setShadowLayer(3f * d, 0f, 1.5f * d, 0x99000000.toInt())
        }
        canvas.drawText("9:41", rw / 2f, rh * 0.33f, cp)
        tp.draw(canvas, "Slide to unlock preview", rw / 2f, rh - 14f * d, 10f * d, 0xCCFFFFFF.toInt(), false, Paint.Align.CENTER, 0.8f * d)
        // Gloss over preview.
        val gloss = Paint(Paint.ANTI_ALIAS_FLAG)
        gloss.shader = LinearGradient(0f, 0f, 0f, rh * 0.5f, 0x22FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, rw, rh * 0.5f, gloss)
        canvas.restore()
        canvas.drawRoundRect(rect, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1.4f * d; color = 0xCC3A4553.toInt()
        })
        canvas.drawRoundRect(RectF(rect.left + 1.2f * d, rect.top + 1.2f * d, rect.right - 1.2f * d, rect.bottom - 1.2f * d), radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1f * d; color = 0x55FFFFFF
        })
    }
}

/** Wallpaper preset choice: real generated thumbnail + title + selection tick. */
class WallpaperRowView(context: Context, private val presetId: String, private val scale: Float, private val selected: Boolean) : View(context) {
    var onClick: (() -> Unit)? = null
    private val d = resources.displayMetrics.density
    private val tp = TextPainter()
    private var thumb: Bitmap? = null
    private var enabled = true
    private var last = false

    init { isClickable = true }

    fun setLast(v: Boolean) { last = v; invalidate() }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (76f * scale * d).roundToInt())
    }

    private fun thumbRect(w: Float, h: Float): RectF {
        val th = h - 14f * d
        val tw = th * 0.66f
        return RectF(10f * d, 7f * d, 10f * d + tw, 7f * d + th)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (isPressed) canvas.drawRect(0f, 0f, w, h, Paint().apply { color = 0xFF2F6FD8.toInt() })
        val r = thumbRect(w, h)
        val bmp = thumb ?: VellumWallpapers.render(context, presetId, 220, 330).also { thumb = it }
        canvas.save(); canvas.clipPath(Ui.roundedPath(r.left, r.top, r.right, r.bottom, 6f * d))
        canvas.drawBitmap(bmp, null, r, Paint(Paint.FILTER_BITMAP_FLAG))
        canvas.restore()
        canvas.drawRoundRect(r, 6f * d, 6f * d, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1.1f * d; color = 0xFF2C3642.toInt()
        })
        val titleX = r.right + 13f * d
        val title = VellumWallpapers.title(presetId)
        val fs = 16.5f * scale * d
        tp.draw(canvas, title, titleX, h / 2f + fs * 0.36f, fs, if (isPressed) Color.WHITE else 0xFF111111.toInt(), false, Paint.Align.LEFT, 0f, w - titleX - 42f * d)
        if (selected) Glyphs.draw(canvas, "check", w - 22f * d, h / 2f, 15f * d, if (isPressed) Color.WHITE else 0xFF2F6FD8.toInt(), 2.6f * d)
        if (!last) canvas.drawRect(titleX, h - 1f * d, w, h, Paint().apply { color = 0x55A0A5AE })
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { setPressed(true); return true }
            MotionEvent.ACTION_CANCEL -> setPressed(false)
            MotionEvent.ACTION_UP -> {
                val was = isPressed; setPressed(false)
                if (was && event.x >= 0 && event.x <= width && event.y >= 0 && event.y <= height) { performClick(); onClick?.invoke() }
            }
        }
        return true
    }
}

// ------------------------------------------------------------------------------------------------
// Passcode entry dialog
// ------------------------------------------------------------------------------------------------

class PasscodeEntryView(
    context: Context,
    private val titleText: String,
    private val subtitleText: String,
    private val scale: Float,
    private val onCode: (String) -> Boolean
) : View(context) {
    var dialog: Dialog? = null
    private val d = resources.displayMetrics.density
    private val tp = TextPainter()
    private var entered = ""
    private var error = false
    private var errorAt = 0L
    private var pressKey = -1
    private var pressCancel = false
    private var panelW = 0; private var panelH = 0
    private var headerH = 0f; private var rowH = 0f; private var cancelH = 0f; private var radius = 0f; private var gapX = 0f; private var cy0 = 0f

    private val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "", "0", "del")
    private val letters = mapOf('2' to "ABC", '3' to "DEF", '4' to "GHI", '5' to "JKL", '6' to "MNO", '7' to "PQRS", '8' to "TUV", '9' to "WXYZ")

    init { isClickable = true }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val dm = resources.displayMetrics
        val fit = min(1f, (dm.heightPixels * 0.78f) / (474f * d))
        val s = scale * fit
        panelW = min((306f * s * d).toInt(), MeasureSpec.getSize(widthMeasureSpec) - (16f * d).toInt())
        headerH = 98f * s * d
        rowH = 66f * s * d
        cancelH = 52f * s * d
        panelH = (headerH + 4f * rowH + cancelH + 8f * d).toInt()
        radius = 13f * d
        gapX = panelW * 0.255f
        cy0 = headerH + rowH * 0.5f
        setMeasuredDimension(panelW, panelH)
    }

    private fun keyRect(i: Int): RectF {
        val col = i % 3; val row = i / 3
        val r = min(gapX * 0.42f, rowH * 0.40f)
        val cx = panelW / 2f + (col - 1) * gapX
        val cy = cy0 + row * rowH
        return RectF(cx - r, cy - r, cx + r, cy + r)
    }

    private fun cancelRect(): RectF {
        val r = RectF(14f * d, panelH - cancelH + 4f * d, panelW - 14f * d, panelH - 10f * d)
        return r
    }

    override fun onDraw(canvas: Canvas) {
        val w = panelW.toFloat(); val h = panelH.toFloat()
        val rad = radius
        // Panel shadow + gradient (classic blue sheet).
        canvas.drawRoundRect(RectF(3f * d, 5f * d, w - 3f * d, h - 1f * d), rad, rad, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000; setShadowLayer(10f * d, 0f, 4f * d, 0x99000000.toInt()) })
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(0xFFD0DCEB.toInt(), 0xFF93ACCC.toInt(), 0xFF6685AF.toInt(), 0xFF4A6B97.toInt()),
            floatArrayOf(0f, .38f, .62f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(RectF(0f, 0f, w, h), rad, rad, p)
        canvas.save(); canvas.clipPath(Ui.roundedPath(0f, 0f, w, h, rad))
        val gl = Paint(Paint.ANTI_ALIAS_FLAG); gl.shader = LinearGradient(0f, 0f, 0f, h * .5f, 0x55FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h * .5f, gl)
        canvas.restore()
        canvas.drawRoundRect(RectF(0.5f * d, 0.5f * d, w - 0.5f * d, h - 0.5f * d), rad, rad,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f * d; color = 0x99000000.toInt() })
        // Darker keypad well.
        val well = RectF(8f * d, headerH - 6f * d, w - 8f * d, h - cancelH + 2f * d)
        canvas.drawRoundRect(well, 10f * d, 10f * d, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33000000 })

        val ts = 18f * scale * d * min(1f, panelW / (306f * scale * d))
        tp.draw(canvas, titleText, w / 2f, 28f * d, ts, Color.WHITE, true, Paint.Align.CENTER, 1f * d, w - 20f * d)
        val ss = 12.5f * d * min(1f, panelW / (306f * scale * d))
        tp.draw(canvas, subtitleText, w / 2f, 49f * d, ss, 0xFFEAF1FA.toInt(), false, Paint.Align.CENTER, 0.6f * d, w - 20f * d)

        // Dots.
        val dotsY = 74f * d * min(1f, panelW / (306f * scale * d)) + (if (headerH > 100f * d) (headerH - 100f * d) / 2f else 0f)
        val dotR = 6.2f * d
        val gap = 22f * d
        val now = System.currentTimeMillis()
        val shake = if (error) kotlin.math.sin((now - errorAt) / 28.0).toFloat() * 8f * d * (1f - ((now - errorAt) / 400f).coerceIn(0f, 1f)) else 0f
        if (error && now - errorAt > 450L) { error = false }
        for (i in 0 until 4) {
            val cx = w / 2f + (i - 1.5f) * gap + shake
            if (i < entered.length) {
                canvas.drawCircle(cx, dotsY, dotR + 1f * d, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000 })
                canvas.drawCircle(cx, dotsY, dotR, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (error) 0xFFFF5A4A.toInt() else Color.WHITE })
            } else canvas.drawCircle(cx, dotsY, dotR, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = 1.6f * d; color = 0xCCFFFFFF.toInt()
            })
        }

        // Keys.
        for (i in keys.indices) {
            val label = keys[i]
            if (label.isEmpty()) continue
            val r = keyRect(i)
            val pressed = pressKey == i
            val cx = r.centerX(); val cy = r.centerY(); val kr = r.width() / 2f
            if (!pressed) {
                canvas.drawCircle(cx, cy + 1.2f * d, kr, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000 })
                canvas.drawCircle(cx, cy, kr, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = android.graphics.RadialGradient(cx, cy - kr * .35f, kr * 1.55f,
                        intArrayOf(0xDD5B6572.toInt(), 0xCC2B323C.toInt(), 0xDD15191F.toInt()), floatArrayOf(0f, .58f, 1f), Shader.TileMode.CLAMP)
                })
                canvas.drawCircle(cx, cy, kr, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f * d; color = 0x88FFFFFF.toInt() })
            } else {
                canvas.drawCircle(cx, cy, kr, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = android.graphics.RadialGradient(cx, cy - kr * .3f, kr * 1.6f, 0xDD7A8696.toInt(), 0xDD2A313B.toInt(), Shader.TileMode.CLAMP)
                })
            }
            if (label == "del") {
                Glyphs.draw(canvas, "backspace", cx, cy, kr * 0.86f, Color.WHITE, 2f * d)
            } else {
                val fs = kr * 0.98f
                val p2 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE; textSize = fs; textAlign = Paint.Align.CENTER
                    typeface = Typeface.create("sans-serif", Typeface.NORMAL)
                    setShadowLayer(1.2f * d, 0f, 1f * d, 0xAA000000.toInt())
                }
                canvas.drawText(label, cx, cy + fs * 0.35f, p2)
                val l = letters[label[0]]
                if (l != null) {
                    val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = 0xCCFFFFFF.toInt(); textSize = kr * 0.26f; textAlign = Paint.Align.CENTER
                        typeface = Typeface.create("sans-serif", Typeface.BOLD); letterSpacing = 0.10f
                    }
                    canvas.drawText(l, cx, cy + kr * 0.52f, lp)
                }
            }
        }

        // Cancel button.
        val cr = cancelRect()
        val cp = Paint(Paint.ANTI_ALIAS_FLAG)
        cp.shader = LinearGradient(0f, cr.top, 0f, cr.bottom,
            if (pressCancel) intArrayOf(0xFF9AA3AF.toInt(), 0xFF6F7885.toInt()) else intArrayOf(0xFFFFFFFF.toInt(), 0xFFDDE2E8.toInt(), 0xFFB9C0C9.toInt()),
            if (pressCancel) floatArrayOf(0f, 1f) else floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(cr, 8f * d, 8f * d, cp)
        canvas.drawRoundRect(cr, 8f * d, 8f * d, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f * d; color = 0xFF5F6874.toInt() })
        val cfs = 15f * d
        tp.draw(canvas, "Cancel", cr.centerX(), cr.centerY() + cfs * 0.36f, cfs, if (pressCancel) Color.WHITE else 0xFF30353C.toInt(), true, Paint.Align.CENTER, 0f)
    }

    private fun keyAt(x: Float, y: Float): Int {
        for (i in keys.indices) {
            if (keys[i].isEmpty()) continue
            val r = keyRect(i)
            val grown = RectF(r.left - 5f * d, r.top - 5f * d, r.right + 5f * d, r.bottom + 5f * d)
            if (grown.contains(x, y)) return i
        }
        return -1
    }

    private fun submitDigit(str: String) {
        if (error) { entered = ""; error = false }
        if (entered.length >= 4) return
        entered += str
        invalidate()
        if (entered.length == 4) {
            val code = entered
            postDelayed({
                if (dialog?.isShowing != true) return@postDelayed
                if (onCode(code)) {
                    dialog?.dismiss()
                } else {
                    error = true; errorAt = System.currentTimeMillis(); entered = ""
                    invalidate()
                }
            }, 80L)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val cr = cancelRect()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (cr.contains(event.x, event.y)) { pressCancel = true; invalidate(); return true }
                pressKey = keyAt(event.x, event.y); invalidate(); return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!pressCancel) { val k = keyAt(event.x, event.y); if (k != pressKey) { pressKey = k; invalidate() } }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val wasCancel = pressCancel; val k = pressKey
                pressCancel = false; pressKey = -1; invalidate()
                if (wasCancel) { if (cr.contains(event.x, event.y)) { performClick(); dialog?.dismiss() }; return true }
                if (k >= 0 && keyAt(event.x, event.y) == k) {
                    val label = keys[k]
                    if (label == "del") { if (entered.isNotEmpty()) entered = entered.dropLast(1); invalidate() }
                    else submitDigit(label)
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> { pressKey = -1; pressCancel = false; invalidate() }
        }
        return true
    }
}

object PasscodePrompt {
    fun show(activity: Activity, scale: Float, title: String, subtitle: String, onCode: (String) -> Boolean): Dialog {
        val view = PasscodeEntryView(activity, title, subtitle, scale, onCode)
        val dialog = Dialog(activity, android.R.style.Theme_Translucent_NoTitleBar)
        dialog.setContentView(view)
        view.dialog = dialog
        dialog.setCanceledOnTouchOutside(false)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.CENTER)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            attributes = attributes.apply { dimAmount = 0.45f }
        }
        dialog.show()
        return dialog
    }
}

// ------------------------------------------------------------------------------------------------
// Root helpers (optional, never required)
// ------------------------------------------------------------------------------------------------

object RootUtil {
    private fun suBinaryPresent(): Boolean {
        val paths = listOf("/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su", "/system/sbin/su", "/vendor/bin/su", "/debug_ramdisk/su")
        if (paths.any { File(it).exists() }) return true
        return try {
            val p = ProcessBuilder("sh", "-c", "command -v su").redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText().trim()
            if (!p.waitFor(900, TimeUnit.MILLISECONDS)) { p.destroy(); return false }
            out.isNotEmpty() && p.exitValue() == 0
        } catch (_: Throwable) { false }
    }

    fun run(command: String, timeoutMs: Long = 5000L): Pair<Int, String> = try {
        val p = ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
        if (!p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) { p.destroy(); Pair(-1, "Timed out") }
        else Pair(p.exitValue(), p.inputStream.bufferedReader().readText().trim())
    } catch (t: Throwable) { Pair(-1, t.message ?: "Root unavailable") }

    /** Returns "available", "denied" or "absent" plus a detail line. */
    fun detect(): Pair<String, String> {
        if (!suBinaryPresent()) return Pair("absent", "No su binary found on this device. Vellum runs fully without root.")
        val (code, out) = run("id", 3500L)
        return if (code == 0 && out.contains("uid=0")) {
            val props = run("getprop ro.build.version.release; getprop ro.product.model", 2500L).second.replace("\n", " • ")
            Pair("available", "Root shell available (uid=0). $props")
        } else Pair("denied", "su exists but root access was not granted. ${out.take(90)}")
    }
}

// ------------------------------------------------------------------------------------------------
// Backup / restore helpers
// ------------------------------------------------------------------------------------------------

object BackupManager {
    val allowedKeys: List<String> = listOf(
        VellumPrefs.GLOSS, VellumPrefs.LABELS, VellumPrefs.TABLET_MODE, VellumPrefs.HOME_SCALE,
        VellumPrefs.PAGE_ANIM, VellumPrefs.JIGGLE, VellumPrefs.LAYOUT, VellumPrefs.HIDDEN_ITEMS,
        VellumPrefs.ICON_OVERRIDES, VellumPrefs.LABEL_OVERRIDES, VellumPrefs.WALLPAPER_ID,
        VellumPrefs.WALLPAPER_LOCK_SAME, VellumPrefs.LOCK_ENABLED, VellumPrefs.LOCK_TIMEOUT,
        VellumPrefs.LOCK_SHOW_CLOCK, VellumPrefs.PASSCODE_ENABLED, VellumPrefs.PASSCODE_HASH,
        VellumPrefs.PASSCODE_SALT, VellumPrefs.ROOT_ENABLED, VellumPrefs.KB_LAYOUT, VellumPrefs.KB_SOUND,
        VellumPrefs.KB_HAPTICS, VellumPrefs.KB_POPUP, VellumPrefs.BROWSER_HOME, VellumPrefs.BROWSER_SEARCH,
        VellumPrefs.BROWSER_BOOKMARKS, VellumPrefs.STORE_REPO, VellumPrefs.STORE_LAST_SYNC, VellumPrefs.STORE_WIFI_ONLY
    )

    fun defaultFilename(): String = "vellum-backup-${SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())}.json"

    fun build(ctx: Context): String {
        val snap = SettingsClient.snapshot(ctx, 0)
        val root = JSONObject()
        root.put("app", "vellum")
        root.put("format", 1)
        root.put("created", System.currentTimeMillis())
        root.put("version", "1.0.0")
        val settings = JSONObject()
        for (key in allowedKeys) {
            if (!snap.containsKey(key)) continue
            when (val v = snap.get(key)) {
                is Boolean -> settings.put(key, v)
                is Int -> settings.put(key, v)
                is Long -> settings.put(key, v)
                is Float -> settings.put(key, v.toDouble())
                is String -> settings.put(key, v)
            }
        }
        root.put("settings", settings)
        return root.toString(2)
    }

    /** Returns (countRestored, errorOrNull). */
    fun restore(ctx: Context, text: String): Pair<Int, String?> {
        if (text.length > 2_000_000) return Pair(0, "Backup file is too large (2 MB limit).")
        val root = try { JSONObject(text) } catch (_: Throwable) { return Pair(0, "This file is not valid JSON.") }
        if (root.optString("app") != "vellum") return Pair(0, "This is not a Vellum settings backup.")
        val settings = root.optJSONObject("settings") ?: return Pair(0, "The backup contains no settings section.")
        var count = 0
        var failed = 0
        var layout = settings.optString(VellumPrefs.LAYOUT, "")
        for (key in allowedKeys) {
            if (!settings.has(key) || settings.isNull(key)) continue
            val v: Any = settings.get(key)
            val ok = when (key) {
                VellumPrefs.LAYOUT -> {
                    if (layout.isNotEmpty()) {
                        try { JSONObject(layout); true } catch (_: Throwable) { failed++; false }
                    } else true
                }
                VellumPrefs.HIDDEN_ITEMS, VellumPrefs.ICON_OVERRIDES, VellumPrefs.LABEL_OVERRIDES -> {
                    val s = v as? String
                    if (s == null) { failed++; false } else try { JSONObject(s); true } catch (_: Throwable) { failed++; false }
                }
                else -> v is Boolean || v is Int || v is Long || v is Double || v is String
            }
            if (!ok) continue
            val stored: Any = when (v) {
                is Double -> v.toFloat()
                else -> v
            }
            if (Settingz.put(ctx, key, stored)) count++ else failed++
            if (key == VellumPrefs.LAYOUT && layout.isEmpty()) {
                // Ensure empty layout is written so launcher rebuilds the default workspace.
                Settingz.put(ctx, key, "")
            }
        }
        if (count == 0) return Pair(0, "No valid settings were found in the backup.")
        return Pair(count, if (failed > 0) "$failed value(s) were invalid and skipped." else null)
    }

    fun resetAll(ctx: Context) {
        Settingz.put(ctx, VellumPrefs.GLOSS, true)
        Settingz.put(ctx, VellumPrefs.LABELS, true)
        Settingz.put(ctx, VellumPrefs.TABLET_MODE, "auto")
        Settingz.put(ctx, VellumPrefs.HOME_SCALE, 1.0f)
        Settingz.put(ctx, VellumPrefs.PAGE_ANIM, true)
        Settingz.put(ctx, VellumPrefs.JIGGLE, true)
        Settingz.put(ctx, VellumPrefs.LAYOUT, "")
        Settingz.put(ctx, VellumPrefs.HIDDEN_ITEMS, "[]")
        Settingz.put(ctx, VellumPrefs.ICON_OVERRIDES, "{}")
        Settingz.put(ctx, VellumPrefs.LABEL_OVERRIDES, "{}")
        Settingz.put(ctx, VellumPrefs.LOCK_ENABLED, true)
        Settingz.put(ctx, VellumPrefs.LOCK_TIMEOUT, 60)
        Settingz.put(ctx, VellumPrefs.LOCK_SHOW_CLOCK, true)
        Settingz.put(ctx, VellumPrefs.PASSCODE_ENABLED, false)
        Settingz.put(ctx, VellumPrefs.PASSCODE_HASH, "")
        Settingz.put(ctx, VellumPrefs.PASSCODE_SALT, "")
        Settingz.put(ctx, VellumPrefs.ROOT_ENABLED, false)
        Settingz.put(ctx, VellumPrefs.KB_LAYOUT, "qwerty")
        Settingz.put(ctx, VellumPrefs.KB_SOUND, true)
        Settingz.put(ctx, VellumPrefs.KB_HAPTICS, true)
        Settingz.put(ctx, VellumPrefs.KB_POPUP, true)
        Settingz.put(ctx, VellumPrefs.BROWSER_HOME, "")
        Settingz.put(ctx, VellumPrefs.BROWSER_SEARCH, "google")
        Settingz.put(ctx, VellumPrefs.BROWSER_BOOKMARKS, "[]")
        Settingz.put(ctx, VellumPrefs.STORE_REPO, "https://f-droid.org/repo")
        Settingz.put(ctx, VellumPrefs.STORE_WIFI_ONLY, false)
    }
}
