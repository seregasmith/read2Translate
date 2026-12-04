package com.smith.read2translate

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toDrawable
import androidx.core.net.toUri
import kotlinx.coroutines.flow.MutableStateFlow

internal enum class AssistantPhase { STOPPED, STARTING, RUNNING }

internal data class AssistantStatus(val phase: AssistantPhase, @get:StringRes val message: Int) {
    companion object {
        val current = MutableStateFlow(AssistantStatus(AssistantPhase.STOPPED, R.string.status_stopped))

        fun stopped(@StringRes message: Int = R.string.status_stopped) {
            current.value = AssistantStatus(AssistantPhase.STOPPED, message)
        }
    }
}

class SettingsActivity : ComponentActivity() {
    private var canShowOverlay by mutableStateOf(false)
    private var canShowNotification by mutableStateOf(true)
    private var requestingProjection by mutableStateOf(false)
    private var resumeCount by mutableIntStateOf(0)

    private val manageOverlay = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        refreshPermissions()
    }

    private val requestNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        refreshPermissions()
    }

    private val requestProjection = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        requestingProjection = false
        val consent = result.data
        when {
            AssistantStatus.current.value.phase != AssistantPhase.STOPPED -> Unit
            result.resultCode != Activity.RESULT_OK || consent == null ->
                AssistantStatus.stopped(R.string.consent_denied)
            !Settings.canDrawOverlays(this) ->
                AssistantStatus.stopped(R.string.overlay_required)
            else -> {
                AssistantStatus.current.value = AssistantStatus(AssistantPhase.STARTING, R.string.status_starting)
                try {
                    startForegroundService(ReadingAssistantService.startIntent(this, consent))
                } catch (_: RuntimeException) {
                    AssistantStatus.stopped(R.string.projection_error)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestingProjection = savedInstanceState?.getBoolean("requestingProjection") ?: false
        val appearanceSettings = AppearanceSettings(applicationContext)
        val initialAppearance = appearanceSettings.read()
        applyWindowTheme(initialAppearance.theme.isDark(resources.configuration.isNightMode()))
        refreshPermissions()
        setContent {
            val status by AssistantStatus.current.collectAsState()
            var appearance by remember { mutableStateOf(initialAppearance) }
            val dark = appearance.theme.isDark(isSystemInDarkTheme())
            val colors = remember(dark) { appearanceColorScheme(dark) }

            LaunchedEffect(dark) {
                applyWindowTheme(dark)
            }

            MaterialTheme(colorScheme = colors) {
                Surface(Modifier.fillMaxSize(), color = colors.surface) {
                    Column(
                        Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
                        Text(stringResource(R.string.assistant_settings), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(status.message))
                        if (!canShowOverlay) {
                            if (status.message != R.string.overlay_required) {
                                Text(stringResource(R.string.overlay_required))
                            }
                            OutlinedButton(onClick = ::openOverlaySettings) {
                                Text(stringResource(R.string.open_overlay_settings))
                            }
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !canShowNotification) {
                            OutlinedButton(onClick = {
                                requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }) {
                                Text(stringResource(R.string.allow_notifications))
                            }
                        }
                        if (status.phase == AssistantPhase.STOPPED) {
                            Button(
                                onClick = ::startConsent,
                                enabled = canShowOverlay && !requestingProjection,
                            ) {
                                Text(stringResource(R.string.start_assistant))
                            }
                        } else {
                            Button(
                                onClick = { stopService(Intent(this@SettingsActivity, ReadingAssistantService::class.java)) },
                                enabled = status.phase == AssistantPhase.RUNNING,
                            ) {
                                Text(stringResource(R.string.stop_assistant))
                            }
                        }
                        Text(stringResource(R.string.reading_info), style = MaterialTheme.typography.bodyMedium)
                        AppearanceControls(appearance) { updated ->
                            appearanceSettings.save(updated)
                            appearance = updated
                        }
                        TranslationSettings()
                        AnkiSettings(resumeCount)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPermissions()
        resumeCount++
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("requestingProjection", requestingProjection)
        super.onSaveInstanceState(outState)
    }

    private fun applyWindowTheme(dark: Boolean) {
        val surface = ReaderPalette.forTheme(dark).surface
        val systemBars = if (dark) SystemBarStyle.dark(surface) else SystemBarStyle.light(surface, surface)
        enableEdgeToEdge(statusBarStyle = systemBars, navigationBarStyle = systemBars)
        window.setBackgroundDrawable(surface.toDrawable())
    }

    private fun refreshPermissions() {
        canShowOverlay = Settings.canDrawOverlays(this)
        canShowNotification = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    private fun openOverlaySettings() {
        try {
            manageOverlay.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:$packageName".toUri()))
        } catch (_: android.content.ActivityNotFoundException) {
            AssistantStatus.stopped(R.string.overlay_settings_unavailable)
        }
    }

    private fun startConsent() {
        if (requestingProjection || AssistantStatus.current.value.phase != AssistantPhase.STOPPED) return
        refreshPermissions()
        if (!canShowOverlay) return

        val manager = getSystemService(MediaProjectionManager::class.java)
        try {
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
            } else {
                manager.createScreenCaptureIntent()
            }
            requestingProjection = true
            requestProjection.launch(intent)
        } catch (_: RuntimeException) {
            requestingProjection = false
            AssistantStatus.stopped(R.string.projection_error)
        }
    }
}

private fun appearanceColorScheme(dark: Boolean): ColorScheme {
    val palette = ReaderPalette.forTheme(dark)
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val surface = Color(palette.surface)
    val text = Color(palette.text)
    val highlight = Color(palette.highlight)
    val secondaryText = Color(palette.secondaryText)
    return base.copy(
        primary = text,
        onPrimary = surface,
        primaryContainer = highlight,
        onPrimaryContainer = text,
        secondary = secondaryText,
        onSecondary = surface,
        secondaryContainer = highlight,
        onSecondaryContainer = text,
        surface = surface,
        onSurface = text,
        onSurfaceVariant = secondaryText,
        background = surface,
        onBackground = text,
        outline = secondaryText,
        outlineVariant = highlight,
        surfaceTint = Color.Transparent,
        surfaceContainer = highlight,
        surfaceContainerHigh = highlight,
    )
}
