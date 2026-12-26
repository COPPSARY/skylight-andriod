package io.github.coppsary.skylight

import android.graphics.Color
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.SeekBar

/**
 * Fits the island to a screen by hand. It has a process of its own: another size ends the one of
 * the island, which then begins afresh.
 */
class FitActivity : Sheet() {
    private var fit = Fit()
    private val later = Handler(Looper.getMainLooper())

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        fit = Fit.load(this, FILE)
        sheet()
        show()
    }

    private fun show() {
        list.removeAllViews()
        put(text("Fit screen", 28f, INK, 700), 110)
        put(text("The island finds its place by itself. Change it here if the camera of this device is somewhere unusual.", 16f, SOFT), 6)
        put(slider("Size", "%", Fit.SIZES, fit.size, false) { fit.copy(size = it) }, 24)
        put(text("An open card is never wider than the screen, so on a phone it may stay as it is.", 14f, SOFT), 8)
        put(slider("Left or right", "", -160..160, fit.x, true) { fit.copy(x = it) }, 18)
        put(slider("Up or down", "", -40..120, fit.y, true) { fit.copy(y = it) }, 10)
        put(button("Back to usual", CARD, INK) {
            fit = Fit()
            send(true)
            show()
        }, 24)
        put(button("Done", BLUE, Color.WHITE) { finish() }, 10)
        list.addView(View(this), MATCH_PARENT, dp(32))
    }

    /** One that moves the island shows it at once. Another size is made when the finger is lifted. */
    private fun slider(name: String, unit: String, range: IntRange, now: Int, live: Boolean, to: (Int) -> Fit): View {
        val value = text("$now$unit", 15f, SOFT)
        val bar = SeekBar(this).apply {
            max = range.last - range.first
            progress = now - range.first
            progressTintList = ColorStateList.valueOf(LINK)
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            contentDescription = name
            setPadding(dp(12), dp(14), dp(12), dp(14))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, at: Int, byUser: Boolean) {
                    if (!byUser) return
                    fit = to(at + range.first)
                    value.text = "${at + range.first}$unit"
                    if (live) send(false)
                }

                override fun onStartTrackingTouch(bar: SeekBar) {}
                override fun onStopTrackingTouch(bar: SeekBar) = send(true)
            })
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(CARD, 20)
            setPadding(dp(18), dp(14), dp(18), dp(4))
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(text(name, 16f, INK, 600), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(value)
            })
            addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(-dp(12), 0, -dp(12), 0) })
        }
    }

    private fun send(save: Boolean) {
        if (save) fit.save(this, FILE)
        IslandService.fit(this, fit)
        later.removeCallbacksAndMessages(null)
        // Should the island have ended for its new size, this brings it back sooner than Android would.
        if (save) for (after in longArrayOf(500, 1500)) later.postDelayed({ IslandService.fit(this, fit) }, after)
    }

    private companion object {
        /** This process has notes of its own, as two cannot share one file. */
        const val FILE = "fit"
    }
}
