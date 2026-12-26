package io.github.coppsary.skylight

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager

/** The settings on a tablet, which has room for them however it is held. */
class WideSettingsActivity : SettingsActivity()

/** The settings window of the island, on a screen of its own. A phone is held sideways for it. */
open class SettingsActivity : Activity() {
    private lateinit var view: Board
    @Volatile var front = false
        private set

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (!Host.running) return finish()
        view = Board()
        setContentView(view)
        // The status bar stays, and with it the island, which shows each change at once.
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else {
            @Suppress("DEPRECATION")
            view.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        Host.settings = this
        Host.tell("redraw", "1")
    }

    fun frame(width: Int, height: Int) {
        view.take(width, height)
    }

    fun keyboard(on: Boolean) = view.keyboard(on)

    override fun onResume() {
        super.onResume()
        front = true
        Host.tell("returned")
    }

    override fun onPause() {
        front = false
        super.onPause()
    }

    override fun onDestroy() {
        if (Host.settings == this) {
            Host.settings = null
            Host.tell("closed")
        }
        super.onDestroy()
    }

    private inner class Board : Pane(this, 1) {
        private val to = RectF()
        private val part = RectF()
        private val free = Rect()

        init {
            // Clear of the bars and the camera.
            setOnApplyWindowInsetsListener { _, all ->
                if (Build.VERSION.SDK_INT >= 30) {
                    val bars = all.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    free.set(bars.left, bars.top, bars.right, bars.bottom)
                } else {
                    @Suppress("DEPRECATION")
                    free.set(all.systemWindowInsetLeft, all.systemWindowInsetTop, all.systemWindowInsetRight, all.systemWindowInsetBottom)
                }
                // Below the island, where there is room for both.
                if (roomy) free.top += (52 * resources.displayMetrics.density).toInt()
                tellRoom()
                invalidate()
                all
            }
        }

        private val roomy = this@SettingsActivity is WideSettingsActivity

        private fun tellRoom() {
            val dp = resources.displayMetrics.density
            val (wide, high) = width - free.left - free.right to height - free.top - free.bottom
            if (wide > 0 && high > 0) Host.tell("room", "${wide / dp} ${high / dp}")
        }

        override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
            super.onSizeChanged(w, h, oldW, oldH)
            tellRoom()
        }

        /** As large as fits, in the middle. */
        private fun fit(): Boolean {
            if (picture == null || place[4] <= 0 || place[5] <= 0) return false
            val (wide, high) = width - free.left - free.right to height - free.top - free.bottom
            if (wide <= 0 || high <= 0) return false
            val scale = minOf(wide.toFloat() / place[4], high.toFloat() / place[5])
            val (w, h) = place[4] * scale to place[5] * scale
            val (x, y) = free.left + (wide - w) / 2 to free.top + (high - h) / 2
            to.set(x, y, x + w, y + h)
            return true
        }

        override fun onDraw(canvas: Canvas) {
            if (!fit()) return
            val scale = to.width() / place[4]
            part.set(place[0] * scale, place[1] * scale, place[2] * scale, place[3] * scale)
            part.offset(to.left, to.top)
            drawAt(canvas, part)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            val what = event.actionMasked
            if (what > MotionEvent.ACTION_CANCEL || !fit()) return true
            val scale = to.width() / place[4]
            Native.touch(1, what, (event.x - to.left) / scale, (event.y - to.top) / scale)
            return true
        }

        override fun onKeyPreIme(code: Int, event: KeyEvent): Boolean {
            // Back only puts the keyboard away first, and that ends the writing.
            if (code == KeyEvent.KEYCODE_BACK && writing) {
                if (event.action == KeyEvent.ACTION_UP) Native.type(1, "\u001b")
                return true
            }
            return super.onKeyPreIme(code, event)
        }
    }
}
