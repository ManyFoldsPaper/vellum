package com.vellum.browser

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.vellum.design.Glyphs
import com.vellum.design.TextPainter
import kotlin.math.max
import kotlin.math.min

/**
 * Original period-style start page shown for tabs without a URL. It has an engraved dark slate
 * backdrop with pinstripes, a serif "Vellum" masthead, a search pill that opens the URL editor and
 * scrollable Bookmarks / Recent History sections built from the stored data.
 */
class StartPageView(context: Context, scale: Float) : ScrollCanvasView(context) {
    var scale = scale
        set(v) { field = v; invalidate() }
    private val d get() = resources.displayMetrics.density
    private val s get() = scale * d
    private val tp = TextPainter()
    private val serif = Typeface.create("serif", Typeface.BOLD)

    private var bookmarks: List<Bookmark> = emptyList()
    private var history: List<HistoryEntry> = emptyList()

    var onSearchTap: (() -> Unit)? = null
    var onOpenUrl: ((String) -> Unit)? = null
    var onOpenBookmarks: (() -> Unit)? = null
    var onAddBookmark: (() -> Unit)? = null
    var onClearHistory: (() -> Unit)? = null

    private class RowG(
        val rect: RectF, val title: String, val sub: String,
        val glyph: String, val tint: Int, val url: String
    )

    private val rows = ArrayList<RowG>()
    private val searchRect = RectF()
    private val editRect = RectF()
    private val addRect = RectF()
    private val clearRect = RectF()
    private var bmHeaderBaseline = 0f
    private var histHeaderBaseline = 0f
    private var bmNoteY = 0f
    private var histNoteY = 0f
    private var footerY = 0f
    private var bmEmpty = false
    private var histEmpty = false

    /** Reloads bookmarks and history from storage. Keeps scroll position. */
    fun refresh(resetScroll: Boolean = false) {
        bookmarks = BrowserPrefs.bookmarks(context)
        history = BrowserPrefs.history(context)
        if (resetScroll) resetScroll()
        invalidate()
    }

    override fun layoutContent(width: Int, height: Int) {
        rows.clear()
        val wf = width.toFloat()
        val u = s
        val colW = min(wf, 640f * u)
        val left = (wf - colW) / 2f + 16f * u
        val right = (wf + colW) / 2f - 16f * u

        searchRect.set(left, 94f * u, right, 130f * u)
        hits.add(Hit(RectF(searchRect)) { onSearchTap?.invoke() })

        var y = 152f * u
        bmHeaderBaseline = y + 12f * u
        editRect.set(right - 54f * u, y - 8f * u, right + 8f * u, y + 22f * u)
        hits.add(Hit(RectF(editRect)) { onOpenBookmarks?.invoke() })
        y += 28f * u

        bmEmpty = bookmarks.isEmpty()
        if (bmEmpty) {
            bmNoteY = y + 20f * u
            y += 36f * u
            addRect.set(left + 2f * u, y, left + 150f * u, y + 34f * u)
            hits.add(Hit(RectF(addRect)) { onAddBookmark?.invoke() })
            y += 44f * u
        } else {
            for (b in bookmarks) {
                val r = RectF(left, y, right, y + 52f * u)
                val title = b.title.ifBlank { BrowserPrefs.displayHost(b.url) }
                rows.add(RowG(r, title, BrowserPrefs.displayHost(b.url), "star_fill", 0xFF3F7BD6.toInt(), b.url))
                hits.add(Hit(RectF(r)) { onOpenUrl?.invoke(b.url) })
                y += 52f * u + 8f * u
            }
        }

        y += 10f * u
        histHeaderBaseline = y + 12f * u
        clearRect.set(right - 50f * u, y - 8f * u, right + 8f * u, y + 22f * u)
        histEmpty = history.isEmpty()
        if (!histEmpty) hits.add(Hit(RectF(clearRect)) { onClearHistory?.invoke() })
        y += 28f * u

        if (histEmpty) {
            histNoteY = y + 20f * u
            y += 36f * u
        } else {
            for (h in history.take(20)) {
                val r = RectF(left, y, right, y + 52f * u)
                val title = h.title.ifBlank { BrowserPrefs.displayHost(h.url) }
                rows.add(RowG(r, title, BrowserPrefs.displayHost(h.url), "clock", 0xFF5D6C80.toInt(), h.url))
                hits.add(Hit(RectF(r)) { onOpenUrl?.invoke(h.url) })
                y += 52f * u + 8f * u
            }
        }

        footerY = y + 20f * u
        setContentHeight(footerY + 26f * u)
    }

