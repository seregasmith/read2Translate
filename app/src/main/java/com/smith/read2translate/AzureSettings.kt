package com.smith.read2translate

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun AzureSettings() {
    val context = LocalContext.current.applicationContext
    val store = remember(context) { AzureCredentialStore(context) }
    val scope = rememberCoroutineScope()
    var savedRegion by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }

    LaunchedEffect(store) {
        val state = withContext(Dispatchers.IO) { runCatching { store.savedRegion() } }
        savedRegion = state.getOrNull()
        error = state.isFailure
        loaded = true
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.azure_data_use), style = MaterialTheme.typography.bodyMedium)
        if (savedRegion != null) Text(stringResource(R.string.azure_key_saved))
        if (error) Text(stringResource(R.string.translation_key_storage_error), color = MaterialTheme.colorScheme.error)

        OutlinedButton(onClick = { editing = true }, enabled = loaded && !working) {
            Text(stringResource(if (savedRegion == null) R.string.translation_add_key else R.string.translation_replace_key))
        }
        if (savedRegion != null || error) {
            TextButton(
                enabled = loaded && !working,
                onClick = {
                    working = true
                    scope.launch {
                        val removed = withContext(Dispatchers.IO) { runCatching { store.remove() } }
                        if (removed.isSuccess) savedRegion = null
                        error = removed.isFailure
                        working = false
                    }
                },
            ) {
                Text(stringResource(R.string.translation_remove_key))
            }
        }
    }

    if (editing) {
        var key by remember { mutableStateOf("") }
        var region by remember { mutableStateOf(savedRegion.orEmpty()) }
        var saveFailed by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!working) editing = false },
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            title = { Text(stringResource(R.string.azure_key_dialog)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = key,
                        onValueChange = { key = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.translation_api_key)) },
                        enabled = !working,
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                    )
                    OutlinedTextField(
                        value = region,
                        onValueChange = { region = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.azure_region)) },
                        supportingText = { Text(stringResource(R.string.azure_region_help)) },
                        enabled = !working,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                    )
                    if (saveFailed) {
                        Text(stringResource(R.string.translation_key_storage_error), color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !working && EncryptedTranslationKeyStore.validKey(key.trim()) &&
                        AzureCredentialStore.validRegion(region.trim().lowercase()),
                    onClick = {
                        val entered = key.trim()
                        val selectedRegion = region.trim().lowercase().takeUnless { it == "global" }.orEmpty()
                        working = true
                        scope.launch {
                            val saved = withContext(Dispatchers.IO) { runCatching { store.save(entered, selectedRegion) } }
                            if (saved.isSuccess) {
                                savedRegion = selectedRegion
                                key = ""
                                editing = false
                                error = false
                            }
                            saveFailed = saved.isFailure
                            working = false
                        }
                    },
                ) { Text(stringResource(R.string.translation_save_key)) }
            },
            dismissButton = {
                TextButton(enabled = !working, onClick = { editing = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}
