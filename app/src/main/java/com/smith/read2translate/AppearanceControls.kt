package com.smith.read2translate

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

@Composable
internal fun AppearanceControls(appearance: Appearance, onChange: (Appearance) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.appearance_settings), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.floating_button_size))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FloatingButtonSize.entries.forEach { size ->
                FilterChip(
                    selected = appearance.size == size,
                    onClick = { onChange(appearance.copy(size = size)) },
                    label = { Text(stringResource(size.label)) },
                )
            }
        }
        Text(stringResource(R.string.theme_setting))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach { theme ->
                FilterChip(
                    selected = appearance.theme == theme,
                    onClick = { onChange(appearance.copy(theme = theme)) },
                    label = { Text(stringResource(theme.label)) },
                )
            }
        }
    }
}