    override fun onDrawContent(canvas: Canvas) {
        val wf = width.toFloat()
        val u = s
        val top = currentScroll()
        val bottom = top + height
        val fullBottom = max(bottom, top + 10f)

        // Backdrop: deep slate gradient, fine pinstripes and a soft top glow.
        val bg = Paint(Paint.ANTI_ALIAS_FLAG)
        bg.shader = LinearGradient(
            0f, top, 0f, top + height.toFloat(),
            intArrayOf(0xFF24364F.toInt(), 0xFF17263C.toInt(), 0xFF0D1828.toInt(), 0xFF080F1A.toInt()),
            floatArrayOf(0f, .38f, .78f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, top, wf, fullBottom, bg)
        val glow = Paint(Paint.ANTI_ALIAS_FLAG)
        glow.shader = RadialGradient(
            wf / 2f, top + 10f * u, max(wf * 0.85f, 300f * u),
            intArrayOf(0x3D5B93D6, 0x00000000), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, top, wf, top + 260f * u, glow)

        val stripe = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x0AFFFFFF; strokeWidth = 1.2f * u; style = Paint.Style.STROKE
        }
        var x = 11f * u
        while (x < wf) {
            canvas.drawLine(x, top, x, fullBottom, stripe)
            x += 22f * u
        }

        // Masthead (serif, engraved shadow).
        tp.draw(canvas, "Vellum", wf / 2f, 56f * u, 37f * u, 0xFFFFFFFF.toInt(), true, Paint.Align.CENTER, 1.6f * u, 0f, typeface = serif)
        tp.draw(canvas, "WEB BROWSER", wf / 2f, 76f * u, 10f * u, 0xA6FFFFFF.toInt(), true, Paint.Align.CENTER, 2.8f * u)

        // Search pill.
        val rad = searchRect.height() / 2f
        val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55000000 }
        canvas.drawRoundRect(RectF(searchRect.left, searchRect.top + 2f * u, searchRect.right, searchRect.bottom + 2f * u), rad, rad, shade)
        val sf = Paint(Paint.ANTI_ALIAS_FLAG)
        sf.shader = LinearGradient(
            0f, searchRect.top, 0f, searchRect.bottom,
            intArrayOf(0xFFFFFFFF.toInt(), 0xFFE9EEF4.toInt(), 0xFFCFD8E2.toInt()),
            floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(searchRect, rad, rad, sf)
        canvas.drawRoundRect(searchRect, rad, rad, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1.2f * u; color = 0xFF7387A0.toInt()
        })
        val cy = searchRect.centerY()
        Glyphs.draw(canvas, "search", searchRect.left + 19f * u, cy - 0.5f * u, 15f * u, 0xFF56657A.toInt(), 1.9f * u)
        tp.draw(canvas, "Search or enter address", searchRect.left + 38f * u, cy + 5f * u, 15f * u, 0xFF647082.toInt(), false, Paint.Align.LEFT, 0f, searchRect.width() - 52f * u)

        // Section headers.
        tp.draw(canvas, "BOOKMARKS", searchRect.left, bmHeaderBaseline, 11f * u, 0xA6FFFFFF.toInt(), true, Paint.Align.LEFT, 1.7f * u)
        tp.draw(canvas, "Edit", editRect.right - 2f * u, bmHeaderBaseline, 13f * u, 0xFF8FC2FF.toInt(), true, Paint.Align.RIGHT, 0f)
        tp.draw(canvas, "RECENT HISTORY", searchRect.left, histHeaderBaseline, 11f * u, 0xA6FFFFFF.toInt(), true, Paint.Align.LEFT, 1.7f * u)
        if (!histEmpty) {
            tp.draw(canvas, "Clear", clearRect.right - 2f * u, histHeaderBaseline, 13f * u, 0xFF8FC2FF.toInt(), true, Paint.Align.RIGHT, 0f)
        }

