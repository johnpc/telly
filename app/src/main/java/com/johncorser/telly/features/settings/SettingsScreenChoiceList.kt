package com.johncorser.telly.features.settings

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.johncorser.telly.core.ui.rememberFocusSeed

/**
 * The shared single-choice option list (settings pickers + the Channel
 * options pane's decoder/EPG-offset pickers): a blue check on the current
 * raw. The current option grabs the initial focus (see [initialFocusRaw]);
 * the seed stands the grab down once focus has landed anywhere in the list.
 */
@Composable
internal fun SettingsScreenChoiceList(
    options: List<PickerOption>,
    current: String,
    onChoose: (String) -> Unit,
) {
    val initialFocus = options.initialFocusRaw(current)
    val seed = rememberFocusSeed()
    LazyColumn(
        Modifier
            .fillMaxSize()
            .padding(vertical = 12.dp)
            .then(seed.modifier()),
    ) {
        items(options, key = { it.raw }) { option ->
            SettingsScreenRow(
                row =
                    SettingsRow.Value(
                        id = "picker:${option.raw}",
                        title = option.label,
                        selected = option.raw == current,
                    ),
                onActivate = { onChoose(option.raw) },
                modifier = Modifier.padding(horizontal = SettingsScreenDims.rowMargin),
                requestFocus = option.raw == initialFocus,
                grabYielded = seed.seeded,
            )
        }
    }
}
