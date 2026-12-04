package com.smith.read2translate

import android.app.Activity
import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.media.projection.MediaProjectionManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Display
import android.widget.Toast
import androidx.annotation.StringRes
import com.smith.read2translate.core.PixelRect
import com.smith.read2translate.core.ReadingContext
import com.smith.read2translate.core.RecognizedBlock
import com.smith.read2translate.core.TextSelection
import com.smith.read2translate.core.Translation
import com.smith.read2translate.core.TranslationProvider
import com.smith.read2translate.core.ankiSentenceCard
import com.smith.read2translate.core.resolveSelection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ReadingAssistantService : Service() {
    private enum class Phase { INACTIVE, READY, CAPTURING, SELECTING, READING, TRANSLATING, RESULT }

    private class Recognition {
        var result: Result<List<RecognizedBlock>>? = null
        var selection: SelectedArea? = null
    }

    private val main = Handler(Looper.getMainLooper())
    private val translationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var translationJob: Job? = null
    private var phase = Phase.INACTIVE
    private var capture: ProjectionCapture? = null
    private var ocr: LatinOcr? = null
    private var recognition: Recognition? = null
    private var spec: DisplaySpec? = null
    private var contentSize: Pair<Int, Int>? = null
    private var foreground = false

    private lateinit var overlays: OverlayController
    private lateinit var displays: DisplayManager
    private lateinit var appOps: AppOpsManager
    private lateinit var providers: TranslationProviderSettings
    private lateinit var ankiCards: AnkiDroidCards
    private lateinit var appearanceSettings: AppearanceSettings

    private val appearanceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        updateAppearance(resources.configuration)
    }

    private val prepareTimeout = Runnable { restoreButton(R.string.capture_error) }
    private val requestFrame = Runnable { captureFrame() }
    private val recognitionTimeout = Runnable {
        recognition?.let { operation ->
            closeOcr()
            completeRecognition(operation, Result.failure(IllegalStateException("OCR timed out")))
        }
    }
    private val checkContentSize = Runnable {
        if (phase != Phase.INACTIVE && !contentMatchesDisplay()) {
            endSession(R.string.full_display_required)
        }
    }

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF && phase != Phase.INACTIVE) {
                endSession(R.string.projection_ended)
            }
        }
    }

    private val permissionWatcher = AppOpsManager.OnOpChangedListener { _, _ ->
        main.post {
            if (phase != Phase.INACTIVE && !Settings.canDrawOverlays(this)) {
                endSession(R.string.overlay_required)
            }
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY && phase != Phase.INACTIVE) {
                endSession(R.string.projection_ended)
            }
        }
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY) updateDisplay()
        }
    }

    override fun onCreate() {
        super.onCreate()
        displays = getSystemService(DisplayManager::class.java)
        appOps = getSystemService(AppOpsManager::class.java)
        providers = TranslationProviderSettings(this)
        ankiCards = AnkiDroidCards(applicationContext)
        appearanceSettings = AppearanceSettings(applicationContext)
        appearanceSettings.register(appearanceListener)
        displays.registerDisplayListener(displayListener, main)
        appOps.startWatchingMode(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, packageName, permissionWatcher)
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenOff, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(screenOff, filter)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when {
            intent?.action == ACTION_STOP -> endSession()
            phase != Phase.INACTIVE -> Unit
            intent?.action == ACTION_START -> startSession(intent)
            else -> endSession()
        }
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateDisplay()
        updateAppearance(newConfig)
    }

    override fun onDestroy() {
        val wasActive = AssistantStatus.current.value.phase != AssistantPhase.STOPPED
        appearanceSettings.unregister(appearanceListener)
        releaseSession()
        translationScope.cancel()
        CoroutineScope(Dispatchers.IO).launch { LocalTranslationRuntime.release() }
        unregisterReceiver(screenOff)
        appOps.stopWatchingMode(permissionWatcher)
        displays.unregisterDisplayListener(displayListener)
        if (wasActive) AssistantStatus.stopped()
        super.onDestroy()
    }

    private fun startSession(intent: Intent) {
        val consent = consentFrom(intent)
        when {
            !Settings.canDrawOverlays(this) -> endSession(R.string.overlay_required)
            consent == null -> endSession(R.string.consent_denied)
            else -> try {
                startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
                foreground = true
                val manager = getSystemService(MediaProjectionManager::class.java)
                val defaultDisplay = checkNotNull(displays.getDisplay(Display.DEFAULT_DISPLAY))
                overlays = OverlayController(this, defaultDisplay, appearanceSettings.read(), ::beginOperation)
                val display = readDisplaySpec()
                val projection = checkNotNull(manager.getMediaProjection(Activity.RESULT_OK, consent))
                val source = ProjectionCapture(
                    projection,
                    main,
                    onStopped = { endSession(R.string.projection_ended) },
                    onContentResized = ::onContentResized,
                )
                capture = source
                source.open(display)
                spec = display
                overlays.showButton()
                phase = Phase.READY
                AssistantStatus.current.value = AssistantStatus(AssistantPhase.RUNNING, R.string.status_running)
            } catch (_: RuntimeException) {
                endSession(
                    if (Settings.canDrawOverlays(this)) R.string.projection_error else R.string.overlay_required,
                )
            }
        }
    }

    private fun beginOperation() {
        if (phase != Phase.READY) return
        if (!Settings.canDrawOverlays(this)) {
            endSession(R.string.overlay_required)
            return
        }
        phase = Phase.CAPTURING
        try {
            overlays.hideButton()
            overlays.showInteraction(
                onReady = {
                    if (phase == Phase.CAPTURING) {
                        main.removeCallbacks(prepareTimeout)
                        // Give the display time to present the frame after the button window was removed.
                        main.postDelayed(requestFrame, FRAME_SETTLE_MS)
                    }
                },
                onSelect = ::onSelection,
                onCancel = { restoreButton() },
            )
            main.postDelayed(prepareTimeout, PREPARE_TIMEOUT_MS)
        } catch (_: RuntimeException) {
            endSession(if (Settings.canDrawOverlays(this)) R.string.projection_ended else R.string.overlay_required)
        }
    }

    private fun captureFrame() {
        if (phase != Phase.CAPTURING) return
        updateDisplay()
        if (phase != Phase.CAPTURING) return
        val expected = checkNotNull(spec)
        try {
            checkNotNull(capture).capture(expected) { frame -> onFrame(expected, frame) }
        } catch (_: RuntimeException) {
            restoreButton(R.string.capture_error)
        }
    }

    private fun onFrame(expected: DisplaySpec, frame: Bitmap?) {
        updateDisplay()
        if (phase != Phase.CAPTURING || spec != expected) {
            frame?.recycle()
            return
        }
        if (frame == null || !contentMatchesDisplay() || frame.width != expected.width || frame.height != expected.height) {
            frame?.recycle()
            restoreButton(R.string.capture_error)
            return
        }
        checkNotNull(overlays.interaction).showFrame(frame)
        phase = Phase.SELECTING

        val operation = Recognition()
        recognition = operation
        main.postDelayed(recognitionTimeout, RECOGNITION_TIMEOUT_MS)
        try {
            val engine = ocr ?: LatinOcr().also { ocr = it }
            engine.recognize(frame) { completeRecognition(operation, it) }
        } catch (error: RuntimeException) {
            closeOcr()
            completeRecognition(operation, Result.failure(error))
        }
    }

    private fun onSelection(area: SelectedArea) {
        if (phase != Phase.SELECTING) return
        val operation = recognition ?: return
        operation.selection = area
        phase = Phase.READING
        if (operation.result == null) {
            checkNotNull(overlays.interaction).showStatus(area.overlay, R.string.reading_text)
        } else {
            showRecognition(operation, area)
        }
    }

    private fun completeRecognition(operation: Recognition, result: Result<List<RecognizedBlock>>) {
        if (recognition !== operation || operation.result != null) return
        main.removeCallbacks(recognitionTimeout)
        operation.result = result
        operation.selection?.let { showRecognition(operation, it) }
    }

    private fun showRecognition(operation: Recognition, area: SelectedArea) {
        val overlay = checkNotNull(overlays.interaction)
        val blocks = operation.result?.getOrNull()
        phase = Phase.RESULT
        if (blocks == null) {
            recognition = null
            overlay.showStatus(area.overlay, R.string.ocr_failed)
            return
        }
        when (val result = resolveSelection(blocks, area.image)) {
            is TextSelection.Found -> {
                recognition = null
                translate(area.overlay, result.context)
            }
            TextSelection.NoText -> {
                overlay.showStatus(area.overlay, R.string.ocr_empty) { selectAgain(operation) }
            }
            TextSelection.Ambiguous -> {
                overlay.showStatus(area.overlay, R.string.ocr_ambiguous) { selectAgain(operation) }
            }
        }
    }

    private fun translate(area: PixelRect, context: ReadingContext) {
        if (phase != Phase.RESULT) return
        val overlay = checkNotNull(overlays.interaction)
        phase = Phase.TRANSLATING
        overlay.showResult(area, context, message = R.string.translation_in_progress)
        translationJob = translationScope.launch {
            val prepared = try {
                val selection = withContext(Dispatchers.IO) { providers.selection() }
                val online: (suspend () -> TranslationProvider)? =
                    selection.online?.takeIf { hasInternet() }?.let { kind ->
                        {
                            providers.load(kind) ?: throw TranslationException(TranslationProblem.ONLINE_SETUP)
                        }
                    }
                val offline: (suspend () -> TranslationProvider?)? = selection.offline?.let { kind ->
                    { providers.load(kind) }
                }
                prepareTranslationWithFallback(context, online, offline) {
                    overlay.showResult(area, context, message = R.string.translation_offline_in_progress)
                }
            } catch (error: TranslationException) {
                phase = Phase.RESULT
                showTranslationError(overlay, area, context, error.problem)
                return@launch
            }

            ensureActive()
            phase = Phase.RESULT
            var translation = prepared.translation
            val findHighlights = prepared.findHighlights
            val addToAnki: (() -> Unit)? = ankiCards.selectedDeckId?.let {
                { saveToAnki(overlay, context, translation) }
            }
            overlay.showResult(
                area,
                context,
                translation = translation,
                onAddToAnki = addToAnki,
                waitingForHighlights = findHighlights != null,
            )
            if (findHighlights != null) {
                val highlights = findHighlights()
                ensureActive()
                translation = translation.copy(highlights = highlights)
                overlay.updateTranslationHighlights(highlights)
            }
        }
    }

    private fun saveToAnki(overlay: InteractionOverlay, context: ReadingContext, translation: Translation) {
        translationScope.launch {
            val result = withContext(Dispatchers.IO) { ankiCards.add(ankiSentenceCard(context, translation)) }
            if (!::overlays.isInitialized || overlays.interaction !== overlay) return@launch
            val error = when (result) {
                AnkiSaveResult.ADDED -> null
                AnkiSaveResult.SETUP_REQUIRED -> R.string.anki_setup_required
                AnkiSaveResult.PERMISSION_REQUIRED -> R.string.anki_permission_required
                AnkiSaveResult.DECK_MISSING -> R.string.anki_deck_missing
                AnkiSaveResult.NOTE_TYPE_CHANGED -> R.string.anki_note_type_changed
                AnkiSaveResult.FAILED -> R.string.anki_save_failed
            }
            if (error == null) overlay.showAnkiSaved() else overlay.showAnkiError(error)
        }
    }

    private fun hasInternet(): Boolean {
        val manager = getSystemService(ConnectivityManager::class.java)
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun showTranslationError(
        overlay: InteractionOverlay,
        area: PixelRect,
        context: ReadingContext,
        problem: TranslationProblem,
    ) {
        val message = when (problem) {
            TranslationProblem.KEY -> R.string.translation_key_rejected
            TranslationProblem.QUOTA -> R.string.translation_quota
            TranslationProblem.THROTTLED -> R.string.translation_throttled
            TranslationProblem.NETWORK -> R.string.translation_network
            TranslationProblem.SERVER -> R.string.translation_server
            TranslationProblem.REPLY -> R.string.translation_reply
            TranslationProblem.ONLINE_INPUT -> R.string.translation_input_error
            TranslationProblem.ONLINE_SETUP -> R.string.translation_online_setup
            TranslationProblem.ONLINE_STORAGE -> R.string.translation_key_storage_error
            TranslationProblem.LOCAL_MODEL_NEEDED -> R.string.offline_model_needed
            TranslationProblem.LOCAL_STORAGE -> R.string.nllb_storage_error
            TranslationProblem.UNAVAILABLE -> R.string.translation_unavailable
            TranslationProblem.LOCAL_MODEL -> R.string.nllb_model_error
            TranslationProblem.LOCAL_INPUT -> R.string.nllb_input_error
        }
        val retry = when (problem) {
            TranslationProblem.THROTTLED, TranslationProblem.NETWORK, TranslationProblem.SERVER ->
                { { translate(area, context) } }
            else -> null
        }
        overlay.showResult(area, context, message = message, onRetry = retry)
    }

    private fun selectAgain(operation: Recognition) {
        if (phase != Phase.RESULT || recognition !== operation) return
        operation.selection = null
        phase = Phase.SELECTING
        checkNotNull(overlays.interaction).clearCard()
    }

    private fun closeOcr() {
        runCatching { ocr?.close() }
        ocr = null
    }

    private fun restoreButton(@StringRes message: Int? = null) {
        if (phase == Phase.INACTIVE || phase == Phase.READY) return
        try {
            discardOperation()
            phase = Phase.READY
            overlays.showButton()
            message?.let { Toast.makeText(this, it, Toast.LENGTH_SHORT).show() }
        } catch (_: RuntimeException) {
            endSession(if (Settings.canDrawOverlays(this)) R.string.projection_ended else R.string.overlay_required)
        }
    }

    private fun discardOperation() {
        translationJob?.cancel()
        translationJob = null
        val pending = recognition
        recognition = null
        main.removeCallbacks(recognitionTimeout)
        if (pending != null && pending.result == null) closeOcr()
        main.removeCallbacks(prepareTimeout)
        main.removeCallbacks(requestFrame)
        capture?.cancel()
        overlays.hideInteraction()
    }

    private fun readDisplaySpec(): DisplaySpec {
        val display = checkNotNull(displays.getDisplay(Display.DEFAULT_DISPLAY))
        return overlays.displaySpec(display.rotation)
    }

    private fun updateAppearance(configuration: Configuration) {
        if (phase == Phase.INACTIVE) return
        try {
            overlays.updateAppearance(appearanceSettings.read(), configuration.isNightMode())
        } catch (_: RuntimeException) {
            endSession(if (Settings.canDrawOverlays(this)) R.string.projection_ended else R.string.overlay_required)
        }
    }

    private fun updateDisplay() {
        if (phase == Phase.INACTIVE) return
        try {
            val current = readDisplaySpec()
            if (current != spec) {
                discardOperation()
                spec = current
                contentSize = null
                checkNotNull(capture).resize(current)
                phase = Phase.READY
                overlays.showButton()
                overlays.refreshButtonPosition()
            }
        } catch (_: RuntimeException) {
            endSession(if (Settings.canDrawOverlays(this)) R.string.projection_ended else R.string.overlay_required)
        }
    }

    private fun onContentResized(width: Int, height: Int) {
        updateDisplay()
        if (phase == Phase.INACTIVE) return
        contentSize = width to height
        main.removeCallbacks(checkContentSize)
        if (!contentMatchesDisplay()) {
            // The content and default-display callbacks can arrive in either order during rotation.
            main.postDelayed(checkContentSize, RESIZE_SETTLE_MS)
        }
    }

    private fun contentMatchesDisplay(): Boolean {
        val reported = contentSize ?: return true
        val current = spec ?: return false
        return reported.first == current.width && reported.second == current.height
    }

    private fun endSession(@StringRes message: Int = R.string.status_stopped) {
        releaseSession()
        AssistantStatus.stopped(message)
        stopSelf()
    }

    private fun releaseSession() {
        phase = Phase.INACTIVE
        main.removeCallbacks(checkContentSize)
        if (::overlays.isInitialized) {
            runCatching { discardOperation() }
            runCatching { overlays.hideButton() }
        }
        capture?.close()
        capture = null
        closeOcr()
        spec = null
        contentSize = null
        if (foreground) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            foreground = false
        }
    }

    @Suppress("DEPRECATION")
    private fun consentFrom(intent: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_CONSENT, Intent::class.java)
        } else {
            intent.getParcelableExtra(EXTRA_CONSENT)
        }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW),
        )
        val settings = PendingIntent.getActivity(
            this, 0,
            Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 0, Intent(this, ReadingAssistantService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_assistant)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.notification_text))
            .setContentIntent(settings)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.stop_assistant), stop).build())
            .build()
    }

    companion object {
        private const val ACTION_START = "com.smith.read2translate.START"
        private const val ACTION_STOP = "com.smith.read2translate.STOP"
        private const val EXTRA_CONSENT = "projection_consent"
        private const val CHANNEL_ID = "reading_assistant"
        private const val NOTIFICATION_ID = 1
        private const val FRAME_SETTLE_MS = 64L
        private const val PREPARE_TIMEOUT_MS = 2_000L
        private const val RECOGNITION_TIMEOUT_MS = 15_000L
        private const val RESIZE_SETTLE_MS = 300L

        internal fun startIntent(context: Context, consent: Intent) =
            Intent(context, ReadingAssistantService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_CONSENT, consent)
    }
}
