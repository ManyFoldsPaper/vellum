package com.vellum.store

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import com.vellum.design.Glyphs
import com.vellum.design.TextPainter

/** Shared Canvas helpers: monogram tiles, rounded bitmaps, palette. */
object DrawKit {
    private val palette = intArrayOf(
        0xFF4A90D9.toInt(), 0xFFE0664A.toInt(), 0xFF4FA36F.toInt(), 0xFF8E6FC4.toInt(),
        0xFFD99A2B.toInt(), 0xFF3F8FA8.toInt(), 0xFFC2557A.toInt(), 0xFF6B7C93.toInt()
    )

    fun colorFor(key: String): Int {
        var h = key.hashCode()
        h = h xor (h ushr 16)
        h *= 0x45d9f3b
        h = h xor (h ushr 16)
        return palette[(h and 0x7FFFFFFF) % palette.size]
    }

    fun lighten(c: Int, f: Float): Int = Color.rgb(
        (Color.red(c) * f).toInt().coerceIn(0, 255),
        (Color.green(c) * f).toInt().coerceIn(0, 255),
        (Color.blue(c) * f).toInt().coerceIn(0, 255)
    )

    fun darken(c: Int, f: Float): Int = Color.rgb(
        (Color.red(c) * f).toInt().coerceIn(0, 255),
        (Color.green(c) * f).toInt().coerceIn(0, 255),
        (Color.blue(c) * f).toInt().coerceIn(0, 255)
    )

    private val gloss = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tile = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

    /** iOS-style glossy monogram tile shown while a real icon is loading or unavailable. */
    fun drawMonogram(c: Canvas, tp: TextPainter, letter: String, key: String, rect: RectF, radius: Float) {
        val col = colorFor(key)
        tile.shader = LinearGradient(rect.left, rect.top, rect.left, rect.bottom,
            intArrayOf(lighten(col, 1.32f), col, darken(col, 0.76f)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        c.drawRoundRect(rect, radius, radius, tile)
        val save = c.save()
        c.clipPath(com.vellum.design.Ui.roundedPath(rect.left, rect.top, rect.right, rect.bottom, radius))
        gloss.shader = LinearGradient(rect.left, rect.top, rect.left, rect.top + rect.height() * 0.5f,
            0x66FFFFFF, 0x08FFFFFF, Shader.TileMode.CLAMP)
        c.drawRect(rect.left, rect.top, rect.right, rect.top + rect.height() * 0.5f, gloss)
        c.restoreToCount(save)
        stroke.strokeWidth = Math.max(1f, rect.width() * 0.02f)
        stroke.color = 0x55000000
        c.drawRoundRect(rect, radius, radius, stroke)
        val size = rect.height() * 0.54f
        tp.draw(c, letter, rect.centerX(), rect.centerY() + size * 0.36f, size, Color.WHITE, true, Paint.Align.CENTER, rect.height() * 0.025f)
    }

    /** Draws a square icon bitmap (aspect preserved) inside [rect] with rounded corners. */
    fun drawIcon(c: Canvas, bmp: Bitmap, rect: RectF, radius: Float) {
        val side = Math.min(rect.width(), rect.height())
        val dst = RectF(rect.centerX() - side / 2f, rect.centerY() - side / 2f, rect.centerX() + side / 2f, rect.centerY() + side / 2f)
        val save = c.save()
        c.clipPath(com.vellum.design.Ui.roundedPath(dst.left, dst.top, dst.right, dst.bottom, radius))
        c.drawBitmap(bmp, null, dst, bmpPaint)
        c.restoreToCount(save)
        stroke.strokeWidth = Math.max(1f, side * 0.015f)
        stroke.color = 0x40000000
        c.drawRoundRect(dst, radius, radius, stroke)
    }

    /** Draws a screenshot bitmap center-cropped into [dst] with rounded corners. */
    fun drawShot(c: Canvas, bmp: Bitmap, dst: RectF, radius: Float) {
        val bw = bmp.width.toFloat(); val bh = bmp.height.toFloat()
        if (bw <= 0f || bh <= 0f) return
        val dstAspect = dst.width() / dst.height()
        val srcAspect = bw / bh
        val src = Rect()
        if (srcAspect > dstAspect) {
            val sw = (bh * dstAspect).toInt().coerceAtLeast(1)
            val left = ((bmp.width - sw) / 2).coerceAtLeast(0)
            src.set(left, 0, left + sw, bmp.height)
        } else {
            val sh = (bw / dstAspect).toInt().coerceAtLeast(1)
            // Screenshots usually have their important content at the top; bias the crop upward.
            val top = ((bmp.height - sh) * 0.25f).toInt().coerceAtLeast(0)
            src.set(0, top, bmp.width, top + sh)
        }
        val save = c.save()
        c.clipPath(com.vellum.design.Ui.roundedPath(dst.left, dst.top, dst.right, dst.bottom, radius))
        c.drawBitmap(bmp, src, dst, bmpPaint)
        c.restoreToCount(save)
        stroke.strokeWidth = Math.max(1f, dst.width() * 0.012f)
        stroke.color = 0x55000000
        c.drawRoundRect(dst, radius, radius, stroke)
    }

    /** Simple rounded glossy blue pill, used for chips and small call-to-action labels. */
    fun drawPill(c: Canvas, rect: RectF, pressed: Boolean = false, green: Boolean = false, radius: Float = rect.height() / 2f) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val colors = when {
            green && pressed -> intArrayOf(0xFF2C7A45.toInt(), 0xFF1F5E33.toInt())
            green -> intArrayOf(0xFF8FD9A2.toInt(), 0xFF4FAE6C.toInt(), 0xFF2D8A4C.toInt())
            pressed -> intArrayOf(0xFF2F5B95.toInt(), 0xFF244A7D.toInt())
            else -> intArrayOf(0xFFA9C8EE.toInt(), 0xFF6996D0.toInt(), 0xFF3B6CAF.toInt())
        }
        p.shader = LinearGradient(0f, rect.top, 0f, rect.bottom, colors, floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        c.drawRoundRect(rect, radius, radius, p)
        val save = c.save()
        c.clipPath(com.vellum.design.Ui.roundedPath(rect.left, rect.top, rect.right, rect.bottom, radius))
        val g = Paint(Paint.ANTI_ALIAS_FLAG)
        g.shader = LinearGradient(0f, rect.top, 0f, rect.top + rect.height() * 0.55f, 0x55FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawRect(rect.left, rect.top, rect.right, rect.top + rect.height() * 0.55f, g)
        c.restoreToCount(save)
        stroke.strokeWidth = Math.max(1f, rect.height() * 0.035f)
        stroke.color = if (green) 0xFF1E5A33.toInt() else 0xFF27476F.toInt()
        c.drawRoundRect(rect, radius, radius, stroke)
    }
}

/** Draws one of the design-system glyphs as a Drawable (for EditText compound icons etc.). */
class GlyphDrawable(private val glyph: String, private val sizePx: Int, private val color: Int) : Drawable() {
    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val s = Math.min(b.width(), b.height()).toFloat()
        Glyphs.draw(canvas, glyph, b.exactCenterX(), b.exactCenterY(), s * 0.96f, color)
    }

    override fun getIntrinsicWidth(): Int = sizePx
    override fun getIntrinsicHeight(): Int = sizePx
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
