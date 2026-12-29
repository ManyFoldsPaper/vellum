package com.vellum.launcher

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import com.vellum.design.Glyphs
import com.vellum.design.TextPainter
import com.vellum.design.Ui
import com.vellum.design.VellumPrefs
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A period-styled Quick Access panel (iOS 4 predates Control Center). Every control either uses
 * a real Android API or explicitly sends the user to the relevant Android system panel; nothing
 * is faked.
 */
class QuickAccessActivity : Activity() {
    private lateinit var panel: QuickPanelView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.edgeToEdge(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        panel = QuickPanelView(this)
        panel.onClose = { finish() }
        panel.onChanged = { refreshPanel() }
        val root = FrameLayout(this)
        root.addView(panel, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        setContentView(root)
        panel.enter()
    }

    override fun onResume() {
        super.onResume()
        panel.refreshState()
        panel.invalidate()
    }

    override fun onPause() {
        super.onPause()
        panel.saveAudioIfNeeded()
    }

    override fun onBackPressed() {
        panel.animateExit()
    }

    private fun refreshPanel() { panel.refreshState(); panel.invalidate() }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_BT) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) panel.toggleBluetooth()
            else Ui.toast(this, "Bluetooth permission denied. Opening Android's Bluetooth panel instead.")
        } else if (requestCode == REQ_CAMERA) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) panel.toggleFlashlight()
            else Ui.toast(this, "Camera permission is needed to control the flashlight LED.")
        }
        refreshPanel()
    }

    companion object {
        const val EXTRA_ANIM = "from_launcher"
        const val REQ_BT = 41
        const val REQ_CAMERA = 42
    }
}

class QuickPanelView(context: Context) : View(context) {
    var onClose: (() -> Unit)? = null
    var onChanged: (() -> Unit)? = null
    private val d = resources.displayMetrics.density
    private val tp = TextPainter()
    private val scale: Float = VThemeQuick.scale(context)

    private var W = 0; private var H = 0
    private var topInset = 0; private var bottomInset = 0
    private var panelH = 0f
    private var panelTop = 0f
    private var appear = 0f
    private var enterAnim: android.animation.ValueAnimator? = null
    private var closing = false

    // Layout metrics (computed in layoutMetrics)
    private var headerH = 0f; private var togglesTop = 0f; private var togglesH = 0f
    private var iconSize = 0f; private var iconGapX = 0f; private var iconGapY = 0f; private var cellW = 0f; private var rowH = 0f
    private var slidersTop = 0f; private var sliderH = 0f; private var noteH = 0f
    private var sliderLeft = 0f; private var sliderRight = 0f

    // State
    private var wifiOn = false
    private var btOn = false
    private var autoRotate = true
    private var torchOn = false
    private var torchCameraId: String? = null
    private var brightness = 128
    private var volume = 0
    private var volumeMax = 15
    private var draggingSlider = -1
    private var pressTile = -1
    private var downX = 0f; private var downY = 0f
    private var audioDirty = false
    private var brightnessDirty = false

