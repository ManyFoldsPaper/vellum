package com.vellum.browser

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import com.vellum.design.Glyphs
import com.vellum.design.TextPainter
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Period-styled failure page shown over the WebView when a main-frame load fails: a pinstriped
 * grey backdrop with a rounded card explaining what went wrong and a glossy "Try Again" button.
 */
class ErrorView(context: Context, scale: Float) : View(context) {
    var scale = scale
        set(v) { field = v; invalidate() }
    private val d get() = resources.displayMetrics.density
    private val s get() = scale * d
    private val tp = TextPainter()
    var onRetry: (() -> Unit)? = null
    private var message = ""
    private var address = ""
    private var retryRect = RectF()
    private var pressed = false
    private var shadowPaint: Paint? = null

    init {
        setWillNotDraw(false)
        isClickable = true
    }

    fun show(address: String, message: String) {
        this.address = address
        this.message = message
        pressed = false
        visibility = VISIBLE
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressed = retryRect.contains(event.x, event.y); invalidate(); return true }
            MotionEvent.ACTION_MOVE -> {
                val p = retryRect.contains(event.x, event.y)
                if (p != pressed) { pressed = p; invalidate() }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val was = pressed
                pressed = false
                invalidate()
                if (was && retryRect.contains(event.x, event.y)) { performClick(); onRetry?.invoke() }
                return true
            }
            MotionEvent.ACTION_CANCEL -> { pressed = false; invalidate(); return true }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val u = s

