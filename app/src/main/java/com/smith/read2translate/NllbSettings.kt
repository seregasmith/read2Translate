package com.smith.read2translate

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun TranslationSettings() {
    val context = LocalContext.current.applicationContext
    val settings = remember(context) { TranslationProviderSettings(context) }
    var selected by remember { mutableStateOf<TranslatorSelection?>(null) }

    LaunchedEffect(settings) {
        selected = withContext(Dispatchers.IO) { settings.selection() }
    }

    val selection = selected ?: return
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.online_translator), style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val choices = listOf(null, ProviderKind.MYMEMORY, ProviderKind.AZURE, ProviderKind.DEEPL)
                choices.forEach { option ->
                    FilterChip(
                        selected = selection.online == option,
                        onClick = {
                            settings.selectOnline(option)
                            selected = selection.copy(online = option)
                        },
                        label = { Text(stringResource(option?.label ?: R.string.translator_none)) },
                    )
                }
            }
            when (selection.online) {
                ProviderKind.DEEPL -> DeepLSettings()
                ProviderKind.AZURE -> AzureSettings()
                ProviderKind.MYMEMORY -> Text(
                    stringResource(R.string.mymemory_data_use),
                    style = MaterialTheme.typography.bodyMedium,
                )
                else -> Unit
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.offline_translator), style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(ProviderKind.OPUS, ProviderKind.NLLB_DISTILLED, ProviderKind.NLLB, null).forEach { option ->
                    FilterChip(
                        selected = selection.offline == option,
                        onClick = {
                            settings.selectOffline(option)
                            selected = selection.copy(offline = option)
                        },
                        label = { Text(stringResource(option?.label ?: R.string.translator_none)) },
                    )
                }
            }
            when (selection.offline) {
                ProviderKind.OPUS -> OpusSettings()
                ProviderKind.NLLB_DISTILLED -> NllbSettings(NllbCheckpoint.DISTILLED)
                ProviderKind.NLLB -> NllbSettings(NllbCheckpoint.FULL)
                else -> Unit
            }
        }
    }
}

@Composable
private fun NllbSettings(checkpoint: NllbCheckpoint) {
    val context = LocalContext.current.applicationContext
    val store = remember(context, checkpoint) { NllbModelStore(context, checkpoint) }
    ModelDownloadSettings(
        store = store,
        dataUse = checkpoint.dataUse,
        spaceNeeded = checkpoint.spaceNeeded,
    )
}

@Composable
private fun OpusSettings() {
    val context = LocalContext.current.applicationContext
    val store = remember(context) { OpusModelStore(context) }
    ModelDownloadSettings(
        store = store,
        dataUse = R.string.opus_data_use,
        spaceNeeded = R.string.opus_space_needed,
    )
}

@Composable
private fun ModelDownloadSettings(
    store: ModelDownload,
    @StringRes dataUse: Int,
    @StringRes spaceNeeded: Int,
) {
    val scope = rememberCoroutineScope()
    var state by remember(store) { mutableStateOf<ModelDownloadState?>(null) }
    var working by remember(store) { mutableStateOf(false) }

    LaunchedEffect(store, working) {
        if (working) return@LaunchedEffect
        while (true) {
            val current = withContext(Dispatchers.IO) { modelState { store.state() } }
            state = current
            when (current) {
                is ModelDownloadState.Downloading -> delay(750)
                ModelDownloadState.Verifying -> {
                    state = withContext(Dispatchers.IO) { modelState { store.finishDownload() } }
                    break
                }
                else -> break
            }
        }
    }

    fun changeModel(remove: Boolean) {
        working = true
        scope.launch {
            state = withContext(Dispatchers.IO) {
                modelState {
                    if (remove) store.cancelOrRemove() else store.start()
                }
            }
            working = false
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(dataUse), style = MaterialTheme.typography.bodyMedium)
        when (val current = state) {
            null -> Unit
            is ModelDownloadState.Downloading -> {
                Text(stringResource(R.string.nllb_download_progress, current.percent))
                TextButton(onClick = { changeModel(remove = true) }, enabled = !working) {
                    Text(stringResource(R.string.nllb_download_cancel))
                }
            }
            ModelDownloadState.Verifying -> Text(stringResource(R.string.nllb_verifying))
            ModelDownloadState.Ready -> {
                Text(stringResource(R.string.nllb_ready))
                TextButton(onClick = { changeModel(remove = true) }, enabled = !working) {
                    Text(stringResource(R.string.nllb_remove))
                }
            }
            ModelDownloadState.Missing, is ModelDownloadState.Failed -> {
                if (current is ModelDownloadState.Failed) {
                    val message = when (current.error) {
                        ModelDownloadError.DOWNLOAD -> R.string.nllb_download_failed
                        ModelDownloadError.INTEGRITY -> R.string.nllb_integrity_failed
                        ModelDownloadError.SPACE -> spaceNeeded
                        ModelDownloadError.STORAGE -> R.string.nllb_storage_error
                    }
                    Text(stringResource(message), color = MaterialTheme.colorScheme.error)
                }
                Button(onClick = { changeModel(remove = false) }, enabled = !working) {
                    Text(stringResource(R.string.nllb_download))
                }
            }
        }
    }
}

private inline fun modelState(action: () -> ModelDownloadState): ModelDownloadState = try {
    action()
} catch (error: RuntimeException) {
    if (error is kotlinx.coroutines.CancellationException) throw error
    ModelDownloadState.Failed(ModelDownloadError.STORAGE)
}