        if (bmEmpty) {
            tp.draw(canvas, "No bookmarks yet. Save pages you like and they will wait for you here.", searchRect.left + 2f * u, bmNoteY, 13f * u, 0x99FFFFFF.toInt(), false, Paint.Align.LEFT, 0f, searchRect.width() - 4f * u)
            drawAddButton(canvas)
        }
        if (histEmpty) {
            tp.draw(canvas, "Pages you visit will appear here.", searchRect.left + 2f * u, histNoteY, 13f * u, 0x99FFFFFF.toInt(), false, Paint.Align.LEFT, 0f, searchRect.width() - 4f * u)
        }

        for (row in rows) drawRow(canvas, row)

        // Footer mark.
        tp.draw(canvas, "VELLUM BROWSER", wf / 2f, footerY, 10f * u, 0x59FFFFFF.toInt(), true, Paint.Align.CENTER, 1.8f * u)
    }

    private fun drawAddButton(canvas: Canvas) {
        val u = s
        val r = addRect
        val rad = r.height() / 2f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(
            0f, r.top, 0f, r.bottom,
            intArrayOf(0xFF8AB8F2.toInt(), 0xFF3F7BD6.toInt(), 0xFF2258B4.toInt()),
            floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(r, rad, rad, p)
        canvas.save()
        canvas.clipPath(android.graphics.Path().apply { addRoundRect(r, rad, rad, android.graphics.Path.Direction.CW) })
        val gl = Paint(Paint.ANTI_ALIAS_FLAG)
        gl.shader = LinearGradient(0f, r.top, 0f, r.centerY(), 0x66FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawRect(r.left, r.top, r.right, r.centerY(), gl)
        canvas.restore()
        canvas.drawRoundRect(r, rad, rad, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1f * u; color = 0xFF1C4A9A.toInt()
        })
        Glyphs.draw(canvas, "plus", r.left + 20f * u, r.centerY(), 11f * u, 0xFFFFFFFF.toInt(), 2f * u)
        tp.draw(canvas, "Add Bookmark", r.left + 32f * u, r.centerY() + 4.7f * u, 13.5f * u, 0xFFFFFFFF.toInt(), true, Paint.Align.LEFT, 0.3f * u)
    }

    private fun drawRow(canvas: Canvas, row: RowG) {
        val u = s
        val r = row.rect
        val rad = 10f * u
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        fill.shader = LinearGradient(
            0f, r.top, 0f, r.bottom,
            intArrayOf(0x2EFFFFFF, 0x14FFFFFF, 0x0AFFFFFF),
            floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(r, rad, rad, fill)
        canvas.drawRoundRect(r, rad, rad, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1f * u; color = 0x30FFFFFF
        })

        // Icon tile.
        val tile = RectF(r.left + 10f * u, r.centerY() - 16f * u, r.left + 42f * u, r.centerY() + 16f * u)
        val tilePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        tilePaint.shader = LinearGradient(
            0f, tile.top, 0f, tile.bottom,
            intArrayOf(row.tint.blend(0xFFFFFFFF.toInt(), .38f), row.tint, row.tint.blend(0xFF000000.toInt(), .22f)),
            floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(tile, 8f * u, 8f * u, tilePaint)
        canvas.drawRoundRect(tile, 8f * u, 8f * u, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 0.8f * u; color = 0x55000000
        })
        Glyphs.draw(canvas, row.glyph, tile.centerX(), tile.centerY(), 17f * u, 0xFFFFFFFF.toInt(), 1.8f * u)

        val textX = r.left + 54f * u
        val textMax = r.right - textX - 30f * u
        tp.draw(canvas, row.title, textX, r.centerY() - 3f * u, 15.5f * u, 0xFFFFFFFF.toInt(), true, Paint.Align.LEFT, 0f, textMax)
        tp.draw(canvas, row.sub, textX, r.centerY() + 13.5f * u, 12f * u, 0xB3FFFFFF.toInt(), false, Paint.Align.LEFT, 0f, textMax)
        Glyphs.draw(canvas, "chevron", r.right - 15f * u, r.centerY(), 11f * u, 0x66FFFFFF, 2f * u)
    }
}