        // Pinstriped grey backdrop.
        val bg = Paint(Paint.ANTI_ALIAS_FLAG)
        bg.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(0xFFE7EBF0.toInt(), 0xFFD3DAE2.toInt(), 0xFFBEC7D2.toInt()),
            floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, bg)
        val stripe = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x0F000000; strokeWidth = 1.4f * u; style = Paint.Style.STROKE
        }
        var x = 9f * u
        while (x < w) {
            canvas.drawLine(x, 0f, x, h, stripe)
            canvas.drawLine(x + 20f * u, 0f, x + 20f * u, h, Paint(stripe).apply { color = 0x30FFFFFF })
            x += 28f * u
        }
        val topSheen = Paint(Paint.ANTI_ALIAS_FLAG)
        topSheen.shader = LinearGradient(0f, 0f, 0f, h * .35f, 0x66FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h * .35f, topSheen)

        // Card.
        val cardW = min(w - 28f * u, 430f * u)
        val padH = 22f * u
        val textW = cardW - 2f * padH
        val title = "Vellum can't open the page"
        val body = "because $message"
        val bodyLines = tp.wrap(body, 15f * u, textW, false, 6)
        val addressLines = if (address.isBlank()) emptyList() else tp.wrap(address, 12f * u, textW, false, 2)
        val lineH = 21f * u
        val addrH = 16f * u
        val cardH = 24f * u + 52f * u + 14f * u + 24f * u + 8f * u + bodyLines.size * lineH +
            (if (addressLines.isEmpty()) 0f else 10f * u + addressLines.size * addrH) + 20f * u + 38f * u + 22f * u
        val left = (w - cardW) / 2f
        val top = max(14f * u, (h - cardH) / 2f)
        val card = RectF(left, top, left + cardW, top + cardH)
        val rad = 12f * u

        val sh = shadowPaint ?: Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33000000 }.also { shadowPaint = it }
        canvas.drawRoundRect(RectF(card.left, card.top + 3f * u, card.right, card.bottom + 3f * u), rad, rad, sh)
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        cardPaint.shader = LinearGradient(
            0f, card.top, 0f, card.bottom,
            intArrayOf(0xFFFCFDFE.toInt(), 0xFFEEF1F5.toInt(), 0xFFDDE2E9.toInt()),
            floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(card, rad, rad, cardPaint)
        canvas.drawRoundRect(card, rad, rad, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1.2f * u; color = 0xFF7E8B9C.toInt()
        })

        var y = top + 24f * u
        // Warning tile.
        val tile = RectF(card.centerX() - 24f * u, y, card.centerX() + 24f * u, y + 48f * u)
        val tilePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        tilePaint.shader = LinearGradient(
            0f, tile.top, 0f, tile.bottom,
            intArrayOf(0xFF9FB4CF.toInt(), 0xFF5C7699.toInt(), 0xFF3C5476.toInt()),
            floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(tile, 11f * u, 11f * u, tilePaint)
        canvas.drawRoundRect(tile, 11f * u, 11f * u, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1f * u; color = 0xFF2C405C.toInt()
        })
        tp.draw(canvas, "!", tile.centerX(), tile.centerY() + 12.5f * u, 34f * u, 0xFFFFFFFF.toInt(), true, Paint.Align.CENTER, 0.6f * u)
        y += 48f * u + 14f * u

        tp.draw(canvas, title, card.centerX(), y + 17f * u, 18f * u, 0xFF1B2531.toInt(), true, Paint.Align.CENTER, 0f, textW)
        y += 24f * u + 8f * u
        for (line in bodyLines) {
            tp.draw(canvas, line, card.centerX(), y + 14f * u, 15f * u, 0xFF33404E.toInt(), false, Paint.Align.CENTER, 0f)
            y += lineH
        }
        if (addressLines.isNotEmpty()) {
            y += 10f * u
            for (line in addressLines) {
                tp.draw(canvas, line, card.centerX(), y + 11f * u, 12f * u, 0xFF6D7886.toInt(), false, Paint.Align.CENTER, 0f)
                y += addrH
            }
        }
        y += 20f * u

        // Try Again button.
        val bw = 136f * u
        val bh = 38f * u
        retryRect.set(card.centerX() - bw / 2f, y, card.centerX() + bw / 2f, y + bh)
        val brad = 9f * u
        val btn = Paint(Paint.ANTI_ALIAS_FLAG)
        btn.shader = LinearGradient(
            0f, retryRect.top, 0f, retryRect.bottom,
            if (pressed) intArrayOf(0xFF3C6092.toInt(), 0xFF274B7A.toInt())
            else intArrayOf(0xFFA9C8EE.toInt(), 0xFF6996D0.toInt(), 0xFF3B6CAF.toInt()),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(retryRect, brad, brad, btn)
        canvas.save()
        canvas.clipPath(android.graphics.Path().apply { addRoundRect(retryRect, brad, brad, android.graphics.Path.Direction.CW) })
        val gl = Paint(Paint.ANTI_ALIAS_FLAG)
        gl.shader = LinearGradient(0f, retryRect.top, 0f, retryRect.top + bh * .55f, 0x55FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawRect(retryRect.left, retryRect.top, retryRect.right, retryRect.top + bh * .55f, gl)
        canvas.restore()
        canvas.drawRoundRect(retryRect, brad, brad, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1f * u; color = 0xFF27476F.toInt()
        })
        tp.draw(canvas, "Try Again", retryRect.centerX(), retryRect.centerY() + 5.4f * u, 16f * u, 0xFFFFFFFF.toInt(), true, Paint.Align.CENTER, 0.6f * u)
    }
}

/**
 * Full-content overlay listing bookmarks or browsing history. Rows open in the current tab;
 * bookmarks can be deleted or added from here, history can be cleared.
 */
class ListOverlayView(context: Context, scale: Float) : ScrollCanvasView(context) {
    enum class Mode { BOOKMARKS, HISTORY }

    var scale = scale
        set(v) { field = v; invalidate() }
    private val d get() = resources.displayMetrics.density
    private val s get() = scale * d
    private val tp = TextPainter()

    var mode = Mode.BOOKMARKS
        private set
    private var bookmarks: List<Bookmark> = emptyList()
    private var history: List<HistoryEntry> = emptyList()

    var onOpen: ((String) -> Unit)? = null
    var onDeleteBookmark: ((Bookmark) -> Unit)? = null
    var onAddBookmark: (() -> Unit)? = null
    var onClearHistory: (() -> Unit)? = null
    var onClose: (() -> Unit)? = null

    private class RowG(val rect: RectF, val title: String, val sub: String, val glyph: String, val tint: Int, val url: String, val entry: Bookmark?)

    private val rows = ArrayList<RowG>()
    private val doneRect = RectF()
    private val actionRect = RectF()
    private var headerH = 0f
    private var emptyCenterY = 0f
    private var empty = false

