package com.vellum.apps

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.text.InputType
import android.text.TextWatcher
import android.text.Editable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ScrollView
import com.vellum.design.IosScaffold
import com.vellum.design.IosDialogs
import com.vellum.design.TextPainter
import com.vellum.design.Ui
import com.vellum.design.VTheme
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Vellum Notes — the classic yellow legal-pad notes app. Notes are stored locally as JSON in
 * SharedPreferences ("notes", key "notes_json"); nothing leaves the device.
 */
class NotesActivity : Activity() {

    private lateinit var scaffold: IosScaffold
    private var scale = 1f
    private var density = 1f

    private data class Note(val id: Long, var text: String, var updated: Long)

    private val notes = ArrayList<Note>()
    private var editing: Note? = null
    private var editorView: View? = null
    private var listView: NotesListView? = null
    private val casual: Typeface = Typeface.create("casual", Typeface.NORMAL)
    private val dateFmt = SimpleDateFormat("M/d/yy h:mm a", Locale.US)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.edgeToEdge(this)
        density = resources.displayMetrics.density
        val dm = resources.displayMetrics
        val wDp = dm.widthPixels / density
        val hDp = dm.heightPixels / density
        val tablet = VTheme.isTablet(this, wDp, hDp)
        scale = VTheme.pageScale(wDp, hDp, tablet).coerceIn(0.85f, 1.4f)

        scaffold = IosScaffold(this)
        scaffold.applyScale(scale)
        scaffold.content.setBackgroundColor(0xFF8A7350.toInt())
        setContentView(scaffold)

