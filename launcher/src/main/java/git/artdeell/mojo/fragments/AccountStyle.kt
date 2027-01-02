// SPDX-License-Identifier: GPL-3.0-or-later
package git.artdeell.mojo.fragments

import android.content.Context

enum class ThemeMode { LIGHT, DARK, AMOLED }

data class AccountStyle(
    val hue: Float = 352f, // Glyvor crimson
    val theme: ThemeMode = ThemeMode.DARK,
    val corner: Float = 16f,
    val grid: Boolean = false,
    val chroma: Boolean = false,
    val background: String? = null,
    val backgroundVersion: Long = 0,
    val backgroundAlpha: Float = 0.35f
) {
    fun save(context: Context) {
        prefs(context).edit()
            .putFloat("hue", hue).putString("theme", theme.name).putFloat("corner", corner)
            .putBoolean("grid", grid).putBoolean("chroma", chroma).putString("background", background)
            .putLong("backgroundVersion", backgroundVersion).putFloat("backgroundAlpha", backgroundAlpha)
            .apply()
    }

    companion object {
        private fun prefs(context: Context) = context.getSharedPreferences("account_style", Context.MODE_PRIVATE)

        fun load(context: Context): AccountStyle {
            val p = prefs(context)
            val d = AccountStyle()
            return AccountStyle(
                p.getFloat("hue", d.hue),
                ThemeMode.values().firstOrNull { it.name == p.getString("theme", null) } ?: d.theme,
                p.getFloat("corner", d.corner),
                p.getBoolean("grid", d.grid),
                p.getBoolean("chroma", d.chroma),
                p.getString("background", null),
                p.getLong("backgroundVersion", 0),
                p.getFloat("backgroundAlpha", d.backgroundAlpha)
            )
        }
    }
}