    fun show(newMode: Mode, bookmarks: List<Bookmark>, history: List<HistoryEntry>) {
        mode = newMode
        this.bookmarks = bookmarks
        this.history = history
        resetScroll()
        visibility = VISIBLE
        invalidate()
    }

    fun updateData(bookmarks: List<Bookmark>, history: List<HistoryEntry>) {
        this.bookmarks = bookmarks
        this.history = history
        invalidate()
    }

    override fun layoutContent(width: Int, height: Int) {
        rows.clear()
        val u = s
        val wf = width.toFloat()
        headerH = 44f * u
        doneRect.set(8f * u, 7f * u, 8f * u + 60f * u, 7f * u + 30f * u)
        hits.add(Hit(RectF(doneRect)) { onClose?.invoke() })
        actionRect.set(wf - 8f * u - 60f * u, 7f * u, wf - 8f * u, 7f * u + 30f * u)
        if (mode == Mode.BOOKMARKS) {
            hits.add(Hit(RectF(actionRect)) { onAddBookmark?.invoke() })
        } else if (history.isNotEmpty()) {
            hits.add(Hit(RectF(actionRect)) { onClearHistory?.invoke() })
        }

        val isBookmarks = mode == Mode.BOOKMARKS
        empty = if (isBookmarks) bookmarks.isEmpty() else history.isEmpty()
        if (empty) {
            emptyCenterY = (headerH + height) / 2f
            setContentHeight(height.toFloat())
            return
        }

        var y = headerH + 12f * u
        val left = 10f * u
        val right = wf - 10f * u
        if (isBookmarks) {
            for (b in bookmarks) {
                val r = RectF(left, y, right, y + 58f * u)
                val title = b.title.ifBlank { BrowserPrefs.displayHost(b.url) }
                val row = RowG(r, title, BrowserPrefs.displayHost(b.url), "star_fill", 0xFF3F7BD6.toInt(), b.url, b)
                rows.add(row)
                val delCx = r.right - 28f * u
                val delCy = r.centerY()
                val delRect = RectF(delCx - 19f * u, delCy - 19f * u, delCx + 19f * u, delCy + 19f * u)
                hits.add(Hit(delRect) { onDeleteBookmark?.invoke(b) })
                hits.add(Hit(RectF(r.left, r.top, delRect.left - 2f * u, r.bottom)) { onOpen?.invoke(b.url) })
                y += 58f * u + 8f * u
            }
        } else {
            for (h in history) {
                val r = RectF(left, y, right, y + 58f * u)
                val title = h.title.ifBlank { BrowserPrefs.displayHost(h.url) }
                rows.add(RowG(r, title, BrowserPrefs.displayHost(h.url), "clock", 0xFF5D6C80.toInt(), h.url, null))
                hits.add(Hit(RectF(r)) { onOpen?.invoke(h.url) })
                y += 58f * u + 8f * u
            }
        }
        setContentHeight(y + 18f * u)
    }

    override fun onDrawContent(canvas: Canvas) {
        val wf = width.toFloat()
        val u = s
        val top = currentScroll()
        val bottom = top + height
        val isBookmarks = mode == Mode.BOOKMARKS

        // Opaque dark slate backdrop.
        val bg = Paint(Paint.ANTI_ALIAS_FLAG)
        bg.shader = LinearGradient(
            0f, top, 0f, top + height.toFloat(),
            intArrayOf(0xFF283442.toInt(), 0xFF19222E.toInt(), 0xFF0C121A.toInt()),
            floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, top, wf, max(bottom, top + 1f), bg)
        val stripe = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x08FFFFFF; strokeWidth = 1.2f * u; style = Paint.Style.STROKE
        }
        var x = 11f * u
        while (x < wf) {
            canvas.drawLine(x, top, x, bottom, stripe)
            x += 22f * u
        }

