package io.github.coppsary.skylight

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager

/** Shows the pictures of the Rust side, and passes on what is written into them. */
open class Pane(context: Context, protected val pane: Int) : View(context) {
    protected var picture: Bitmap? = null
    protected val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    /** The part of the canvas that the picture is, and the size of the canvas. */
    protected val place = IntArray(6)
    var writing = false
        private set

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        if (android.os.Build.VERSION.SDK_INT >= 26) defaultFocusHighlightEnabled = false
    }

    /** Takes the new picture over. */
    fun take(width: Int, height: Int): Boolean {
        val same = picture?.takeIf { it.width == width && it.height == height }
        val to = same ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        // Of another size by now: then another call is on its way.
        if (!Native.draw(pane, to, place)) return false
        picture = to
        invalidate()
        return true
    }

    protected fun drawAt(canvas: Canvas, to: RectF) {
        picture?.let { canvas.drawBitmap(it, null, to, paint) }
    }

    fun keyboard(on: Boolean) {
        writing = on
        val keys = context.service<InputMethodManager>(Context.INPUT_METHOD_SERVICE)
        if (on) {
            requestFocus()
            keys.restartInput(this)
            keys.showSoftInput(this, 0)
        } else {
            keys.hideSoftInputFromWindow(windowToken, 0)
        }
    }

    override fun onCheckIsTextEditor() = writing

    override fun onCreateInputConnection(info: EditorInfo): InputConnection? {
        if (!writing) return null
        info.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        info.imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        info.initialSelStart = 0
        info.initialSelEnd = 0
        return Writer()
    }

    /** Keys of a real keyboard. */
    override fun onKeyDown(code: Int, event: KeyEvent): Boolean {
        if (!writing) return super.onKeyDown(code, event)
        val typed = when (code) {
            KeyEvent.KEYCODE_DEL -> "\b"
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> "\r"
            KeyEvent.KEYCODE_ESCAPE -> "\u001b"
            KeyEvent.KEYCODE_V -> if (event.isCtrlPressed) "\u0016" else unicode(event)
            else -> unicode(event)
        }
        if (typed.isEmpty()) return super.onKeyDown(code, event)
        Native.type(pane, typed)
        return true
    }

    private fun unicode(event: KeyEvent): String {
        val char = event.unicodeChar
        return if (char == 0 || char and android.view.KeyCharacterMap.COMBINING_ACCENT != 0) "" else String(Character.toChars(char))
    }

    /**
     * The Rust side only knows letters that come and go. A keyboard also changes the word it is at,
     * so each change becomes: take back the letters that differ, and write the new ones.
     */
    private inner class Writer : BaseInputConnection(this@Pane, false) {
        private var word = ""

        private fun change(to: String) {
            var same = word.commonPrefixWith(to).length
            if (same > 0 && word[same - 1].isHighSurrogate()) same--
            val back = word.codePointCount(same, word.length)
            val typed = "\b".repeat(back) + to.substring(same).replace('\n', '\r')
            if (typed.isNotEmpty()) Native.type(pane, typed)
            word = to
        }

        override fun commitText(text: CharSequence, at: Int): Boolean {
            change(text.toString())
            word = ""
            return true
        }

        override fun setComposingText(text: CharSequence, at: Int): Boolean {
            change(text.toString())
            return true
        }

        override fun finishComposingText(): Boolean {
            word = ""
            return true
        }

        override fun setComposingRegion(from: Int, to: Int) = false

        override fun deleteSurroundingText(before: Int, after: Int): Boolean {
            word = ""
            if (before > 0) Native.type(pane, "\b".repeat(before))
            return true
        }

        override fun deleteSurroundingTextInCodePoints(before: Int, after: Int) = deleteSurroundingText(before, after)

        override fun performEditorAction(action: Int): Boolean {
            Native.type(pane, "\r")
            return true
        }

        override fun sendKeyEvent(event: KeyEvent): Boolean {
            if (event.action == KeyEvent.ACTION_DOWN) onKeyDown(event.keyCode, event)
            return true
        }
    }
}