        loadNotes()
        showList()
    }

    override fun onPause() {
        super.onPause()
        saveCurrentEditor()
        saveNotes()
    }

    private fun loadNotes() {
        notes.clear()
        val raw = getSharedPreferences("notes", MODE_PRIVATE).getString("notes_json", null) ?: return
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                notes.add(Note(o.optLong("id", System.currentTimeMillis()), o.optString("text", ""), o.optLong("updated", System.currentTimeMillis())))
            }
        } catch (_: Throwable) { }
        sortNotes()
    }

    private fun sortNotes() {
        notes.sortByDescending { it.updated }
    }

    private fun saveNotes() {
        val arr = JSONArray()
        for (n in notes) {
            arr.put(JSONObject().apply {
                put("id", n.id); put("text", n.text); put("updated", n.updated)
            })
        }
        getSharedPreferences("notes", MODE_PRIVATE).edit().putString("notes_json", arr.toString()).apply()
    }

    // ---------------------------------------------------------------------------------------------
    // List screen
    // ---------------------------------------------------------------------------------------------

    private fun showList() {
        saveCurrentEditor()
        editing = null
        editorView = null
        scaffold.navBar.title = "Notes"
        scaffold.navBar.setBack("", visible = false, action = null)
        scaffold.navBar.setRight("+") { newNote() }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        val lv = NotesListView()
        lv.onOpen = { n -> openEditor(n) }
        scroll.addView(lv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        listView = lv
        scaffold.setContent(scroll)
        lv.refresh()
    }

    private fun newNote() {
        val n = Note(System.currentTimeMillis(), "", System.currentTimeMillis())
        notes.add(0, n)
        openEditor(n)
    }

    private fun openEditor(n: Note) {
        saveCurrentEditor()
        editing = n
        scaffold.navBar.title = "Note"
        scaffold.navBar.setBack("Notes") {
            saveCurrentEditor()
            saveNotes()
            showList()
        }
        scaffold.navBar.setRight("Done") {
            saveCurrentEditor()
            saveNotes()
            showList()
        }

        val paper = FrameLayout(this)
        val root = object : FrameLayout(this) {
            override fun onDraw(canvas: Canvas) {
                super.onDraw(canvas)
                // Warm yellow legal-pad paper with horizontal rules and a red margin.
                val w = width.toFloat(); val h = height.toFloat()
                val bg = Paint(Paint.ANTI_ALIAS_FLAG)
                bg.shader = LinearGradient(0f, 0f, 0f, h, 0xFFFFFCEB.toInt(), 0xFFF7EDC4.toInt(), Shader.TileMode.CLAMP)
                canvas.drawRect(0f, 0f, w, h, bg)
                val u = scale * density
                val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFCFC08E.toInt(); strokeWidth = max(1f, 0.8f * density) }
                var y = 10f * u
                while (y < h) { canvas.drawLine(0f, y, w, y, line); y += 22f * u }
                canvas.drawLine(30f * scale * density, 0f, 30f * scale * density, h, Paint().apply { color = 0x66D4736A; strokeWidth = max(1f, density) })
            }
        }
        root.setWillNotDraw(false)
        val edit = EditText(this).apply {
            background = null
            typeface = casual
            setTextColor(0xFF2B2415.toInt())
            setHintTextColor(0xFF9A8C68.toInt())
            hint = "Tap to write a note…"
            textSize = 17f * scale
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            gravity = Gravity.TOP or Gravity.START
            setLineSpacing(0f, 1.29f)
            isVerticalScrollBarEnabled = false
            setText(n.text)
            setSelection(text.length)
            val padH = 42f * scale * density
            val padT = 10f * scale * density
            setPadding(padH.roundToInt(), padT.roundToInt(), (14f * scale * density).roundToInt(), (24f * scale * density).roundToInt())
        }
        root.addView(edit, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // Extra bottom padding so text is not hidden under the system navigation bar.
        root.setOnApplyWindowInsetsListener { v, insets ->
            @Suppress("DEPRECATION")
            val bottom = insets.systemWindowInsetBottom
            edit.setPadding(edit.paddingLeft, edit.paddingTop, edit.paddingRight, bottom + (24f * scale * density).roundToInt())
            insets
        }
        editorView = root
        scaffold.setContent(root)
        edit.requestFocus()
        edit.setOnFocusChangeListener { _, _ -> }
    }

    private fun saveCurrentEditor() {
        val n = editing ?: return
        val ed = findEdit(editorView)
        if (ed != null) {
            val t = ed.text.toString()
            if (t.isBlank()) {
                notes.removeAll { it.id == n.id }
            } else if (t != n.text) {
                n.text = t
                n.updated = System.currentTimeMillis()
            }
        }
        // remove blank placeholder notes even if no EditText was found
        if (n.text.isBlank()) notes.removeAll { it.id == n.id }
    }

    private fun findEdit(v: View?): EditText? {
        if (v is EditText) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) { findEdit(v.getChildAt(i))?.let { return it } }
        return null
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (editing != null) {
            saveCurrentEditor(); saveNotes(); showList()
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Canvas list rows
    // ---------------------------------------------------------------------------------------------

    private inner class NotesListView : View(this@NotesActivity) {
        private val tp = TextPainter()
        private val s get() = scale * resources.displayMetrics.density
        private val d get() = resources.displayMetrics.density
        private val dateFmt = SimpleDateFormat("M/d/yy h:mm a", Locale.US)
        var onOpen: ((Note) -> Unit)? = null
        private var pressed = -1
        private val rowH get() = 58f * scale * d
        private val topPad get() = 10f * scale * d

        init { setWillNotDraw(false) }

        fun refresh() {
            val rows = max(1, notes.size)
            val contentH = topPad * 2 + rows * rowH + (if (notes.isEmpty()) 120f * scale * d else 0f)
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, contentH.roundToInt())
            invalidate()
            requestLayout()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat(); val h = height.toFloat()
            val u = s
            // Aged paper with faint horizontal ruling.
            val bg = Paint(Paint.ANTI_ALIAS_FLAG)
            bg.shader = LinearGradient(0f, 0f, 0f, h, 0xFFFFFDF2.toInt(), 0xFFF8F2DC.toInt(), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w, h, bg)
            val rule = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE2D8B4.toInt(); strokeWidth = max(1f, 0.8f * d) }
            var y = topPad
            while (y < h) { canvas.drawLine(0f, y, w, y, rule); y += 22f * scale * d }
            if (notes.isEmpty()) {
                tp.draw(canvas, "No Notes", w / 2f, topPad + 64f * scale * d, 19f * u, 0xFF9A8C68.toInt(), true, Paint.Align.CENTER, 0f, 0f, 0f, casual)
                tp.draw(canvas, "Tap + to write your first note.", w / 2f, topPad + 90f * scale * d, 13f * u, 0xFF9A8C68.toInt(), false, Paint.Align.CENTER, 0f, 0f, 0f, casual)
                return
            }
            for (i in notes.indices) {
                val n = notes[i]
                val top = topPad + i * rowH
                val cy = top + 20f * u
                if (i == pressed) canvas.drawRect(0f, top, w, top + rowH, Paint().apply { color = 0x1F8A6A20 })
                // Red margin line + faint vertical rules, echoing the note paper.
                val textLeft = 30f * u
                canvas.drawLine(textLeft, top, textLeft, top + rowH, Paint().apply { color = 0x55D4736A; strokeWidth = max(1f, d) })
                val firstLine = n.text.lineSequence().firstOrNull()?.trim().orEmpty().ifEmpty { "New Note" }
                tp.draw(canvas, firstLine, textLeft + 8f * u, cy, 17.5f * u, 0xFF2B2415.toInt(), true, Paint.Align.LEFT, 0f, w - textLeft - 20f * u, 0f, casual)
                val second = n.text.lineSequence().drop(1).firstOrNull { it.isNotBlank() }?.trim()
                if (second != null) {
                    tp.draw(canvas, second, textLeft + 8f * u, top + 38f * u, 12.5f * u, 0xFF8E7E58.toInt(), false, Paint.Align.LEFT, 0f, w - textLeft - 90f * u, 0f, casual)
                }
                tp.draw(canvas, dateFmt.format(Date(n.updated)), w - 10f * u, top + 38f * u, 11f * u, 0xFF8E7E58.toInt(), false, Paint.Align.RIGHT)
                // Perforation-style separator.
                canvas.drawLine(textLeft, top + rowH - 0.6f * d, w, top + rowH - 0.6f * d, Paint().apply { color = 0xFFC9BC94.toInt() })
            }
        }

        private fun hit(y: Float): Int {
            if (y < topPad) return -1
            val i = ((y - topPad) / rowH).toInt()
            return if (i in notes.indices) i else -1
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { pressed = hit(event.y); invalidate(); return true }
                MotionEvent.ACTION_UP -> {
                    val p = pressed; pressed = -1; invalidate()
                    val i = hit(event.y)
                    if (p >= 0 && i == p) onOpen?.invoke(notes[i])
                }
                MotionEvent.ACTION_CANCEL -> { pressed = -1; invalidate() }
            }
            return super.onTouchEvent(event)
        }
    }
}