        // Glossy blue header.
        val hg = Paint(Paint.ANTI_ALIAS_FLAG)
        hg.shader = LinearGradient(
            0f, 0f, 0f, headerH,
            intArrayOf(0xFFBCCBE0.toInt(), 0xFF8FA7C6.toInt(), 0xFF5E7FAB.toInt(), 0xFF476A96.toInt(), 0xFF385A84.toInt()),
            floatArrayOf(0f, .45f, .51f, .82f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, wf, headerH, hg)
        canvas.save()
        canvas.clipRect(0f, 0f, wf, headerH)
        val gl = Paint(Paint.ANTI_ALIAS_FLAG)
        gl.shader = LinearGradient(0f, 0f, 0f, headerH * .5f, 0x55FFFFFF, 0x10FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, wf, headerH * .5f, gl)
        canvas.restore()
        canvas.drawRect(0f, 0f, wf, 1f * u, Paint().apply { color = 0x33FFFFFF })
        canvas.drawRect(0f, headerH - 1.2f * u, wf, headerH, Paint().apply { color = 0xCC000000.toInt() })
        tp.draw(canvas, if (isBookmarks) "Bookmarks" else "History", wf / 2f, headerH / 2f + 6.4f * u, 18.5f * u, 0xFFFFFFFF.toInt(), true, Paint.Align.CENTER, 1f * u, wf - 168f * u)

        drawPill(canvas, doneRect, "Done", blue = false)
        if (isBookmarks) drawPill(canvas, actionRect, "Add", blue = true)
        else if (history.isNotEmpty()) drawPill(canvas, actionRect, "Clear", blue = true)

        if (empty) {
            drawEmpty(canvas, wf, isBookmarks)
            return
        }
        for (row in rows) drawRow(canvas, row, isBookmarks)
    }

    private fun drawPill(canvas: Canvas, r: RectF, label: String, blue: Boolean) {
        val u = s
        val rad = 8f * u
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = if (blue) LinearGradient(
            0f, r.top, 0f, r.bottom,
            intArrayOf(0xFFB9D5F7.toInt(), 0xFF6E9BD6.toInt(), 0xFF3B6DB1.toInt()),
            floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP
        ) else LinearGradient(
            0f, r.top, 0f, r.bottom,
            intArrayOf(0xE63E4C5E.toInt(), 0xE6242E3C.toInt()),
            floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(r, rad, rad, p)
        canvas.drawRoundRect(r, rad, rad, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1f * u; color = if (blue) 0xFF27476F.toInt() else 0x66000000
        })
        tp.draw(canvas, label, r.centerX(), r.centerY() + 4.8f * u, 13.5f * u, 0xFFFFFFFF.toInt(), true, Paint.Align.CENTER, 0.5f * u)
    }

    private fun drawEmpty(canvas: Canvas, wf: Float, isBookmarks: Boolean) {
        val u = s
        val cy = emptyCenterY
        Glyphs.draw(canvas, if (isBookmarks) "star" else "clock", wf / 2f, cy - 46f * u, 46f * u, 0x55FFFFFF, 3.6f * u)
        tp.draw(canvas, if (isBookmarks) "No Bookmarks Yet" else "No History Yet", wf / 2f, cy + 12f * u, 19f * u, 0xFFFFFFFF.toInt(), true, Paint.Align.CENTER, 0.8f * u)
        val sub = if (isBookmarks) "Open a page and tap Add to keep it here."
        else "Pages you visit will appear here."
        tp.draw(canvas, sub, wf / 2f, cy + 36f * u, 13.5f * u, 0x99FFFFFF.toInt(), false, Paint.Align.CENTER, 0f, min(wf - 48f * u, 320f * u))
    }

