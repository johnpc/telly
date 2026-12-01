package com.johncorser.telly.features.settings

import androidx.compose.runtime.Composable

/**
 * The "Test playlist" result / diagnostics report sheet. Every line is a
 * focusable row, so the whole report scrolls with the D-pad on a TV that
 * has no clipboard consumer (activating a line does nothing; BACK closes).
 */
@Composable
internal fun SettingsScreenDiagnostics(
    model: SettingsViewModel,
    overlay: SettingsOverlay.Diagnostics,
) {
    SettingsScreenSheet(title = overlay.title) {
        SettingsScreenRows(
            rows = diagnosticsRows(overlay),
            onActivate = { model.dismissOverlay() },
        )
    }
}

/** One action row per report line, plus the share hint when it was copied. */
internal fun diagnosticsRows(overlay: SettingsOverlay.Diagnostics): List<SettingsRow> {
    val lines = overlay.lines + listOfNotNull(overlay.shareText?.let { COPIED_NOTE })
    return lines.mapIndexed { index, line -> SettingsRow.Action(id = "diagnostics:$index", title = line) }
}

internal const val COPIED_NOTE = "Copied to the clipboard and offered to share."
