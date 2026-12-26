package io.github.coppsary.skylight

import android.content.Context
import android.content.Intent
import android.graphics.Point
import android.util.DisplayMetrics
import android.view.Display
import kotlin.math.roundToInt

/** How large the user wants the island, and how far from its usual place, in dp. */
data class Fit(val size: Int = 100, val x: Int = 0, val y: Int = 0) {
    fun put(into: Intent): Intent = into.putExtra("size", size).putExtra("x", x).putExtra("y", y)

    fun save(context: Context, file: String) {
        context.getSharedPreferences(file, Context.MODE_PRIVATE).edit().putInt("size", size).putInt("x", x).putInt("y", y).commit()
    }

    companion object {
        val SIZES = 70..130

        fun load(context: Context, file: String): Fit {
            val notes = context.getSharedPreferences(file, Context.MODE_PRIVATE)
            return Fit(notes.getInt("size", 100), notes.getInt("x", 0), notes.getInt("y", 0))
        }

        fun of(intent: Intent) = Fit(
            intent.getIntExtra("size", 100).coerceIn(SIZES), intent.getIntExtra("x", 0), intent.getIntExtra("y", 0),
        )

        /**
         * The narrowest this device gets, in dp. One that folds has two screens, and the island is
         * made for both, so that it does not begin afresh each time it is opened.
         */
        @Suppress("DEPRECATION")
        fun narrowest(context: Context, display: Display): Float {
            val size = Point().also(display::getRealSize)
            val metrics = DisplayMetrics().also(display::getRealMetrics)
            val now = (minOf(size.x, size.y) / metrics.density).roundToInt()
            val notes = context.getSharedPreferences("screens", Context.MODE_PRIVATE)
            // With another display size in the settings of the phone it is another screen.
            val key = "narrow${metrics.densityDpi}"
            val least = notes.getInt(key, now)
            if (now <= least) notes.edit().putInt(key, now).apply()
            return minOf(now, least).toFloat()
        }
    }
}
