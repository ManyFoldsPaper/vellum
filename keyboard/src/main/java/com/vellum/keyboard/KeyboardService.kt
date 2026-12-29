package com.vellum.keyboard

import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.vellum.design.Ui

/**
 * Vellum Keyboard IME service.
 *
 * Keystrokes are only ever delivered to the active InputConnection. Nothing is logged, stored or
 * transmitted, and the clipboard is read only when the user long-presses the space key.
 */
class KeyboardService : InputMethodService() {

    private var keyboardView: KeyboardView? = null
    private var editorInfo: EditorInfo? = null

    override fun onCreateInputView(): View {
        val v = KeyboardView(this)
        v.onCommit = { text -> commitText(text) }
        v.onBackspace = { backspace() }
        v.onEnter = { handleEnter() }
        v.onPaste = { pasteFromClipboard() }
        keyboardView = v
        return v
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        editorInfo = attribute
    }

    override fun onFinishInput() {
        editorInfo = null
        keyboardView?.resetForFinish()
        super.onFinishInput()
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        editorInfo = info
        val v = keyboardView ?: return
        v.readPrefs(this)
        v.setEnterLabel(enterLabelFor(info))
        v.configureForEditor(info)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        keyboardView?.cancelInput()
        super.onFinishInputView(finishingInput)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        keyboardView?.onConfigChanged()
    }

    override fun onDestroy() {
        keyboardView?.release()
        keyboardView = null
        super.onDestroy()
    }

    // ---------------------------------------------------------------------------------------------
    // Editor actions
    // ---------------------------------------------------------------------------------------------

    private fun enterLabelFor(info: EditorInfo?): String {
        if (info == null) return "return"
        val opts = info.imeOptions
        if ((opts and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) return "return"
        return when (opts and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_GO -> "go"
            EditorInfo.IME_ACTION_SEARCH -> "search"
            EditorInfo.IME_ACTION_SEND -> "send"
            EditorInfo.IME_ACTION_NEXT -> "next"
            EditorInfo.IME_ACTION_DONE -> "done"
            else -> "return"
        }
    }

    private fun isMultiline(info: EditorInfo?): Boolean {
        val t = info?.inputType ?: 0
        val cls = t and InputType.TYPE_MASK_CLASS
        return (t and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0 ||
            (cls == InputType.TYPE_CLASS_TEXT && ((info?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0)
    }

    private fun activeConnection(): InputConnection? = try {
        currentInputConnection
    } catch (_: Throwable) {
        null
    }

    private fun commitText(text: String) {
        val ic = activeConnection() ?: return
        try {
            ic.commitText(text, 1)
        } catch (_: Throwable) {
        }
    }

    private fun backspace() {
        val ic = activeConnection() ?: return
        try {
            val selected = ic.getSelectedText(0)
            if (!selected.isNullOrEmpty()) {
                ic.commitText("", 1)
            } else {
                ic.deleteSurroundingTextInCodePoints(1, 0)
            }
        } catch (_: Throwable) {
            try {
                ic.deleteSurroundingText(1, 0)
            } catch (_: Throwable) {
            }
        }
    }

    private fun handleEnter() {
        val ic = activeConnection() ?: return
        val info = editorInfo
        val opts = info?.imeOptions ?: 0
        val action = opts and EditorInfo.IME_MASK_ACTION
        val noAction = (opts and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        try {
            if (action != EditorInfo.IME_ACTION_NONE && !noAction) {
                ic.performEditorAction(action)
            } else if (isMultiline(info)) {
                ic.commitText("\n", 1)
            } else {
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
            }
        } catch (_: Throwable) {
        }
    }

    /** Reads the clipboard only when invoked by an explicit long-press on the space key. */
    private fun pasteFromClipboard(): Boolean {
        val text = readClipboardText()
        if (text.isNullOrEmpty()) {
            Ui.toast(this, "Clipboard is empty")
            return false
        }
        val ic = activeConnection()
        if (ic == null) {
            Ui.toast(this, "Clipboard is empty")
            return false
        }
        return try {
            ic.commitText(text, 1)
            Ui.toast(this, "Pasted from clipboard")
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun readClipboardText(): String? {
        return try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
            val clip = cm.primaryClip ?: return null
            if (clip.itemCount <= 0) return null
            val item = clip.getItemAt(0) ?: return null
            val text = item.coerceToText(this)?.toString()
            if (text.isNullOrEmpty()) null else text
        } catch (_: Throwable) {
            null
        }
    }
}
