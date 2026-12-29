package com.vellum.design

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

/** Monochrome toolbar / tab bar / quick-access glyphs, drawn from paths (no icon font needed). */
object Glyphs {
    fun draw(c: Canvas, name: String, cx: Float, cy: Float, size: Float, color: Int, stroke: Float = size * 0.105f) {
        val h = size / 2f
        fun x(v: Float) = cx + v * h
        fun y(v: Float) = cy + v * h
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }
        val st = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; style = Paint.Style.STROKE; strokeWidth = stroke; strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        fun path(block: Path.() -> Unit): Path = Path().apply(block)

        when (name) {
            "back", "chevron" -> c.drawPath(path {
                moveTo(x(0.28f), y(-0.85f)); lineTo(x(-0.42f), y(0f)); lineTo(x(0.28f), y(0.85f))
            }, st)
            "forward" -> c.drawPath(path {
                moveTo(x(-0.28f), y(-0.85f)); lineTo(x(0.42f), y(0f)); lineTo(x(-0.28f), y(0.85f))
            }, st)
            "down" -> c.drawPath(path {
                moveTo(x(-0.8f), y(-0.2f)); lineTo(x(0f), y(0.6f)); lineTo(x(0.8f), y(-0.2f))
            }, st)
            "up" -> c.drawPath(path {
                moveTo(x(-0.8f), y(0.2f)); lineTo(x(0f), y(-0.6f)); lineTo(x(0.8f), y(0.2f))
            }, st)
            "plus" -> {
                c.drawLine(x(-0.75f), y(0f), x(0.75f), y(0f), st)
                c.drawLine(x(0f), y(-0.75f), x(0f), y(0.75f), st)
            }
            "x" -> {
                c.drawLine(x(-0.7f), y(-0.7f), x(0.7f), y(0.7f), st)
                c.drawLine(x(0.7f), y(-0.7f), x(-0.7f), y(0.7f), st)
            }
            "check" -> c.drawPath(path {
                moveTo(x(-0.75f), y(0.05f)); lineTo(x(-0.2f), y(0.6f)); lineTo(x(0.8f), y(-0.55f))
            }, st)
            "search" -> {
                c.drawCircle(x(-0.18f), y(-0.18f), h * 0.56f, st)
                c.drawLine(x(0.24f), y(0.24f), x(0.76f), y(0.76f), st)
            }
            "star", "star_fill" -> {
                val p = path {
                    for (i in 0 until 10) {
                        val a = Math.toRadians(-90.0 + i * 36.0)
                        val r = if (i % 2 == 0) 0.92f else 0.40f
                        val px = x((Math.cos(a) * r).toFloat()); val py = y((Math.sin(a) * r).toFloat())
                        if (i == 0) moveTo(px, py) else lineTo(px, py)
                    }
                    close()
                }
                if (name == "star_fill") c.drawPath(p, fill) else c.drawPath(p, Paint(st).apply { strokeWidth = stroke * 0.85f })
            }
            "grid" -> {
                for (r in 0 until 2) for (col in 0 until 2) {
                    val l = -0.82f + col * 0.90f; val t = -0.82f + r * 0.90f
                    c.drawRoundRect(RectF(x(l), y(t), x(l + 0.72f), y(t + 0.72f)), size * .07f, size * .07f, fill)
                }
            }
            "library" -> {
                // Stack of cards.
                c.drawRoundRect(RectF(x(-0.65f), y(-0.72f), x(0.55f), y(0.42f)), size * .08f, size * .08f, st)
                c.drawPath(path { moveTo(x(-0.42f), y(0.68f)); lineTo(x(0.80f), y(0.68f)); lineTo(x(0.80f), y(-0.42f)) }, st)
            }
            "updates" -> {
                c.drawCircle(cx, cy, h * 0.82f, st)
                c.drawPath(path { moveTo(x(0f), y(-0.45f)); lineTo(x(0f), y(0.4f)); moveTo(x(-0.38f), y(0.04f)); lineTo(x(0f), y(0.42f)); lineTo(x(0.38f), y(0.04f)) }, st)
            }
            "download" -> {
                c.drawPath(path { moveTo(x(0f), y(-0.75f)); lineTo(x(0f), y(0.28f)); moveTo(x(-0.42f), y(-0.12f)); lineTo(x(0f), y(0.30f)); lineTo(x(0.42f), y(-0.12f)) }, st)
                c.drawLine(x(-0.7f), y(0.7f), x(0.7f), y(0.7f), st)
            }
            "book" -> {
                c.drawPath(path {
                    moveTo(x(0f), y(-0.48f)); cubicTo(x(-0.28f), y(-0.76f), x(-0.62f), y(-0.76f), x(-0.82f), y(-0.62f))
                    lineTo(x(-0.82f), y(0.58f)); cubicTo(x(-0.58f), y(0.44f), x(-0.28f), y(0.46f), x(0f), y(0.72f))
                    cubicTo(x(0.28f), y(0.46f), x(0.58f), y(0.44f), x(0.82f), y(0.58f)); lineTo(x(0.82f), y(-0.62f))
                    cubicTo(x(0.62f), y(-0.76f), x(0.28f), y(-0.76f), x(0f), y(-0.48f)); close()
                }, st)
                c.drawLine(x(0f), y(-0.46f), x(0f), y(0.68f), st)
            }
            "tabs" -> {
                c.drawRoundRect(RectF(x(-0.78f), y(-0.78f), x(0.40f), y(0.40f)), size * .10f, size * .10f, fill)
                c.drawRoundRect(RectF(x(-0.36f), y(-0.36f), x(0.82f), y(0.82f)), size * .10f, size * .10f, Paint(fill).also { it.color = 0xFFFFFFFF.toInt(); it.style = Paint.Style.FILL })
                c.drawRoundRect(RectF(x(-0.36f), y(-0.36f), x(0.82f), y(0.82f)), size * .10f, size * .10f, st)
            }
            "reload" -> {
                val rect = RectF(cx - h * 0.72f, cy - h * 0.72f, cx + h * 0.72f, cy + h * 0.72f)
                c.drawArc(rect, -60f, 290f, false, st)
                c.drawPath(path { moveTo(x(0.28f), y(-0.92f)); lineTo(x(0.74f), y(-0.56f)); lineTo(x(0.22f), y(-0.32f)) }, st)
            }
            "stop" -> c.drawRoundRect(RectF(cx - h * .48f, cy - h * .48f, cx + h * .48f, cy + h * .48f), size * .08f, size * .08f, fill)
            "lock" -> {
                c.drawRoundRect(RectF(x(-0.56f), y(-0.08f), x(0.56f), y(0.78f)), size * .10f, size * .10f, fill)
                c.drawArc(RectF(x(-0.36f), y(-0.82f), x(0.36f), y(0.10f)), 180f, 180f, false, st)
            }
            "unlock" -> {
                c.drawRoundRect(RectF(x(-0.56f), y(-0.08f), x(0.56f), y(0.78f)), size * .10f, size * .10f, fill)
                c.drawArc(RectF(x(-0.20f), y(-0.86f), x(0.56f), y(0.06f)), 180f, 150f, false, st)
            }
            "backspace" -> {
                c.drawPath(path {
                    moveTo(x(-0.38f), y(-0.52f)); lineTo(x(0.82f), y(-0.52f)); lineTo(x(0.82f), y(0.52f)); lineTo(x(-0.38f), y(0.52f))
                    lineTo(x(-0.92f), y(0f)); close()
                }, st)
                c.drawLine(x(-0.10f), y(-0.22f), x(0.36f), y(0.22f), st)
                c.drawLine(x(0.36f), y(-0.22f), x(-0.10f), y(0.22f), st)
            }
            "gear" -> {
                val p = Path()
                for (i in 0 until 32) {
                    val a = Math.toRadians(i * 360.0 / 32.0)
                    val r = if ((i % 4) < 2) 0.86f else 0.66f
                    val px = x((Math.cos(a) * r).toFloat()); val py = y((Math.sin(a) * r).toFloat())
                    if (i == 0) p.moveTo(px, py) else p.lineTo(px, py)
                }
                p.close()
                p.fillType = Path.FillType.EVEN_ODD
                p.addCircle(cx, cy, size * .17f, Path.Direction.CW)
                c.drawPath(p, fill)
            }
            "flashlight" -> {
                c.drawRoundRect(RectF(x(-0.24f), y(0.0f), x(0.24f), y(0.82f)), size * .08f, size * .08f, fill)
                c.drawPath(path {
                    moveTo(x(-0.42f), y(-0.72f)); lineTo(x(0.42f), y(-0.72f)); lineTo(x(0.28f), y(-0.30f)); lineTo(x(0.24f), y(0.04f))
                    lineTo(x(-0.24f), y(0.04f)); lineTo(x(-0.28f), y(-0.30f)); close()
                }, fill)
                for (i in -1..1) c.drawLine(x(i * 0.55f), y(-0.94f), x(i * 0.72f), y(-1.08f), st)
            }
            "rotation" -> {
                c.drawRoundRect(RectF(cx - h * .42f, cy - h * .70f, cx + h * .42f, cy + h * .70f), size * .11f, size * .11f, st)
                c.drawArc(RectF(cx - h * 1.0f, cy - h * 1.0f, cx + h * 1.0f, cy + h * 1.0f), 205f, 120f, false, st)
                c.drawArc(RectF(cx - h * 1.0f, cy - h * 1.0f, cx + h * 1.0f, cy + h * 1.0f), 25f, 120f, false, st)
                c.drawPath(path { moveTo(x(0.94f), y(-0.42f)); lineTo(x(1.0f), y(0.02f)); lineTo(x(0.62f), y(-0.14f)) }, st)
            }
            "brightness" -> {
                c.drawCircle(cx, cy, h * .36f, fill)
                for (i in 0 until 8) {
                    val a = Math.toRadians(i * 45.0)
                    c.drawLine(cx + (Math.cos(a) * h * .58f).toFloat(), cy + (Math.sin(a) * h * .58f).toFloat(),
                        cx + (Math.cos(a) * h * .86f).toFloat(), cy + (Math.sin(a) * h * .86f).toFloat(), st)
                }
            }
            "volume" -> {
                c.drawPath(path { moveTo(x(-0.78f), y(-0.26f)); lineTo(x(-0.42f), y(-0.26f)); lineTo(x(-0.02f), y(-0.64f)); lineTo(x(-0.02f), y(0.64f)); lineTo(x(-0.42f), y(0.26f)); lineTo(x(-0.78f), y(0.26f)); close() }, fill)
                c.drawArc(RectF(cx - h * .3f, cy - h * .46f, cx + h * .5f, cy + h * .46f), -52f, 104f, false, st)
                c.drawArc(RectF(cx - h * .1f, cy - h * .75f, cx + h * .9f, cy + h * .75f), -48f, 96f, false, st)
            }
            "wifi" -> {
                c.drawCircle(x(0f), y(0.64f), size * .09f, fill)
                for (i in 1..3) {
                    val r = h * (0.34f + i * 0.36f)
                    val rect = RectF(cx - r, cy + h * 0.64f - r, cx + r, cy + h * 0.64f + r)
                    c.drawArc(rect, -135f, 90f, false, Paint(st).apply { strokeWidth = stroke * 0.95f })
                }
            }
            "bluetooth" -> c.drawPath(path {
                moveTo(x(-0.42f), y(-0.44f)); lineTo(x(0.42f), y(0.42f)); lineTo(x(0f), y(0.80f)); lineTo(x(0f), y(-0.80f))
                lineTo(x(0.42f), y(-0.42f)); lineTo(x(-0.42f), y(0.44f))
            }, st)
            "play" -> c.drawPath(path { moveTo(x(-0.52f), y(-0.72f)); lineTo(x(0.72f), y(0f)); lineTo(x(-0.52f), y(0.72f)); close() }, fill)
            "pause" -> {
                c.drawRoundRect(RectF(x(-0.55f), y(-0.72f), x(-0.18f), y(0.72f)), size * .05f, size * .05f, fill)
                c.drawRoundRect(RectF(x(0.18f), y(-0.72f), x(0.55f), y(0.72f)), size * .05f, size * .05f, fill)
            }
            "next" -> {
                c.drawPath(path { moveTo(x(-0.72f), y(-0.62f)); lineTo(x(0.05f), y(0f)); lineTo(x(-0.72f), y(0.62f)); close() }, fill)
                c.drawRoundRect(RectF(x(0.38f), y(-0.64f), x(0.62f), y(0.64f)), size * .05f, size * .05f, fill)
            }
            "prev" -> {
                c.drawPath(path { moveTo(x(0.72f), y(-0.62f)); lineTo(x(-0.05f), y(0f)); lineTo(x(0.72f), y(0.62f)); close() }, fill)
                c.drawRoundRect(RectF(x(-0.62f), y(-0.64f), x(-0.38f), y(0.64f)), size * .05f, size * .05f, fill)
            }
            "share" -> {
                c.drawPath(path { moveTo(x(0f), y(0.25f)); lineTo(x(0f), y(-0.78f)); moveTo(x(-0.38f), y(-0.40f)); lineTo(x(0f), y(-0.80f)); lineTo(x(0.38f), y(-0.40f)) }, st)
                c.drawPath(path { moveTo(x(-0.22f), y(-0.18f)); lineTo(x(-0.72f), y(-0.18f)); lineTo(x(-0.72f), y(0.78f)); lineTo(x(0.72f), y(0.78f)); lineTo(x(0.72f), y(-0.18f)); lineTo(x(0.22f), y(-0.18f)) }, st)
            }
            "trash" -> {
                c.drawLine(x(-0.72f), y(-0.52f), x(0.72f), y(-0.52f), st)
                c.drawPath(path { moveTo(x(-0.22f), y(-0.52f)); lineTo(x(-0.16f), y(-0.80f)); lineTo(x(0.16f), y(-0.80f)); lineTo(x(0.22f), y(-0.52f)) }, st)
                c.drawPath(path { moveTo(x(-0.52f), y(-0.42f)); lineTo(x(-0.42f), y(0.80f)); lineTo(x(0.42f), y(0.80f)); lineTo(x(0.52f), y(-0.42f)) }, st)
            }
            "clock" -> {
                c.drawCircle(cx, cy, h * .82f, st)
                c.drawPath(path { moveTo(x(0f), y(-0.46f)); lineTo(x(0f), y(0.04f)); lineTo(x(0.36f), y(0.28f)) }, st)
            }
            "compass" -> {
                c.drawCircle(cx, cy, h * .84f, st)
                c.drawPath(path { moveTo(x(0.42f), y(-0.42f)); lineTo(x(0.12f), y(0.12f)); lineTo(x(-0.42f), y(0.42f)); lineTo(x(-0.12f), y(-0.12f)); close() }, fill)
            }
            "more" -> {
                for (i in -1..1) c.drawCircle(x(i * 0.55f), cy, size * .10f, fill)
            }
            "weather" -> {
                // Sun with eight short rays.
                c.drawCircle(cx - h * .10f, cy - h * .10f, h * .42f, fill)
                for (i in 0 until 8) {
                    val a = Math.toRadians(i * 45.0)
                    val c0 = kotlin.math.cos(a).toFloat(); val s0 = kotlin.math.sin(a).toFloat()
                    c.drawLine(cx - h * .10f + c0 * h * .64f, cy - h * .10f + s0 * h * .64f,
                        cx - h * .10f + c0 * h * .88f, cy - h * .10f + s0 * h * .88f, st)
                }
            }
            "edit" -> {
                c.drawPath(path { moveTo(x(-0.72f), y(0.72f)); lineTo(x(-0.64f), y(0.34f)); lineTo(x(0.30f), y(-0.60f)); lineTo(x(0.66f), y(-0.24f)); lineTo(x(-0.28f), y(0.70f)); close() }, fill)
            }
            "folder" -> c.drawPath(path {
                moveTo(x(-0.82f), y(-0.56f)); lineTo(x(-0.28f), y(-0.56f)); lineTo(x(-0.10f), y(-0.34f)); lineTo(x(0.82f), y(-0.34f))
                lineTo(x(0.82f), y(0.66f)); lineTo(x(-0.82f), y(0.66f)); close()
            }, fill)
            "pages" -> {
                c.drawRoundRect(RectF(x(-0.86f), y(-0.62f), x(0.08f), y(0.82f)), size * .08f, size * .08f, fill)
                c.drawRoundRect(RectF(x(-0.22f), y(-0.82f), x(0.86f), y(0.62f)), size * .08f, size * .08f, st)
            }
            "info" -> {
                c.drawCircle(cx, cy, h * .84f, st)
                c.drawCircle(cx, cy - h * .38f, size * .075f, fill)
                c.drawLine(cx, cy - h * .08f, cx, cy + h * .48f, st)
            }
            "phone" -> c.drawPath(path {
                moveTo(x(-0.62f), y(-0.72f)); lineTo(x(-0.28f), y(-0.82f)); lineTo(x(-0.08f), y(-0.38f)); lineTo(x(-0.30f), y(-0.16f))
                cubicTo(x(-0.16f), y(0.12f), x(0.12f), y(0.40f), x(0.40f), y(0.54f)); lineTo(x(0.62f), y(0.32f)); lineTo(x(1.0f), y(0.52f))
                lineTo(x(0.92f), y(0.85f)); cubicTo(x(0.50f), y(0.92f), x(-0.30f), y(0.20f), x(-0.74f), y(-0.34f)); close()
            }, fill.also { it.style = Paint.Style.FILL })
            "mail" -> {
                c.drawRoundRect(RectF(x(-0.84f), y(-0.58f), x(0.84f), y(0.58f)), size * .08f, size * .08f, st)
                c.drawPath(path { moveTo(x(-0.80f), y(-0.44f)); lineTo(x(0f), y(0.16f)); lineTo(x(0.80f), y(-0.44f)) }, st)
            }
            else -> c.drawCircle(cx, cy, h * .5f, fill)
        }
    }
}
