package com.smith.read2translate.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class PixelRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top

    fun translated(dx: Int, dy: Int) = PixelRect(left + dx, top + dy, right + dx, bottom + dy)
}

fun selectionFromDrag(
    startX: Float,
    startY: Float,
    endX: Float,
    endY: Float,
    bounds: PixelRect,
    minimumSize: Int,
): PixelRect? {
    val selection = PixelRect(
        min(startX, endX).roundToInt().coerceIn(bounds.left, bounds.right),
        min(startY, endY).roundToInt().coerceIn(bounds.top, bounds.bottom),
        max(startX, endX).roundToInt().coerceIn(bounds.left, bounds.right),
        max(startY, endY).roundToInt().coerceIn(bounds.top, bounds.bottom),
    )
    return selection.takeIf { it.width >= minimumSize && it.height >= minimumSize }
}

fun placePopup(
    selection: PixelRect,
    popupWidth: Int,
    popupHeight: Int,
    area: PixelRect,
    gap: Int,
): Pair<Int, Int> {
    val left = (selection.left + (selection.width - popupWidth) / 2)
        .coerceIn(area.left, area.right - popupWidth)
    val below = (selection.bottom + gap).coerceAtLeast(area.top)
    val above = (selection.top - gap).coerceAtMost(area.bottom)
    val top = when {
        below + popupHeight <= area.bottom -> below
        above - popupHeight >= area.top -> above - popupHeight
        area.bottom - below >= above - area.top -> area.bottom - popupHeight
        else -> area.top
    }
    return left to top
}
