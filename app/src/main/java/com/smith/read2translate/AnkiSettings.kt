package com.smith.read2translate

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun AnkiSettings(resumeCount: Int) {
    val context = LocalContext.current
    val cards = remember(context) { AnkiDroidCards(context.applicationContext) }
    var setup by remember(cards) { mutableStateOf<AnkiSetup?>(null) }
    var selected by remember(cards) { mutableStateOf(cards.selectedDeckId) }
    var permissionResult by remember { mutableIntStateOf(0) }
    var permissionDenied by rememberSaveable { mutableStateOf(false) }
    val requestPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        permissionDenied = !allowed
        permissionResult++
    }

    LaunchedEffect(cards, resumeCount, permissionResult) {
        setup = withContext(Dispatchers.IO) { cards.setup() }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.anki_settings), style = MaterialTheme.typography.titleMedium)
        when (val current = setup) {
            null -> Unit
            AnkiSetup.Unavailable -> Text(stringResource(R.string.anki_install))
            AnkiSetup.PermissionRequired -> {
                Button(onClick = { requestPermission.launch(AnkiDroidCards.PERMISSION) }) {
                    Text(stringResource(R.string.anki_allow))
                }
                if (permissionDenied) {
                    Text(stringResource(R.string.anki_permission_denied))
                    TextButton(onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, ("package:" + context.packageName).toUri()),
                        )
                    }) {
                        Text(stringResource(R.string.anki_open_permissions))
                    }
                }
            }
            AnkiSetup.CollectionUnavailable -> Text(stringResource(R.string.anki_collection_unavailable))
            is AnkiSetup.Decks -> {
                if (current.options.isEmpty()) {
                    Text(stringResource(R.string.anki_no_decks))
                } else {
                    AnkiDeckPicker(current.options, selected) { deck ->
                        cards.selectDeck(deck)
                        selected = deck.id
                    }
                }
            }
        }
    }
}

@Composable
private fun AnkiDeckPicker(decks: List<AnkiDeck>, selected: Long?, onSelected: (AnkiDeck) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val deckName = decks.firstOrNull { it.id == selected }?.name
    Box {
        TextButton(onClick = { expanded = true }) {
            Text(
                if (deckName == null) stringResource(R.string.anki_choose_deck)
                else stringResource(R.string.anki_selected_deck, deckName),
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            decks.forEach { deck ->
                DropdownMenuItem(text = { Text(deck.name) }, onClick = {
                    expanded = false
                    onSelected(deck)
                })
            }
        }
    }
}