    private fun drawRow(canvas: Canvas, row: RowG, isBookmarks: Boolean) {
        val u = s
        val r = row.rect
        val rad = 10f * u
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        fill.shader = LinearGradient(
            0f, r.top, 0f, r.bottom,
            intArrayOf(0x30FFFFFF, 0x16FFFFFF, 0x0CFFFFFF),
            floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(r, rad, rad, fill)
        canvas.drawRoundRect(r, rad, rad, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1f * u; color = 0x30FFFFFF
        })

        val tile = RectF(r.left + 12f * u, r.centerY() - 16f * u, r.left + 44f * u, r.centerY() + 16f * u)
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

        val textX = r.left + 56f * u
        val textMax = r.right - textX - (if (isBookmarks) 62f * u else 14f * u)
        tp.draw(canvas, row.title, textX, r.centerY() - 3f * u, 15.5f * u, 0xFFFFFFFF.toInt(), true, Paint.Align.LEFT, 0f, textMax)
        tp.draw(canvas, row.sub, textX, r.centerY() + 13.5f * u, 12f * u, 0xB3FFFFFF.toInt(), false, Paint.Align.LEFT, 0f, textMax)

        if (isBookmarks) {
            val cx = r.right - 28f * u
            val cy = r.centerY()
            canvas.drawCircle(cx, cy, 13f * u, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x30FFFFFF })
            canvas.drawCircle(cx, cy, 13f * u, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = 1f * u; color = 0x44FFFFFF
            })
            Glyphs.draw(canvas, "x", cx, cy, 9f * u, 0xE6FFFFFF.toInt(), 1.8f * u)
        }
    }
}

/** Card shown in the tab switcher: title, URL and whether it is the active tab. */
data class TabCard(val title: String, val url: String)

/**
 * iOS 4 style tab switcher overlay: a scrollable grid (up to two columns) of page cards with a
 * close button each, plus a "New Tab" card. The active tab gets a bright blue outline.
 */
class TabsOverlayView(context: Context, scale: Float) : ScrollCanvasView(context) {
    companion object { const val MAX_TABS = 8 }

    var scale = scale
        set(v) { field = v; invalidate() }
    private val d get() = resources.displayMetrics.density
    private val s get() = scale * d
    private val tp = TextPainter()

    private var cards: List<TabCard> = emptyList()
    private var current = 0

    var onSelect: ((Int) -> Unit)? = null
    var onClose: ((Int) -> Unit)? = null
    var onNewTab: (() -> Unit)? = null
    var onDone: (() -> Unit)? = null

    private val doneRect = RectF()
    private val cardRects = ArrayList<RectF>()
    private val closeRects = ArrayList<RectF>()
    private val plusRect = RectF()
    private var headerH = 0f

    fun show(cards: List<TabCard>, currentIndex: Int) {
        update(cards, currentIndex)
        resetScroll()
        visibility = VISIBLE
        invalidate()
    }

    fun update(cards: List<TabCard>, currentIndex: Int) {
        this.cards = cards
        this.current = currentIndex
        invalidate()
    }

    override fun layoutContent(width: Int, height: Int) {
        cardRects.clear()
        closeRects.clear()
        val u = s
        val wf = width.toFloat()
        headerH = 52f * u
        doneRect.set(wf - 8f * u - 64f * u, 10f * u, wf - 8f * u, 10f * u + 31f * u)
        hits.add(Hit(RectF(doneRect)) { onDone?.invoke() })

        val pad = 12f * u
        val gap = 10f * u
        val cols = if (wf >= 300f * u) 2 else 1
        val cardW = (wf - 2f * pad - (cols - 1) * gap) / cols
        val cardH = min(128f * u, max(104f * u, cardW * 0.72f))
        val top = headerH + 8f * u

        for (i in cards.indices) {
            val r = i / cols
            val c = i % cols
            val x = pad + c * (cardW + gap)
            val y = top + r * (cardH + gap)
            val rect = RectF(x, y, x + cardW, y + cardH)
            val close = RectF(x + cardW - 28f * u, y, x + cardW, y + 28f * u)
            cardRects.add(rect)
            closeRects.add(close)
            val idx = i
            hits.add(Hit(RectF(close)) { onClose?.invoke(idx) })
            hits.add(Hit(RectF(rect)) { onSelect?.invoke(idx) })
        }

        val i = cards.size
        val r = i / cols
        val c = i % cols
        val px = pad + c * (cardW + gap)
        val py = top + r * (cardH + gap)
        plusRect.set(px, py, px + cardW, py + cardH)
        hits.add(Hit(RectF(plusRect)) { onNewTab?.invoke() })

        val totalRows = ceil((cards.size + 1).toFloat() / cols).toInt()
        setContentHeight(top + totalRows * (cardH + gap) - gap + 26f * u)
    }

