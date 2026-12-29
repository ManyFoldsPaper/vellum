package com.vellum.design

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import java.util.Random
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * All wallpapers are original procedural artwork generated on-device. Nothing is downloaded
 * or extracted from Apple firmware, so the entire set is redistributable under the project license.
 */
object VellumWallpapers {
    data class Preset(val id: String, val title: String)
    val presets = listOf(
        Preset("droplets", "Droplets"),
        Preset("dusk", "Dusk"),
        Preset("linen", "Linen"),
        Preset("ocean", "Ocean"),
        Preset("graphite", "Graphite"),
        Preset("aurora", "Aurora")
    )

    private var cachedId: String? = null
    private var cached: Bitmap? = null

    fun title(id: String): String = presets.firstOrNull { it.id == id }?.title ?: "Droplets"

    fun render(context: Context, id: String, width: Int, height: Int): Bitmap {
        val w = width.coerceIn(360, 1440)
        val h = height.coerceIn(640, 3200)
        val c = cached
        if (c != null && !c.isRecycled && cachedId == id && c.width == w && c.height == h) return c
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        when (id) {
            "dusk" -> drawDusk(cv, w, h)
            "linen" -> drawLinen(cv, w, h)
            "ocean" -> drawOcean(cv, w, h)
            "graphite" -> drawGraphite(cv, w, h)
            "aurora" -> drawAurora(cv, w, h)
            else -> drawDroplets(cv, w, h)
        }
        cached?.recycle()
        cached = bmp
        cachedId = id
        return bmp
    }

    /** Applies a preset to the real Android wallpaper so the launcher, lock and recents all share it. */
    fun applyPreset(context: Context, id: String, includeLock: Boolean = true, persist: (String) -> Unit = {}): Boolean {
        return try {
            val dm = context.resources.displayMetrics
            val w = if (dm.widthPixels > dm.heightPixels) dm.heightPixels else dm.widthPixels
            val h = if (dm.widthPixels > dm.heightPixels) dm.widthPixels else dm.heightPixels
            val bmp = render(context, id, w, h)
            val wm = WallpaperManager.getInstance(context)
            if (Build.VERSION.SDK_INT >= 24) {
                val flags = WallpaperManager.FLAG_SYSTEM or if (includeLock) WallpaperManager.FLAG_LOCK else 0
                wm.setBitmap(bmp, null, true, flags)
            } else {
                wm.setBitmap(bmp)
            }
            persist(id)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun systemWallpaper(context: Context): android.graphics.drawable.Drawable? = try {
        WallpaperManager.getInstance(context).drawable
    } catch (_: Throwable) { null }

    /** Draw a drawable center-cropped into the destination rectangle. */
    fun drawCenterCrop(canvas: Canvas, d: android.graphics.drawable.Drawable, w: Int, h: Int, alpha: Int = 255) {
        val iw = d.intrinsicWidth.coerceAtLeast(1)
        val ih = d.intrinsicHeight.coerceAtLeast(1)
        val scale = maxOf(w.toFloat() / iw, h.toFloat() / ih)
        val dw = (iw * scale).toInt()
        val dh = (ih * scale).toInt()
        val left = (w - dw) / 2
        val top = (h - dh) / 2
        val oldA = d.alpha
        d.alpha = alpha
        d.setBounds(left, top, left + dw, top + dh)
        d.draw(canvas)
        d.alpha = oldA
    }

    private fun vGrad(c: Canvas, w: Int, h: Int, colors: IntArray) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), colors, null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
    }

    private fun drawDroplets(c: Canvas, w: Int, h: Int) {
        // Cool graphite glass with the characteristic calm, wide highlight of the 2010 era.
        vGrad(c, w, h, intArrayOf(0xFF66717D.toInt(), 0xFF3D4652.toInt(), 0xFF1E242C.toInt(), 0xFF0F1318.toInt()))
        val glow = Paint(Paint.ANTI_ALIAS_FLAG)
        glow.shader = RadialGradient(w * 0.5f, h * 0.30f, w * 0.9f,
            intArrayOf(0x55FFFFFF, 0x18DDE8F4, 0x00000000), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), glow)

