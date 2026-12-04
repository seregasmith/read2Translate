package com.smith.read2translate

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppearanceSettingsTest {
    @Test
    fun buttonSizesUseTheSelectedRatios() {
        assertEquals(48, FloatingButtonSize.SMALL.windowSize(48, 300))
        assertEquals(72, FloatingButtonSize.MEDIUM.windowSize(48, 300))
        assertEquals(96, FloatingButtonSize.LARGE.windowSize(48, 300))
    }

    @Test
    fun mediumSizeRoundsToTheNearestPixel() {
        assertEquals(74, FloatingButtonSize.MEDIUM.windowSize(49, 300))
    }

    @Test
    fun oversizedButtonFitsTheAvailableScreen() {
        assertEquals(80, FloatingButtonSize.LARGE.windowSize(48, 80))
    }

    @Test
    fun onlySystemThemeFollowsNightMode() {
        assertFalse(ThemeMode.SYSTEM.isDark(systemDark = false))
        assertTrue(ThemeMode.SYSTEM.isDark(systemDark = true))
        assertFalse(ThemeMode.LIGHT.isDark(systemDark = true))
        assertTrue(ThemeMode.DARK.isDark(systemDark = false))
    }
}