    override fun onDrawContent(canvas: Canvas) {
        val wf = width.toFloat()
        val u = s
        val top = currentScroll()
        val bottom = top + height

        // Opaque near-black backdrop with faint stripes.
        val bg = Paint(Paint.ANTI_ALIAS_FLAG)
        bg.shader = LinearGradient(
            0f, top, 0f, top + height.toFloat(),
            intArrayOf(0xFF222C38.toInt(), 0xFF131A23.toInt(), 0xFF090D13.toInt()),
            floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, top, wf, max(bottom, top + 1f), bg)
        val stripe = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x08FFFFFF; strokeWidth = 1.2f * u; style = Paint.Style.STROKE
        }
        var sx = 11f * u
        while (sx < wf) {
            canvas.drawLine(sx, top, sx, bottom, stripe)
            sx += 22f * u
        }

        // Header: title + Done pill.
        tp.draw(canvas, "Tabs", 16f * u, 35f * u, 22f * u, 0xFFFFFFFF.toInt(), true, Paint.Align.LEFT, 1f * u)
        tp.draw(canvas, if (cards.size == 1) "1 open tab" else "${cards.size} open tabs", 16f * u + tp.measure("Tabs", 22f * u, true) + 34f * u, 34f * u, 12f * u, 0x99FFFFFF.toInt(), false, Paint.Align.LEFT, 0f)
        drawDone(canvas)

