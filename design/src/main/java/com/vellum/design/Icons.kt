package com.vellum.design

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.LruCache
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Original, canvas-drawn recreations of the 2010 icon idiom. Every built-in icon is generated
 * at runtime from vectors (no Apple artwork is bundled), then processed through the same glass
 * gloss that is applied to third-party Android icons. Third-party icons are cached in memory
 * and on disk so bitmaps are never regenerated unnecessarily.
 */
object IconEngine {
    val BUILTIN_KEYS = listOf(
        "phone", "mail", "safari", "ipod", "messages", "calendar", "photos", "camera",
        "youtube", "stocks", "maps", "weather", "notes", "clock", "calculator", "settings",
        "appstore", "itunes", "gamecenter", "store", "browser", "keyboard", "contacts", "compass",
        "video", "game", "extras", "folder"
    )

    private val maxKb = (Runtime.getRuntime().maxMemory() / 1024 / 16).toInt().coerceIn(4096, 24576)
    private val mem = object : LruCache<String, Bitmap>(maxKb) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }
    private val text = TextPainter()

    fun prettyName(key: String): String = when (key) {
        "phone" -> "Phone"; "mail" -> "Mail"; "safari", "browser" -> "Safari"; "ipod" -> "iPod"
        "messages" -> "Messages"; "calendar" -> "Calendar"; "photos" -> "Photos"; "camera" -> "Camera"
        "youtube" -> "YouTube"; "stocks" -> "Stocks"; "maps" -> "Maps"; "weather" -> "Weather"
        "notes" -> "Notes"; "clock" -> "Clock"; "calculator" -> "Calculator"; "settings" -> "Settings"
        "appstore" -> "App Store"; "itunes" -> "iTunes"; "gamecenter" -> "Game Center"
        "store" -> "Vellum Store"; "keyboard" -> "Keyboard"; "contacts" -> "Contacts"
        "compass" -> "Compass"; "video" -> "Vellum Video"; "game" -> "Vellum Bird"; "extras" -> "Vellum Extras"
        else -> key
    }

    /** Maps well-known Android packages to a period icon. The label stays recognizable. */
    fun builtinKeyForPackage(pkg: String): String? {
        val p = pkg.lowercase()
        return when {
            p == "com.vellum.settings" -> "settings"
            p == "com.vellum.browser" -> "safari"
            p == "com.vellum.store" -> "store"
            p == "com.vellum.extras" -> "extras"
            p == "com.android.settings" || p.endsWith(".settings") && !p.contains("wallpaper") -> "settings"
            (p.contains("dialer") || p.endsWith(".phone")) && !p.contains("contacts") -> "phone"
            p.contains("messaging") || p.contains("mms") || p.endsWith(".sms") || p == "com.android.messaging" -> "messages"
            p == "com.google.android.gm" || p.contains("gmail") || p.contains("email") || p == "com.android.email" -> "mail"
            p.contains("camera") && !p.contains("lens") && !p.contains("scanner") -> "camera"
            p.contains("gallery") || p.contains("photos") || p == "com.google.android.apps.photos" -> "photos"
            p == "com.google.android.youtube" || p.endsWith(".youtube") -> "youtube"
            p == "com.google.android.music" || p == "com.android.music" || p == "com.sec.android.app.music" || p == "com.miui.player" -> "ipod"
            p.contains("deskclock") || p.endsWith(".clock") -> "clock"
            p.contains("calendar") && !p.contains("widget") -> "calendar"
            p.contains("calculator") -> "calculator"
            (p.contains("contacts") || p.contains("dialer")) && !p.contains("backup") -> "contacts"
            p.contains("maps") || p.contains("osmand") -> "maps"
            p.contains("notes") || p.contains("notepad") -> "notes"
            p.contains("weather") -> "weather"
            p == "com.android.vending" || p.contains("play.store") || p == "org.fdroid.fdroid" -> "appstore"
            else -> null
        }
    }

    private fun quantize(px: Int): Int = (((px + 31) / 32) * 32).coerceIn(64, 256)

    fun getBuiltin(context: Context, key: String, sizePx: Int): Bitmap {
        val target = quantize(sizePx)
        val cal = Calendar.getInstance()
        val dyn = when (key) {
            "calendar" -> ":${cal.get(Calendar.YEAR)}:${cal.get(Calendar.DAY_OF_YEAR)}"
            else -> ""
        }
        val k = "b:$key:$target$dyn"
        mem.get(k)?.let { return it }
        val bmp = Bitmap.createBitmap(target, target, Bitmap.Config.ARGB_8888)
        drawBuiltin(Canvas(bmp), key, target.toFloat(), cal)
        mem.put(k, bmp)
        return bmp
    }

    /**
     * Icon for an installed Android application. If [overrideKey] is set, that built-in icon
     * style is used; otherwise the app's own launcher icon is preserved and receives the
     * rounded iOS-style mask and optional gloss overlay.
     */
    fun getAppIcon(
        context: Context, pkg: String, component: String?, versionCode: Long,
        overrideKey: String?, sizePx: Int, gloss: Boolean
    ): Bitmap {
        if (overrideKey != null) return getBuiltin(context, overrideKey, sizePx)
        val target = quantize(sizePx)
        val key = "x:$pkg:${component ?: ""}:$versionCode:$gloss:$target"
        mem.get(key)?.let { return it }
        val dir = File(context.cacheDir, "icon_cache").apply { mkdirs() }
        val file = File(dir, sha1(key) + ".png")
        if (file.exists()) {
            BitmapFactory.decodeFile(file.absolutePath)?.let { mem.put(key, it); return it }
        }
        var src: Drawable? = try {
            if (component != null) context.packageManager.getActivityIcon(ComponentName(pkg, component))
            else context.packageManager.getApplicationIcon(pkg)
        } catch (_: Throwable) {
            try { context.packageManager.getApplicationIcon(pkg) } catch (_: Throwable) { null }
        }
        val bmp = Bitmap.createBitmap(target, target, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val r = target * 0.185f
        val rect = RectF(0f, 0f, target.toFloat(), target.toFloat())
        val path = Path().apply { addRoundRect(rect, r, r, Path.Direction.CW) }
        // Neutral base underneath transparent third-party icons.
        val base = Paint(Paint.ANTI_ALIAS_FLAG)
        base.shader = LinearGradient(0f, 0f, 0f, target.toFloat(),
            0xFFF4F5F7.toInt(), 0xFFBFC4CB.toInt(), Shader.TileMode.CLAMP)
        c.drawPath(path, base)
        if (src != null) {
            c.save(); c.clipPath(path)
            try {
                src.setBounds(0, 0, target, target)
                src.draw(c)
            } catch (_: Throwable) { }
            c.restore()
        }
        if (gloss) {
            c.save(); c.clipPath(path); drawGloss(c, target.toFloat()); c.restore()
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = (target * 0.012f).coerceAtLeast(1f)
            color = 0x55000000
        }
        c.drawPath(path, stroke)
        try { FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 92, it) } } catch (_: Throwable) { }
        mem.put(key, bmp)
        return bmp
    }

    fun clearMemory() { mem.evictAll() }
    fun clearDisk(context: Context) { File(context.cacheDir, "icon_cache").deleteRecursively() }
    fun cacheBytes(): Int = mem.size() * 1024

    private fun sha1(s: String): String {
        val d = MessageDigest.getInstance("SHA-1").digest(s.toByteArray())
        return d.joinToString("") { "%02x".format(it) }
    }

    // ---------------------------------------------------------------- built-in icon art

    private fun drawBuiltin(c: Canvas, key: String, s: Float, cal: Calendar) {
        val path = Path().apply { addRoundRect(RectF(0f, 0f, s, s), s * 0.185f, s * 0.185f, Path.Direction.CW) }
        c.save()
        c.clipPath(path)
        when (key) {
            "phone" -> artPhone(c, s); "mail" -> artMail(c, s); "safari", "browser" -> artSafari(c, s)
            "ipod" -> artIpod(c, s); "messages" -> artMessages(c, s); "calendar" -> artCalendar(c, s, cal)
            "photos" -> artPhotos(c, s); "camera" -> artCamera(c, s); "youtube" -> artYouTube(c, s)
            "stocks" -> artStocks(c, s); "maps" -> artMaps(c, s); "weather" -> artWeather(c, s)
            "notes" -> artNotes(c, s); "clock" -> artClock(c, s); "calculator" -> artCalculator(c, s)
            "settings" -> artSettings(c, s); "appstore" -> artAppStore(c, s, false); "store" -> artAppStore(c, s, true)
            "itunes" -> artItunes(c, s); "gamecenter" -> artGameCenter(c, s); "keyboard" -> artKeyboard(c, s)
            "contacts" -> artContacts(c, s)
            "compass" -> artCompass(c, s)
            "video" -> artVideo(c, s)
            "game" -> artGame(c, s)
            "extras" -> artExtras(c, s)
            else -> { bg(c, s, 0xFF8E9AA8.toInt(), 0xFF3D4754.toInt()); }
        }
        drawGloss(c, s, if (key == "calendar" || key == "notes") 0.62f else 1f)
        c.restore()
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = (s * 0.012f).coerceAtLeast(1f); color = 0x55000000
        }
        c.drawPath(path, stroke)
        // Subtle inner highlight edge.
        val inner = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = (s * 0.012f).coerceAtLeast(1f); color = 0x40FFFFFF
        }
        c.drawPath(Path().apply { addRoundRect(RectF(s * .012f, s * .012f, s * .988f, s * .988f), s * .175f, s * .175f, Path.Direction.CW) }, inner)
    }

    private fun bg(c: Canvas, s: Float, top: Int, bottom: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, s, top, bottom, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, s, s, p)
    }

    private fun bg3(c: Canvas, s: Float, top: Int, mid: Int, bottom: Int, midPos: Float = 0.55f) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, s, intArrayOf(top, mid, bottom), floatArrayOf(0f, midPos, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, s, s, p)
    }

    /**
     * Signature iOS 4 glass gloss: a reflective sheet over the top half of the icon with a curved
     * lower edge that bows downward. It is brightest near the top, falls off gradually, carries a
     * faint bright rim along the curve and a soft radial sheen in the upper-left corner, so the
     * reflection reads as part of the icon instead of an opaque white overlay.
     */
    private fun drawGloss(c: Canvas, s: Float, strength: Float = 1f) {
        val edge = s * 0.515f
        val bow = s * 0.082f
        val path = Path()
        path.moveTo(0f, 0f); path.lineTo(s, 0f); path.lineTo(s, edge - s * 0.045f)
        path.cubicTo(s * 0.72f, edge + bow, s * 0.28f, edge + bow, 0f, edge - s * 0.045f)
        path.close()
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, edge + bow,
            intArrayOf(
                Color.argb((104 * strength).toInt(), 255, 255, 255),
                Color.argb((70 * strength).toInt(), 255, 255, 255),
                Color.argb((30 * strength).toInt(), 255, 255, 255),
                Color.argb((8 * strength).toInt(), 255, 255, 255)
            ),
            floatArrayOf(0f, 0.38f, 0.82f, 1f), Shader.TileMode.CLAMP)
        c.drawPath(path, p)

        val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1f, s * 0.007f)
            color = Color.argb((64 * strength).toInt(), 255, 255, 255)
        }
        val rimPath = Path().apply {
            moveTo(0f, edge - s * 0.045f)
            cubicTo(s * 0.28f, edge + bow, s * 0.72f, edge + bow, s, edge - s * 0.045f)
        }
        c.drawPath(rimPath, rim)

        val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
        sheen.shader = RadialGradient(s * 0.26f, s * 0.12f, s * 0.58f,
            Color.argb((46 * strength).toInt(), 255, 255, 255), 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, s, edge + bow, sheen)
    }

    private fun white(): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

    private fun artPhone(c: Canvas, s: Float) {
        bg3(c, s, 0xFFB9F58C.toInt(), 0xFF4CC63C.toInt(), 0xFF0D7A12.toInt(), 0.52f)
        c.save(); c.translate(s * .5f, s * .5f); c.rotate(-40f)
        val p = white()
        p.setShadowLayer(s * .025f, 0f, s * .025f, 0x55000000)
        // Handset: curved receiver with ear/mouth cups.
        c.drawRoundRect(RectF(-s * .13f, -s * .35f, s * .14f, -s * .18f), s * .075f, s * .075f, p)
        c.drawRoundRect(RectF(-s * .13f, s * .18f, s * .14f, s * .35f), s * .075f, s * .075f, p)
        val bar = Path().apply {
            moveTo(-s * .035f, -s * .25f); lineTo(s * .075f, -s * .25f)
            lineTo(s * .075f, s * .25f); lineTo(-s * .035f, s * .25f)
            quadTo(-s * .11f, s * .0f, -s * .035f, -s * .25f); close()
        }
        c.drawPath(bar, p)
        c.restore()
    }

    private fun artMail(c: Canvas, s: Float) {
        bg3(c, s, 0xFFD9F0FF.toInt(), 0xFF77B9F0.toInt(), 0xFF2268BF.toInt(), 0.58f)
        val sp = white(); sp.setShadowLayer(s * .03f, 0f, s * .025f, 0x44000000)
        val body = Path().apply { addRoundRect(RectF(s * .14f, s * .27f, s * .86f, s * .72f), s * .055f, s * .055f, Path.Direction.CW) }
        c.drawPath(body, sp)
        val pg = Paint(Paint.ANTI_ALIAS_FLAG)
        pg.shader = LinearGradient(0f, s * .27f, 0f, s * .72f, 0xFFFFFFFF.toInt(), 0xFFDCE7F2.toInt(), Shader.TileMode.CLAMP)
        c.drawPath(body, pg)
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = s * .022f; color = 0xFF9FB4C8.toInt(); strokeJoin = Paint.Join.ROUND }
        val fold = Path().apply { moveTo(s * .16f, s * .30f); lineTo(s * .5f, s * .54f); lineTo(s * .84f, s * .30f) }
        c.drawPath(fold, line)
        val line2 = Paint(line).apply { color = 0xFFC3D2E0.toInt(); strokeWidth = s * .012f }
        c.drawLine(s * .16f, s * .70f, s * .40f, s * .49f, line2)
        c.drawLine(s * .84f, s * .70f, s * .60f, s * .49f, line2)
    }

    private fun artSafari(c: Canvas, s: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, s, s, intArrayOf(0xFF62C8FF.toInt(), 0xFF1D73D6.toInt(), 0xFF0A3F99.toInt()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, s, s, p)
        val cx = s * .5f; val cy = s * .5f
        // Chrome bezel.
        val bez = Paint(Paint.ANTI_ALIAS_FLAG)
        bez.shader = LinearGradient(0f, cy - s * .39f, 0f, cy + s * .39f, intArrayOf(0xFFFFFFFF.toInt(), 0xFFB8C2CE.toInt(), 0xFF6F7B8A.toInt()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        bez.setShadowLayer(s * .035f, 0f, s * .02f, 0x66000000)
        c.drawCircle(cx, cy, s * .39f, bez)
        val face = Paint(Paint.ANTI_ALIAS_FLAG)
        face.shader = LinearGradient(0f, cy - s * .35f, 0f, cy + s * .35f, intArrayOf(0xFF3F95E8.toInt(), 0xFF155DB8.toInt(), 0xFF09377E.toInt()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, s * .345f, face)
        val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = s * .012f; strokeCap = Paint.Cap.ROUND }
        for (i in 0 until 60) {
            val a = Math.toRadians(i * 6.0 - 90)
            val long = i % 5 == 0
            val r1 = s * (if (long) .275f else .30f); val r2 = s * .332f
            tick.color = if (long) 0xEEFFFFFF.toInt() else 0x88FFFFFF.toInt()
            tick.strokeWidth = s * (if (long) .016f else .007f)
            c.drawLine(cx + cos(a).toFloat() * r1, cy + sin(a).toFloat() * r1, cx + cos(a).toFloat() * r2, cy + sin(a).toFloat() * r2, tick)
        }
        text.draw(c, "N", cx, cy - s * .22f, s * .075f, 0xFFFF4D45.toInt(), true, Paint.Align.CENTER)
        text.draw(c, "S", cx, cy + s * .265f, s * .06f, Color.WHITE, true, Paint.Align.CENTER)
        text.draw(c, "E", cx + s * .24f, cy + s * .022f, s * .06f, Color.WHITE, true, Paint.Align.CENTER)
        text.draw(c, "W", cx - s * .24f, cy + s * .022f, s * .06f, Color.WHITE, true, Paint.Align.CENTER)
        // Needle.
        c.save(); c.rotate(38f, cx, cy)
        val red = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE8392E.toInt() }
        val whiteP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val up = Path().apply { moveTo(cx, cy); lineTo(cx - s * .045f, cy); lineTo(cx, cy - s * .255f); lineTo(cx + s * .045f, cy); close() }
        val down = Path().apply { moveTo(cx, cy); lineTo(cx - s * .045f, cy); lineTo(cx, cy + s * .255f); lineTo(cx + s * .045f, cy); close() }
        c.drawPath(up, red); c.drawPath(down, whiteP)
        c.restore()
        c.drawCircle(cx, cy, s * .032f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD7DDE4.toInt() })
        c.drawCircle(cx, cy, s * .014f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF38424D.toInt() })
    }

    private fun artIpod(c: Canvas, s: Float) {
        bg3(c, s, 0xFFFFE287.toInt(), 0xFFFFAE1F.toInt(), 0xFFC56000.toInt(), 0.58f)
        val body = RectF(s * .29f, s * .10f, s * .71f, s * .89f)
        val bp = Paint(Paint.ANTI_ALIAS_FLAG); bp.shader = LinearGradient(body.left, 0f, body.right, 0f, 0xFFFFFFFF.toInt(), 0xFFD9DDE3.toInt(), Shader.TileMode.CLAMP)
        bp.setShadowLayer(s * .035f, 0f, s * .03f, 0x66000000)
        c.drawRoundRect(body, s * .075f, s * .075f, bp)
        val screen = RectF(s * .33f, s * .155f, s * .67f, s * .46f)
        val sp = Paint(Paint.ANTI_ALIAS_FLAG); sp.shader = LinearGradient(0f, screen.top, 0f, screen.bottom, 0xFF4E5C6E.toInt(), 0xFF141A22.toInt(), Shader.TileMode.CLAMP)
        c.drawRoundRect(screen, s * .02f, s * .02f, sp)
        text.draw(c, "Music", s * .5f, s * .23f, s * .055f, 0xFFFFFFFF.toInt(), true, Paint.Align.CENTER)
        text.draw(c, "Now Playing", s * .5f, s * .285f, s * .036f, 0xCCFFFFFF.toInt(), false, Paint.Align.CENTER)
        // Click wheel.
        val cx = s * .5f; val cy = s * .66f; val r = s * .155f
        val wheel = Paint(Paint.ANTI_ALIAS_FLAG)
        wheel.shader = RadialGradient(cx, cy - r * .4f, r * 1.7f, intArrayOf(0xFFFFFFFF.toInt(), 0xFFE7E9ED.toInt(), 0xFFB2B8C1.toInt()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, wheel)
        c.drawCircle(cx, cy, r * .50f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFCAD0D8.toInt() })
        val tri = Path().apply {
            moveTo(cx - r * .13f, cy - r * .24f); lineTo(cx + r * .22f, cy); lineTo(cx - r * .13f, cy + r * .24f); close()
        }
        c.drawPath(tri, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF59616D.toInt() })
    }

    private fun artMessages(c: Canvas, s: Float) {
        bg3(c, s, 0xFFC1F78F.toInt(), 0xFF52CA35.toInt(), 0xFF0B8A12.toInt(), 0.55f)
        val bub = Path()
        val r = s * .17f
        val rect = RectF(s * .13f, s * .19f, s * .87f, s * .69f)
        bub.addRoundRect(rect, r, r, Path.Direction.CW)
        // Tail.
        bub.moveTo(s * .30f, s * .64f); bub.quadTo(s * .29f, s * .76f, s * .18f, s * .80f)
        bub.quadTo(s * .33f, s * .79f, s * .43f, s * .675f); bub.close()
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, rect.top, 0f, s * .8f, 0xFFFFFFFF.toInt(), 0xFFDDE8D8.toInt(), Shader.TileMode.CLAMP)
        p.setShadowLayer(s * .025f, 0f, s * .025f, 0x44000000)
        c.drawPath(bub, p)
    }

    private fun artCalendar(c: Canvas, s: Float, cal: Calendar) {
        bg(c, s, 0xFFFFFFFF.toInt(), 0xFFE9EBEE.toInt())
        // Red tear-off header.
        val hp = Paint(Paint.ANTI_ALIAS_FLAG)
        hp.shader = LinearGradient(0f, 0f, 0f, s * .30f, 0xFFF45B52.toInt(), 0xFFC21D1A.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, s, s * .30f, hp)
        val days = arrayOf("SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT")
        val day = days[cal.get(Calendar.DAY_OF_WEEK) - 1]
        text.draw(c, day, s * .5f, s * .215f, s * .135f, Color.WHITE, true, Paint.Align.CENTER, 1.2f)
        c.drawRect(0f, s * .30f, s, s * .304f, Paint().apply { color = 0x33000000 })
        text.draw(c, cal.get(Calendar.DAY_OF_MONTH).toString(), s * .5f, s * .78f, s * .47f, 0xFF1F1F1F.toInt(), false, Paint.Align.CENTER)
    }

    private fun artPhotos(c: Canvas, s: Float) {
        // Classic sunflower photo on a soft sky-blue field.
        bg3(c, s, 0xFFF2F8FD.toInt(), 0xFFBFDDF2.toInt(), 0xFF88B8DD.toInt(), 0.5f)
        val cx = s * .5f; val cy = s * .44f
        // Stem and leaves.
        val stem = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = s * .032f; color = 0xFF3E7D2C.toInt(); strokeCap = Paint.Cap.ROUND
        }
        c.drawLine(cx, cy + s * .20f, cx - s * .02f, s * .95f, stem)
        val leaf = Path().apply {
            moveTo(cx - s * .01f, s * .70f); quadTo(cx - s * .18f, s * .60f, cx - s * .24f, s * .72f)
            quadTo(cx - s * .12f, s * .80f, cx - s * .01f, s * .74f); close()
        }
        c.drawPath(leaf, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF4C9436.toInt() })
        val leaf2 = Path().apply {
            moveTo(cx, s * .78f); quadTo(cx + s * .16f, s * .68f, cx + s * .23f, s * .78f)
            quadTo(cx + s * .12f, s * .86f, cx, s * .82f); close()
        }
        c.drawPath(leaf2, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF58A33D.toInt() })
        // Back layer of petals.
        val back = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFB300.toInt() }
        for (i in 0 until 16) {
            c.save(); c.rotate(i * 22.5f + 11f, cx, cy)
            c.drawOval(RectF(cx - s * .045f, cy - s * .335f, cx + s * .045f, cy - s * .10f), back)
            c.restore()
        }
        // Front petals.
        val petal = Paint(Paint.ANTI_ALIAS_FLAG)
        petal.shader = LinearGradient(0f, cy - s * .34f, 0f, cy, 0xFFFFEB6B.toInt(), 0xFFF6A21A.toInt(), Shader.TileMode.CLAMP)
        for (i in 0 until 16) {
            c.save(); c.rotate(i * 22.5f, cx, cy)
            val pp = Path().apply {
                moveTo(cx, cy - s * .07f)
                cubicTo(cx - s * .075f, cy - s * .17f, cx - s * .058f, cy - s * .31f, cx, cy - s * .345f)
                cubicTo(cx + s * .058f, cy - s * .31f, cx + s * .075f, cy - s * .17f, cx, cy - s * .07f)
                close()
            }
            c.drawPath(pp, petal)
            c.restore()
        }
        // Seed head.
        val head = Paint(Paint.ANTI_ALIAS_FLAG)
        head.shader = RadialGradient(cx - s * .03f, cy - s * .04f, s * .15f,
            intArrayOf(0xFFA9743A.toInt(), 0xFF6B3D16.toInt(), 0xFF3A1F0A.toInt()), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, s * .135f, head)
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66FFD28A.toInt() }
        for (ring in 0 until 3) {
            val rr = s * (.04f + ring * .033f)
            val n = 7 + ring * 6
            for (k in 0 until n) {
                val a = k * 360.0 / n + ring * 17.0
                c.drawCircle(cx + cos(Math.toRadians(a)).toFloat() * rr, cy + sin(Math.toRadians(a)).toFloat() * rr, s * .011f, dot)
            }
        }
    }

    private fun artCamera(c: Canvas, s: Float) {
        bg3(c, s, 0xFFB8BEC7.toInt(), 0xFF5D636D.toInt(), 0xFF1E2126.toInt(), 0.42f)
        val body = Paint(Paint.ANTI_ALIAS_FLAG)
        body.shader = LinearGradient(0f, s * .26f, 0f, s * .82f, 0xFF6B717B.toInt(), 0xFF1B1E23.toInt(), Shader.TileMode.CLAMP)
        body.setShadowLayer(s * .03f, 0f, s * .03f, 0x66000000)
        c.drawRoundRect(RectF(s * .10f, s * .30f, s * .90f, s * .82f), s * .09f, s * .09f, body)
        c.drawRoundRect(RectF(s * .30f, s * .22f, s * .56f, s * .38f), s * .05f, s * .05f, body)
        c.drawRoundRect(RectF(s * .70f, s * .285f, s * .84f, s * .33f), s * .02f, s * .02f, Paint().apply { color = 0xFFE8EFF5.toInt() })
        val cx = s * .47f; val cy = s * .565f
        val ring = Paint(Paint.ANTI_ALIAS_FLAG)
        ring.shader = RadialGradient(cx - s * .06f, cy - s * .07f, s * .25f, intArrayOf(0xFFA0A7B0.toInt(), 0xFF3A3F47.toInt(), 0xFF0A0B0D.toInt()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, s * .215f, ring)
        val glass = Paint(Paint.ANTI_ALIAS_FLAG)
        glass.shader = RadialGradient(cx - s * .04f, cy - s * .05f, s * .14f, intArrayOf(0xFF4B7FD0.toInt(), 0xFF172E63.toInt(), 0xFF05070D.toInt()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, s * .145f, glass)
        c.drawCircle(cx - s * .05f, cy - s * .06f, s * .035f, Paint().apply { color = 0x99FFFFFF.toInt() })
        c.drawCircle(cx + s * .35f, cy - s * .12f, s * .02f, Paint().apply { color = 0xFF9AD8FF.toInt() })
    }

    private fun artYouTube(c: Canvas, s: Float) {
        bg3(c, s, 0xFFFF7B6E.toInt(), 0xFFE32219.toInt(), 0xFF9C0B0B.toInt(), 0.55f)
        val p = white(); p.setShadowLayer(s * .03f, 0f, s * .03f, 0x66000000)
        // Antennas.
        val ant = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = s * .032f; strokeCap = Paint.Cap.ROUND; color = Color.WHITE }
        c.drawLine(s * .5f, s * .30f, s * .35f, s * .15f, ant)
        c.drawLine(s * .5f, s * .30f, s * .65f, s * .15f, ant)
        c.drawRoundRect(RectF(s * .12f, s * .30f, s * .88f, s * .78f), s * .105f, s * .105f, p)
        val screen = Paint(Paint.ANTI_ALIAS_FLAG)
        screen.shader = LinearGradient(0f, s * .38f, 0f, s * .70f, 0xFFDB221A.toInt(), 0xFF9F0D0D.toInt(), Shader.TileMode.CLAMP)
        c.drawRoundRect(RectF(s * .20f, s * .385f, s * .80f, s * .695f), s * .075f, s * .075f, screen)
        val tri = Path().apply { moveTo(s * .43f, s * .45f); lineTo(s * .65f, s * .54f); lineTo(s * .43f, s * .63f); close() }
        c.drawPath(tri, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        c.drawRoundRect(RectF(s * .34f, s * .775f, s * .46f, s * .82f), s * .02f, s * .02f, p)
        c.drawRoundRect(RectF(s * .54f, s * .775f, s * .66f, s * .82f), s * .02f, s * .02f, p)
    }

    private fun artStocks(c: Canvas, s: Float) {
        bg(c, s, 0xFF3A3E45.toInt(), 0xFF07090C.toInt())
        val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x22FFFFFF; strokeWidth = s * .006f }
        for (i in 1..4) { c.drawLine(s * .08f, s * (.2f + i * .14f), s * .92f, s * (.2f + i * .14f), grid) }
        // Area chart.
        val pts = floatArrayOf(.10f, .62f, .22f, .55f, .33f, .66f, .45f, .47f, .56f, .52f, .67f, .36f, .78f, .41f, .90f, .24f)
        val area = Path().apply {
            moveTo(s * pts[0], s * .86f)
            var i = 0
            while (i < pts.size) { lineTo(s * pts[i], s * pts[i + 1]); i += 2 }
            lineTo(s * .90f, s * .86f); close()
        }
        val ap = Paint(Paint.ANTI_ALIAS_FLAG)
        ap.shader = LinearGradient(0f, s * .2f, 0f, s * .86f, 0xAA2B8CFF.toInt(), 0x112B8CFF, Shader.TileMode.CLAMP)
        c.drawPath(area, ap)
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = s * .022f; color = 0xFF9AD6FF.toInt(); strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
        }
        val lp = Path(); var i = 0
        while (i < pts.size) { if (i == 0) lp.moveTo(s * pts[i], s * pts[i + 1]) else lp.lineTo(s * pts[i], s * pts[i + 1]); i += 2 }
        c.drawPath(lp, line)
        text.draw(c, "AAPL", s * .5f, s * .105f, s * .085f, Color.WHITE, true, Paint.Align.CENTER)
        text.draw(c, "264.32  +1.24%", s * .5f, s * .16f, s * .055f, 0xFF6BE06F.toInt(), true, Paint.Align.CENTER)
    }

    private fun artMaps(c: Canvas, s: Float) {
        bg(c, s, 0xFFE9E7D9.toInt(), 0xFFD5D1BE.toInt())
        // Green parks and blue water.
        c.drawCircle(s * .12f, s * .22f, s * .2f, Paint().apply { color = 0xFFB9DBA0.toInt() })
        c.drawCircle(s * .90f, s * .86f, s * .24f, Paint().apply { color = 0xFFB9DBA0.toInt() })
        val water = Path().apply {
            moveTo(s * .72f, 0f); cubicTo(s * .60f, s * .25f, s * .95f, s * .35f, s * .78f, s * .60f)
            cubicTo(s * .70f, s * .74f, s * .82f, s * .9f, s * .74f, s); lineTo(s, s); lineTo(s, 0f); close()
        }
        c.drawPath(water, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF8FC8E8.toInt() })
        val road = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        road.color = 0xFFFFFFFF.toInt(); road.strokeWidth = s * .085f
        val r1 = Path().apply { moveTo(-s * .05f, s * .74f); lineTo(s * .45f, s * .54f); lineTo(s * .78f, s * .60f); lineTo(s * 1.05f, s * .46f) }
        road.color = 0xFFF1D57A.toInt(); road.strokeWidth = s * .07f; c.drawPath(r1, road)
        val r2 = Path().apply { moveTo(s * .30f, -s * .04f); lineTo(s * .42f, s * .40f); lineTo(s * .30f, s * .76f); lineTo(s * .38f, s * 1.04f) }
        road.color = 0xFFFFFFFF.toInt(); road.strokeWidth = s * .06f; c.drawPath(r2, road)
        road.color = 0xFFE7C35A.toInt(); road.strokeWidth = s * .042f; c.drawPath(r2, road)
        // Roads labels.
        road.color = 0xFFFFFFFF.toInt(); road.strokeWidth = s * .022f
        c.drawLine(-s * .02f, s * .92f, s * .45f, s * .92f, road)
        c.drawLine(s * .12f, s * .1f, s * .12f, s * .48f, road)
        // Pin.
        val cx = s * .52f; val cy = s * .37f; val pr = s * .115f
        val pin = Path()
        pin.addCircle(cx, cy, pr, Path.Direction.CW)
        pin.moveTo(cx - pr * .82f, cy + pr * .45f)
        pin.quadTo(cx - pr * .25f, cy + pr * 1.25f, cx, cy + pr * 2.05f)
        pin.quadTo(cx + pr * .25f, cy + pr * 1.25f, cx + pr * .82f, cy + pr * .45f); pin.close()
        val pp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD8352A.toInt() }; pp.setShadowLayer(s * .025f, 0f, s * .03f, 0x66000000)
        c.drawPath(pin, pp)
        c.drawCircle(cx, cy, pr * .42f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF4E3E0.toInt() })
    }

    private fun artWeather(c: Canvas, s: Float) {
        bg3(c, s, 0xFF9FE1FF.toInt(), 0xFF3B9FE8.toInt(), 0xFF155CB0.toInt(), 0.55f)
        // Sun.
        val sx = s * .32f; val sy = s * .34f
        val rays = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFE45C.toInt(); strokeWidth = s * .035f; strokeCap = Paint.Cap.ROUND }
        for (i in 0 until 12) {
            val a = Math.toRadians(i * 30.0)
            c.drawLine(sx + cos(a).toFloat() * s * .16f, sy + sin(a).toFloat() * s * .16f, sx + cos(a).toFloat() * s * .225f, sy + sin(a).toFloat() * s * .225f, rays)
        }
        val sun = Paint(Paint.ANTI_ALIAS_FLAG); sun.shader = RadialGradient(sx - s * .03f, sy - s * .03f, s * .13f, intArrayOf(0xFFFFF9B0.toInt(), 0xFFFFC21E.toInt()), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(sx, sy, s * .12f, sun)
        // Cloud.
        val cl = Paint(Paint.ANTI_ALIAS_FLAG)
        cl.shader = LinearGradient(0f, s * .48f, 0f, s * .78f, 0xFFFFFFFF.toInt(), 0xFFCADCEB.toInt(), Shader.TileMode.CLAMP)
        cl.setShadowLayer(s * .025f, 0f, s * .02f, 0x33000000)
        c.drawCircle(s * .40f, s * .62f, s * .14f, cl)
        c.drawCircle(s * .55f, s * .55f, s * .18f, cl)
        c.drawCircle(s * .68f, s * .625f, s * .13f, cl)
        c.drawRoundRect(RectF(s * .28f, s * .60f, s * .80f, s * .75f), s * .075f, s * .075f, cl)
        text.draw(c, "72°", s * .80f, s * .22f, s * .128f, Color.WHITE, true, Paint.Align.CENTER, 1.5f)
    }

    private fun artNotes(c: Canvas, s: Float) {
        bg(c, s, 0xFFFFFAC0.toInt(), 0xFFF6DD61.toInt())
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x557A6A2A; strokeWidth = s * .01f }
        for (i in 1..7) { val y = s * (.34f + i * .09f); c.drawLine(0f, y, s, y, line) }
        val margin = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66D98C7A.toInt(); strokeWidth = s * .012f }
        c.drawLine(s * .17f, s * .28f, s * .17f, s, margin)
        val top = Paint(Paint.ANTI_ALIAS_FLAG)
        top.shader = LinearGradient(0f, 0f, 0f, s * .27f, 0xFFDDB16A.toInt(), 0xFF9A652E.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, s, s * .27f, top)
        val stitch = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x88FFF1CE.toInt(); strokeWidth = s * .016f; strokeCap = Paint.Cap.ROUND }
        var x = s * .04f
        while (x < s * .98f) { c.drawLine(x, s * .225f, x + s * .035f, s * .225f, stitch); x += s * .07f }
        val rings = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = s * .025f; color = 0xFF5A5F66.toInt() }
        for (i in 0 until 7) c.drawCircle(s * (.16f + i * .115f), s * .10f, s * .035f, rings)
    }

    private fun artClock(c: Canvas, s: Float) {
        bg3(c, s, 0xFF474C54.toInt(), 0xFF16191E.toInt(), 0xFF030405.toInt(), 0.5f)
        val cx = s * .5f; val cy = s * .5f; val r = s * .39f
        val face = Paint(Paint.ANTI_ALIAS_FLAG)
        face.shader = LinearGradient(0f, cy - r, 0f, cy + r, 0xFFFFFFFF.toInt(), 0xFFE3E6EA.toInt(), Shader.TileMode.CLAMP)
        face.setShadowLayer(s * .03f, 0f, s * .02f, 0x88000000)
        c.drawCircle(cx, cy, r, face)
        val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3B3F46.toInt(); strokeCap = Paint.Cap.ROUND }
        for (i in 0 until 12) {
            val a = Math.toRadians(i * 30.0)
            val long = i % 3 == 0
            tick.strokeWidth = s * (if (long) .028f else .014f)
            val r1 = r * (if (long) .76f else .82f); val r2 = r * .90f
            c.drawLine(cx + cos(a).toFloat() * r1, cy + sin(a).toFloat() * r1, cx + cos(a).toFloat() * r2, cy + sin(a).toFloat() * r2, tick)
        }
        // Hands at 10:10, the classic watch pose.
        val hand = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1C1F24.toInt(); strokeCap = Paint.Cap.ROUND }
        fun lineAt(deg: Float, len: Float, w: Float, p: Paint) {
            val a = Math.toRadians(deg - 90.0)
            p.strokeWidth = w
            c.drawLine(cx, cy, cx + cos(a).toFloat() * len, cy + sin(a).toFloat() * len, p)
        }
        lineAt(305f, r * .52f, s * .04f, hand)      // hour
        lineAt(60f, r * .76f, s * .03f, hand)       // minute
        lineAt(200f, r * .72f, s * .014f, Paint(hand).apply { color = 0xFFE84B32.toInt() }) // second
        c.drawCircle(cx, cy, s * .035f, Paint().apply { color = 0xFF1C1F24.toInt() })
        c.drawCircle(cx, cy, s * .014f, Paint().apply { color = 0xFFE84B32.toInt() })
    }

    private fun artCalculator(c: Canvas, s: Float) {
        bg(c, s, 0xFF4B4F56.toInt(), 0xFF101215.toInt())
        val disp = Paint(Paint.ANTI_ALIAS_FLAG); disp.shader = LinearGradient(0f, s * .09f, 0f, s * .27f, 0xFFC5CDB5.toInt(), 0xFF9FA98C.toInt(), Shader.TileMode.CLAMP)
        c.drawRoundRect(RectF(s * .10f, s * .09f, s * .90f, s * .27f), s * .035f, s * .035f, disp)
        text.draw(c, "0", s * .86f, s * .225f, s * .13f, 0xFF1D2218.toInt(), false, Paint.Align.RIGHT)
        val labels = arrayOf("C", "±", "%", "÷", "7", "8", "9", "×", "4", "5", "6", "−", "1", "2", "3", "+", "0", ".", "=", "")
        val left = s * .10f; val top = s * .32f
        val bw = s * .175f; val bh = s * .108f; val gx = s * .026f; val gy = s * .022f
        for (i in 0 until 20) {
            val col = i % 4; val row = i / 4
            val x = left + col * (bw + gx); val y = top + row * (bh + gy)
            val orange = col == 3
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.shader = LinearGradient(0f, y, 0f, y + bh, if (orange) 0xFFFFB34D.toInt() else 0xFF9AA0A8.toInt(), if (orange) 0xFFD97A0B.toInt() else 0xFF5B6068.toInt(), Shader.TileMode.CLAMP)
            c.drawRoundRect(RectF(x, y, x + bw, y + bh), s * .03f, s * .03f, p)
            if (labels[i].isNotEmpty()) text.draw(c, labels[i], x + bw / 2f, y + bh * .67f, s * .075f, Color.WHITE, true, Paint.Align.CENTER)
        }
    }

    private fun gearPath(cx: Float, cy: Float, outer: Float, inner: Float, teeth: Int): Path {
        val p = Path()
        for (i in 0 until teeth * 4) {
            val a = Math.toRadians(i * 360.0 / (teeth * 4))
            val r = if ((i % 4) == 0 || (i % 4) == 1) outer else inner
            val x = cx + cos(a).toFloat() * r; val y = cy + sin(a).toFloat() * r
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
        return p
    }

    private fun artSettings(c: Canvas, s: Float) {
        bg3(c, s, 0xFFEFF1F3.toInt(), 0xFFA9AFB7.toInt(), 0xFF585D65.toInt(), 0.55f)
        // Secondary gear.
        val g2 = Paint(Paint.ANTI_ALIAS_FLAG); g2.shader = LinearGradient(0f, s * .05f, 0f, s * .42f, 0xFF9AA1AA.toInt(), 0xFF4B5058.toInt(), Shader.TileMode.CLAMP)
        g2.setShadowLayer(s * .02f, 0f, s * .02f, 0x66000000)
        c.drawPath(gearPath(s * .71f, s * .27f, s * .19f, s * .140f, 10), g2)
        c.drawCircle(s * .71f, s * .27f, s * .065f, Paint().apply { color = 0xFF3B4047.toInt() })
        // Main gear.
        val g1 = Paint(Paint.ANTI_ALIAS_FLAG)
        g1.shader = LinearGradient(0f, s * .18f, 0f, s * .9f, intArrayOf(0xFFFFFFFF.toInt(), 0xFFC9CED5.toInt(), 0xFF6D737C.toInt()), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
        g1.setShadowLayer(s * .035f, 0f, s * .035f, 0x77000000)
        c.drawPath(gearPath(s * .42f, s * .58f, s * .36f, s * .265f, 12), g1)
        val hub = Paint(Paint.ANTI_ALIAS_FLAG); hub.shader = LinearGradient(0f, s * .46f, 0f, s * .7f, 0xFF6F757E.toInt(), 0xFF2D3137.toInt(), Shader.TileMode.CLAMP)
        c.drawCircle(s * .42f, s * .58f, s * .15f, hub)
        c.drawCircle(s * .42f, s * .58f, s * .075f, Paint().apply { color = 0xFFE3E6EA.toInt() })
        c.drawCircle(s * .42f, s * .58f, s * .042f, Paint().apply { color = 0xFF4B5058.toInt() })
    }

    private fun artAppStore(c: Canvas, s: Float, bag: Boolean) {
        bg3(c, s, 0xFF8FE0FF.toInt(), 0xFF2C8CEB.toInt(), 0xFF0A47A6.toInt(), 0.55f)
        if (bag) {
            // Vellum Store: a white shopping bag with a blue "V" monogram.
            val handle = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = s * .038f; color = 0xFFE8F5FF.toInt(); strokeCap = Paint.Cap.ROUND }
            c.drawArc(RectF(s * .34f, s * .15f, s * .66f, s * .47f), 180f, 180f, false, handle)
            val bp = Paint(Paint.ANTI_ALIAS_FLAG)
            bp.shader = LinearGradient(0f, s * .28f, 0f, s * .88f, 0xFFFFFFFF.toInt(), 0xFFD8E9FA.toInt(), Shader.TileMode.CLAMP)
            bp.setShadowLayer(s * .035f, 0f, s * .03f, 0x66000000)
            val bagPath = Path().apply {
                moveTo(s * .20f, s * .30f); lineTo(s * .80f, s * .30f); lineTo(s * .86f, s * .86f)
                quadTo(s * .86f, s * .90f, s * .82f, s * .90f); lineTo(s * .18f, s * .90f)
                quadTo(s * .14f, s * .90f, s * .14f, s * .86f); close()
            }
            c.drawPath(bagPath, bp)
            val vp = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = s * .075f; color = 0xFF1C70D8.toInt(); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
            val v = Path().apply { moveTo(s * .345f, s * .46f); lineTo(s * .50f, s * .72f); lineTo(s * .655f, s * .46f) }
            c.drawPath(v, vp)
        } else {
            // App Store: the classic crossed tools forming an "A".
            val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; strokeWidth = s * .075f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
            white.setShadowLayer(s * .025f, 0f, s * .025f, 0x44000000)
            // Ruler (left leg).
            c.drawLine(s * .30f, s * .76f, s * .66f, s * .22f, white)
            // Pencil (right leg).
            c.drawLine(s * .38f, s * .20f, s * .72f, s * .78f, Paint(white).apply { strokeWidth = s * .07f; color = 0xFFFFD35A.toInt() })
            c.drawLine(s * .38f, s * .20f, s * .72f, s * .78f, Paint(white).apply { strokeWidth = s * .062f })
            // Brush (crossbar).
            c.drawLine(s * .27f, s * .58f, s * .74f, s * .58f, Paint(white).apply { strokeWidth = s * .068f; color = 0xFFFF8A2A.toInt() })
            c.drawLine(s * .24f, s * .58f, s * .60f, s * .58f, Paint(white).apply { strokeWidth = s * .058f })
            c.drawCircle(s * .205f, s * .58f, s * .052f, Paint().apply { color = 0xFFFFE6B0.toInt() })
            c.drawCircle(s * .36f, s * .20f, s * .048f, Paint().apply { color = 0xFFB8E986.toInt() })
        }
    }

    private fun artItunes(c: Canvas, s: Float) {
        bg3(c, s, 0xFFE7A6FF.toInt(), 0xFF9B4BE0.toInt(), 0xFF4A1A92.toInt(), 0.55f)
        val cx = s * .5f; val cy = s * .5f
        val disc = Paint(Paint.ANTI_ALIAS_FLAG)
        disc.shader = RadialGradient(cx, cy, s * .38f, intArrayOf(0xFFFFFFFF.toInt(), 0xFFF0E7FF.toInt(), 0xFFBFA6E8.toInt()), floatArrayOf(0f, .72f, 1f), Shader.TileMode.CLAMP)
        disc.setShadowLayer(s * .035f, 0f, s * .025f, 0x66000000)
        c.drawCircle(cx, cy, s * .345f, disc)
        c.drawCircle(cx, cy, s * .285f, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = s * .016f; color = 0xFF8B4BD4.toInt() })
        c.drawCircle(cx, cy, s * .265f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFC9B2F0.toInt() })
        // Beamed note.
        val note = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
        c.drawOval(RectF(s * .31f, s * .56f, s * .44f, s * .68f), note)
        c.drawOval(RectF(s * .52f, s * .49f, s * .65f, s * .61f), note)
        note.strokeWidth = s * .035f
        c.drawRect(s * .405f, s * .35f, s * .435f, s * .62f, note)
        c.drawRect(s * .615f, s * .28f, s * .645f, s * .55f, note)
        val beam = Path().apply { moveTo(s * .405f, s * .36f); lineTo(s * .645f, s * .29f); lineTo(s * .645f, s * .36f); lineTo(s * .405f, s * .43f); close() }
        c.drawPath(beam, note)
    }

    private fun artGameCenter(c: Canvas, s: Float) {
        bg3(c, s, 0xFF4B4F57.toInt(), 0xFF1D2025.toInt(), 0xFF070809.toInt(), 0.5f)
        val cols = intArrayOf(0xFFFF6B4A.toInt(), 0xFF54C45A.toInt(), 0xFF3EA0FF.toInt(), 0xFFC468F0.toInt())
        val r = s * .145f
        val centers = arrayOf(floatArrayOf(.33f, .33f), floatArrayOf(.67f, .33f), floatArrayOf(.33f, .67f), floatArrayOf(.67f, .67f))
        for (i in 0 until 4) {
            val cx = s * centers[i][0]; val cy = s * centers[i][1]
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.shader = RadialGradient(cx - r * .35f, cy - r * .4f, r * 1.7f, intArrayOf(0xFFFFFFFF.toInt(), cols[i], 0xFF16181B.toInt()), floatArrayOf(0f, .28f, 1f), Shader.TileMode.CLAMP)
            p.setShadowLayer(s * .02f, 0f, s * .02f, 0x88000000)
            c.drawCircle(cx, cy, r, p)
            c.drawCircle(cx - r * .3f, cy - r * .36f, r * .2f, Paint().apply { color = 0x99FFFFFF.toInt() })
        }
    }

    private fun artKeyboard(c: Canvas, s: Float) {
        bg(c, s, 0xFFE9ECEF.toInt(), 0xFFB6BCC4.toInt())
        val rows = arrayOf("QWERTY", "ASDFGH", "ZXCVBN")
        val kw = s * .118f; val kh = s * .125f; val gap = s * .022f
        for ((r, letters) in rows.withIndex()) {
            val offset = (s - letters.length * (kw + gap) + gap) / 2f
            for ((i, ch) in letters.withIndex()) {
                val x = offset + i * (kw + gap); val y = s * .14f + r * (kh + gap)
                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                p.shader = LinearGradient(0f, y, 0f, y + kh, 0xFFFFFFFF.toInt(), 0xFFD2D6DB.toInt(), Shader.TileMode.CLAMP)
                p.setShadowLayer(s * .012f, 0f, s * .015f, 0x55000000)
                c.drawRoundRect(RectF(x, y, x + kw, y + kh), s * .025f, s * .025f, p)
                text.draw(c, ch.toString(), x + kw / 2f, y + kh * .68f, s * .07f, 0xFF2A2D32.toInt(), true, Paint.Align.CENTER)
            }
        }
        val y = s * .14f + 3 * (kh + gap)
        val sp = Paint(Paint.ANTI_ALIAS_FLAG); sp.shader = LinearGradient(0f, y, 0f, y + kh, 0xFFFFFFFF.toInt(), 0xFFC6CBD1.toInt(), Shader.TileMode.CLAMP)
        c.drawRoundRect(RectF(s * .16f, y, s * .62f, y + kh), s * .025f, s * .025f, sp)
        val ret = Paint(Paint.ANTI_ALIAS_FLAG); ret.shader = LinearGradient(0f, y, 0f, y + kh, 0xFF7AB8FF.toInt(), 0xFF2769C8.toInt(), Shader.TileMode.CLAMP)
        c.drawRoundRect(RectF(s * .66f, y, s * .84f, y + kh), s * .025f, s * .025f, ret)
    }

    private fun artCompass(c: Canvas, s: Float) {
        bg3(c, s, 0xFF4C5159.toInt(), 0xFF1B1E23.toInt(), 0xFF050607.toInt(), 0.48f)
        val cx = s * .5f; val cy = s * .5f
        // Brushed steel bezel.
        val bezel = Paint(Paint.ANTI_ALIAS_FLAG)
        bezel.shader = LinearGradient(0f, cy - s * .40f, 0f, cy + s * .40f,
            intArrayOf(0xFFF7F8FA.toInt(), 0xFFB9C0C9.toInt(), 0xFF6A727D.toInt(), 0xFFD4D9DF.toInt()),
            floatArrayOf(0f, .42f, .78f, 1f), Shader.TileMode.CLAMP)
        bezel.setShadowLayer(s * .03f, 0f, s * .025f, 0x99000000.toInt())
        c.drawCircle(cx, cy, s * .40f, bezel)
        val face = Paint(Paint.ANTI_ALIAS_FLAG)
        face.shader = RadialGradient(cx, cy - s * .06f, s * .36f,
            intArrayOf(0xFF33404F.toInt(), 0xFF131A22.toInt(), 0xFF05080C.toInt()), floatArrayOf(0f, .58f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, s * .345f, face)
        val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
        for (i in 0 until 72) {
            val a = Math.toRadians(i * 5.0)
            val major = i % 6 == 0
            tick.color = if (major) 0xE6FFFFFF.toInt() else 0x77FFFFFF.toInt()
            tick.strokeWidth = s * (if (major) .014f else .006f)
            val r1 = s * (if (major) .275f else .30f); val r2 = s * .325f
            c.drawLine(cx + cos(a).toFloat() * r1, cy + sin(a).toFloat() * r1, cx + cos(a).toFloat() * r2, cy + sin(a).toFloat() * r2, tick)
        }
        text.draw(c, "N", cx, cy - s * .205f, s * .085f, 0xFFFF5A4A.toInt(), true, Paint.Align.CENTER)
        text.draw(c, "S", cx, cy + s * .275f, s * .07f, 0xFFFFFFFF.toInt(), true, Paint.Align.CENTER)
        text.draw(c, "E", cx + s * .235f, cy + s * .03f, s * .07f, 0xFFFFFFFF.toInt(), true, Paint.Align.CENTER)
        text.draw(c, "W", cx - s * .235f, cy + s * .03f, s * .07f, 0xFFFFFFFF.toInt(), true, Paint.Align.CENTER)
        c.save(); c.rotate(32f, cx, cy)
        val north = Path().apply {
            moveTo(cx, cy - s * .27f); lineTo(cx - s * .055f, cy); lineTo(cx + s * .055f, cy); close()
        }
        val south = Path().apply {
            moveTo(cx, cy + s * .27f); lineTo(cx - s * .055f, cy); lineTo(cx + s * .055f, cy); close()
        }
        c.drawPath(north, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE8392E.toInt() })
        c.drawPath(south, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF0F3F6.toInt() })
        c.restore()
        c.drawCircle(cx, cy, s * .04f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFCBD1D8.toInt() })
        c.drawCircle(cx, cy, s * .018f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF333A43.toInt() })
    }

    private fun artVideo(c: Canvas, s: Float) {
        bg3(c, s, 0xFF7EC8FF.toInt(), 0xFF2F73D6.toInt(), 0xFF12297E.toInt(), 0.55f)
        // Period television / film screen with a white play mark.
        val body = RectF(s * .12f, s * .22f, s * .88f, s * .78f)
        val bp = Paint(Paint.ANTI_ALIAS_FLAG)
        bp.shader = LinearGradient(0f, body.top, 0f, body.bottom, 0xFFFFFFFF.toInt(), 0xFFB9C2CE.toInt(), Shader.TileMode.CLAMP)
        bp.setShadowLayer(s * .03f, 0f, s * .03f, 0x66000000)
        c.drawRoundRect(body, s * .085f, s * .085f, bp)
        val screen = RectF(s * .17f, s * .27f, s * .83f, s * .72f)
        val sp = Paint(Paint.ANTI_ALIAS_FLAG)
        sp.shader = LinearGradient(0f, screen.top, 0f, screen.bottom, 0xFF3E7BD8.toInt(), 0xFF16357F.toInt(), Shader.TileMode.CLAMP)
        c.drawRoundRect(screen, s * .055f, s * .055f, sp)
        val tri = Path().apply {
            moveTo(s * .43f, s * .38f); lineTo(s * .64f, s * .495f); lineTo(s * .43f, s * .61f); close()
        }
        c.drawPath(tri, white())
        c.drawRoundRect(RectF(s * .34f, s * .785f, s * .46f, s * .82f), s * .018f, s * .018f, Paint().apply { color = 0xFF2A2F37.toInt() })
        c.drawRoundRect(RectF(s * .54f, s * .785f, s * .66f, s * .82f), s * .018f, s * .018f, Paint().apply { color = 0xFF2A2F37.toInt() })
    }

    private fun artGame(c: Canvas, s: Float) {
        // Original Vellum Bird: sky, cloud, grass and a small stitched bird (no third-party art).
        bg3(c, s, 0xFF9BE3FF.toInt(), 0xFF57C0F0.toInt(), 0xFF2A8FCB.toInt(), 0.55f)
        val cloud = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xEEFFFFFF.toInt() }
        c.drawCircle(s * .68f, s * .24f, s * .075f, cloud)
        c.drawCircle(s * .76f, s * .22f, s * .095f, cloud)
        c.drawCircle(s * .85f, s * .25f, s * .07f, cloud)
        c.drawRoundRect(RectF(s * .64f, s * .24f, s * .90f, s * .30f), s * .03f, s * .03f, cloud)
        val grass = Paint(Paint.ANTI_ALIAS_FLAG)
        grass.shader = LinearGradient(0f, s * .78f, 0f, s, 0xFF8CD35A.toInt(), 0xFF3E8F2E.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, s * .80f, s, s, grass)
        c.drawRect(0f, s * .80f, s, s * .82f, Paint().apply { color = 0xFFE8F5A6.toInt() })
        // Blocky bird body.
        val body = Paint(Paint.ANTI_ALIAS_FLAG)
        body.shader = LinearGradient(0f, s * .36f, 0f, s * .68f, 0xFFFFE56B.toInt(), 0xFFF2A81C.toInt(), Shader.TileMode.CLAMP)
        body.setShadowLayer(s * .02f, 0f, s * .02f, 0x55000000)
        c.drawRoundRect(RectF(s * .26f, s * .40f, s * .62f, s * .64f), s * .12f, s * .12f, body)
        // Wing.
        c.drawRoundRect(RectF(s * .20f, s * .48f, s * .40f, s * .62f), s * .07f, s * .07f, Paint().apply { color = 0xFFE08E10.toInt() })
        // Eye and beak.
        c.drawCircle(s * .52f, s * .46f, s * .055f, white())
        c.drawCircle(s * .535f, s * .465f, s * .025f, Paint().apply { color = 0xFF1A1D22.toInt() })
        val beak = Path().apply {
            moveTo(s * .61f, s * .50f); lineTo(s * .76f, s * .545f); lineTo(s * .61f, s * .585f); close()
        }
        c.drawPath(beak, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF26B1D.toInt() })
    }

    private fun artExtras(c: Canvas, s: Float) {
        // A tidy 2x2 grid of coloured tiles: the optional add-ons collection.
        bg3(c, s, 0xFF5A5566.toInt(), 0xFF2A2833.toInt(), 0xFF111017.toInt(), 0.5f)
        val cols = intArrayOf(0xFF56B8F0.toInt(), 0xFF7CC94E.toInt(), 0xFFF2A33A.toInt(), 0xFFE6587A.toInt())
        val tile = s * .31f; val gap = s * .085f; val start = (s - tile * 2 - gap) / 2f
        for (i in 0 until 4) {
            val x = start + (i % 2) * (tile + gap); val y = start + (i / 2) * (tile + gap)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.shader = LinearGradient(0f, y, 0f, y + tile, cols[i], Color.rgb(Color.red(cols[i]) * 60 / 100, Color.green(cols[i]) * 60 / 100, Color.blue(cols[i]) * 60 / 100), Shader.TileMode.CLAMP)
            p.setShadowLayer(s * .02f, 0f, s * .018f, 0x77000000)
            c.drawRoundRect(RectF(x, y, x + tile, y + tile), s * .07f, s * .07f, p)
        }
        // Tiny glyphs: cloud, play, sun, bird shape simplified as dots/lines.
        text.draw(c, "W", start + tile * .5f, start + tile * .67f, tile * .52f, Color.WHITE, true, Paint.Align.CENTER)
        val tri = Path().apply {
            moveTo(start + tile + gap + tile * .34f, start + tile * .26f)
            lineTo(start + tile + gap + tile * .70f, start + tile * .50f)
            lineTo(start + tile + gap + tile * .34f, start + tile * .74f); close()
        }
        c.drawPath(tri, white())
        text.draw(c, "S", start + tile * .5f, start + tile + gap + tile * .68f, tile * .52f, Color.WHITE, true, Paint.Align.CENTER)
        val tri2 = Path().apply {
            moveTo(start + tile + gap + tile * .34f, start + tile + gap + tile * .28f)
            lineTo(start + tile + gap + tile * .70f, start + tile + gap + tile * .50f)
            lineTo(start + tile + gap + tile * .34f, start + tile + gap + tile * .72f); close()
        }
        c.drawPath(tri2, white())
    }

    private fun artContacts(c: Canvas, s: Float) {
        bg(c, s, 0xFFF6F2E9.toInt(), 0xFFDDD5C6.toInt())
        // Page.
        c.drawRect(s * .20f, s * .06f, s * .86f, s * .94f, Paint().apply { color = 0xFFFFFFFF.toInt() })
        // Colored index tabs.
        val tabCols = intArrayOf(0xFFE05A4F.toInt(), 0xFFF2B235.toInt(), 0xFF58B55D.toInt(), 0xFF4B8FE0.toInt(), 0xFF9A6BD6.toInt())
        for (i in 0 until 5) {
            val y = s * (.20f + i * .12f)
            c.drawRoundRect(RectF(s * .78f, y, s * .94f, y + s * .095f), s * .03f, s * .03f, Paint().apply { color = tabCols[i] })
        }
        // Leather spine.
        val spine = Paint(Paint.ANTI_ALIAS_FLAG); spine.shader = LinearGradient(0f, 0f, s * .23f, 0f, 0xFF8C5A2E.toInt(), 0xFF4E2E14.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, s * .21f, s, spine)
        // Silhouette.
        val sil = Paint(Paint.ANTI_ALIAS_FLAG); sil.color = 0xFF9AA6B2.toInt()
        c.drawCircle(s * .48f, s * .40f, s * .145f, sil)
        val body = Path().apply {
            moveTo(s * .21f, s * .86f); cubicTo(s * .23f, s * .64f, s * .34f, s * .60f, s * .48f, s * .60f)
            cubicTo(s * .62f, s * .60f, s * .73f, s * .64f, s * .75f, s * .86f); close()
        }
        c.drawPath(body, sil)
    }
}
