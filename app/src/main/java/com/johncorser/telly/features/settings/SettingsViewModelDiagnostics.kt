package com.johncorser.telly.features.settings

import com.johncorser.telly.features.diagnostics.DiagnosticsReport
import com.johncorser.telly.features.diagnostics.PlaylistDiagnostics
import com.johncorser.telly.features.diagnostics.PlaylistTestOutcome
import com.johncorser.telly.features.playlist.PlaylistLoadResult

/**
 * The per-playlist diagnostics rows. "Test playlist" fetches + parses
 * WITHOUT importing and shows the verdict; "Copy diagnostics report" runs
 * the same probe, renders the full report, hands it to the clipboard +
 * share sheet AND shows it on screen (many TVs have no clipboard consumer,
 * so the text must be readable with the D-pad).
 */
internal fun SettingsViewModel.runDiagnosticsAction(rowId: String) {
    val item = currentDetailItem() ?: return
    when (rowId) {
        DiagnosticsRowIds.PLAYLIST_TEST -> runRefresh(rowId) { testPlaylistMessage(item) }
        DiagnosticsRowIds.PLAYLIST_DIAGNOSTICS -> runRefresh(rowId) { diagnosticsReportMessage(item) }
    }
}

/** Runs the probe, shows the result dialog, and reports the one-line outcome. */
private suspend fun SettingsViewModel.testPlaylistMessage(item: PlaylistItem): String {
    val result = diagnostics.loadPlaylist(item.url)
    showOverlay(SettingsOverlay.Diagnostics(PlaylistTestOutcome.titleOf(result), PlaylistTestOutcome.lines(result)))
    return result.failureOrNull?.let { "Playlist test failed: ${it.message()}" } ?: "Playlist test passed"
}

private suspend fun SettingsViewModel.diagnosticsReportMessage(item: PlaylistItem): String {
    val report = DiagnosticsReport.lines(reportFor(item))
    val text = report.joinToString("\n")
    showOverlay(SettingsOverlay.Diagnostics(DIAGNOSTICS_TITLE, report, shareText = text))
    callbacks.onShareDiagnostics(text)
    return "Diagnostics report copied"
}

/** Gathers the report: a fresh probe of the URL plus the stored stamps and the last session. */
internal suspend fun SettingsViewModel.reportFor(item: PlaylistItem): PlaylistDiagnostics {
    val result = diagnostics.loadPlaylist(item.url)
    return PlaylistDiagnostics(
        environment = diagnostics.environment,
        generatedAtMs = diagnostics.clock(),
        playlistName = item.name,
        sourceUrl = item.url,
        probe = result.probe,
        parse = parseOf(result),
        failure = result.failureOrNull,
        epgStatus = PlaylistStatusText.epg(item.stamps),
        playlistStatus = PlaylistStatusText.playlist(item.stamps),
        playback = diagnostics.playbackSession(),
    )
}

private fun parseOf(result: PlaylistLoadResult) =
    when (result) {
        is PlaylistLoadResult.Loaded -> result.parse
        is PlaylistLoadResult.Failed -> result.parse
    }

internal const val DIAGNOSTICS_TITLE = "Diagnostics report"