        // Faint vertical brushed streaks.
        val streak = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1.2f }
        val rndStreak = Random(41)
        for (i in 0 until 90) {
            val x = rndStreak.nextFloat() * w
            val a = 3 + rndStreak.nextInt(7)
            streak.color = (a shl 24) or 0xFFFFFF
            c.drawLine(x, 0f, x + (rndStreak.nextFloat() - 0.5f) * 20f, h.toFloat(), streak)
        }

        // Water droplets: shadow, body, inner caustic and specular highlight.
        val rnd = Random(20100624L)
        val count = 105
        for (i in 0 until count) {
            val depth = rnd.nextFloat()
            val r = w * (0.007f + depth * depth * 0.036f)
            val cx = w * (0.03f + rnd.nextFloat() * 0.94f)
            val cy = h * (0.035f + rnd.nextFloat() * 0.93f)
            drawDroplet(c, cx, cy, r, 0.35f + depth * 0.65f, rnd)
        }
        // Vignette.
        val v = Paint(Paint.ANTI_ALIAS_FLAG)
        v.shader = RadialGradient(w * 0.5f, h * 0.45f, maxOf(w, h) * 0.78f,
            intArrayOf(0x00000000, 0x00000000, 0x66000000), floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), v)
    }

    private fun drawDroplet(c: Canvas, cx: Float, cy: Float, r: Float, alpha: Float, rnd: Random) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Soft drop shadow below/right.
        p.color = ((0.42f * alpha * 255).toInt() shl 24)
        c.drawCircle(cx + r * 0.16f, cy + r * 0.22f, r * 1.08f, p)
        // Glass body.
        p.shader = RadialGradient(cx - r * 0.35f, cy - r * 0.4f, r * 1.65f,
            intArrayOf((0x66FFFFFF * alpha).toInt(), (0x22FFFFFF * alpha).toInt(), (0x30000000 * alpha).toInt()),
            floatArrayOf(0f, 0.42f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, p)
        // Refracted bright crescent at the bottom.
        val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = r * 0.16f
            strokeCap = Paint.Cap.ROUND
            color = ((0x45FFFFFF * alpha).toInt())
        }
        c.drawArc(RectF(cx - r * 0.72f, cy - r * 0.72f, cx + r * 0.72f, cy + r * 0.72f), 30f, 85f, false, arc)
        // Specular highlight.
        p.shader = null
        p.color = ((0xD8FFFFFF * alpha).toInt())
        c.drawOval(RectF(cx - r * 0.48f, cy - r * 0.62f, cx - r * 0.08f, cy - r * 0.28f), p)
        p.color = ((0x88FFFFFF * alpha).toInt())
        c.drawCircle(cx - r * 0.3f, cy - r * 0.18f, r * 0.07f, p)
        // Small secondary droplet below some.
        if (rnd.nextInt(5) == 0 && r > 12) {
            val sr = r * 0.28f
            p.color = ((0x50000000 * alpha).toInt())
            c.drawCircle(cx + r * 0.2f, cy + r * 1.45f, sr * 1.1f, p)
            p.shader = RadialGradient(cx + r * 0.1f, cy + r * 1.35f, sr * 1.6f,
                intArrayOf((0x88FFFFFF * alpha).toInt(), (0x22FFFFFF * alpha).toInt(), (0x22000000 * alpha).toInt()),
                floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(cx + r * 0.2f, cy + r * 1.45f, sr, p)
            p.shader = null
        }
    }

    private fun drawDusk(c: Canvas, w: Int, h: Int) {
        vGrad(c, w, h, intArrayOf(0xFF171B4A.toInt(), 0xFF513078.toInt(), 0xFFC75B72.toInt(), 0xFFF4A261.toInt(), 0xFFF6D28B.toInt()))
        paintDistantHills(c, w, h, 0.70f, 0xF21C1738.toInt(), 1)
        paintDistantHills(c, w, h, 0.78f, 0xF20E0B1E.toInt(), 2)
        val sun = Paint(Paint.ANTI_ALIAS_FLAG)
        sun.shader = RadialGradient(w * 0.66f, h * 0.62f, w * 0.24f,
            intArrayOf(0xEEFFF3C4.toInt(), 0x88FFB86B.toInt(), 0x00FF8A5B), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(w * 0.66f, h * 0.62f, w * 0.24f, sun)
        sun.shader = null; sun.color = 0xFFFFF3CE.toInt(); c.drawCircle(w * 0.66f, h * 0.62f, w * 0.075f, sun)
    }

    private fun paintDistantHills(c: Canvas, w: Int, h: Int, base: Float, color: Int, seed: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG); p.color = color
        val path = Path()
        path.moveTo(0f, h.toFloat())
        path.lineTo(0f, h * base)
        val rnd = Random(seed * 97L + 5)
        var x = 0f
        while (x <= w) {
            val y = h * base - (sin((x / w) * 6.0 + seed) * 0.035f + (rnd.nextFloat() - 0.5f) * 0.02f).toFloat() * h
            path.lineTo(x, y)
            x += w / 16f
        }
        path.lineTo(w.toFloat(), h.toFloat()); path.close()
        c.drawPath(path, p)
    }

    private fun drawLinen(c: Canvas, w: Int, h: Int) {
        vGrad(c, w, h, intArrayOf(0xFF34373C.toInt(), 0xFF1D1F23.toInt(), 0xFF111214.toInt()))
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1f }
        val step = (w / 46f).coerceAtLeast(6f)
        var y = 0f
        while (y < h) {
            p.color = 0x0CFFFFFF; c.drawLine(0f, y, w.toFloat(), y, p)
            p.color = 0x18000000; c.drawLine(0f, y + step * 0.5f, w.toFloat(), y + step * 0.5f, p)
            y += step
        }
        var x = 0f
        while (x < w) {
            p.color = 0x08FFFFFF; c.drawLine(x, 0f, x, h.toFloat(), p)
            p.color = 0x10000000; c.drawLine(x + step * 0.5f, 0f, x + step * 0.5f, h.toFloat(), p)
            x += step
        }
        val glow = Paint(Paint.ANTI_ALIAS_FLAG)
        glow.shader = RadialGradient(w * 0.5f, h * 0.35f, w.toFloat(), 0x30FFFFFF, 0x00000000, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), glow)
    }

    private fun drawOcean(c: Canvas, w: Int, h: Int) {
        vGrad(c, w, h, intArrayOf(0xFF0B2E4F.toInt(), 0xFF0F5C8A.toInt(), 0xFF1FA2C4.toInt(), 0xFF8BE0E8.toInt()))
        val wave = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 0 until 7) {
            val base = h * (0.55f + i * 0.065f)
            wave.color = (0x22000000 + i * 0x0A000000)
            val path = Path(); path.moveTo(0f, h.toFloat())
            path.lineTo(0f, base)
            var x = 0f
            while (x <= w) {
                val y = base + sin((x / w) * (5.0 + i) + i * 1.7) * h * 0.018f + sin((x / w) * 13.0 + i) * h * 0.006f
                path.lineTo(x, y.toFloat()); x += w / 48f
            }
            path.lineTo(w.toFloat(), h.toFloat()); path.close(); c.drawPath(path, wave)
        }
        val light = Paint(Paint.ANTI_ALIAS_FLAG)
        light.shader = RadialGradient(w * 0.28f, h * 0.12f, w * 0.85f, intArrayOf(0x66FFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.33f, 0.66f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), light)
    }

    private fun drawGraphite(c: Canvas, w: Int, h: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(w * 0.5f, h * 0.33f, maxOf(w, h) * 0.85f,
            intArrayOf(0xFF8A8F96.toInt(), 0xFF4A4E54.toInt(), 0xFF202226.toInt(), 0xFF0D0E10.toInt()),
            floatArrayOf(0f, 0.25f, 0.6f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        val g = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 2f }
        val rnd = Random(7)
        for (i in 0 until 36) {
            val y = rnd.nextFloat() * h
            g.color = 0x08FFFFFF
            c.drawLine(0f, y, w.toFloat(), y + (rnd.nextFloat() - 0.5f) * 30f, g)
        }
    }

    private fun drawAurora(c: Canvas, w: Int, h: Int) {
        vGrad(c, w, h, intArrayOf(0xFF071426.toInt(), 0xFF0D2B3E.toInt(), 0xFF102F3A.toInt(), 0xFF071018.toInt()))
        val bands = intArrayOf(0xFF35E0B0.toInt(), 0xFF3D8BFF.toInt(), 0xFFB05CFF.toInt(), 0xFF31D6C4.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = w * 0.11f
        p.maskFilter = android.graphics.BlurMaskFilter(w * 0.045f, android.graphics.BlurMaskFilter.Blur.NORMAL)
        for (i in 0 until 5) {
            p.color = (0x55 shl 24) or (bands[i % bands.size] and 0xFFFFFF)
            val path = Path()
            val baseY = h * (0.24f + i * 0.085f)
            path.moveTo(-w * 0.1f, baseY + h * 0.08f)
            path.cubicTo(w * 0.25f, baseY - h * 0.12f, w * 0.55f, baseY + h * 0.14f, w * 1.1f, baseY - h * 0.04f)
            c.drawPath(path, p)
        }
        p.maskFilter = null; p.style = Paint.Style.FILL
        val rnd = Random(33)
        for (i in 0 until 90) {
            p.color = (60 + rnd.nextInt(150) shl 24) or 0xFFFFFF
            c.drawCircle(rnd.nextFloat() * w, rnd.nextFloat() * h * 0.58f, (0.6f + rnd.nextFloat() * 1.8f) * w / 720f, p)
        }
        paintDistantHills(c, w, h, 0.86f, 0xFF050A10.toInt(), 3)
    }
}
