package io.github.coppsary.skylight

import android.content.Context
import android.os.Build

/**
 * The island that the maker of the phone put in. No app can see whether it is on, or turn it off,
 * so the user is asked which of the two to use.
 */
object Rival {
    /** Who has one, from which Android on, and what they call it. */
    private val all = listOf(
        Triple(listOf("samsung"), 35, "Now Bar"),
        Triple(listOf("xiaomi", "redmi", "poco"), 35, "HyperIsland"),
        Triple(listOf("oneplus", "oppo"), 34, "Live Alerts"),
        Triple(listOf("realme"), 33, "Mini Capsule"),
        Triple(listOf("honor"), 34, "Magic Capsule"),
        Triple(listOf("vivo", "iqoo"), 34, "Origin Island"),
        Triple(listOf("tecno"), 33, "Dynamic Port"),
        Triple(listOf("infinix"), 33, "Dynamic Bar"),
    )

    fun of(names: List<String>, android: Int): String? {
        val low = names.map(String::lowercase)
        // The brand comes first: a Redmi says Xiaomi made it, a realme may say OPPO did.
        return low.firstNotNullOfOrNull { name -> all.firstOrNull { name in it.first } }?.takeIf { android >= it.second }?.third
    }

    /** What this phone calls its own, if it is likely to have one. */
    val name by lazy { of(listOf(Build.BRAND, Build.MANUFACTURER), Build.VERSION.SDK_INT) }

    private fun notes(context: Context) = context.getSharedPreferences("app", Context.MODE_PRIVATE)

    /** Whether Skylight is the one to use, or null while the user was not asked yet. */
    fun ours(context: Context): Boolean? = when {
        name == null -> true
        notes(context).contains("ours") -> notes(context).getBoolean("ours", true)
        else -> null
    }

    // At once, as the process may end right after.
    fun choose(context: Context, ours: Boolean) = notes(context).edit().putBoolean("ours", ours).commit()
}
