package com.smith.read2translate

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.CountDownTimer
import android.text.Spannable
import android.text.SpannableString
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.text.style.StyleSpan
import android.text.style.UpdateAppearance
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.annotation.StringRes
import androidx.core.graphics.ColorUtils
import com.smith.read2translate.core.PixelRect
import com.smith.read2translate.core.ReadingContext
import com.smith.read2translate.core.TextRange
import com.smith.read2translate.core.Translation
import com.smith.read2translate.core.isValidFor
import com.smith.read2translate.core.placePopup
import com.smith.read2translate.core.selectionFromDrag

internal data class SelectedArea(val overlay: PixelRect, val image: PixelRect)

@SuppressLint("ViewConstructor")
internal class InteractionOverlay(
    context: Context,
    private var palette: ReaderPalette,
    private val onReady: () -> Unit,
    private val onSelect: (SelectedArea) -> Unit,
    private val onCancel: () -> Unit,
) : FrameLayout(context) {
    private data class Popup(val panel: LinearLayout, val closeButton: Button)
    private data class AnkiControls(val button: Button, val error: TextView)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val frameBounds = Rect()
    private var frame: Bitmap? = null
    private var card: Popup? = null
    private var translatedSentenceView: TextView? = null
    private var ankiControls: AnkiControls? = null
    private var closeCountdown: CountDownTimer? = null
    private var selectedArea: PixelRect? = null
    private var safeInsets: WindowInsets? = null
    private var backCallback: OnBackInvokedCallback? = null
    private var startX = 0f
    private var startY = 0f
    private var border: PixelRect? = null
    private var selecting = false
    private var dismissOnUp = false

    init {
        setWillNotDraw(false)
        isForceDarkAllowed = false
        isFocusableInTouchMode = true
        isMotionEventSplittingEnabled = false
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        requestFocus()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val callback = OnBackInvokedCallback { onCancel() }
            findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_OVERLAY,
                callback,
            )
            backCallback = callback
        }

        if (isHardwareAccelerated) {
            viewTreeObserver.registerFrameCommitCallback { post { signalReady() } }
        } else {
            postOnAnimation { signalReady() }
        }
    }

    private fun signalReady() {
        if (isAttachedToWindow) onReady()
    }

    override fun onDetachedFromWindow() {
        stopCloseCountdown()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            backCallback?.let { findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(it) }
            backCallback = null
        }
        super.onDetachedFromWindow()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) onCancel()
        return true
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        safeInsets = insets
        requestLayout()
        return super.onApplyWindowInsets(insets)
    }

    fun showFrame(bitmap: Bitmap) {
        val origin = IntArray(2)
        getLocationOnScreen(origin)
        frameBounds.set(-origin[0], -origin[1], bitmap.width - origin[0], bitmap.height - origin[1])
        frame = bitmap
        invalidate()
    }

    fun clearFrame() {
        frame = null
        border = null
        invalidate()
    }

    fun showResult(
        area: PixelRect,
        result: ReadingContext,
        translation: Translation? = null,
        @StringRes message: Int? = null,
        onRetry: (() -> Unit)? = null,
        onAddToAnki: (() -> Unit)? = null,
        waitingForHighlights: Boolean = false,
    ) {
        val popup = contextCard(if (translation == null) R.string.recognized_text else R.string.translation_result)
        val sentence = highlightedText(result.sentence, listOf(result.target))

        val text = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val translatedTarget = translation?.target
        text.addView(textView(result.targetText, if (translatedTarget == null) 24f else 18f, bold = translatedTarget == null))
        translatedTarget?.let { text.addView(textView(it, 24f, bold = true)) }
        text.addView(textView(sentence, 16f).apply { setPadding(0, context.dp(12), 0, 0) })
        val translatedView = translation?.let {
            val translated = highlightedText(it.sentence, it.highlights)
            textView(translated, 16f).apply { setPadding(0, context.dp(8), 0, 0) }
        }
        translatedView?.let(text::addView)
        message?.let {
            text.addView(textView(context.getString(it), 14f).apply { setPadding(0, context.dp(12), 0, 0) })
        }
        if (onRetry != null) text.addView(actionButton(R.string.translation_retry, onRetry))
        val controls = onAddToAnki?.let { add ->
            val button = ankiButton {
                ankiControls?.let { controls ->
                    controls.button.isEnabled = false
                    controls.button.setText(R.string.anki_adding)
                    controls.error.visibility = View.GONE
                    add()
                }
            }.apply { isEnabled = !waitingForHighlights }
            val error = textView("", 14f).apply {
                visibility = View.GONE
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            }
            text.addView(button)
            text.addView(error)
            AnkiControls(button, error)
        }
        val scroll = ScrollView(context).apply { addView(text) }
        popup.panel.addView(scroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        showCard(area, popup, translatedView, controls)
    }

    fun updateTranslationHighlights(highlights: List<TextRange>) {
        if (highlights.isNotEmpty()) translatedSentenceView?.let { view ->
            view.text = highlightedText(view.text.toString(), highlights)
        }
        ankiControls?.button?.isEnabled = true
    }

    fun showAnkiSaved() {
        val controls = ankiControls ?: return
        controls.button.isEnabled = false
        controls.button.setText(R.string.anki_added)
        startCloseCountdown()
    }

    fun showAnkiError(@StringRes message: Int) {
        ankiControls?.let { controls ->
            controls.button.setText(R.string.anki_add)
            controls.button.isEnabled = true
            controls.error.setText(message)
            controls.error.visibility = View.VISIBLE
        }
    }

    private fun startCloseCountdown() {
        val popup = card ?: return
        stopCloseCountdown()
        setCloseSeconds(popup.closeButton, CLOSE_SECONDS)
        closeCountdown = object : CountDownTimer(CLOSE_SECONDS * 1000L, 1000L) {
            override fun onTick(millisUntilFinished: Long) {
                val seconds = ((millisUntilFinished + 999L) / 1000L).toInt()
                setCloseSeconds(popup.closeButton, seconds)
            }

            override fun onFinish() {
                closeCountdown = null
                if (isAttachedToWindow && card === popup) onCancel()
            }
        }.start()
    }

    private fun stopCloseCountdown() {
        closeCountdown?.cancel()
        closeCountdown = null
    }

    private fun onClosePressed() {
        if (closeCountdown == null) {
            onCancel()
        } else {
            stopCloseCountdown()
            card?.closeButton?.let { setCloseSeconds(it, null) }
        }
    }

    private fun setCloseSeconds(button: Button, seconds: Int?) {
        val label = if (seconds == null) {
            context.getString(R.string.close)
        } else {
            context.getString(R.string.close_countdown, seconds)
        }
        if (button.text == label) return
        button.text = label
        button.isActivated = seconds != null
        button.contentDescription = if (seconds == null) {
            context.getString(R.string.close_result)
        } else {
            context.getString(R.string.close_countdown_action, label)
        }
    }

    private fun highlightedText(text: String, ranges: List<TextRange>): CharSequence {
        if (ranges.isEmpty()) return text
        return SpannableString(text).apply {
            ranges.filter { it.isValidFor(text) }.forEach { range ->
                setSpan(StyleSpan(Typeface.BOLD), range.start, range.endExclusive, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                val background = object : CharacterStyle(), UpdateAppearance {
                    override fun updateDrawState(textPaint: TextPaint) {
                        textPaint.bgColor = palette.highlight
                    }
                }
                setSpan(background, range.start, range.endExclusive, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
    }

    fun showStatus(area: PixelRect, @StringRes message: Int, onRetry: (() -> Unit)? = null) {
        val popup = contextCard(message)
        if (onRetry != null) {
            popup.panel.addView(actionButton(R.string.select_again, onRetry))
        }
        showCard(area, popup)
    }

    fun clearCard() {
        stopCloseCountdown()
        card?.panel?.let(::removeView)
        card = null
        translatedSentenceView = null
        ankiControls = null
        selectedArea = null
        dismissOnUp = false
        requestFocus()
    }

    private fun showCard(
        area: PixelRect,
        popup: Popup,
        translatedView: TextView? = null,
        controls: AnkiControls? = null,
    ) {
        stopCloseCountdown()
        card?.panel?.let(::removeView)
        selectedArea = area
        card = popup
        translatedSentenceView = translatedView
        ankiControls = controls
        border = null
        stylePopup(popup)
        addView(popup.panel, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val panel = card?.panel ?: return
        val area = popupArea(measuredWidth, measuredHeight)
        panel.measure(
            MeasureSpec.makeMeasureSpec(minOf(context.dp(420), area.width), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(area.height, MeasureSpec.AT_MOST),
        )
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val panel = card?.panel ?: return
        val width = panel.measuredWidth
        val height = panel.measuredHeight
        val (x, y) = placePopup(
            checkNotNull(selectedArea),
            width,
            height,
            popupArea(right - left, bottom - top),
            context.dp(8),
        )
        panel.layout(x, y, x + width, y + height)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        frame?.let { canvas.drawBitmap(it, null, frameBounds, null) }

        val selection = border ?: return
        paint.style = Paint.Style.STROKE
        paint.color = Color.WHITE
        paint.strokeWidth = context.dp(4).toFloat()
        canvas.drawBorder(selection)
        paint.color = Color.BLACK
        paint.strokeWidth = context.dp(2).toFloat()
        canvas.drawBorder(selection)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (card != null) {
            // The card handles its own touches. Keep outside gestures here until they end.
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> dismissOnUp = true
                MotionEvent.ACTION_UP -> {
                    if (dismissOnUp) performClick()
                    dismissOnUp = false
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> dismissOnUp = false
            }
        } else if (frame != null) {
            handleSelection(event)
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        if (card == null) return false
        post { if (isAttachedToWindow) onCancel() }
        return true
    }

    private fun handleSelection(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.x
                startY = event.y
                selecting = true
            }
            MotionEvent.ACTION_MOVE -> if (selecting) {
                val next = selectionAt(event, 1)
                if (border != next) {
                    border = next
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> if (selecting) {
                selecting = false
                border = null
                invalidate()
                selectionAt(event, context.dp(8))?.let { area ->
                    onSelect(SelectedArea(area, area.translated(-frameBounds.left, -frameBounds.top)))
                }
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                selecting = false
                border = null
                invalidate()
            }
        }
    }

    private fun selectionAt(event: MotionEvent, minimum: Int): PixelRect? {
        val bounds = PixelRect(
            frameBounds.left.coerceIn(0, width),
            frameBounds.top.coerceIn(0, height),
            frameBounds.right.coerceIn(0, width),
            frameBounds.bottom.coerceIn(0, height),
        )
        return selectionFromDrag(startX, startY, event.x, event.y, bounds, minimum)
    }

    private fun Canvas.drawBorder(area: PixelRect) {
        drawRect(area.left.toFloat(), area.top.toFloat(), area.right.toFloat(), area.bottom.toFloat(), paint)
    }

    private fun popupArea(width: Int, height: Int): PixelRect {
        val insets = safeInsets?.getInsets(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
        )
        val margin = context.dp(12)
        val left = (margin + (insets?.left ?: 0)).coerceAtMost(width)
        val top = (margin + (insets?.top ?: 0)).coerceAtMost(height)
        return PixelRect(
            left,
            top,
            (width - margin - (insets?.right ?: 0)).coerceAtLeast(left),
            (height - margin - (insets?.bottom ?: 0)).coerceAtLeast(top),
        )
    }

    fun updatePalette(palette: ReaderPalette) {
        this.palette = palette
        card?.let(::stylePopup)
    }

    private fun stylePopup(popup: Popup) {
        popup.panel.background = GradientDrawable().apply {
            setColor(palette.surface)
            setStroke(context.dp(2), palette.text)
            cornerRadius = context.dp(8).toFloat()
        }
        stylePopupView(popup.panel, popup.closeButton)
    }

    private fun stylePopupView(view: View, closeButton: Button) {
        when (view) {
            is Button -> stylePopupButton(view, closeButton)
            is TextView -> {
                view.setTextColor(palette.text)
                view.invalidate()
            }
            is ViewGroup -> {
                for (index in 0 until view.childCount) stylePopupView(view.getChildAt(index), closeButton)
            }
        }
    }

    private fun stylePopupButton(button: Button, closeButton: Button) {
        button.backgroundTintList = null
        if (button === ankiControls?.button) {
            val states = arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf())
            val colors = ColorStateList(states, intArrayOf(palette.highlight, palette.text))
            button.background = roundedButton(colors, ColorUtils.setAlphaComponent(palette.surface, 48))
            button.setTextColor(ColorStateList(states, intArrayOf(palette.secondaryText, palette.surface)))
        } else {
            val colors = if (button === closeButton) {
                ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_activated), intArrayOf()),
                    intArrayOf(palette.highlight, Color.TRANSPARENT),
                )
            } else {
                ColorStateList.valueOf(Color.TRANSPARENT)
            }
            button.background = roundedButton(colors, ColorUtils.setAlphaComponent(palette.text, 32))
            button.setTextColor(palette.text)
        }
    }

    private fun contextCard(@StringRes title: Int): Popup {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(16), context.dp(4), context.dp(16), context.dp(16))
            isClickable = true
        }
        val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        val heading = textView(context.getString(title), 14f, bold = true).apply {
            isAccessibilityHeading = true
        }
        header.addView(heading, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val close = actionButton(R.string.close, ::onClosePressed).apply {
            contentDescription = context.getString(R.string.close_result)
            minWidth = context.dp(112)
        }
        header.addView(close)
        card.addView(header, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        return Popup(card, close)
    }

    private fun ankiButton(onClick: () -> Unit): Button = actionButton(R.string.anki_add, onClick).apply {
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(12)
        }
    }

    private fun roundedButton(fill: ColorStateList, ripple: Int): RippleDrawable {
        val shape = GradientDrawable().apply {
            cornerRadius = context.dp(6).toFloat()
            setColor(fill)
        }
        val mask = GradientDrawable().apply {
            cornerRadius = context.dp(6).toFloat()
            setColor(Color.WHITE)
        }
        return RippleDrawable(ColorStateList.valueOf(ripple), shape, mask)
    }

    private fun actionButton(@StringRes label: Int, onClick: () -> Unit) =
        Button(context, null, android.R.attr.borderlessButtonStyle).apply {
            text = context.getString(label)
            isAllCaps = false
            minHeight = context.dp(48)
            setOnClickListener { onClick() }
        }

    private fun textView(value: CharSequence, size: Float, bold: Boolean = false) =
        TextView(context).apply {
            text = value
            textSize = size
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private companion object {
        const val CLOSE_SECONDS = 3
    }
}
