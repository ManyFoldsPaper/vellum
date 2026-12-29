package com.vellum.apps

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.view.Surface
import android.view.View
import android.view.WindowManager
import com.vellum.design.IosScaffold
import com.vellum.design.TextPainter
import com.vellum.design.Ui
import com.vellum.design.VTheme
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Vellum Compass — reads the device's rotation-vector (or accelerometer + magnetometer) sensors
 * and rotates a classic compass rose to magnetic north. When a device has no magnetometer the
 * dial is shown with an explicit "no sensor" note instead of fabricating a heading.
 */
class CompassActivity : Activity() {
    private lateinit var view: CompassView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.edgeToEdge(this)
        val dm = resources.displayMetrics
        val d = dm.density
        val wDp = dm.widthPixels / d; val hDp = dm.heightPixels / d
        val tablet = VTheme.isTablet(this, wDp, hDp)
        val scale = VTheme.pageScale(wDp, hDp, tablet).coerceIn(0.85f, 1.4f)
        val scaffold = IosScaffold(this)
        scaffold.applyScale(scale)
        scaffold.navBar.title = "Compass"
        scaffold.navBar.setBack("", visible = false, action = null)
        scaffold.content.setBackgroundColor(0xFF0A0B0D.toInt())
        setContentView(scaffold)
        view = CompassView(this, scale)
        scaffold.setContent(view)
    }

    override fun onResume() { super.onResume(); view.start() }
    override fun onPause() { view.stop(); super.onPause() }
}

class CompassView(context: Context, private val scale: Float) : View(context), SensorEventListener {
    private val d = resources.displayMetrics.density
    private val s = scale * d
    private val tp = TextPainter()
    private val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private var sensor: Sensor? = null
    private var hasSensor = false
    private var hasHeading = false

    private var azimuth = 0f           // target heading in degrees, 0 = north
    private var shownAzimuth = 0f      // smoothed display value
    private var smoothVelocity = 0f
    private var lastGravity: FloatArray? = null
    private var lastGeomag: FloatArray? = null

    fun start() {
        val rot = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (rot != null) {
            sensor = rot
            hasSensor = sm.registerListener(this, rot, SensorManager.SENSOR_DELAY_UI)
        } else {
            val acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            val mag = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
            if (acc != null && mag != null) {
                hasSensor = sm.registerListener(this, acc, SensorManager.SENSOR_DELAY_UI) and
                    sm.registerListener(this, mag, SensorManager.SENSOR_DELAY_UI)
            } else hasSensor = false
        }
        invalidate()
    }

