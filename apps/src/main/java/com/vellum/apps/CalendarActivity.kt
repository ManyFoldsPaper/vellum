package com.vellum.apps

import android.app.Activity
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Bundle
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import com.vellum.design.IosDialogs
import com.vellum.design.IosScaffold
import com.vellum.design.TextPainter
import com.vellum.design.Ui
import com.vellum.design.VTheme
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Vellum Calendar — month grid with local events. Events are stored on-device in
 * SharedPreferences ("calendar", key "events_json") as date -> [{title, time}].
 */
class CalendarActivity : Activity() {
    private lateinit var scaffold: IosScaffold
    private var view: CalendarView? = null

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
        setContentView(scaffold)
        val cv = CalendarView(this, scale)
        cv.onMonthChanged = { scaffold.navBar.title = cv.monthTitle() }
        scaffold.navBar.setBack("\u2039") { cv.moveMonth(-1) }
        scaffold.navBar.setRight("\u203A") { cv.moveMonth(1) }
        scaffold.navBar.title = cv.monthTitle()
        view = cv
        scaffold.setContent(cv)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }
}

class CalendarView(context: android.content.Context, scale: Float) : View(context) {
    private val d = resources.displayMetrics.density
    private val s = scale * d
    private val tp = TextPainter()
    private val prefs = context.getSharedPreferences("calendar", android.content.Context.MODE_PRIVATE)

    private var shown = Calendar.getInstance().apply {
        set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    private var selected = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    var onMonthChanged: ((Calendar) -> Unit)? = null
    private val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val events = HashMap<String, MutableList<Pair<String, String>>>() // date -> (time, title)
    private var pressedDay: String? = null
    private var downX = 0f; private var downY = 0f; private var dragging = false; private var dragDx = 0f
    private var hitAdd = RectF(); private var hitRows = ArrayList<Pair<RectF, Pair<String, String>>>()
    private var cellRects = HashMap<String, RectF>()

    init {
        setWillNotDraw(false)
        isClickable = true
        load()
    }

    fun monthTitle(): String {
        val now = Calendar.getInstance()
        return if (shown.get(Calendar.YEAR) == now.get(Calendar.YEAR)) SimpleDateFormat("MMMM", Locale.US).format(shown.time)
        else SimpleDateFormat("MMM yyyy", Locale.US).format(shown.time)
    }

    private fun load() {
        events.clear()
        val raw = prefs.getString("events_json", null) ?: return
        try {
            val root = JSONObject(raw)
            val keys = root.keys()
            while (keys.hasNext()) {
                val date = keys.next()
                val arr = root.optJSONArray(date) ?: continue
                val list = ArrayList<Pair<String, String>>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    list.add((o.optString("time", "09:00")) to o.optString("title", ""))
                }
                list.sortBy { it.first }
                events[date] = list
            }
        } catch (_: Throwable) { }
    }

    private fun save() {
        val root = JSONObject()
        for ((date, list) in events) {
            val arr = JSONArray()
            for ((time, title) in list) arr.put(JSONObject().apply { put("time", time); put("title", title) })
            root.put(date, arr)
        }
        prefs.edit().putString("events_json", root.toString()).apply()
    }

    fun moveMonth(delta: Int) {
        shown.add(Calendar.MONTH, delta)
        onMonthChanged?.invoke(shown)
        invalidate()
    }

    private fun dayKey(c: Calendar): String = dayFmt.format(c.time)

    private fun selectionLabel(): String = SimpleDateFormat("EEEE, MMMM d", Locale.US).format(selected.time)

    // Geometry ------------------------------------------------------------------------------------

    private val pad get() = 5f * s
    private val weekdayH get() = 21f * s

    private fun gridTop(): Float = weekdayH + 2f * s
    private fun gridHeight(): Float = height * 0.55f
    private fun cellW(): Float = (width - pad * 2) / 7f
    private fun cellH(): Float = (gridHeight() - weekdayH) / 6f

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        canvas.drawColor(0xFFF2F2F4.toInt())
        canvas.drawRect(0f, 0f, w, h, Paint().apply { color = 0xFFE9EAEE.toInt() })

        // Weekday header: red gradient strip in the style of iOS 4 Calendar.
        val wh = weekdayH
        val hdr = Paint(Paint.ANTI_ALIAS_FLAG)
        hdr.shader = LinearGradient(0f, 0f, 0f, wh, 0xFFD5554B.toInt(), 0xFFB7332B.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, wh, hdr)
        canvas.drawRect(0f, wh - 1f * d, w, wh, Paint().apply { color = 0xFF8B211B.toInt() })
        val cw = cellW()
        val labels = arrayOf("S", "M", "T", "W", "T", "F", "S")
        for (i in 0 until 7) {
            tp.draw(canvas, labels[i], pad + cw * (i + 0.5f), wh * 0.70f, 11f * s, 0xFFFFFFFF.toInt(), true, Paint.Align.CENTER, 0.8f * d)
        }

