package com.vellum.keyboard

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import com.vellum.design.IosDialogs
import com.vellum.design.IosRowView
import com.vellum.design.IosScaffold
import com.vellum.design.Ui
import com.vellum.design.VTheme
import com.vellum.design.VellumPrefs
import com.vellum.design.vellumFooter
import com.vellum.design.vellumGroup
import com.vellum.design.vellumHeader
import java.util.Locale
import kotlin.math.min

/**
 * Setup / settings screen for Vellum Keyboard. Also the IME's settingsActivity and its launcher
 * entry, so users can enable the keyboard, pick a layout, toggle typing feedback and try it out.
 */
class KeyboardSetupActivity : Activity() {

    private var scale = 1f
    private lateinit var scaffold: IosScaffold
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private lateinit var enableRow: IosRowView
    private lateinit var chooseRow: IosRowView
    private lateinit var soundRow: IosRowView
    private lateinit var hapticsRow: IosRowView
    private lateinit var popupRow: IosRowView
    private lateinit var testEdit: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.edgeToEdge(this)
        val dm = resources.displayMetrics
        val wDp = dm.widthPixels / dm.density
        val hDp = dm.heightPixels / dm.density
        val tablet = min(wDp, hDp) >= 600f
        scale = VTheme.scale(wDp, tablet)

        scaffold = IosScaffold(this)
        scaffold.applyScale(scale)
        scaffold.navBar.title = "Keyboard"
        scaffold.navBar.setBack(visible = false)