    fun stop() { sm.unregisterListener(this); }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
            val m = FloatArray(9)
            SensorManager.getRotationMatrixFromVector(m, event.values)
            applyOrientation(m)
        } else if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
            lastGravity = event.values.clone()
            updateFromAccMag()
        } else if (event.sensor.type == Sensor.TYPE_MAGNETIC_FIELD) {
            lastGeomag = event.values.clone()
            updateFromAccMag()
        }
    }

    private fun updateFromAccMag() {
        val g = lastGravity ?: return; val m = lastGeomag ?: return
        val rm = FloatArray(9); val inc = FloatArray(5)
        if (SensorManager.getRotationMatrix(rm, inc, g, m)) applyOrientation(rm)
    }

    private fun applyOrientation(rm: FloatArray) {
        val out = FloatArray(9)
        val disp = (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.rotation
        when (disp) {
            Surface.ROTATION_90 -> SensorManager.remapCoordinateSystem(rm, SensorManager.AXIS_Y, SensorManager.AXIS_MINUS_X, out)
            Surface.ROTATION_270 -> SensorManager.remapCoordinateSystem(rm, SensorManager.AXIS_MINUS_Y, SensorManager.AXIS_X, out)
            Surface.ROTATION_180 -> SensorManager.remapCoordinateSystem(rm, SensorManager.AXIS_MINUS_X, SensorManager.AXIS_MINUS_Y, out)
            else -> System.arraycopy(rm, 0, out, 0, 9)
        }
        val v = FloatArray(3)
        SensorManager.getOrientation(out, v)
        var deg = Math.toDegrees(v[0].toDouble()).toFloat()
        if (deg < 0) deg += 360f
        azimuth = deg % 360f
        hasHeading = true
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) { }

    private fun cardinal(deg: Float): String {
        val names = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        val idx = (((deg + 22.5f) / 45f).toInt()) % 8
        return names[idx]
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val u = s
        // Deep brushed-metal backdrop.
        val bg = Paint(Paint.ANTI_ALIAS_FLAG)
        bg.shader = LinearGradient(0f, 0f, 0f, h, 0xFF23262B.toInt(), 0xFF050607.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, bg)

        // Smooth the needle toward the sensor heading.
        if (hasHeading) {
            var diff = azimuth - shownAzimuth
            while (diff > 180f) diff -= 360f
            while (diff < -180f) diff += 360f
            if (abs(diff) > 0.05f) {
                shownAzimuth = (shownAzimuth + diff * 0.22f + 360f) % 360f
                postInvalidateOnAnimation()
            }
        }

        val cx = w / 2f
        val availableH = h - 54f * u
        val radius = (minOf(w * 0.42f, availableH * 0.46f)).coerceAtLeast(60f * u)
        val cy = 22f * u + radius + 8f * u

        // Outer brushed-steel bezel.
        val bezel = Paint(Paint.ANTI_ALIAS_FLAG)
        bezel.shader = LinearGradient(0f, cy - radius * 1.12f, 0f, cy + radius * 1.12f,
            intArrayOf(0xFFF4F6F8.toInt(), 0xFFA9B0B9.toInt(), 0xFF4F565F.toInt(), 0xFFB9C0C8.toInt(), 0xFF6A727C.toInt()),
            floatArrayOf(0f, .32f, .62f, .84f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, radius * 1.12f, bezel)
        canvas.drawCircle(cx, cy, radius * 1.045f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF15181C.toInt() })

        // Dial face.
        val face = Paint(Paint.ANTI_ALIAS_FLAG)
        face.shader = RadialGradient(cx, cy - radius * 0.25f, radius * 1.25f,
            intArrayOf(0xFF2E3641.toInt(), 0xFF12171E.toInt(), 0xFF040608.toInt()), floatArrayOf(0f, .58f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, radius, face)

        canvas.save()
        canvas.rotate(-shownAzimuth, cx, cy)

        // Tick marks around the dial.
        val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
        for (i in 0 until 72) {
            val a = Math.toRadians(i * 5.0)
            val major = i % 6 == 0
            val medium = i % 3 == 0
            tick.color = if (major) 0xF2FFFFFF.toInt() else if (medium) 0xAAFFFFFF.toInt() else 0x66FFFFFF.toInt()
            tick.strokeWidth = u * if (major) 2.0f else if (medium) 1.3f else 0.8f
            val r1 = radius * (if (major) 0.80f else if (medium) 0.86f else 0.895f)
            val r2 = radius * 0.95f
            canvas.drawLine(cx + cos(a).toFloat() * r1, cy + sin(a).toFloat() * r1, cx + cos(a).toFloat() * r2, cy + sin(a).toFloat() * r2, tick)
        }
        // Degree numerals every 30 degrees.
        for (deg in 0 until 360 step 30) {
            val a = Math.toRadians(deg - 90.0).toFloat()
            val rr = radius * 0.70f
            val label = if (deg == 0) "N" else if (deg == 90) "E" else if (deg == 180) "S" else if (deg == 270) "W" else deg.toString()
            val cardinal = deg % 90 == 0
            val col = when (deg) { 0 -> 0xFFFF5A4A.toInt(); 90, 180, 270 -> 0xFFFFFFFF.toInt(); else -> 0xFFC3CBD5.toInt() }
            tp.draw(canvas, label, cx + cos(a) * rr, cy + sin(a) * rr + (if (cardinal) 8f else 5.5f) * u, (if (cardinal) 27f else 15f) * u, col, cardinal, Paint.Align.CENTER, 0.9f * u)
        }
        // Fine inner ring.
        canvas.drawCircle(cx, cy, radius * 0.56f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1.2f * u; color = 0x55FFFFFF
        })

        // Compass rose: red north arrow, white south arrow.
        val north = android.graphics.Path().apply {
            moveTo(cx, cy - radius * 0.52f); lineTo(cx - radius * 0.095f, cy); lineTo(cx + radius * 0.095f, cy); close()
        }
        val south = android.graphics.Path().apply {
            moveTo(cx, cy + radius * 0.52f); lineTo(cx - radius * 0.095f, cy); lineTo(cx + radius * 0.095f, cy); close()
        }
        val np = Paint(Paint.ANTI_ALIAS_FLAG)
        np.shader = LinearGradient(0f, cy - radius * 0.52f, 0f, cy, 0xFFFF7A66.toInt(), 0xFFC1261A.toInt(), Shader.TileMode.CLAMP)
        canvas.drawPath(north, np)
        val sp = Paint(Paint.ANTI_ALIAS_FLAG)
        sp.shader = LinearGradient(0f, cy, 0f, cy + radius * 0.52f, 0xFFE9EDF2.toInt(), 0xFF7F8995.toInt(), Shader.TileMode.CLAMP)
        canvas.drawPath(south, sp)
        // Split shading on the rose.
        canvas.drawLine(cx, cy - radius * 0.52f, cx, cy + radius * 0.52f, Paint().apply { color = 0x33000000; strokeWidth = 1.2f * u })
        canvas.restore()

        // Hub cap.
        val hub = Paint(Paint.ANTI_ALIAS_FLAG)
        hub.shader = RadialGradient(cx - radius * 0.02f, cy - radius * 0.025f, radius * 0.07f, 0xFFF2F4F6.toInt(), 0xFF6E7680.toInt(), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, radius * 0.055f, hub)
        canvas.drawCircle(cx, cy, radius * 0.018f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2A2F36.toInt() })

        // Fixed heading marker at the top of the dial.
        val marker = android.graphics.Path().apply {
            moveTo(cx, cy - radius * 1.02f); lineTo(cx - 7f * u, cy - radius * 1.14f); lineTo(cx + 7f * u, cy - radius * 1.14f); close()
        }
        canvas.drawPath(marker, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFC64A.toInt() })
        canvas.drawPath(marker, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f * u; color = 0xFF5A3A00.toInt() })

        // Heading readout below the dial.
        val readoutY = (cy + radius * 1.12f + 30f * u).coerceAtMost(h - 12f * u)
        if (hasSensor && hasHeading) {
            val deg = shownAzimuth.roundToInt() % 360
            tp.draw(canvas, "$deg\u00B0 ${cardinal(shownAzimuth)}", cx, readoutY, 30f * u, 0xFFFFFFFF.toInt(), true, Paint.Align.CENTER, 1.2f * u)
        } else if (hasSensor) {
            tp.draw(canvas, "Calibrating\u2026", cx, readoutY, 20f * u, 0xFFB9C2CC.toInt(), false, Paint.Align.CENTER)
        } else {
            tp.draw(canvas, "\u2014", cx, readoutY, 28f * u, 0xFF9AA2AD.toInt(), true, Paint.Align.CENTER)
            tp.draw(canvas, "No magnetometer detected", cx, min(h - 30f * u, readoutY + 22f * u), 12.5f * u, 0xFF8E97A3.toInt(), false, Paint.Align.CENTER)
            tp.draw(canvas, "Compass needs a device with a magnetic field sensor.", cx, min(h - 12f * u, readoutY + 40f * u), 11.5f * u, 0xFF737C88.toInt(), false, Paint.Align.CENTER)
        }
        if (hasSensor && hasHeading) postInvalidateOnAnimation()
    }
}
