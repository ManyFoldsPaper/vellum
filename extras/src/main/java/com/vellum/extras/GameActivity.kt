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
import android.view.MotionEvent
import android.view.View
import com.vellum.design.TextPainter
import com.vellum.design.Ui
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Vellum Bird — an original flappy-style arcade game. All artwork is generated procedurally in
 * this file (no third-party sprites, sounds or source). Connect nothing: scores stay in
 * SharedPreferences on the device.
 */
class GameActivity : Activity() {
    private lateinit var game: GameView
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.edgeToEdge(this)
        game = GameView(this)
        setContentView(game)
    }
    override fun onResume() { super.onResume(); game.active = true }
    override fun onPause() { game.active = false; super.onPause() }
}

class GameView(context: Context) : View(context) {
    private val d = resources.displayMetrics.density
    private val tp = TextPainter()
    private val prefs = context.getSharedPreferences("vellum_bird", Context.MODE_PRIVATE)
    var active = false

    private enum class State { READY, PLAYING, OVER }
    private var state = State.READY
    private var best = prefs.getInt("best", 0)
    private var score = 0
    private var topInset = 0

    // World in dp; multiplied by density when drawn.
    private var birdY = 0f
    private var birdVy = 0f
    private var pipes = ArrayList<Pipe>()
    private var spawnX = 0f
    private var lastTime = 0L
    private var elapsed = 0f
    private var groundOffset = 0f
    private var flapT = 0f
    private var hitFlash = 0f

    private class Pipe(var x: Float, var gapY: Float, var scored: Boolean = false)

    private val floorH get() = 74f
    private val birdX get() = width / d * 0.28f
    private val pipeW get() = 54f
    private val birdR get() = 13f

    init { isClickable = true }

    @Suppress("DEPRECATION")
    override fun onApplyWindowInsets(insets: android.view.WindowInsets): android.view.WindowInsets {
        topInset = insets.systemWindowInsetTop
        return super.onApplyWindowInsets(insets)
    }

    private fun reset() {
        val wDp = width / d; val hDp = height / d
        birdY = hDp * 0.42f; birdVy = 0f; score = 0; pipes.clear(); spawnX = -200f; elapsed = 0f; hitFlash = 0f
        state = State.READY
    }

    private fun start() {
        reset()
        state = State.PLAYING
        birdVy = -340f
        spawnPipe(wDp() + 80f)
    }

    private fun wDp(): Float = width / d
    private fun hDp(): Float = height / d

    private fun gapSize(): Float = (hDp() * 0.27f).coerceIn(128f, 190f)

    private fun spawnPipe(x: Float) {
        val h = hDp()
        val floor = h - floorH
        val gap = gapSize()
        val margin = 46f + gap * 0.5f
        val gapY = margin + Math.random().toFloat() * (floor - margin * 2f).coerceAtLeast(1f)
        pipes.add(Pipe(x, gapY))
    }

