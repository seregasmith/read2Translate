package com.smith.read2translate.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SelectionTest {
    private val screen = PixelRect(0, 0, 400, 600)

    @Test
    fun `reverse drags produce the same rectangle and clamp to the captured frame`() {
        val expected = PixelRect(20, 0, 400, 300)
        assertEquals(expected, selectionFromDrag(20f, -3f, 450f, 300f, screen, 8))
        assertEquals(expected, selectionFromDrag(450f, 300f, 20f, -3f, screen, 8))
    }

    @Test
    fun `a tap and a thin drag do not produce a selection`() {
        assertNull(selectionFromDrag(20f, 30f, 20f, 30f, screen, 8))
        assertNull(selectionFromDrag(20f, 30f, 200f, 32f, screen, 8))
    }

    @Test
    fun `popup goes below the selection when it fits`() {
        assertEquals(75 to 128, placePopup(PixelRect(160, 100, 190, 120), 200, 150, screen, 8))
    }

    @Test
    fun `popup goes above the selection and stays inside the right edge`() {
        assertEquals(200 to 392, placePopup(PixelRect(350, 550, 385, 570), 200, 150, screen, 8))
    }

    @Test
    fun `a large popup stays in the safe area when it cannot avoid the selection`() {
        val safeArea = PixelRect(12, 30, 388, 540)
        assertEquals(12 to 30, placePopup(PixelRect(24, 230, 64, 420), 360, 480, safeArea, 8))
    }

    @Test
    fun `the demo highlight selects the original target`() {
        val example = sampleContext
        assertEquals(
            example.originalTarget,
            example.originalSentence.substring(example.targetStart, example.targetStart + example.originalTarget.length),
        )
    }
}