        val gTop = gridTop()
        val ch = cellH()
        // White paper grid area.
        canvas.drawRect(pad, gTop, w - pad, gTop + ch * 6, Paint().apply { color = 0xFFFCFCFD.toInt() })
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFC9CCD2.toInt(); strokeWidth = max(1f, 0.8f * d) }
        for (r in 0..6) canvas.drawLine(pad, gTop + r * ch, w - pad, gTop + r * ch, line)
        for (c in 0..7) canvas.drawLine(pad + c * cw, gTop, pad + c * cw, gTop + ch * 6, line)

        // Compute the first shown day (Sunday on/before the 1st of the month).
        val first = shown.clone() as Calendar
        val offset = first.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY
        first.add(Calendar.DAY_OF_MONTH, -offset)
        val today = dayKey(Calendar.getInstance())
        val selKey = dayKey(selected)
        val month = shown.get(Calendar.MONTH)
        cellRects.clear()
        hitRows.clear()
        for (i in 0 until 42) {
            val r = i / 7; val c = i % 7
            val left = pad + c * cw; val top = gTop + r * ch
            val rect = RectF(left, top, left + cw, top + ch)
            val key = dayKey(first)
            cellRects[key] = rect
            val inMonth = first.get(Calendar.MONTH) == month
            val isToday = key == today
            val isSel = key == selKey
            if (isSel && !isToday) {
                canvas.drawRoundRect(RectF(left + 2f * s, top + 2f * s, left + cw - 2f * s, top + ch - 2f * s), 6f * s, 6f * s, Paint().apply { color = 0xFFDCE6F5.toInt() })
            }
            if (isToday) {
                val rr = min(cw, ch) * 0.40f
                canvas.drawCircle(left + cw / 2f, top + ch * 0.44f, rr, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2F6FD8.toInt() })
            }
            val day = first.get(Calendar.DAY_OF_MONTH).toString()
            val numCol = when {
                isToday -> 0xFFFFFFFF.toInt()
                !inMonth -> 0xFFAEB3BB.toInt()
                else -> 0xFF2A2E35.toInt()
            }
            tp.draw(canvas, day, left + cw / 2f, top + ch * 0.44f + 6.2f * s, 17f * s, numCol, isToday || isSel, Paint.Align.CENTER)
            // Event dot(s).
            val evs = events[key]
            if (!evs.isNullOrEmpty() && !isToday) {
                canvas.drawCircle(left + cw / 2f, top + ch * 0.78f, 2.4f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD5554B.toInt() })
            } else if (!evs.isNullOrEmpty() && isToday) {
                canvas.drawCircle(left + cw / 2f, top + ch * 0.92f, 2.2f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD5554B.toInt() })
            }
            first.add(Calendar.DAY_OF_MONTH, 1)
        }
        canvas.drawRect(pad, gTop, w - pad, gTop + ch * 6, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = max(1f, d); color = 0xFF8F949D.toInt()
        })

        // Selected day panel.
        val panelTop = gTop + ch * 6 + 8f * s
        val panelBottom = h - 6f * s
        val panel = RectF(pad, panelTop, w - pad, panelBottom)
        canvas.drawRoundRect(panel, 8f * s, 8f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF9F9FB.toInt() })
        canvas.drawRoundRect(panel, 8f * s, 8f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = max(1f, d); color = 0xFFB9BEC7.toInt()
        })
        // Panel header strip.
        canvas.save(); canvas.clipPath(Ui.roundedPath(panel.left, panel.top, panel.right, panel.bottom, 8f * s))
        canvas.drawRect(panel.left, panel.top, panel.right, panel.top + 25f * s, Paint().apply { color = 0xFFE4E7EC.toInt() })
        canvas.drawRect(panel.left, panel.top + 25f * s - 1f * s, panel.right, panel.top + 25f * s, Paint().apply { color = 0xFFB9BEC7.toInt() })
        canvas.restore()
        tp.draw(canvas, selectionLabel(), panel.left + 9f * s, panel.top + 17f * s, 13.5f * s, 0xFF333A44.toInt(), true, Paint.Align.LEFT)
        // "+ Add" pill on the right of the panel header.
        val addRect = RectF(panel.right - 66f * s, panel.top + 3f * s, panel.right - 6f * s, panel.top + 22f * s)
        hitAdd = addRect
        val ap = Paint(Paint.ANTI_ALIAS_FLAG)
        ap.shader = LinearGradient(0f, addRect.top, 0f, addRect.bottom, 0xFF5D96E8.toInt(), 0xFF2B66C4.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(addRect, 5f * s, 5f * s, ap)
        tp.draw(canvas, "+ Add", addRect.centerX(), addRect.centerY() + 4.3f * s, 11.5f * s, 0xFFFFFFFF.toInt(), true, Paint.Align.CENTER, 0.7f * s)

        val list = events[selKey].orEmpty()
        val listTop = panel.top + 29f * s
        if (list.isEmpty()) {
            tp.draw(canvas, "No Events", panel.centerX(), listTop + 30f * s, 14f * s, 0xFF9AA1AC.toInt(), false, Paint.Align.CENTER)
        } else {
            var y = listTop + 2f * s
            val rowH = 27f * s
            for ((time, title) in list) {
                if (y + rowH > panel.bottom - 2f * s) break
                val rr = RectF(panel.left + 1f, y, panel.right - 1f, y + rowH)
                hitRows.add(rr to (time to title))
                canvas.drawLine(panel.left + 8f * s, y + rowH, panel.right - 8f * s, y + rowH, Paint().apply { color = 0xFFDADDE3.toInt(); strokeWidth = max(1f, 0.7f * d) })
                tp.draw(canvas, time, panel.left + 9f * s, y + 18f * s, 12.5f * s, 0xFF2F6FD8.toInt(), true, Paint.Align.LEFT)
                tp.draw(canvas, title, panel.left + 56f * s, y + 18f * s, 14f * s, 0xFF24282E.toInt(), false, Paint.Align.LEFT, 0f, panel.right - panel.left - 64f * s)
                y += rowH
            }
        }
        // Swipe hint / month navigation hint at the bottom.
        if (dragging) {
            // Slight rubber-band hint while swiping horizontally.
            canvas.drawRect(0f, 0f, w, h, Paint().apply { color = (min(0.12f, abs(dragDx) / w * 0.3f) * 255).toInt() shl 24 })
        }
    }

    // Touch ---------------------------------------------------------------------------------------

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x; downY = event.y; dragging = false; dragDx = 0f
                pressedDay = null
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - downX
                if (!dragging && abs(dx) > 14f * d && abs(dx) > abs(event.y - downY) * 1.4f) dragging = true
                if (dragging) { dragDx = dx; invalidate() }
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) {
                    val dx = event.x - downX
                    val vh = 60f * d
                    if (dx < -vh) moveMonth(1) else if (dx > vh) moveMonth(-1)
                    dragging = false; dragDx = 0f
                    invalidate()
                    return true
                }
                val x = event.x; val y = event.y
                // Add-event pill.
                if (hitAdd.contains(x, y)) { addEventFlow(); return true }
                // Event rows -> delete confirmation.
                for ((rect, ev) in hitRows) {
                    if (rect.contains(x, y)) {
                        IosDialogs.actionSheet(context, ev.second + " at " + ev.first,
                            listOf("Delete Event" to { deleteEvent(ev.first, ev.second) }))
                        return true
                    }
                }
                // Day cells.
                for ((key, rect) in cellRects) {
                    if (rect.contains(x, y)) {
                        selectDay(key)
                        return true
                    }
                }
            }
        }
        return super.onTouchEvent(event)
    }

    private fun selectDay(key: String) {
        try {
            val cal = Calendar.getInstance()
            cal.time = dayFmt.parse(key) ?: return
            selected = cal
            if (cal.get(Calendar.MONTH) != shown.get(Calendar.MONTH) || cal.get(Calendar.YEAR) != shown.get(Calendar.YEAR)) {
                shown.set(Calendar.YEAR, cal.get(Calendar.YEAR))
                shown.set(Calendar.MONTH, cal.get(Calendar.MONTH))
                shown.set(Calendar.DAY_OF_MONTH, 1)
                onMonthChanged?.invoke(shown)
            }
            invalidate()
        } catch (_: Throwable) { }
    }

    private fun addEventFlow() {
        IosDialogs.prompt(context, "New Event", "", "Event title", "Next") { title ->
            val t = title.trim()
            if (t.isEmpty()) return@prompt
            IosDialogs.prompt(context, "Event Time", "09:00", "24-hour time, e.g. 14:30", "Add") { timeRaw ->
                val time = normalizeTime(timeRaw)
                val key = dayKey(selected)
                events.getOrPut(key) { ArrayList() }.add(time to t)
                events[key]?.sortBy { it.first }
                save()
                invalidate()
            }
        }
    }

    private fun normalizeTime(raw: String): String {
        val m = Regex("(\\d{1,2})[:.hH ]?(\\d{0,2})").find(raw.trim()) ?: return "09:00"
        var h = m.groupValues[1].toIntOrNull() ?: 9
        var min = m.groupValues[2].toIntOrNull() ?: 0
        if (h > 23) h = h.coerceIn(0, 23)
        if (min > 59) min = 59
        return String.format(Locale.US, "%02d:%02d", h, min)
    }

    private fun deleteEvent(time: String, title: String) {
        val key = dayKey(selected)
        val list = events[key] ?: return
        list.removeAll { it.first == time && it.second == title }
        if (list.isEmpty()) events.remove(key)
        save()
        invalidate()
    }
}
