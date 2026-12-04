package com.smith.read2translate

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Color
import androidx.annotation.StringRes
import androidx.core.content.edit
import kotlin.math.roundToInt

internal enum class FloatingButtonSize(@get:StringRes val label: Int, private val scale: Float) {
    SMALL(R.string.button_size_small, 1f),
    MEDIUM(R.string.button_size_medium, 1.5f),
    LARGE(R.string.button_size_large, 2f);

    fun windowSize(smallSize: Int, available: Int): Int =
        (smallSize * scale).roundToInt().coerceIn(1, available.coerceAtLeast(1))
}

internal enum class ThemeMode(@get:StringRes val label: Int) {
    LIGHT(R.string.theme_light),
    DARK(R.string.theme_dark),
    SYSTEM(R.string.theme_system);

    fun isDark(systemDark: Boolean): Boolean = when (this) {
        LIGHT -> false
        DARK -> true
        SYSTEM -> systemDark
    }
}

internal data class Appearance(val size: FloatingButtonSize, val theme: ThemeMode)

internal class AppearanceSettings(context: Context) {
    private val preferences = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)

    fun read(): Appearance {
        val size = preferences.getString(SIZE, null)
        val theme = preferences.getString(THEME, null)
        return Appearance(
            FloatingButtonSize.entries.firstOrNull { it.name == size } ?: FloatingButtonSize.SMALL,
            ThemeMode.entries.firstOrNull { it.name == theme } ?: ThemeMode.SYSTEM,
        )
    }

    fun save(appearance: Appearance) = preferences.edit {
        putString(SIZE, appearance.size.name)
        putString(THEME, appearance.theme.name)
    }

    fun register(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        preferences.registerOnSharedPreferenceChangeListener(listener)

    fun unregister(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        preferences.unregisterOnSharedPreferenceChangeListener(listener)

    private companion object {
        const val SIZE = "floating_size"
        const val THEME = "theme"
    }
}

internal fun Configuration.isNightMode(): Boolean =
    uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

internal data class ReaderPalette(
    val surface: Int,
    val text: Int,
    val highlight: Int,
    val secondaryText: Int,
) {
    companion object {
        private val light = ReaderPalette(Color.WHITE, Color.BLACK, 0xFFE0E0E0.toInt(), 0xFF555555.toInt())
        private val dark = ReaderPalette(0xFF202020.toInt(), 0xFFF5F5F5.toInt(), 0xFF4A4A4A.toInt(), 0xFFC2C2C2.toInt())

        fun forTheme(darkMode: Boolean): ReaderPalette = if (darkMode) dark else light
    }
}
