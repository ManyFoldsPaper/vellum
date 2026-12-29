package com.vellum.extras

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import com.vellum.design.IosDialogs
import com.vellum.design.IosScaffold
import com.vellum.design.TextPainter
import com.vellum.design.Ui
import com.vellum.design.VTheme
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Weather — a real forecast screen backed by Open-Meteo (https://open-meteo.com), a free,
 * key-less weather API. Geocoding: https://geocoding-api.open-meteo.com/v1/search.
 * Forecast: https://api.open-meteo.com/v1/forecast. No mock data: when the network is
 * unavailable the screen says so and offers Retry.
 */
class WeatherActivity : Activity() {
    private lateinit var scaffold: IosScaffold
    private lateinit var view: WeatherView
    private val prefs by lazy { getSharedPreferences("weather", Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.edgeToEdge(this)
        val dm = resources.displayMetrics
        val d = dm.density
        val wDp = dm.widthPixels / d; val hDp = dm.heightPixels / d
        val tablet = VTheme.isTablet(this, wDp, hDp)
        val scale = VTheme.pageScale(wDp, hDp, tablet).coerceIn(0.85f, 1.4f)
        scaffold = IosScaffold(this)
        scaffold.applyScale(scale)
        scaffold.navBar.title = "Weather"
        scaffold.navBar.setBack("", visible = false, action = null)
        scaffold.navBar.setRight("Search") { askCity() }
        setContentView(scaffold)
        view = WeatherView(this)
        view.onRetry = { fetch(prefs.getString("city", "London") ?: "London") }
        scaffold.setContent(view)
        val saved = prefs.getString("city", null)
        fetch(saved ?: "London")
    }

    private fun askCity() {
        IosDialogs.prompt(this, "Search City", prefs.getString("city", "") ?: "", "City name, e.g. Tokyo", "Search") { raw ->
            val q = raw.trim()
            if (q.isNotEmpty()) fetch(q)
        }
    }

    private fun fetch(city: String) {
        view.setLoading(city)
        Thread {
            try {
                val geoUrl = "https://geocoding-api.open-meteo.com/v1/search?count=1&language=en&format=json&name=" +
                    URLEncoder.encode(city, "UTF-8")
                val geo = JSONObject(httpGet(geoUrl))
                val results = geo.optJSONArray("results")
                if (results == null || results.length() == 0) {
                    runOnUiThread { view.setError("No place named \u201C$city\u201D was found. Check the spelling and try again.") }
                    return@Thread
                }
                val place = results.getJSONObject(0)
                val name = place.optString("name", city)
                val country = place.optString("country", "")
                val admin = place.optString("admin1", "")
                val lat = place.getDouble("latitude"); val lon = place.getDouble("longitude")
                val fUrl = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                    "&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,weather_code,wind_speed_10m" +
                    "&daily=weather_code,temperature_2m_max,temperature_2m_min&forecast_days=6&timezone=auto"
                val f = JSONObject(httpGet(fUrl))
                val cur = f.getJSONObject("current")
                val daily = f.getJSONObject("daily")
                val days = ArrayList<Day>()
                val codes = daily.getJSONArray("weather_code")
                val maxs = daily.getJSONArray("temperature_2m_max")
                val mins = daily.getJSONArray("temperature_2m_min")
                val dates = daily.getJSONArray("time")
                for (i in 0 until min(6, dates.length())) {
                    val iso = dates.getString(i)
                    val label = if (i == 0) "Today" else {
                        try {
                            val dt = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(iso)
                            SimpleDateFormat("EEE", Locale.US).format(dt!!)
                        } catch (_: Throwable) { iso }
                    }
                    days.add(Day(label, codes.optInt(i, 0), maxs.optDouble(i, 0.0), mins.optDouble(i, 0.0)))
                }
                val curCode = cur.optInt("weather_code", 0)
                val isDay = cur.optInt("is_day", 1) == 1
                val sub = listOf(name, admin, country).filter { it.isNotBlank() && it != name }.joinToString(", ")
                val data = WeatherData(
                    city = name, subtitle = if (admin.isNotBlank() && admin != name) "$admin, $country" else country,
                    temp = cur.optDouble("temperature_2m", 0.0),
                    feels = cur.optDouble("apparent_temperature", 0.0),
                    humidity = cur.optInt("relative_humidity_2m", 0),
                    wind = cur.optDouble("wind_speed_10m", 0.0),
                    code = curCode, isDay = isDay, days = days
                )
                runOnUiThread {
                    if (!isFinishing) {
                        prefs.edit().putString("city", city).apply()
                        view.setData(data)
                    }
                }
            } catch (e: Throwable) {
                runOnUiThread {
                    if (!isFinishing) view.setError("Couldn't reach Open-Meteo. Check the internet connection and try again.\n(${e.javaClass.simpleName})")
                }
            }
        }.start()
    }

    private fun httpGet(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 12000
        conn.readTimeout = 15000
        conn.setRequestProperty("Accept", "application/json")
        conn.setRequestProperty("User-Agent", "VellumWeather/1.0 (Android)")
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            return body
        } finally { conn.disconnect() }
    }
}

data class Day(val label: String, val code: Int, val max: Double, val min: Double)
data class WeatherData(val city: String, val subtitle: String, val temp: Double, val feels: Double, val humidity: Int, val wind: Double, val code: Int, val isDay: Boolean, val days: List<Day>)

/** WMO weather interpretation codes used by Open-Meteo. */
object WeatherCodes {
    fun label(code: Int): String = when (code) {
        0 -> "Clear"; 1 -> "Mainly Clear"; 2 -> "Partly Cloudy"; 3 -> "Overcast"
        45, 48 -> "Fog"
        51, 53, 55 -> "Drizzle"; 56, 57 -> "Freezing Drizzle"
        61 -> "Light Rain"; 63 -> "Rain"; 65 -> "Heavy Rain"; 66, 67 -> "Freezing Rain"
        71 -> "Light Snow"; 73 -> "Snow"; 75 -> "Heavy Snow"; 77 -> "Snow Grains"
        80 -> "Rain Showers"; 81 -> "Rain Showers"; 82 -> "Heavy Showers"
        85, 86 -> "Snow Showers"
        95 -> "Thunderstorm"; 96, 99 -> "Thunderstorm, Hail"
        else -> "Weather code $code"
    }
    fun isNightLike(code: Int): Boolean = code in 71..77 || code in 85..86
}

class WeatherView(context: Context) : View(context) {
    private val d = resources.displayMetrics.density
    private val tp = TextPainter()
    var onRetry: (() -> Unit)? = null
    private var data: WeatherData? = null
    private var loading = false
    private var loadingCity = ""
    private var error: String? = null
    private var topInset = 0
    private var retryRect = RectF()

    init { isClickable = true }

    @Suppress("DEPRECATION")
    override fun onApplyWindowInsets(insets: android.view.WindowInsets): android.view.WindowInsets {
        topInset = insets.systemWindowInsetTop
        return super.onApplyWindowInsets(insets)
    }

    fun setLoading(city: String) { loading = true; loadingCity = city; error = null; invalidate() }
    fun setData(d: WeatherData) { data = d; loading = false; error = null; invalidate() }
    fun setError(msg: String) { error = msg; loading = false; invalidate() }

    override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
        if (event.actionMasked == android.view.MotionEvent.ACTION_UP && error != null && retryRect.contains(event.x, event.y)) {
            onRetry?.invoke()
            return true
        }
        return true
    }

    private fun f1(v: Double): String = String.format(Locale.US, "%.0f\u00B0", v)

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val u = d
        val d0 = data
        // Background: sky gradient chosen by current conditions and day/night.
        val night = d0 != null && !d0.isDay
        val storm = d0 != null && (d0.code in 95..99 || d0.code in 51..67 || d0.code in 80..82)
        val snow = d0 != null && WeatherCodes.isNightLike(d0.code)
        val cols = when {
            night -> intArrayOf(0xFF0B1A33.toInt(), 0xFF1B3358.toInt(), 0xFF2E4E78.toInt())
            storm -> intArrayOf(0xFF4A5A6E.toInt(), 0xFF6E8299.toInt(), 0xFF9BAFC2.toInt())
            snow -> intArrayOf(0xFF7C93AD.toInt(), 0xFFA8BDD2.toInt(), 0xFFDCE8F2.toInt())
            else -> intArrayOf(0xFF2D7CD6.toInt(), 0xFF57A4E8.toInt(), 0xFFA7D8F5.toInt())
        }
        val bg = Paint(Paint.ANTI_ALIAS_FLAG)
        bg.shader = LinearGradient(0f, 0f, 0f, h, cols, floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, bg)

        if (loading && d0 == null) {
            tp.draw(canvas, "Loading weather\u2026", w / 2f, h * 0.42f, 18f * u, 0xFFFFFFFF.toInt(), true, Paint.Align.CENTER, 1f * u)
            tp.draw(canvas, loadingCity, w / 2f, h * 0.42f + 26f * u, 13f * u, 0xCCFFFFFF.toInt(), false, Paint.Align.CENTER)
            drawAttribution(canvas, w, h, u)
            return
        }
        if (error != null) {
            val msg = error ?: ""
            tp.drawWrapped(canvas, "Weather unavailable", w / 2f, h * 0.34f, w - 60f * u, 20f * u, 26f * u, 0xFFFFFFFF.toInt(), true, 2, Paint.Align.CENTER, 1f * u)
            tp.drawWrapped(canvas, msg, w / 2f, h * 0.34f + 46f * u, w - 70f * u, 13.5f * u, 19f * u, 0xE6FFFFFF.toInt(), false, 4, Paint.Align.CENTER)
            val r = RectF(w / 2f - 64f * u, h * 0.56f, w / 2f + 64f * u, h * 0.56f + 36f * u)
            retryRect = r
            val rp = Paint(Paint.ANTI_ALIAS_FLAG)
            rp.shader = LinearGradient(0f, r.top, 0f, r.bottom, 0xFFE9EEF5.toInt(), 0xFFB5C1D0.toInt(), Shader.TileMode.CLAMP)
            canvas.drawRoundRect(r, 9f * u, 9f * u, rp)
            canvas.drawRoundRect(r, 9f * u, 9f * u, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f * u; color = 0xFF46586E.toInt() })
            tp.draw(canvas, "Retry", r.centerX(), r.centerY() + 5f * u, 16f * u, 0xFF1D2B3D.toInt(), true, Paint.Align.CENTER)
            drawAttribution(canvas, w, h, u)
            return
        }
        val wd = d0 ?: return
        val cx = w / 2f
        val topPad = topInset / u
        // City and condition header.
        tp.draw(canvas, wd.city, cx, (topPad + 48f) * u, 28f * u, 0xFFFFFFFF.toInt(), true, Paint.Align.CENTER, 1.8f * u, w - 24f * u)
        if (wd.subtitle.isNotBlank()) tp.draw(canvas, wd.subtitle, cx, (topPad + 68f) * u, 13f * u, 0xD9FFFFFF.toInt(), false, Paint.Align.CENTER, 0.8f * u, w - 30f * u)

        // Large condition icon left of the temperature block.
        val iconCx = cx
        val iconCy = (topPad + 128f) * u
        drawConditionIcon(canvas, wd.code, wd.isDay, iconCx, iconCy, 46f * u, u)

        // Temperature.
        val tempText = "${wd.temp.roundToInt()}\u00B0"
        tp.draw(canvas, tempText, cx, (topPad + 236f) * u, 84f * u, 0xFFFFFFFF.toInt(), false, Paint.Align.CENTER, 2.6f * u, w - 20f * u)
        tp.draw(canvas, WeatherCodes.label(wd.code), cx, (topPad + 262f) * u, 17f * u, 0xFFFFFFFF.toInt(), true, Paint.Align.CENTER, 1f * u, w - 24f * u)
        val today = wd.days.firstOrNull()
        if (today != null) {
            tp.draw(canvas, "H: ${f1(today.max)}   L: ${f1(today.min)}", cx, (topPad + 284f) * u, 14f * u, 0xE6FFFFFF.toInt(), false, Paint.Align.CENTER, 0.8f * u)
        }

        // Detail glass card (feels like, humidity, wind).
        val cardW = min(w - 36f * u, 380f * u)
        val card = RectF(cx - cardW / 2f, (topPad + 300f) * u, cx + cardW / 2f, (topPad + 356f) * u)
        canvas.drawRoundRect(card, 12f * u, 12f * u, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF })
        canvas.drawRoundRect(card, 12f * u, 12f * u, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1f * u; color = 0x55FFFFFF
        })
        val colsN = 3
        val cw = card.width() / colsN
        val labels = arrayOf("FEELS LIKE", "HUMIDITY", "WIND")
        val values = arrayOf(f1(wd.feels), "${wd.humidity}%", String.format(Locale.US, "%.0f km/h", wd.wind))
        for (i in 0 until colsN) {
            val x = card.left + cw * (i + 0.5f)
            tp.draw(canvas, labels[i], x, card.top + 19f * u, 9.5f * u, 0xCCFFFFFF.toInt(), true, Paint.Align.CENTER, 0f, 0f, 1.2f * u)
            tp.draw(canvas, values[i], x, card.top + 42f * u, 17f * u, 0xFFFFFFFF.toInt(), false, Paint.Align.CENTER, 0.8f * u)
            if (i > 0) canvas.drawLine(card.left + cw * i, card.top + 9f * u, card.left + cw * i, card.bottom - 9f * u, Paint().apply { color = 0x33FFFFFF; strokeWidth = 1f * u })
        }

        // 5-day forecast strip.
        val stripTop = card.bottom + 16f * u
        val stripH = min(132f * u, h - stripTop - 44f * u - (h * 0.03f))
        if (stripH > 60f * u && wd.days.isNotEmpty()) {
            val strip = RectF(card.left, stripTop, card.right, stripTop + stripH)
            canvas.drawRoundRect(strip, 12f * u, 12f * u, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x26FFFFFF })
            canvas.drawRoundRect(strip, 12f * u, 12f * u, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = 1f * u; color = 0x44FFFFFF
            })
            val n = wd.days.size
            val colW = strip.width() / n
            for (i in 0 until n) {
                val day = wd.days[i]
                val x = strip.left + colW * (i + 0.5f)
                tp.draw(canvas, day.label, x, strip.top + 19f * u, 11.5f * u, 0xE6FFFFFF.toInt(), true, Paint.Align.CENTER, 0f, 0f, 0f)
                drawConditionIcon(canvas, day.code, true, x, strip.top + stripH * 0.46f, min(colW * 0.34f, 20f * u), u, simple = true)
                tp.draw(canvas, "${day.max.roundToInt()}\u00B0", x, strip.bottom - 21f * u, 13f * u, 0xFFFFFFFF.toInt(), true, Paint.Align.CENTER)
                tp.draw(canvas, "${day.min.roundToInt()}\u00B0", x, strip.bottom - 7f * u, 12f * u, 0xB3FFFFFF.toInt(), false, Paint.Align.CENTER)
                if (i > 0) canvas.drawLine(strip.left + colW * i, strip.top + 8f * u, strip.left + colW * i, strip.bottom - 8f * u, Paint().apply { color = 0x2EFFFFFF; strokeWidth = 1f * u })
            }
        }
        drawAttribution(canvas, w, h, u)
    }

    private fun drawAttribution(canvas: Canvas, w: Float, h: Float, u: Float) {
        tp.draw(canvas, "Weather data by Open-Meteo.com (CC BY 4.0)", w / 2f, h - 9f * u, 9.5f * u, 0x99FFFFFF.toInt(), false, Paint.Align.CENTER)
    }

    /** Draws a simple original glyph for a WMO weather code. */
    private fun drawConditionIcon(canvas: Canvas, code: Int, isDay: Boolean, cx: Float, cy: Float, size: Float, u: Float, simple: Boolean = false) {
        val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
        val cloudCol = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (simple) 0xFFFFFFFF.toInt() else 0xFFF4F7FB.toInt() }
        val cloudShade = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFC9D6E4.toInt() }
        val sunCol = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFD34D.toInt() }
        val rainCol = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF8FD3FF.toInt(); strokeWidth = size * 0.09f; strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE }
        val snowCol = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); strokeWidth = size * 0.075f; strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE }
        val thunderCol = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFE24A.toInt() }

        fun drawCloud(ccx: Float, ccy: Float, s: Float) {
            val r = s * 0.42f
            canvas.drawCircle(ccx - r * 0.95f, ccy + r * 0.15f, r * 0.72f, cloudShade)
            canvas.drawCircle(ccx + r * 0.95f, ccy + r * 0.18f, r * 0.62f, cloudShade)
            canvas.drawRoundRect(RectF(ccx - r * 1.35f, ccy + r * 0.18f, ccx + r * 1.35f, ccy + r * 0.86f), r * 0.3f, r * 0.3f, cloudShade)
            canvas.drawCircle(ccx - r * 0.95f, ccy + r * 0.05f, r * 0.68f, cloudCol)
            canvas.drawCircle(ccx + r * 0.95f, ccy + r * 0.08f, r * 0.58f, cloudCol)
            canvas.drawCircle(ccx - r * 0.1f, ccy - r * 0.35f, r * 0.78f, cloudCol)
            canvas.drawRoundRect(RectF(ccx - r * 1.35f, ccy + r * 0.08f, ccx + r * 1.35f, ccy + r * 0.78f), r * 0.3f, r * 0.3f, cloudCol)
        }
        fun drawSun(sx: Float, sy: Float, s: Float, rays: Boolean) {
            if (rays && !simple) {
                val ray = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFD34D.toInt(); strokeWidth = s * 0.10f; strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE }
                for (i in 0 until 8) {
                    val a = Math.toRadians(i * 45.0 + 10.0)
                    canvas.drawLine(sx + cos(a).toFloat() * s * 0.62f, sy + sin(a).toFloat() * s * 0.62f,
                        sx + cos(a).toFloat() * s * 0.86f, sy + sin(a).toFloat() * s * 0.86f, ray)
                }
            }
            canvas.drawCircle(sx, sy, s * (if (simple) 0.40f else 0.46f), sunCol)
            canvas.drawCircle(sx - s * 0.12f, sy - s * 0.14f, s * 0.24f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55FFFFFF })
        }
        fun drawMoon(mx: Float, my: Float, s: Float) {
            val full = Path().apply { addCircle(mx, my, s * 0.48f, Path.Direction.CW) }
            val bite = Path().apply { addCircle(mx + s * 0.26f, my - s * 0.14f, s * 0.40f, Path.Direction.CW) }
            val crescent = Path()
            crescent.op(full, bite, Path.Op.DIFFERENCE)
            canvas.drawPath(crescent, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF2F5FA.toInt() })
        }

        when {
            code == 0 -> if (isDay) drawSun(cx, cy, size, true) else drawMoon(cx, cy, size)
            code == 1 -> if (isDay) drawSun(cx, cy - size * 0.06f, size * 0.82f, true) else drawMoon(cx, cy - size * 0.06f, size * 0.82f)
            code == 2 -> {
                if (isDay) drawSun(cx + size * 0.28f, cy - size * 0.30f, size * 0.56f, true) else drawMoon(cx + size * 0.28f, cy - size * 0.30f, size * 0.52f)
                drawCloud(cx - size * 0.10f, cy + size * 0.10f, size * 0.80f)
            }
            code == 3 -> { drawCloud(cx, cy, size * 0.92f) }
            code == 45 || code == 48 -> {
                drawCloud(cx, cy - size * 0.10f, size * 0.84f)
                val fog = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCFEFFFF.toInt(); strokeWidth = size * 0.085f; strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE }
                canvas.drawLine(cx - size * 0.50f, cy + size * 0.42f, cx + size * 0.42f, cy + size * 0.42f, fog)
                canvas.drawLine(cx - size * 0.38f, cy + size * 0.60f, cx + size * 0.50f, cy + size * 0.60f, fog)
            }
            code in 51..57 || code in 61..67 || code in 80..82 -> {
                if (code in 95..99) { /* handled below */ } else if (code in 95..99) { }
                drawCloud(cx, cy - size * 0.14f, size * 0.82f)
                if (code in 66..67) {
                    for (i in -1..1) canvas.drawCircle(cx + i * size * 0.30f, cy + size * 0.44f, size * 0.075f, snowCol)
                } else {
                    for (i in -1..1) {
                        val ox = i * size * 0.30f
                        canvas.drawLine(cx + ox, cy + size * 0.38f, cx + ox - size * 0.07f, cy + size * 0.62f, rainCol)
                    }
                }
            }
            code in 95..99 -> {
                drawCloud(cx, cy - size * 0.14f, size * 0.82f)
                val bolt = Path().apply {
                    moveTo(cx + size * 0.06f, cy + size * 0.10f); lineTo(cx - size * 0.16f, cy + size * 0.44f)
                    lineTo(cx + size * 0.02f, cy + size * 0.44f); lineTo(cx - size * 0.10f, cy + size * 0.74f)
                    lineTo(cx + size * 0.20f, cy + size * 0.34f); lineTo(cx + size * 0.02f, cy + size * 0.34f); close()
                }
                canvas.drawPath(bolt, thunderCol)
            }
            code in 71..77 || code in 85..86 -> {
                drawCloud(cx, cy - size * 0.14f, size * 0.82f)
                for (i in -1..1) {
                    val sx = cx + i * size * 0.30f; val sy = cy + size * 0.46f
                    canvas.drawLine(sx - size * 0.08f, sy, sx + size * 0.08f, sy, snowCol)
                    canvas.drawLine(sx, sy - size * 0.08f, sx, sy + size * 0.08f, snowCol)
                }
            }
            else -> drawCloud(cx, cy, size * 0.9f)
        }
    }
}