        val root = FrameLayout(this)
        root.setBackgroundColor(0xFF000000.toInt())
        root.addView(
            scaffold,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        setContentView(root)

        scroll = ScrollView(this)
        scroll.isFillViewport = true
        scroll.overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        scroll.background = Ui.pinstripe(this, scale)

        content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(
            Ui.dpInt(this, 10f * scale), Ui.dpInt(this, 10f * scale),
            Ui.dpInt(this, 10f * scale), Ui.dpInt(this, 26f * scale)
        )
        scroll.addView(
            content,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        scaffold.setContent(scroll)

        buildRows()
        buildTestArea()
        buildFooter()

        // Keep the test field visible above the IME when it appears.
        root.setOnApplyWindowInsetsListener { _, insets ->
            val ime = if (Build.VERSION.SDK_INT >= 30) {
                insets.getInsets(WindowInsets.Type.ime()).bottom
            } else {
                @Suppress("DEPRECATION")
                insets.systemWindowInsetBottom
            }
            if (ime > 0 && testEdit.hasFocus()) {
                scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
            }
            insets
        }
    }

    private fun groupLp(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    private fun buildRows() {
        enableRow = IosRowView(this, scale).apply {
            title = "Enable Vellum Keyboard"
            accessory = IosRowView.ACCESSORY_CHEVRON
            onClick = { openInputMethodSettings() }
        }
        chooseRow = IosRowView(this, scale).apply {
            title = "Choose Keyboard"
            accessory = IosRowView.ACCESSORY_CHEVRON
            onClick = { chooseKeyboard() }
        }
        content.addView(vellumHeader(this, scale, "Vellum Keyboard"))
        content.addView(vellumGroup(this, scale, listOf(enableRow, chooseRow)), groupLp())

        soundRow = IosRowView(this, scale).apply {
            title = "Key Sound"
            setSwitch(KeyboardPrefs.getBoolean(this@KeyboardSetupActivity, VellumPrefs.KB_SOUND, true)) { next ->
                KeyboardPrefs.put(this@KeyboardSetupActivity, VellumPrefs.KB_SOUND, next)
                true
            }
        }
        hapticsRow = IosRowView(this, scale).apply {
            title = "Haptics"
            setSwitch(KeyboardPrefs.getBoolean(this@KeyboardSetupActivity, VellumPrefs.KB_HAPTICS, true)) { next ->
                KeyboardPrefs.put(this@KeyboardSetupActivity, VellumPrefs.KB_HAPTICS, next)
                true
            }
        }
        popupRow = IosRowView(this, scale).apply {
            title = "Key Popup"
            setSwitch(KeyboardPrefs.getBoolean(this@KeyboardSetupActivity, VellumPrefs.KB_POPUP, true)) { next ->
                KeyboardPrefs.put(this@KeyboardSetupActivity, VellumPrefs.KB_POPUP, next)
                true
            }
        }
        content.addView(vellumHeader(this, scale, "Typing"))
        content.addView(vellumGroup(this, scale, listOf(soundRow, hapticsRow, popupRow)), groupLp())

        val layoutRow = IosRowView(this, scale).apply {
            title = "Keyboard Layout"
            accessory = IosRowView.ACCESSORY_CHEVRON
            onClick = { chooseLayout() }
        }
        layoutRowRef = layoutRow
        content.addView(vellumHeader(this, scale, "Layout"))
        content.addView(vellumGroup(this, scale, listOf(layoutRow)), groupLp())
    }

    private var layoutRowRef: IosRowView? = null

    private fun buildTestArea() {
        content.addView(vellumHeader(this, scale, "Try It"))
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = Ui.dp(this@KeyboardSetupActivity, 10f * scale)
                setColor(Color.WHITE)
                setStroke(Ui.dpInt(this@KeyboardSetupActivity, 1f), 0xFF8B919A.toInt())
            }
            setPadding(
                Ui.dpInt(this@KeyboardSetupActivity, 10f * scale), Ui.dpInt(this@KeyboardSetupActivity, 8f * scale),
                Ui.dpInt(this@KeyboardSetupActivity, 10f * scale), Ui.dpInt(this@KeyboardSetupActivity, 8f * scale)
            )
        }
        testEdit = EditText(this).apply {
            background = null
            hint = "Tap here and type to test Vellum Keyboard"
            setHintTextColor(0xFF9AA0A8.toInt())
            setTextColor(Color.BLACK)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 17f * scale * resources.displayMetrics.density)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_NONE or EditorInfo.IME_FLAG_NO_ENTER_ACTION
            gravity = Gravity.TOP or Gravity.START
            minLines = 3
            maxLines = 6
            setPadding(
                Ui.dpInt(this@KeyboardSetupActivity, 4f * scale), Ui.dpInt(this@KeyboardSetupActivity, 4f * scale),
                Ui.dpInt(this@KeyboardSetupActivity, 4f * scale), Ui.dpInt(this@KeyboardSetupActivity, 4f * scale)
            )
            setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) scroll.postDelayed({ scroll.fullScroll(View.FOCUS_DOWN) }, 280L)
            }
        }
        box.addView(testEdit, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        content.addView(box, groupLp())
    }

    private fun buildFooter() {
        content.addView(
            vellumFooter(
                this, scale,
                "Vellum Keyboard never logs keystrokes, never collects personal data and never uses the network. " +
                    "Clipboard contents are read only when you long-press the space key to paste."
            )
        )
    }

    override fun onResume() {
        super.onResume()
        refreshState()
    }

    private fun refreshState() {
        val enabled = isImeEnabled()
        val isDefault = isImeDefault()
        enableRow.detail = when {
            isDefault -> "On"
            enabled -> "Enabled"
            else -> "Off"
        }
        val layout = KeyboardPrefs.getString(this, VellumPrefs.KB_LAYOUT, "qwerty").lowercase(Locale.US)
        layoutRowRef?.detail = when (layout) {
            "azerty" -> "AZERTY"
            "qwertz" -> "QWERTZ"
            else -> "QWERTY"
        }
        soundRow.switchOn = KeyboardPrefs.getBoolean(this, VellumPrefs.KB_SOUND, true)
        hapticsRow.switchOn = KeyboardPrefs.getBoolean(this, VellumPrefs.KB_HAPTICS, true)
        popupRow.switchOn = KeyboardPrefs.getBoolean(this, VellumPrefs.KB_POPUP, true)
        enableRow.invalidate()
        chooseRow.invalidate()
        layoutRowRef?.invalidate()
        soundRow.invalidate()
        hapticsRow.invalidate()
        popupRow.invalidate()
    }

    private fun isImeEnabled(): Boolean {
        return try {
            val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_INPUT_METHODS) ?: ""
            enabled.split(':').any { it.startsWith("$packageName/") }
        } catch (_: Throwable) {
            false
        }
    }

    private fun isImeDefault(): Boolean {
        return try {
            val def = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD) ?: ""
            def.startsWith("$packageName/")
        } catch (_: Throwable) {
            false
        }
    }

    private fun openInputMethodSettings() {
        try {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        } catch (_: Throwable) {
            Ui.toast(this, "Unable to open keyboard settings")
        }
    }

    private fun chooseKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        if (imm != null) {
            try {
                imm.showInputMethodPicker()
                return
            } catch (_: Throwable) {
                // Not allowed from a plain activity on this device; fall back to system settings.
            }
        }
        openInputMethodSettings()
    }

    private fun chooseLayout() {
        val current = KeyboardPrefs.getString(this, VellumPrefs.KB_LAYOUT, "qwerty").lowercase(Locale.US)
        val options = listOf("qwerty" to "QWERTY", "azerty" to "AZERTY", "qwertz" to "QWERTZ")
        IosDialogs.actionSheet(
            this, "Keyboard Layout",
            options.map { (id, label) ->
                val title = if (id == current) "$label  (Current)" else label
                title to {
                    KeyboardPrefs.put(this, VellumPrefs.KB_LAYOUT, id)
                    refreshState()
                }
            }
        )
    }
}
