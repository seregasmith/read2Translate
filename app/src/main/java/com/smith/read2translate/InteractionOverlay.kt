package com.smith.read2translate

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.Spannable
import android.text.SpannableString
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.annotation.StringRes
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
    private val onReady: () -> Unit,
    private val onSelect: (SelectedArea) -> Unit,
    private val onCancel: () -> Unit,
) : FrameLayout(context) {
    private data class AnkiControls(val button: Button, val message: TextView)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val frameBounds = Rect()
    private var frame: Bitmap? = null
    private var card: View? = null
    private var translatedSentenceView: TextView? = null
    private var ankiControls: AnkiControls? = null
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
        val panel = contextCard(if (translation == null) R.string.recognized_text else R.string.translation_result)
        val sentence = highlightedText(result.sentence, listOf(result.target))

        val text = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val translatedTarget = translation?.target
        text.addView(textView(result.targetText, if (translatedTarget == null) 24f else 18f, bold = translatedTarget == null))
        translatedTarget?.let { text.addView(textView(it, 24f, bold = true)) }
        text.addView(textView(sentence, 16f).apply { setPadding(0, context.dp(12), 0, 0) })
        val translatedView = translation?.let {
            val translated = highlightedText(it.sentence, it.highlights, highContrast = true)
            textView(translated, 16f).apply { setPadding(0, context.dp(8), 0, 0) }
        }
        translatedView?.let(text::addView)
        message?.let {
            text.addView(textView(context.getString(it), 14f).apply { setPadding(0, context.dp(12), 0, 0) })
        }
        if (onRetry != null) text.addView(actionButton(R.string.translation_retry, onRetry))
        val controls = onAddToAnki?.let { add ->
            val button = actionButton(R.string.anki_add) {
                showAnkiStatus(R.string.anki_adding, allowSave = false)
                add()
            }.apply { isEnabled = !waitingForHighlights }
            val feedback = textView("", 14f).apply {
                visibility = View.GONE
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            }
            text.addView(button)
            text.addView(feedback)
            AnkiControls(button, feedback)
        }
        val scroll = ScrollView(context).apply { addView(text) }
        panel.addView(scroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        showCard(area, panel, translatedView)
        ankiControls = controls
    }

    fun updateTranslationHighlights(highlights: List<TextRange>) {
        if (highlights.isNotEmpty()) translatedSentenceView?.let { view ->
            view.text = highlightedText(view.text.toString(), highlights, highContrast = true)
        }
        ankiControls?.button?.isEnabled = true
    }

    fun showAnkiStatus(@StringRes message: Int, allowSave: Boolean) {
        ankiControls?.let { controls ->
            controls.button.isEnabled = allowSave
            controls.message.setText(message)
            controls.message.visibility = View.VISIBLE
        }
    }

    private fun highlightedText(
        text: String,
        ranges: List<TextRange>,
        highContrast: Boolean = false,
    ): CharSequence {
        if (ranges.isEmpty()) return text
        return SpannableString(text).apply {
            ranges.filter { it.isValidFor(text) }.forEach { range ->
                setSpan(StyleSpan(Typeface.BOLD), range.start, range.endExclusive, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                val background = if (highContrast) Color.BLACK else 0xFFE0E0E0.toInt()
                setSpan(BackgroundColorSpan(background), range.start, range.endExclusive, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (highContrast) {
                    setSpan(ForegroundColorSpan(Color.WHITE), range.start, range.endExclusive, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
        }
    }

    fun showStatus(area: PixelRect, @StringRes message: Int, onRetry: (() -> Unit)? = null) {
        val panel = contextCard(message)
        if (onRetry != null) {
            panel.addView(actionButton(R.string.select_again, onRetry))
        }
        showCard(area, panel)
    }

    fun clearCard() {
        card?.let(::removeView)
        card = null
        translatedSentenceView = null
        ankiControls = null
        selectedArea = null
        dismissOnUp = false
        requestFocus()
    }

    private fun showCard(area: PixelRect, panel: View, translatedView: TextView? = null) {
        card?.let(::removeView)
        selectedArea = area
        card = panel
        translatedSentenceView = translatedView
        ankiControls = null
        border = null
        addView(panel, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val panel = card ?: return
        val area = popupArea(measuredWidth, measuredHeight)
        panel.measure(
            MeasureSpec.makeMeasureSpec(minOf(context.dp(420), area.width), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(area.height, MeasureSpec.AT_MOST),
        )
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val panel = card ?: return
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

    private fun contextCard(@StringRes title: Int): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                setStroke(context.dp(2), Color.BLACK)
                cornerRadius = context.dp(8).toFloat()
            }
            setPadding(context.dp(16), context.dp(4), context.dp(16), context.dp(16))
            isClickable = true
        }
        val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        val heading = textView(context.getString(title), 14f, bold = true).apply {
            isAccessibilityHeading = true
        }
        header.addView(heading, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        header.addView(actionButton(R.string.close, onCancel).apply {
            contentDescription = context.getString(R.string.close_result)
        })
        card.addView(header, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        return card
    }

    private fun actionButton(@StringRes label: Int, onClick: () -> Unit) =
        Button(context, null, android.R.attr.borderlessButtonStyle).apply {
            text = context.getString(label)
            isAllCaps = false
            minHeight = context.dp(48)
            setTextColor(Color.BLACK)
            setOnClickListener { onClick() }
        }

    private fun textView(value: CharSequence, size: Float, bold: Boolean = false) =
        TextView(context).apply {
            text = value
            textSize = size
            setTextColor(Color.BLACK)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }
}