    private val audio by lazy { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    private val wifi by lazy { context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager }
    private val camera by lazy { context.getSystemService(Context.CAMERA_SERVICE) as CameraManager }
    private val btAdapter: BluetoothAdapter? by lazy {
        try { (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter } catch (_: Throwable) { null }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) { refreshState(); invalidate() }
    }

    init {
        isClickable = true
        refreshState()
    }

    fun enter() {
        visibility = VISIBLE
        appear = 0f
        enterAnim?.cancel()
        enterAnim = android.animation.ValueAnimator.ofFloat(0f, 1f).setDuration(280L)
        enterAnim?.interpolator = android.view.animation.DecelerateInterpolator(2.0f)
        enterAnim?.addUpdateListener { appear = it.animatedValue as Float; invalidate() }
        enterAnim?.start()
    }

    fun animateExit() {
        if (closing) return
        closing = true
        saveAudioIfNeeded()
        enterAnim?.cancel()
        enterAnim = android.animation.ValueAnimator.ofFloat(appear, 0f).setDuration(200L)
        enterAnim?.interpolator = android.view.animation.AccelerateInterpolator(1.8f)
        enterAnim?.addUpdateListener { appear = it.animatedValue as Float; invalidate() }
        enterAnim?.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) { onClose?.invoke() }
        })
        enterAnim?.start()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val f = IntentFilter().apply {
            addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(Settings.ACTION_MANAGE_WRITE_SETTINGS)
        }
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, f, Context.RECEIVER_EXPORTED)
        else @Suppress("UnspecifiedRegisterReceiverFlag") context.registerReceiver(receiver, f)
    }

    override fun onDetachedFromWindow() {
        try { context.unregisterReceiver(receiver) } catch (_: Throwable) {}
        enterAnim?.cancel()
        super.onDetachedFromWindow()
    }

    @Suppress("DEPRECATION")
    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        topInset = insets.systemWindowInsetTop
        bottomInset = insets.systemWindowInsetBottom
        layoutMetrics()
        invalidate()
        return insets
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        W = w; H = h
        layoutMetrics()
    }

    private fun layoutMetrics() {
        if (W == 0 || H == 0) return
        val portrait = H >= W
        panelH = min(H * (if (portrait) 0.66f else 0.94f), (if (portrait) 442f else 330f) * scale * d + bottomInset)
        panelTop = H - panelH
        headerH = 40f * d
        noteH = 24f * d
        sliderH = min(44f * d, (panelH - bottomInset) * 0.105f)
        val safePanelH = panelH - bottomInset
        togglesH = max(100f * d, safePanelH - headerH - noteH - sliderH * 2f - 4f * d)
        togglesTop = panelTop + headerH
        slidersTop = togglesTop + togglesH
        val cols = 3
        cellW = W / cols.toFloat()
        rowH = togglesH / 2f
        iconSize = min(58f * scale * d, min(cellW * 0.40f, rowH * 0.46f))
        iconGapX = (cellW - iconSize) / 2f
        iconGapY = max(4f * d, (rowH - iconSize - 24f * d) / 2f)
        sliderLeft = max(54f * d, W * 0.13f)
        sliderRight = W - sliderLeft
        ensureTorchCamera()
    }

    private fun ensureTorchCamera() {
        if (torchCameraId != null) return
        try {
            for (id in camera.cameraIdList) {
                val ch = camera.getCameraCharacteristics(id)
                if (ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                    ch.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK) {
                    torchCameraId = id; return
                }
            }
            for (id in camera.cameraIdList) {
                val ch = camera.getCameraCharacteristics(id)
                if (ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true) { torchCameraId = id; return }
            }
        } catch (_: Throwable) { torchCameraId = null }
    }

    fun refreshState() {
        wifiOn = try { wifi.isWifiEnabled } catch (_: Throwable) { false }
        btOn = try { btAdapter?.state == BluetoothAdapter.STATE_ON } catch (_: Throwable) { false }
        autoRotate = try { Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1) == 1 } catch (_: Throwable) { true }
        brightness = try { Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) } catch (_: Throwable) { 128 }.coerceIn(0, 255)
        try {
            volumeMax = max(1, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
            volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, volumeMax)
        } catch (_: Throwable) {}
    }

    private data class Tile(val id: String, val glyph: String, val title: String, val state: String, val active: Boolean)

    private fun tiles(): List<Tile> = listOf(
        Tile("wifi", "wifi", "Wi-Fi", if (wifiOn) "On" else "Off", wifiOn),
        Tile("bt", "bluetooth", "Bluetooth", if (btOn) "On" else "Off", btOn),
        Tile("rotate", "rotation", "Rotation Lock", if (autoRotate) "Off" else "On", !autoRotate),
        Tile("torch", "flashlight", "Flashlight", if (torchOn) "On" else "Off", torchOn),
        Tile("lock", "lock", "Lock", "Lock now", false),
        Tile("settings", "gear", "Settings", "Open", false)
    )

    private fun tileRect(i: Int): RectF {
        val row = i / 3; val col = i % 3
        return RectF(col * cellW, togglesTop + row * rowH, (col + 1) * cellW, togglesTop + (row + 1) * rowH)
    }
    private fun tileIconRect(i: Int): RectF {
        val tr = tileRect(i)
        val left = tr.left + (cellW - iconSize) / 2f
        val top = tr.top + iconGapY - 2f * d
        return RectF(left, top, left + iconSize, top + iconSize)
    }

    private fun sliderRect(index: Int): RectF {
        // index 0 brightness, 1 volume
        val centerY = slidersTop + sliderH * (index + 0.5f) + 2f * d
        val th = 9f * d
        return RectF(sliderLeft, centerY - th / 2f, sliderRight, centerY + th / 2f)
    }

    private fun sliderValue(index: Int): Float = if (index == 0) brightness / 255f else volume / volumeMax.toFloat()

    private fun setSliderValue(index: Int, x: Float) {
        val r = sliderRect(index)
        val f = ((x - r.left) / r.width()).coerceIn(0f, 1f)
        if (index == 0) { brightness = (f * 255f).roundToInt(); brightnessDirty = true }
        else { volume = (f * volumeMax).roundToInt(); audioDirty = true; applyAudio() }
        invalidate()
    }

    private fun applyAudio() {
        try { audio.setStreamVolume(AudioManager.STREAM_MUSIC, volume.coerceIn(0, volumeMax), 0) } catch (_: Throwable) {}
        audioDirty = false
    }

    fun saveAudioIfNeeded() { if (audioDirty) applyAudio() }

    private fun commitBrightness() {
        if (!brightnessDirty) return
        brightnessDirty = false
        if (Settings.System.canWrite(context)) {
            try {
                Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, brightness.coerceIn(0, 255))
                Ui.toast(context, "Brightness set to ${(brightness / 255f * 100).roundToInt()}%")
            } catch (_: Throwable) { Ui.toast(context, "Android rejected the brightness change") }
        } else {
            Ui.toast(context, "Allow “Modify system settings” for Vellum to change brightness. Opening Android settings…")
            try {
                val i = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(i)
            } catch (_: Throwable) {
                try { context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Throwable) {}
            }
            refreshState()
        }
        invalidate()
    }

    // ---------------------------------------------------------------------------------------------
    // Actions
    // ---------------------------------------------------------------------------------------------

    private fun onTile(index: Int) {
        when (tiles()[index].id) {
            "wifi" -> toggleWifi()
            "bt" -> toggleBluetooth()
            "rotate" -> toggleRotation()
            "torch" -> toggleFlashlight()
            "lock" -> {
                val act = context as? Activity
                if (act != null) {
                    act.startActivity(Intent(act, LauncherActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra(LauncherActivity.EXTRA_LOCK, true))
                    act.finish()
                }
            }
            "settings" -> openVellumSettings()
        }
        refreshState(); invalidate()
    }

    @Suppress("DEPRECATION")
    private fun toggleWifi() {
        if (Build.VERSION.SDK_INT >= 29) {
            // Public apps can no longer toggle Wi-Fi directly; open Android's own Wi-Fi panel.
            openPanel("android.settings.panel.action.WIFI", Settings.ACTION_WIFI_SETTINGS, "Wi-Fi controls open in Android's Wi-Fi panel")
            return
        }
        try {
            val target = !wifi.isWifiEnabled
            val ok = wifi.setWifiEnabled(target)
            Ui.toast(context, if (ok) "Wi-Fi ${if (target) "on" else "off"}" else "Android did not allow Wi-Fi to be changed. Opening Wi-Fi settings.")
            if (!ok) openWifiSettings()
        } catch (_: Throwable) { openWifiSettings() }
    }

    private fun openWifiSettings() {
        try { context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Throwable) { Ui.toast(context, "Wi-Fi settings are unavailable") }
    }

    private fun openBtSettings() {
        try { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Throwable) { Ui.toast(context, "Bluetooth settings are unavailable") }
    }

    private fun openPanel(action: String, fallback: String, message: String) {
        Ui.toast(context, message)
        try {
            context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Throwable) {
            try { context.startActivity(Intent(fallback).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Throwable) { Ui.toast(context, "System panel is unavailable on this device") }
        }
    }

    @Suppress("DEPRECATION")
    fun toggleBluetooth() {
        val adapter = btAdapter
        if (adapter == null) { Ui.toast(context, "This device has no Bluetooth adapter"); return }
        if (Build.VERSION.SDK_INT >= 33) {
            openPanel("android.settings.panel.action.BLUETOOTH", Settings.ACTION_BLUETOOTH_SETTINGS, "Bluetooth controls open in Android's Bluetooth panel")
            return
        }
        if (Build.VERSION.SDK_INT >= 31 && context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            (context as? Activity)?.requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), QuickAccessActivity.REQ_BT)
            return
        }
        try {
            val target = adapter.state != BluetoothAdapter.STATE_ON
            val ok = if (target) adapter.enable() else adapter.disable()
            Ui.toast(context, if (ok) "Bluetooth ${if (target) "on" else "off"}" else "Android did not allow Bluetooth to be changed. Opening Bluetooth settings.")
            if (!ok) openBtSettings()
        } catch (_: SecurityException) {
            openBtSettings()
        } catch (_: Throwable) { openBtSettings() }
    }

    private fun toggleRotation() {
        val target = !autoRotate
        if (!Settings.System.canWrite(context)) {
            Ui.toast(context, "Allow “Modify system settings” for Vellum to change rotation lock. Opening Android settings…")
            try { context.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Throwable) {}
            return
        }
        try {
            Settings.System.putInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (target) 1 else 0)
            autoRotate = target
            Ui.toast(context, if (target) "Auto-Rotate on" else "Rotation locked")
        } catch (_: Throwable) { Ui.toast(context, "Android rejected the rotation change") }
    }

    fun toggleFlashlight() {
        val id = torchCameraId
        if (id == null) { Ui.toast(context, "No flashlight LED found on this device"); return }
        if (context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            (context as? Activity)?.requestPermissions(arrayOf(Manifest.permission.CAMERA), QuickAccessActivity.REQ_CAMERA)
                ?: Ui.toast(context, "Camera permission is needed for the flashlight")
            return
        }
        try {
            val target = !torchOn
            camera.setTorchMode(id, target)
            torchOn = target
            Ui.toast(context, if (target) "Flashlight on" else "Flashlight off")
        } catch (_: Throwable) {
            Ui.toast(context, "Flashlight is unavailable right now (camera may be in use)")
        }
    }

    private fun openVellumSettings() {
        val i = Intent().setClassName("com.vellum.settings", "com.vellum.settings.SettingsActivity")
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(i)
            (context as? Activity)?.finish()
        } catch (_: Throwable) {
            try {
                context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                Ui.toast(context, "Vellum Settings isn't installed; opened Android Settings")
            } catch (_: Throwable) { Ui.toast(context, "No settings app found") }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Drawing
    // ---------------------------------------------------------------------------------------------

    override fun onDraw(canvas: Canvas) {
        if (W == 0 || H == 0) return
        val w = W.toFloat(); val h = H.toFloat()
        val e = appear.coerceIn(0f, 1f)
        // Backdrop.
        canvas.drawColor(Color.argb((150 * e).roundToInt(), 0, 0, 0))
        canvas.save()
        canvas.translate(0f, (1f - e) * panelH)
        drawPanel(canvas, w, h)
        canvas.restore()
    }

    private fun roundedTopPath(w: Float, top: Float, h: Float, radius: Float): Path = Path().apply {
        moveTo(0f, h); lineTo(0f, top + radius); quadTo(0f, top, radius, top)
        lineTo(w - radius, top); quadTo(w, top, w, top + radius); lineTo(w, h); close()
    }

    private fun drawPanel(c: Canvas, w: Float, h: Float) {
        val radius = 15f * scale * d
        val path = roundedTopPath(w, panelTop, h, radius)
        // Drop shadow above panel.
        val sh = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000; setShadowLayer(16f * d, 0f, -4f * d, 0x99000000.toInt()) }
        c.drawPath(path, sh)
        // Panel base: dark graphite glass, period iOS 4 style.
        val base = Paint(Paint.ANTI_ALIAS_FLAG)
        base.shader = LinearGradient(0f, panelTop, 0f, h, intArrayOf(0xFF5E6672.toInt(), 0xFF30363F.toInt(), 0xFF15191F.toInt(), 0xFF0A0C10.toInt()),
            floatArrayOf(0f, .22f, .62f, 1f), Shader.TileMode.CLAMP)
        c.drawPath(path, base)
        c.save(); c.clipPath(path)
        // Glossy lip.
        val lip = Paint(Paint.ANTI_ALIAS_FLAG)
        lip.shader = LinearGradient(0f, panelTop, 0f, panelTop + 60f * d, 0x55FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawRect(0f, panelTop, w, panelTop + 60f * d, lip)
        // Top edge highlight.
        c.drawRect(radius * .5f, panelTop + 1.2f * d, w - radius * .5f, panelTop + 2.4f * d, Paint().apply { color = 0x99FFFFFF.toInt() })
        // Fine fabric lines.
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1f }
        var y = panelTop + 5f * d
        var row = 0
        while (y < h) {
            line.color = if (row % 2 == 0) 0x08FFFFFF else 0x0C000000
            c.drawLine(0f, y, w, y, line); y += 3.2f * d; row++
        }
        c.restore()

        // Header.
        val headerCy = panelTop + headerH / 2f + 3f * d
        // Grab handle.
        c.drawRoundRect(RectF(w / 2f - 24f * d, panelTop + 5f * d, w / 2f + 24f * d, panelTop + 8f * d), 2f * d, 2f * d,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66FFFFFF })
        tp.draw(c, "Quick Access", 14f * d, headerCy + 8f * d, 16f * scale * d, 0xFFFFFFFF.toInt(), true, Paint.Align.LEFT, 1f * d)
        // Close pill.
        val closeR = RectF(w - 62f * d, panelTop + 9f * d, w - 10f * d, panelTop + 34f * d)
        val cp = Paint(Paint.ANTI_ALIAS_FLAG)
        cp.shader = LinearGradient(0f, closeR.top, 0f, closeR.bottom, 0xFF8D97A5.toInt(), 0xFF414955.toInt(), Shader.TileMode.CLAMP)
        c.drawRoundRect(closeR, 8f * d, 8f * d, cp)
        c.drawRoundRect(closeR, 8f * d, 8f * d, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f * d; color = 0xAAFFFFFF.toInt() })
        tp.draw(c, "Done", closeR.centerX(), closeR.centerY() + 4.7f * d, 12.5f * scale * d, Color.WHITE, true, Paint.Align.CENTER, 0.8f * d)
        c.drawRect(10f * d, togglesTop - 1f * d, w - 10f * d, togglesTop, Paint().apply { color = 0x44000000 })

        // Tiles.
        val tiles = tiles()
        for (i in tiles.indices) {
            val tile = tiles[i]
            drawTile(c, i, tile)
        }

        // Sliders.
        drawSlider(c, 0, "brightness", sliderValue(0))
        drawSlider(c, 1, "volume", sliderValue(1))

        // Honest note about system panels.
        val noteCy = min(h - bottomInset - noteH / 2f, slidersTop + sliderH * 2f + noteH / 2f + 2f * d)
        tp.draw(c, "Wi-Fi & Bluetooth open Android's own panels when direct control isn't permitted.", w / 2f, noteCy + 4f * d,
            10.5f * scale * d, 0xAAE8EDF5.toInt(), false, Paint.Align.CENTER, 0.5f * d, w - 24f * d)
    }

    private fun drawTile(c: Canvas, index: Int, tile: Tile) {
        val icon = tileIconRect(index)
        val r = icon.width() * 0.225f
        val pressed = pressTile == index
        val cx = icon.centerX(); val cy = icon.centerY()

        // Shadow.
        c.drawRoundRect(RectF(icon.left + 1.5f * d, icon.top + 3f * d, icon.right + 1.5f * d, icon.bottom + 3f * d), r, r,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x77000000; setShadowLayer(5f * d, 0f, 2f * d, 0xAA000000.toInt()) })
        // Body.
        val body = Paint(Paint.ANTI_ALIAS_FLAG)
        if (tile.active) {
            body.shader = LinearGradient(0f, icon.top, 0f, icon.bottom,
                if (pressed) intArrayOf(0xFF2D5D9C.toInt(), 0xFF1D4278.toInt(), 0xFF15315D.toInt())
                else intArrayOf(0xFFA9D2FF.toInt(), 0xFF4B93EA.toInt(), 0xFF1D5DB9.toInt()),
                floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
        } else {
            body.shader = LinearGradient(0f, icon.top, 0f, icon.bottom,
                if (pressed) intArrayOf(0xFF333942.toInt(), 0xFF262B32.toInt(), 0xFF1A1E24.toInt())
                else intArrayOf(0xFFB9C0CA.toInt(), 0xFF6D7580.toInt(), 0xFF3A414B.toInt()),
                floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
        }
        c.drawRoundRect(icon, r, r, body)
        c.save(); c.clipPath(Ui.roundedPath(icon.left, icon.top, icon.right, icon.bottom, r))
        val gloss = Paint(Paint.ANTI_ALIAS_FLAG)
        gloss.shader = LinearGradient(0f, icon.top, 0f, icon.top + icon.height() * .55f, 0x80FFFFFF.toInt(), 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawRect(icon.left, icon.top, icon.right, icon.top + icon.height() * .55f, gloss)
        c.restore()
        c.drawRoundRect(icon, r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1.2f * d; color = if (tile.active) 0xFF123C78.toInt() else 0xCC1A1E24.toInt()
        })
        // Glyph.
        val glyphName = if (tile.id == "rotate" && !autoRotate) "lock" else tile.glyph
        Glyphs.draw(c, glyphName, cx, cy, icon.width() * 0.50f, Color.WHITE, icon.width() * 0.052f)
        // Labels.
        val fs = min(13.5f * scale * d, 14f * d)
        tp.draw(c, tile.title, cx, icon.bottom + 16f * d, fs, 0xFFFFFFFF.toInt(), true, Paint.Align.CENTER, 0.8f * d, cellW - 8f * d)
        tp.draw(c, tile.state, cx, icon.bottom + 30f * d, 10.5f * d, if (tile.active) 0xFF9FD0FF.toInt() else 0xFFC4CAD3.toInt(), false, Paint.Align.CENTER, 0.4f * d, cellW - 8f * d)
        // Active indicator dot.
        if (tile.active) c.drawCircle(cx, icon.bottom + 37f * d, 2.2f * d, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF7FC0FF.toInt() })
    }

    private fun drawSlider(c: Canvas, index: Int, glyph: String, value: Float) {
        val r = sliderRect(index)
        val cy = r.centerY()
        val gs = 19f * d
        val glyphColor = 0xFFE8EDF4.toInt()
        Glyphs.draw(c, glyph, sliderLeft - 26f * d, cy, gs, glyphColor, 2.2f * d)
        // Track.
        val rad = r.height() / 2f
        c.drawRoundRect(r, rad, rad, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC0B0E12.toInt() })
        c.drawRoundRect(r, rad, rad, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f * d; color = 0xAA000000.toInt() })
        val fillW = r.width() * value.coerceIn(0f, 1f)
        if (fillW > 0f) {
            val fill = RectF(r.left, r.top, r.left + max(fillW, r.height()), r.bottom)
            c.save(); c.clipPath(Ui.roundedPath(r.left, r.top, r.right, r.bottom, rad))
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.shader = LinearGradient(r.left, r.top, r.left, r.bottom, intArrayOf(0xFFB9DBFF.toInt(), 0xFF5FA3F0.toInt(), 0xFF2C6CC7.toInt()),
                floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
            c.drawRect(fill, p)
            c.drawRect(fill.left, fill.top, fill.right, fill.top + fill.height() * .45f, Paint().apply { color = 0x33FFFFFF })
            c.restore()
        }
        // Knob.
        val kx = r.left + r.width() * value.coerceIn(0f, 1f)
        val kr = 11.5f * d
        c.drawCircle(kx, cy + 1.2f * d, kr, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x88000000.toInt(); setShadowLayer(3f * d, 0f, 1.5f * d, 0xAA000000.toInt()) })
        val kp = Paint(Paint.ANTI_ALIAS_FLAG)
        kp.shader = LinearGradient(kx - kr, cy - kr, kx + kr, cy + kr, intArrayOf(0xFFFFFFFF.toInt(), 0xFFDCE1E8.toInt(), 0xFFABB3BE.toInt()),
            floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(kx, cy, kr, kp)
        c.drawCircle(kx, cy, kr, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f * d; color = 0xFF6B7480.toInt() })
    }

    // ---------------------------------------------------------------------------------------------
    // Touch
    // ---------------------------------------------------------------------------------------------

    private fun hitTile(x: Float, y: Float): Int {
        for (i in 0 until 6) {
            // Generous hit area around icon + label.
            val icon = tileIconRect(i)
            val rect = RectF(icon.left - 10f * d, icon.top - 6f * d, icon.right + 10f * d, icon.bottom + 40f * d)
            if (rect.contains(x, y)) return i
        }
        return -1
    }

    private fun insidePanel(x: Float, y: Float): Boolean = y >= panelTop - 12f * d

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val adjustedY = event.y - (1f - appear.coerceIn(0f, 1f)) * panelH
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x; downY = adjustedY
                if (!insidePanel(event.x, event.y)) { animateExit(); return true }
                // Close pill.
                if (adjustedY >= panelTop + 6f * d && adjustedY <= panelTop + 38f * d && event.x >= W - 68f * d) {
                    pressTile = -2; invalidate(); return true
                }
                // Sliders first.
                for (i in 0..1) {
                    val r = sliderRect(i)
                    if (adjustedY >= r.top - 16f * d && adjustedY <= r.bottom + 16f * d && event.x >= r.left - 12f * d && event.x <= r.right + 12f * d) {
                        draggingSlider = i; setSliderValue(i, event.x); return true
                    }
                }
                pressTile = hitTile(event.x, adjustedY)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (draggingSlider >= 0) {
                    setSliderValue(draggingSlider, event.x)
                    if (draggingSlider == 1) audioDirty = true
                } else if (pressTile >= 0) {
                    val still = hitTile(event.x, adjustedY) == pressTile
                    if (!still) { pressTile = -1; invalidate() }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (draggingSlider >= 0) {
                    val idx = draggingSlider; draggingSlider = -1
                    if (idx == 0) commitBrightness() else { audioDirty = true; applyAudio(); Ui.toast(context, "Volume ${(volume * 100f / volumeMax).roundToInt()}%") }
                    return true
                }
                val pt = pressTile; pressTile = -1
                if (pt == -2) { if (adjustedY >= panelTop + 6f * d && adjustedY <= panelTop + 38f * d && event.x >= W - 68f * d) animateExit() }
                else if (pt >= 0) {
                    if (hitTile(event.x, adjustedY) == pt) { performClick(); onTile(pt) }
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                draggingSlider = -1; pressTile = -1; invalidate(); return true
            }
        }
        return true
    }
}

object VThemeQuick {
    fun scale(context: Context): Float {
        val dm = context.resources.displayMetrics
        return (min(dm.widthPixels, dm.heightPixels) / dm.density / 360f).coerceIn(0.85f, 1.7f)
    }
}