    private fun flap() {
        when (state) {
            State.READY -> { start(); flapT = 0f }
            State.PLAYING -> { birdVy = -345f; flapT = 0f }
            State.OVER -> if (elapsed > 0.45f) start()
        }
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) { flap(); return true }
        return true
    }

    private fun update(dt: Float) {
        elapsed += dt
        flapT += dt
        if (hitFlash > 0f) hitFlash = max(0f, hitFlash - dt * 2.2f)
        val h = hDp()
        val floor = h - floorH

        if (state == State.READY) {
            // Gentle bobbing on the title screen.
            birdY = h * 0.42f + sin(elapsed * 2.6f) * 7f
            groundOffset += 34f * dt
            return
        }
        if (state == State.OVER) {
            // Bird drops to the ground after a collision.
            birdVy = min(birdVy + 1500f * dt, 620f)
            birdY += birdVy * dt
            if (birdY > floor - birdR) { birdY = floor - birdR; birdVy = 0f }
            return
        }

        // PLAYING
        val speed = (128f + min(52f, score * 1.5f))
        groundOffset += speed * dt
        birdVy = min(birdVy + 1500f * dt, 640f)
        birdY += birdVy * dt
        if (birdY < birdR + 2f) { birdY = birdR + 2f; birdVy = 0f }

        for (p in pipes) p.x -= speed * dt
        while (pipes.isNotEmpty() && pipes.first().x + pipeW < -20f) pipes.removeAt(0)
        spawnX -= speed * dt
        if (spawnX <= 0f) {
            val lastX = pipes.lastOrNull()?.x ?: wDp()
            spawnPipe(max(lastX + 172f, wDp() + 20f))
            spawnX = 172f
        }

        val gap = gapSize()
        val bx = birdX
        for (p in pipes) {
            if (!p.scored && p.x + pipeW < bx - birdR) {
                p.scored = true; score++
                if (score > best) { best = score; prefs.edit().putInt("best", best).apply() }
            }
            // Circle vs rectangles: treat bird as a square-ish circle using radius*0.86.
            val r = birdR * 0.84f
            val withinX = bx + r > p.x && bx - r < p.x + pipeW
            if (withinX && (birdY - r < p.gapY - gap / 2f || birdY + r > p.gapY + gap / 2f)) die()
        }
        if (birdY + birdR >= floor) { birdY = floor - birdR; die() }
    }

    private fun die() {
        if (state != State.PLAYING) return
        state = State.OVER
        elapsed = 0f
        hitFlash = 1f
        birdVy = -180f
        if (score > best) { best = score; prefs.edit().putInt("best", best).apply() }
    }

    override fun onDraw(canvas: Canvas) {
        val now = System.nanoTime()
        val dt = if (lastTime == 0L) 0f else ((now - lastTime) / 1_000_000_000.0).toFloat().coerceAtMost(0.05f)
        lastTime = now
        if (width == 0 || height == 0) { postInvalidateOnAnimation(); return }
        update(dt)
        drawWorld(canvas, dt)
        if (active) postInvalidateOnAnimation()
    }

    // Drawing ------------------------------------------------------------------------------------

    private fun drawWorld(canvas: Canvas, dt: Float) {
        val w = width.toFloat(); val h = height.toFloat()
        val u = d
        val wDp = w / u; val hDp = h / u
        val floorYpx = (hDp - floorH) * u

        // Sky: bright day gradient with a soft sun glow in the upper right.
        val sky = Paint(Paint.ANTI_ALIAS_FLAG)
        sky.shader = LinearGradient(0f, 0f, 0f, floorYpx,
            intArrayOf(0xFF3D9BE0.toInt(), 0xFF69C1EF.toInt(), 0xFFA7E1F6.toInt(), 0xFFD6F2F0.toInt()),
            floatArrayOf(0f, .38f, .72f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, sky)
        val sun = Paint(Paint.ANTI_ALIAS_FLAG)
        sun.shader = RadialGradient(wDp * u * 0.80f, (74f + topInset / u * 0.4f) * u, 110f * u, 0x88FFF3B0.toInt(), 0x00FFF3B0, Shader.TileMode.CLAMP)
        canvas.drawCircle(wDp * u * 0.80f, (74f + topInset / u * 0.4f) * u, 110f * u, sun)

        // Two layers of drifting clouds.
        drawClouds(canvas, u, wDp, 0.10f, 0xCCFFFFFF.toInt())
        drawClouds(canvas, u, wDp, 0.22f, 0x99FFFFFF.toInt())

        // Rolling hills and a distant skyline silhouette behind the pipes.
        val hill = Path()
        hill.moveTo(0f, floorYpx)
        var x = 0f
        while (x <= w) {
            val t = x / (w * 0.5f) + groundOffset * 0.002f
            val y = floorYpx - (56f + sin(t * 2.1f) * 26f + cos(t * 1.3f) * 14f) * u
            hill.lineTo(x, y); x += 16f * u
        }
        hill.lineTo(w, floorYpx); hill.close()
        val hp = Paint(Paint.ANTI_ALIAS_FLAG)
        hp.shader = LinearGradient(0f, floorYpx - 100f * u, 0f, floorYpx, 0xFF8FD08A.toInt(), 0xFF5DAE6C.toInt(), Shader.TileMode.CLAMP)
        canvas.drawPath(hill, hp)
        // City silhouettes on top of the far hills (purely decorative, original).
        val city = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x884D785E.toInt() }
        val cityBase = floorYpx - 26f * u
        for (i in 0 until 16) {
            val bx = ((i * 73f - groundOffset * 0.25f) % (wDp + 90f) + (wDp + 90f)) % (wDp + 90f) - 40f
            val bh = (20f + ((i * 37) % 46)) * u
            canvas.drawRect(bx * u, cityBase - bh, (bx + 30f) * u, cityBase, city)
        }

        // Pipes.
        val gap = gapSize()
        for (p in pipes) drawPipe(canvas, p.x * u, p.gapY * u, gap * u, floorYpx, u)

        // Ground.
        val gTop = floorYpx
        val grassH = 14f * u
        canvas.drawRect(0f, gTop, w, h, Paint().apply { color = 0xFFDCC692.toInt() })
        val dirt = Paint(Paint.ANTI_ALIAS_FLAG)
        dirt.shader = LinearGradient(0f, gTop + grassH, 0f, h, 0xFFE5D3A2.toInt(), 0xFFC2A36B.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, gTop + grassH, w, h, dirt)
        val grass = Paint(Paint.ANTI_ALIAS_FLAG)
        grass.shader = LinearGradient(0f, gTop, 0f, gTop + grassH, 0xFF9ADB5D.toInt(), 0xFF57A83B.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, gTop, w, gTop + grassH, grass)
        canvas.drawRect(0f, gTop, w, gTop + 1.5f * u, Paint().apply { color = 0xFFE2F5A8.toInt() })
        canvas.drawRect(0f, gTop + grassH, w, gTop + grassH + 1.5f * u, Paint().apply { color = 0xFF3B702A.toInt() })
        // Diagonal stripes scrolling on the grass.
        val stripe = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF; strokeWidth = 5f * u }
        val period = 26f * u
        val off = (groundOffset * u) % period
        var sx = -period + off
        while (sx < w + period) {
            canvas.drawLine(sx, gTop + grassH, sx - grassH * 0.7f, gTop, stripe)
            sx += period
        }
        // Small pebbles on the dirt.
        val pebble = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55A4834A }
        val pOff = (groundOffset * u) % (64f * u)
        for (i in 0 until 18) {
            val px = ((i * 64f * u - pOff) % (w + 64f * u) + (w + 64f * u)) % (w + 64f * u) - 30f * u
            val py = gTop + grassH + (8f + ((i * 17) % 24)) * u
            canvas.drawOval(RectF(px, py, px + 7f * u, py + 3.5f * u), pebble)
        }

        // Bird.
        drawBird(canvas)

        // Collision flash.
        if (hitFlash > 0f) canvas.drawRect(0f, 0f, w, h, Paint().apply { color = ((hitFlash * 0.28f * 255).toInt() shl 24) or 0xFFFFFF })

        // Score HUD.
        val topPad = topInset / u
        if (state != State.READY) {
            val fs = 54f * u
            tp.draw(canvas, score.toString(), w / 2f, (topPad + 70f) * u, fs, 0xFFFFFFFF.toInt(), true, Paint.Align.CENTER, 2.2f * u)
        }
        when (state) {
            State.READY -> drawReady(canvas, w, u, topPad)
            State.OVER -> drawOver(canvas, w, h, u)
            else -> {}
        }
    }

    private fun drawClouds(canvas: Canvas, u: Float, wDp: Float, speedFactor: Float, color: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        val span = wDp + 220f
        val drift = groundOffset * speedFactor
        for (i in 0 until 5) {
            val base = ((i * 197f - drift) % span + span) % span - 90f
            val cy = (60f + ((i * 53) % 120)) * u
            val s = (0.8f + (i % 3) * 0.22f) * u
            val cx = base * u
            canvas.drawCircle(cx, cy, 22f * s, p)
            canvas.drawCircle(cx + 22f * s, cy - 8f * s, 28f * s, p)
            canvas.drawCircle(cx + 50f * s, cy, 20f * s, p)
            canvas.drawRoundRect(RectF(cx - 20f * s, cy, cx + 68f * s, cy + 20f * s), 10f * s, 10f * s, p)
        }
    }

    private fun drawPipe(canvas: Canvas, xPx: Float, gapY: Float, gap: Float, floorYpx: Float, u: Float) {
        val pw = pipeW * u
        val capH = 24f * u
        val topEnd = gapY - gap / 2f
        val botStart = gapY + gap / 2f
        val body = Paint(Paint.ANTI_ALIAS_FLAG)
        body.shader = LinearGradient(xPx, 0f, xPx + pw, 0f,
            intArrayOf(0xFF3F8A2C.toInt(), 0xFF76C94E.toInt(), 0xFFB9EC83.toInt(), 0xFF63B842.toInt(), 0xFF2C671F.toInt()),
            floatArrayOf(0f, .22f, .42f, .70f, 1f), Shader.TileMode.CLAMP)
        val cap = Paint(Paint.ANTI_ALIAS_FLAG)
        cap.shader = LinearGradient(xPx - 4f * u, 0f, xPx + pw + 4f * u, 0f,
            intArrayOf(0xFF357726.toInt(), 0xFF6FC24A.toInt(), 0xFFBDF08A.toInt(), 0xFF5CB03D.toInt(), 0xFF255A1A.toInt()),
            floatArrayOf(0f, .22f, .42f, .70f, 1f), Shader.TileMode.CLAMP)
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33000000 }
        // Top pipe.
        canvas.drawRect(xPx + pw, -10f, xPx + pw + 7f * u, topEnd, shadow)
        canvas.drawRect(xPx, -10f, xPx + pw, topEnd, body)
        canvas.drawRoundRect(RectF(xPx - 4f * u, topEnd - capH, xPx + pw + 4f * u, topEnd), 4f * u, 4f * u, cap)
        canvas.drawRect(xPx - 4f * u, topEnd - 2.5f * u, xPx + pw + 4f * u, topEnd, Paint().apply { color = 0x55000000 })
        canvas.drawRect(xPx - 4f * u, topEnd - capH, xPx + pw + 4f * u, topEnd - capH + 2f * u, Paint().apply { color = 0x88FFFFFF.toInt() })
        // Bottom pipe.
        canvas.drawRect(xPx + pw, botStart, xPx + pw + 7f * u, floorYpx, shadow)
        canvas.drawRect(xPx, botStart, xPx + pw, floorYpx, body)
        canvas.drawRoundRect(RectF(xPx - 4f * u, botStart, xPx + pw + 4f * u, botStart + capH), 4f * u, 4f * u, cap)
        canvas.drawRect(xPx - 4f * u, botStart, xPx + pw + 4f * u, botStart + 2f * u, Paint().apply { color = 0x88FFFFFF.toInt() })
        canvas.drawRect(xPx - 4f * u, botStart + capH - 2.5f * u, xPx + pw + 4f * u, botStart + capH, Paint().apply { color = 0x55000000 })
    }

    private fun drawBird(canvas: Canvas) {
        val u = d
        val cx = birdX * u
        val cy = birdY * u
        val r = birdR * u
        // Tilt follows vertical velocity.
        val tilt = when (state) {
            State.READY -> sin(elapsed * 2.6f) * 4f
            else -> (birdVy / 620f * 70f).coerceIn(-30f, 85f)
        }
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(tilt)

        // Soft shadow under the bird.
        canvas.drawCircle(2f * u, 4f * u, r * 1.02f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33000000 })

        // Round golden body.
        val body = Paint(Paint.ANTI_ALIAS_FLAG)
        body.shader = RadialGradient(-r * 0.35f, -r * 0.4f, r * 1.55f,
            intArrayOf(0xFFFFF6A8.toInt(), 0xFFFFDD45.toInt(), 0xFFF2A51E.toInt(), 0xFFD77B0C.toInt()),
            floatArrayOf(0f, .4f, .78f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(0f, 0f, r, body)
        // Belly highlight.
        canvas.drawOval(RectF(-r * 0.62f, r * 0.10f, r * 0.56f, r * 0.86f), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66FFF7CF })

        // Wing: flaps rapidly right after a tap, then settles.
        val flapPhase = when (state) {
            State.READY -> sin(elapsed * 9f) * 0.5f
            State.OVER -> 0.6f
            else -> sin(flapT * 26f) * (if (flapT < 0.22f) 1f else 0.25f)
        }
        canvas.save()
        canvas.translate(-r * 0.22f, r * 0.05f)
        canvas.rotate(-24f + flapPhase * 34f)
        val wing = Paint(Paint.ANTI_ALIAS_FLAG)
        wing.shader = LinearGradient(-r * 0.7f, 0f, r * 0.4f, 0f, 0xFFFFE774.toInt(), 0xFFE28E12.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(RectF(-r * 0.78f, -r * 0.30f, r * 0.40f, r * 0.34f), r * 0.5f, r * 0.5f, wing)
        canvas.drawRoundRect(RectF(-r * 0.78f, -r * 0.30f, r * 0.40f, r * 0.34f), r * 0.5f, r * 0.5f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f * u; color = 0x88A8630A.toInt() })
        canvas.restore()

        // Eye.
        canvas.drawCircle(r * 0.36f, -r * 0.34f, r * 0.34f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() })
        canvas.drawCircle(r * 0.44f, -r * 0.32f, r * 0.16f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1B1D21.toInt() })
        canvas.drawCircle(r * 0.48f, -r * 0.38f, r * 0.055f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() })

        // Beak.
        val beak = Path()
        beak.moveTo(r * 0.62f, -r * 0.02f); beak.lineTo(r * 1.42f, r * 0.20f); beak.lineTo(r * 0.66f, r * 0.46f); beak.close()
        canvas.drawPath(beak, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFEF6A1E.toInt() })
        val beak2 = Path()
        beak2.moveTo(r * 0.68f, r * 0.24f); beak2.lineTo(r * 1.24f, r * 0.25f); beak2.lineTo(r * 0.66f, r * 0.46f); beak2.close()
        canvas.drawPath(beak2, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFC8480C.toInt() })

        // Cheek blush.
        canvas.drawCircle(r * 0.20f, r * 0.28f, r * 0.16f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55FF5A3C })

        canvas.restore()
    }

    private fun drawReady(canvas: Canvas, w: Float, u: Float, topPad: Float) {
        val cx = w / 2f
        // Title with chunky shadow.
        tp.draw(canvas, "VELLUM", cx, (topPad + 96f) * u, 46f * u, 0xFFFFFFFF.toInt(), true, Paint.Align.CENTER, 3f * u)
        tp.draw(canvas, "BIRD", cx, (topPad + 138f) * u, 46f * u, 0xFFFFE45C.toInt(), true, Paint.Align.CENTER, 3f * u)
        // Pulsing tap prompt.
        val pulse = 0.55f + 0.45f * (0.5f + 0.5f * sin(elapsed * 3.4f))
        tp.draw(canvas, "Tap to fly", cx, (topPad + 196f) * u, 20f * u, (pulse * 255).toInt().shl(24) or 0xFFFFFF, true, Paint.Align.CENTER, 1.4f * u)
        tp.draw(canvas, "Best: $best", cx, (topPad + 226f) * u, 14f * u, 0xE6FFFFFF.toInt(), false, Paint.Align.CENTER, 1f * u)
        tp.draw(canvas, "Original Vellum game \u00B7 all art drawn in code", cx, height - (30f + 6f) * u, 10.5f * u, 0xCCFFFFFF.toInt(), false, Paint.Align.CENTER, 0.8f * u)
    }

    private fun drawOver(canvas: Canvas, w: Float, h: Float, u: Float) {
        val appear = (elapsed / 0.28f).coerceIn(0f, 1f)
        val ease = 1f - (1f - appear) * (1f - appear)
        val panelW = min(w - 56f * u, 300f * u)
        val panelH = 214f * u
        val left = (w - panelW) / 2f
        val top = h * 0.30f - (1f - ease) * 22f * u
        val r = RectF(left, top, left + panelW, top + panelH)
        canvas.saveLayerAlpha(null, (ease * 255).toInt().coerceIn(0, 255))
        // Panel with classic parchment frame and ribbon header.
        canvas.drawRoundRect(RectF(r.left + 3f * u, r.top + 4f * u, r.right + 3f * u, r.bottom + 4f * u), 14f * u, 14f * u, Paint().apply { color = 0x55000000 })
        val bg = Paint(Paint.ANTI_ALIAS_FLAG)
        bg.shader = LinearGradient(0f, r.top, 0f, r.bottom, 0xFFFBF3DC.toInt(), 0xFFE8D7A8.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(r, 14f * u, 14f * u, bg)
        canvas.drawRoundRect(r, 14f * u, 14f * u, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 3f * u; color = 0xFF8A6A32.toInt()
        })
        canvas.drawRoundRect(RectF(r.left + 6f * u, r.top + 6f * u, r.right - 6f * u, r.bottom - 6f * u), 9f * u, 9f * u, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1.2f * u; color = 0x99FFFBE8.toInt()
        })
        // Ribbon.
        val cxm = r.centerX()
        val ribbon = RectF(cxm - 82f * u, r.top - 20f * u, cxm + 82f * u, r.top + 26f * u)
        val rp = Paint(Paint.ANTI_ALIAS_FLAG)
        rp.shader = LinearGradient(0f, ribbon.top, 0f, ribbon.bottom, 0xFFE95A4B.toInt(), 0xFFB72E24.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(ribbon, 6f * u, 6f * u, rp)
        canvas.drawRoundRect(ribbon, 6f * u, 6f * u, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1.2f * u; color = 0xFF7F1B14.toInt()
        })
        tp.draw(canvas, "Game Over", cxm, ribbon.top + 32f * u, 21f * u, 0xFFFFFFFF.toInt(), true, Paint.Align.CENTER, 1.2f * u)
        // Score medal.
        val my = r.top + 92f * u
        val medal = Paint(Paint.ANTI_ALIAS_FLAG)
        medal.shader = RadialGradient(cxm - 10f * u, my - 12f * u, 54f * u, 0xFFFFF2A6.toInt(), 0xFFE3A31C.toInt(), Shader.TileMode.CLAMP)
        canvas.drawCircle(cxm, my, 40f * u, medal)
        canvas.drawCircle(cxm, my, 40f * u, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.4f * u; color = 0xFF9A6A10.toInt() })
        tp.draw(canvas, score.toString(), cxm, my + 13f * u, 40f * u, 0xFF4A3208.toInt(), true, Paint.Align.CENTER)
        tp.draw(canvas, "SCORE", cxm, my + 60f * u, 11f * u, 0xFF8B6E36.toInt(), true, Paint.Align.CENTER, 0f, 0f, 1.6f * u)
        tp.draw(canvas, "Best: $best", cxm, my + 80f * u, 13.5f * u, 0xFF6E5526.toInt(), false, Paint.Align.CENTER)
        if (elapsed > 0.45f) {
            val pulse = 0.6f + 0.4f * (0.5f + 0.5f * sin(elapsed * 5f))
            tp.draw(canvas, "Tap to play again", cxm, r.bottom - 14f * u, 13f * u, (pulse * 255).toInt().shl(24) or 0xB72E24, true, Paint.Align.CENTER)
        }
        canvas.restore()
    }
}
