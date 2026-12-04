package com.smith.read2translate

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import androidx.core.content.edit
import kotlin.math.hypot
import kotlin.math.roundToInt

internal fun Context.dp(value: Number): Int =
    (value.toFloat() * resources.displayMetrics.density).roundToInt()

private const val SMALL_BUTTON_DP = 48

internal class OverlayController(
    context: Context,
    display: Display,
    private var appearance: Appearance,
    private val onActivate: () -> Unit,
) {
    private val windowContext = context.createDisplayContext(display)
        .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
    private val windows = windowContext.getSystemService(WindowManager::class.java)
    private val preferences = context.getSharedPreferences("floating_button", Context.MODE_PRIVATE)
    private var palette = ReaderPalette.forTheme(appearance.theme.isDark(context.resources.configuration.isNightMode()))
    private var button: FloatingButton? = null
    private var buttonParams: WindowManager.LayoutParams? = null
    var interaction: InteractionOverlay? = null
        private set

    fun displaySpec(rotation: Int): DisplaySpec {
        val bounds = windows.maximumWindowMetrics.bounds
        return DisplaySpec(bounds.width(), bounds.height(), windowContext.resources.displayMetrics.densityDpi, rotation)
    }

    fun showButton() {
        if (button != null) return

        val size = buttonWindowSize()
        val params = overlayParams(size, size, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        positionButton(params)
        val view = FloatingButton(
            windowContext,
            palette,
            onMove = { dx, dy ->
                moveButton(params, (params.x + dx).roundToInt(), (params.y + dy).roundToInt())
            },
            onDragEnd = { saveButtonPosition(params) },
            onDragCancel = { refreshButtonPosition() },
            onActivate = onActivate,
        )
        windows.addView(view, params)
        button = view
        buttonParams = params
    }

    fun refreshButtonPosition() {
        val view = button ?: return
        val params = checkNotNull(buttonParams)
        params.width = buttonWindowSize()
        params.height = params.width
        positionButton(params)
        windows.updateViewLayout(view, params)
    }

    fun updateAppearance(updated: Appearance, systemDark: Boolean) {
        appearance = updated
        val updatedPalette = ReaderPalette.forTheme(updated.theme.isDark(systemDark))
        if (updatedPalette != palette) {
            palette = updatedPalette
            button?.updatePalette(palette)
            interaction?.updatePalette(palette)
        }
        val params = buttonParams
        if (params != null && params.width != buttonWindowSize()) refreshButtonPosition()
    }

    private fun buttonWindowSize(): Int {
        val area = buttonArea()
        return appearance.size.windowSize(windowContext.dp(SMALL_BUTTON_DP), minOf(area.width(), area.height()))
    }

    fun hideButton() {
        val view = button ?: return
        button = null
        buttonParams = null
        windows.removeViewImmediate(view)
    }

    fun showInteraction(
        onReady: () -> Unit,
        onSelect: (SelectedArea) -> Unit,
        onCancel: () -> Unit,
    ) {
        check(interaction == null)
        val view = InteractionOverlay(windowContext, palette, onReady, onSelect, onCancel)
        interaction = view
        windows.addView(
            view,
            overlayParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            ),
        )
    }

    fun hideInteraction() {
        val view = interaction ?: return
        interaction = null
        view.clearFrame()
        if (view.parent != null) windows.removeViewImmediate(view)
    }

    // The position uses physical screen coordinates in all locales.
    @SuppressLint("RtlHardcoded")
    private fun overlayParams(width: Int, height: Int, flags: Int) = WindowManager.LayoutParams(
        width,
        height,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or flags,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        setFitInsetsTypes(0)
    }

    private fun buttonArea(): Rect {
        val metrics = windows.maximumWindowMetrics
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
        )
        return Rect(insets.left, insets.top, metrics.bounds.width() - insets.right, metrics.bounds.height() - insets.bottom)
    }

    private fun buttonLimits(params: WindowManager.LayoutParams): Pair<IntRange, IntRange> {
        val area = buttonArea()
        val maxX = (area.right - params.width).coerceAtLeast(area.left)
        val maxY = (area.bottom - params.height).coerceAtLeast(area.top)
        return (area.left..maxX) to (area.top..maxY)
    }

    private fun positionButton(params: WindowManager.LayoutParams) {
        val (x, y) = buttonLimits(params)
        params.x = x.first + ((x.last - x.first) * preferences.getFloat("x", 1f)).roundToInt()
        params.y = y.first + ((y.last - y.first) * preferences.getFloat("y", 0.35f)).roundToInt()
    }

    private fun moveButton(params: WindowManager.LayoutParams, x: Int, y: Int) {
        val view = button ?: return
        val (xLimits, yLimits) = buttonLimits(params)
        params.x = x.coerceIn(xLimits)
        params.y = y.coerceIn(yLimits)
        windows.updateViewLayout(view, params)
    }

    private fun saveButtonPosition(params: WindowManager.LayoutParams) {
        val (x, y) = buttonLimits(params)
        preferences.edit {
            putFloat("x", (params.x - x.first).toFloat() / (x.last - x.first).coerceAtLeast(1))
            putFloat("y", (params.y - y.first).toFloat() / (y.last - y.first).coerceAtLeast(1))
        }
    }
}

@SuppressLint("ViewConstructor")
private class FloatingButton(
    context: Context,
    private var palette: ReaderPalette,
    private val onMove: (Float, Float) -> Unit,
    private val onDragEnd: () -> Unit,
    private val onDragCancel: () -> Unit,
    private val onActivate: () -> Unit,
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private var radius = 0f
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false
    private var ignoreGesture = false

    init {
        contentDescription = context.getString(R.string.floating_button)
        isClickable = true
        isForceDarkAllowed = false
    }

    override fun performClick(): Boolean {
        super.performClick()
        onActivate()
        return true
    }

    fun updatePalette(palette: ReaderPalette) {
        this.palette = palette
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val scale = minOf(w, h).toFloat() / context.dp(SMALL_BUTTON_DP).coerceAtLeast(1)
        radius = context.dp(18) * scale
        paint.textSize = context.dp(21) * scale
        paint.strokeWidth = context.dp(1.5) * scale
    }

    override fun onDraw(canvas: Canvas) {
        val x = width / 2f
        val y = height / 2f
        paint.style = Paint.Style.FILL
        paint.color = palette.surface
        canvas.drawCircle(x, y, radius, paint)
        paint.style = Paint.Style.STROKE
        paint.color = palette.text
        canvas.drawCircle(x, y, radius, paint)
        paint.style = Paint.Style.FILL
        canvas.drawText("T", x, y - (paint.ascent() + paint.descent()) / 2, paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                lastX = downX
                lastY = downY
                dragging = false
                ignoreGesture = false
            }
            MotionEvent.ACTION_MOVE -> if (!ignoreGesture) {
                val x = event.rawX
                val y = event.rawY
                if (dragging || hypot(x - downX, y - downY) > touchSlop) {
                    dragging = true
                    onMove(x - lastX, y - lastY)
                    lastX = x
                    lastY = y
                }
            }
            MotionEvent.ACTION_UP -> if (!ignoreGesture) {
                if (dragging) {
                    onMove(event.rawX - lastX, event.rawY - lastY)
                    onDragEnd()
                } else {
                    performClick()
                }
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                if (dragging && !ignoreGesture) onDragCancel()
                ignoreGesture = true
            }
        }
        return true
    }
}
