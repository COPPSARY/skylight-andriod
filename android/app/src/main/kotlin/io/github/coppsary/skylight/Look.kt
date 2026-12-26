package io.github.coppsary.skylight

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** The pages of the app itself: a list in the middle, not wider than is good to read. */
abstract class Sheet : Activity() {
    protected lateinit var list: LinearLayout
        private set

    protected fun sheet() {
        list = object : LinearLayout(this) {
            override fun onMeasure(w: Int, h: Int) {
                val most = dp(600)
                val wide = View.MeasureSpec.getSize(w)
                super.onMeasure(if (wide > most) View.MeasureSpec.makeMeasureSpec(most, View.MeasureSpec.EXACTLY) else w, h)
            }
        }.apply { orientation = LinearLayout.VERTICAL }
        val middle = FrameLayout(this)
        middle.addView(list, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(middle, MATCH_PARENT, WRAP_CONTENT)
            clipToPadding = false
        }
        scroll.setOnApplyWindowInsetsListener { v, all ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = all.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(all.systemWindowInsetLeft, all.systemWindowInsetTop, all.systemWindowInsetRight, all.systemWindowInsetBottom)
            }
            all
        }
        setContentView(scroll)
    }

    protected fun put(v: View, top: Int) {
        val side = dp(20)
        list.addView(v, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(side, dp(top), side, 0) })
    }

    protected fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    protected fun text(what: String, size: Float, color: Int, weight: Int = 400) = TextView(this).apply {
        text = what
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        setTextColor(color)
        typeface = when {
            Build.VERSION.SDK_INT >= 28 -> android.graphics.Typeface.create(typeface, weight, false)
            weight >= 600 -> android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            else -> typeface
        }
        setLineSpacing(0f, 1.15f)
    }

    protected fun shape(color: Int, round: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(round).toFloat()
    }

    protected fun button(what: String, color: Int, ink: Int, press: () -> Unit) = text(what, 16f, ink, 600).apply {
        gravity = Gravity.CENTER
        minHeight = dp(52)
        background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape(color, 26), null)
        setOnClickListener { press() }
    }

    protected companion object {
        const val INK = 0xFFF5F5F7.toInt()
        const val SOFT = 0xFFA1A1A8.toInt()
        const val CARD = 0xFF1C1C1F.toInt()
        const val BLUE = 0xFF0A6CDB.toInt()
        const val LINK = 0xFF5EB0FF.toInt()
        const val GREEN = 0xFF4CD471.toInt()
    }
}
