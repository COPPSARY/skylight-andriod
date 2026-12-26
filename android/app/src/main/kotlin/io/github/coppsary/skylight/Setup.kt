package io.github.coppsary.skylight

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/** What a step of the start is about, which its picture shows. */
enum class Scene { OVER, TOP, NEWS }

/** The top of a phone with the island on it. */
class Preview(context: Context, private val scene: Scene) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun Canvas.bar(left: Float, top: Float, right: Float, bottom: Float, color: Long, round: Float = (bottom - top) / 2) {
        paint.color = color.toInt()
        box.set(left, top, right, bottom)
        drawRoundRect(box, round, round, paint)
    }

    override fun onDraw(canvas: Canvas) {
        val dp = resources.displayMetrics.density
        val wide = minOf(width.toFloat(), 300 * dp)
        val left = (width - wide) / 2
        val right = left + wide
        val middle = width / 2f
        // The phone goes on below the picture.
        canvas.clipRect(0, 0, width, height)
        canvas.bar(left, 0f, right, height + 60 * dp, 0xFF3A3A40, 34 * dp)
        canvas.bar(left + 5 * dp, 5 * dp, right - 5 * dp, height + 60 * dp, 0xFF10231A, 30 * dp)
        // The clock and the battery.
        canvas.bar(left + 26 * dp, 18 * dp, left + 54 * dp, 25 * dp, 0xFF9DB5A8)
        canvas.bar(right - 48 * dp, 18 * dp, right - 26 * dp, 25 * dp, 0xFF9DB5A8)
        val top = (if (scene == Scene.OVER) 34 else 11) * dp
        if (scene == Scene.NEWS) {
            canvas.bar(middle - 112 * dp, top, middle + 112 * dp, top + 62 * dp, 0xFF000000, 24 * dp)
            canvas.bar(middle - 98 * dp, top + 13 * dp, middle - 62 * dp, top + 49 * dp, 0xFF2FB56C)
            canvas.bar(middle - 50 * dp, top + 18 * dp, middle + 20 * dp, top + 26 * dp, 0xFFF5F5F7)
            canvas.bar(middle - 50 * dp, top + 36 * dp, middle + 84 * dp, top + 43 * dp, 0xFF8A8A92)
        } else {
            canvas.bar(middle - 52 * dp, top, middle + 52 * dp, top + 24 * dp, 0xFF000000)
            canvas.bar(middle - 44 * dp, top + 6 * dp, middle - 32 * dp, top + 18 * dp, 0xFF2FB56C)
        }
        for (row in 0..1) for (at in 0..3) {
            val x = left + wide * (at + 0.5f) / 4
            val y = (100 + row * 56) * dp
            canvas.bar(x - 18 * dp, y - 18 * dp, x + 18 * dp, y + 18 * dp, 0xFF1D3B2C, 11 * dp)
        }
    }
}