        for (i in cards.indices) {
            if (i >= cardRects.size) break
            drawCard(canvas, cardRects[i], closeRects[i], cards[i], i == current)
        }
        val atLimit = cards.size >= MAX_TABS
        drawPlusCard(canvas, plusRect, atLimit)
    }

    private fun drawDone(canvas: Canvas) {
        val u = s
        val r = doneRect
        val rad = 9f * u
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(
            0f, r.top, 0f, r.bottom,
            intArrayOf(0xFFB9D5F7.toInt(), 0xFF6E9BD6.toInt(), 0xFF3B6DB1.toInt()),
            floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(r, rad, rad, p)
        canvas.drawRoundRect(r, rad, rad, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1f * u; color = 0xFF27476F.toInt()
        })
        tp.draw(canvas, "Done", r.centerX(), r.centerY() + 4.8f * u, 14f * u, 0xFFFFFFFF.toInt(), true, Paint.Align.CENTER, 0.5f * u)
    }

    private fun drawCard(canvas: Canvas, r: RectF, close: RectF, card: TabCard, selected: Boolean) {
        val u = s
        val rad = 10f * u
        val bandH = 34f * u

        // Drop shadow shell.
        canvas.drawRoundRect(RectF(r.left, r.top + 2.5f * u, r.right, r.bottom + 2.5f * u), rad, rad,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000 })

        val body = Paint(Paint.ANTI_ALIAS_FLAG)
        body.shader = LinearGradient(
            0f, r.top, 0f, r.bottom,
            intArrayOf(0xFFF8FAFC.toInt(), 0xFFE2E8EF.toInt(), 0xFFCCD5E0.toInt()),
            floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(r, rad, rad, body)

        // Title band, clipped to the card's rounded outline.
        val clip = android.graphics.Path().apply { addRoundRect(r, rad, rad, android.graphics.Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(clip)
        val band = Paint(Paint.ANTI_ALIAS_FLAG)
        band.shader = if (selected) LinearGradient(
            0f, r.top, 0f, r.top + bandH,
            intArrayOf(0xFF9CC6F7.toInt(), 0xFF4A86DD.toInt(), 0xFF2A5DB5.toInt()),
            floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP
        ) else LinearGradient(
            0f, r.top, 0f, r.top + bandH,
            intArrayOf(0xFFB4C1D2.toInt(), 0xFF8799B2.toInt(), 0xFF667C9A.toInt()),
            floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRect(r.left, r.top, r.right, r.top + bandH, band)
        val gl = Paint(Paint.ANTI_ALIAS_FLAG)
        gl.shader = LinearGradient(0f, r.top, 0f, r.top + bandH * .55f, 0x55FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawRect(r.left, r.top, r.right, r.top + bandH * .55f, gl)
        canvas.drawRect(r.left, r.top + bandH, r.right, r.top + bandH + 1f * u, Paint().apply { color = 0x33000000 })

        // Miniature page preview: a few skeleton lines.
        val lineX = r.left + 12f * u
        val lineW = (r.width() - 24f * u)
        var ly = r.top + bandH + 14f * u
        val widths = floatArrayOf(0.86f, 0.62f, 0.74f)
        for (k in widths.indices) {
            val rr = RectF(lineX, ly, lineX + lineW * widths[k], ly + 5f * u)
            canvas.drawRoundRect(rr, 2.5f * u, 2.5f * u, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (k == 0) 0xFFAAB7C6.toInt() else 0xFFC3CDD9.toInt()
            })
            ly += 11.5f * u
        }
        canvas.restore()

        val title = card.title.trim().ifEmpty { if (card.url.isEmpty()) "Start Page" else BrowserPrefs.displayHost(card.url) }
        tp.draw(canvas, title, r.left + 10f * u, r.top + 22f * u, 13.5f * u, 0xFFFFFFFF.toInt(), true, Paint.Align.LEFT, 0f, r.width() - 48f * u)

        val sub = if (card.url.isEmpty()) "Start Page" else BrowserPrefs.displayHost(card.url)
        tp.draw(canvas, sub, r.left + 12f * u, r.bottom - 12f * u, 11.5f * u, 0xFF34445A.toInt(), true, Paint.Align.LEFT, 0f, r.width() - 24f * u)

        // Border (bright blue for the active tab).
        canvas.drawRoundRect(r, rad, rad, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = if (selected) 2.6f * u else 1f * u
            color = if (selected) 0xFF54A6FF.toInt() else 0xAA4A5A6E.toInt()
        })

        // Close button.
        val cx = close.centerX() - 3f * u
        val cy = close.centerY() + 3f * u
        val cr = 10.5f * u
        canvas.drawCircle(cx, cy + 0.8f * u, cr, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55000000 })
        val cp = Paint(Paint.ANTI_ALIAS_FLAG)
        cp.shader = LinearGradient(
            0f, cy - cr, 0f, cy + cr,
            intArrayOf(0xFFF29B92.toInt(), 0xFFD8453A.toInt(), 0xFFAE2A21.toInt()),
            floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, cr, cp)
        canvas.drawCircle(cx, cy, cr, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1f * u; color = 0x99000000.toInt()
        })
        Glyphs.draw(canvas, "x", cx, cy, 9f * u, 0xFFFFFFFF.toInt(), 1.9f * u)
    }

    private fun drawPlusCard(canvas: Canvas, r: RectF, atLimit: Boolean) {
        val u = s
        val rad = 10f * u
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        fill.shader = LinearGradient(
            0f, r.top, 0f, r.bottom,
            intArrayOf(0xFF2C3B4E.toInt(), 0xFF1B2634.toInt(), 0xFF121A24.toInt()),
            floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(r, rad, rad, fill)
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1.3f * u
            color = if (atLimit) 0x44FFFFFF else 0x80FFFFFF.toInt()
            pathEffect = DashPathEffect(floatArrayOf(6f * u, 4f * u), 0f)
        }
        canvas.drawRoundRect(r, rad, rad, stroke)

        if (atLimit) {
            tp.draw(canvas, "Tab limit reached", r.centerX(), r.centerY() - 2f * u, 13.5f * u, 0xCCFFFFFF.toInt(), true, Paint.Align.CENTER, 0.3f * u, r.width() - 16f * u)
            tp.draw(canvas, "Close one to open another", r.centerX(), r.centerY() + 16f * u, 11.5f * u, 0x99FFFFFF.toInt(), false, Paint.Align.CENTER, 0f, r.width() - 16f * u)
        } else {
            Glyphs.draw(canvas, "plus", r.centerX(), r.centerY() - 12f * u, 26f * u, 0xFFE6EEF8.toInt(), 4f * u)
            tp.draw(canvas, "New Tab", r.centerX(), r.centerY() + 24f * u, 13.5f * u, 0xE6FFFFFF.toInt(), true, Paint.Align.CENTER, 0.4f * u)
        }
    }
}
