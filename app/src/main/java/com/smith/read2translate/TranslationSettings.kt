package com.smith.read2translate

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
internal fun DeepLSettings() {
    val context = LocalContext.current.applicationContext
    val store = remember(context) { DeepLCredentialStore(context) }
    val scope = rememberCoroutineScope()
    var savedPlan by remember { mutableStateOf<DeepLPlan?>(null) }
    var editing by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }

    LaunchedEffect(store) {
        val state = withContext(Dispatchers.IO) { runCatching { store.savedPlan() } }
        savedPlan = state.getOrNull()
        error = state.isFailure
        loaded = true
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.translation_settings), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.translation_data_use), style = MaterialTheme.typography.bodyMedium)
        savedPlan?.let { plan ->
            Text(stringResource(R.string.translation_key_saved, stringResource(plan.label)))
        }
        if (error) Text(stringResource(R.string.translation_key_storage_error), color = MaterialTheme.colorScheme.error)

        OutlinedButton(onClick = { editing = true }, enabled = loaded && !working) {
            Text(stringResource(if (savedPlan == null) R.string.translation_add_key else R.string.translation_replace_key))
        }
        if (savedPlan != null || error) {
            TextButton(
                enabled = loaded && !working,
                onClick = {
                    working = true
                    scope.launch {
                        val removed = withContext(Dispatchers.IO) { runCatching { store.remove() } }
                        if (removed.isSuccess) savedPlan = null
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
        var plan by remember { mutableStateOf(savedPlan ?: DeepLPlan.FREE) }
        var saveFailed by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!working) editing = false },
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            title = { Text(stringResource(R.string.translation_key_dialog)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DeepLPlan.entries.forEach { option ->
                            FilterChip(
                                selected = plan == option,
                                onClick = { plan = option },
                                label = { Text(stringResource(option.label)) },
                                enabled = !working,
                            )
                        }
                    }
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
                    if (saveFailed) {
                        Text(stringResource(R.string.translation_key_storage_error), color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !working && EncryptedTranslationKeyStore.validKey(key.trim()),
                    onClick = {
                        val entered = key.trim()
                        val selected = plan
                        working = true
                        scope.launch {
                            val saved = withContext(Dispatchers.IO) { runCatching { store.save(entered, selected) } }
                            if (saved.isSuccess) {
                                savedPlan = selected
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

@get:StringRes
private val DeepLPlan.label: Int
    get() = when (this) {
        DeepLPlan.FREE -> R.string.translation_plan_free
        DeepLPlan.PRO -> R.string.translation_plan_pro
    }
