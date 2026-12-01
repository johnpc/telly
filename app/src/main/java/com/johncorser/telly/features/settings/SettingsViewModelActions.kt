package com.johncorser.telly.features.settings

import com.johncorser.telly.core.settings.TellySettings
import com.johncorser.telly.features.recording.RecordingRowIds

/**
 * Non-generic row activations: everything that is not a plain toggle or
 * picker. Split from SettingsViewModel to keep files small (CLAUDE.md gate).
 */
internal fun SettingsViewModel.runAction(rowId: String) {
    val pane = pushedPaneFor(rowId)
    if (pane != null) {
        push(pane)
        return
    }
    when (rowId) {
        RowIds.EPG_UPDATE_NOW -> runRefresh(rowId) { updateEpgMessage() }
        RowIds.EPG_ADD_SOURCE -> showOverlay(SettingsOverlay.TextEdit(rowId, title = "EPG URL", value = ""))
        RowIds.EPG_SOURCE_URL -> editEpgSourceUrlOverlay()
        RowIds.EPG_SOURCE_DELETE -> confirmDeleteEpgSourceOverlay()
        RowIds.OTHER_VOD -> push(SettingsPane.Vod)
        RowIds.VOD_CLEAR_POSITIONS -> showOverlay(SettingsOverlay.ConfirmClearVodPositions)
        else -> runGeneralAction(rowId)
    }
}

/** General/parental/about actions, with playlists as the final fallback. */
private fun SettingsViewModel.runGeneralAction(rowId: String) {
    when (rowId) {
        RowIds.USER_AGENT -> textEditOverlay(rowId, "User-Agent", settings.get(TellySettings.USER_AGENT))
        RowIds.UDP_PROXY -> textEditOverlay(rowId, "UDP proxy (address:port)", settings.get(TellySettings.UDP_PROXY))
        RowIds.BACK_UP_DATA ->
            launch {
                backup.exportLocal()
                callbacks.onExportBackup(backup.exportJson())
            }
        RowIds.RESTORE_DATA -> callbacks.onImportBackup()
        RowIds.OTHER_REMINDERS -> push(SettingsPane.Reminders)
        RowIds.PARENTAL_CHANGE_PIN -> showOverlay(SettingsOverlay.PinSetup())
        RowIds.ABOUT_PRIVACY_POLICY -> callbacks.onOpenPrivacyPolicy()
        else -> appearancePaneFor(rowId)?.let(::push) ?: runBlockedOrSearchAction(rowId)
    }
}

/** Rows that simply push a deeper sub-pane over the current sheet. */
private fun pushedPaneFor(rowId: String): SettingsPane? =
    when (rowId) {
        RowIds.EPG_SOURCES, RowIds.PLAYLIST_EPG_SOURCES -> SettingsPane.EpgSources
        RowIds.REMOTE_TV_GUIDE -> SettingsPane.RemoteTvGuide
        RowIds.REMOTE_PLAYER -> SettingsPane.RemotePlayer
        RowIds.OTHER_RECORDING -> SettingsPane.Recording
        RowIds.OTHER_SEARCH -> SettingsPane.OtherSearch
        else -> null
    }

/** Playlist-list, per-playlist and recording-pane actions. */
internal fun SettingsViewModel.runPlaylistAction(rowId: String) {
    when (rowId) {
        RowIds.ADD_PLAYLIST -> addPlaylist()
        RowIds.UPDATE_ALL_PLAYLISTS -> runRefresh(rowId) { updateAllPlaylistsMessage() }
        RowIds.PLAYLIST_UPDATE_NOW ->
            currentDetailUrl()?.let { url -> runRefresh(rowId) { updatePlaylistMessage(url) } }
        DiagnosticsRowIds.PLAYLIST_TEST, DiagnosticsRowIds.PLAYLIST_DIAGNOSTICS -> runDiagnosticsAction(rowId)
        RowIds.PLAYLIST_ENABLE -> currentDetailUrl()?.let { flip(playlistEnabledSetting(it)) }
        RowIds.PLAYLIST_DELETE -> confirmDeleteOverlay()
        RowIds.PLAYLIST_NAME -> renameOverlay()
        RecordingRowIds.DELETE_ALL -> showOverlay(SettingsOverlay.ConfirmDeleteRecordings)
        else -> runPlaylistExtrasAction(rowId)
    }
}

/** Multiple playlists are allowed; adding always opens the wizard. */
internal fun SettingsViewModel.addPlaylist() {
    callbacks.onAddPlaylist()
}

private fun SettingsViewModel.confirmDeleteOverlay() {
    val item = currentDetailItem() ?: return
    showOverlay(SettingsOverlay.ConfirmDelete(url = item.url, name = item.name))
}

private fun SettingsViewModel.renameOverlay() {
    val item = currentDetailItem() ?: return
    showOverlay(
        SettingsOverlay.TextEdit(
            rowId = RowIds.PLAYLIST_NAME,
            title = "Playlist name",
            value = item.name,
            playlistUrl = item.url,
        ),
    )
}

private fun SettingsViewModel.textEditOverlay(
    rowId: String,
    title: String,
    value: String,
) {
    showOverlay(SettingsOverlay.TextEdit(rowId = rowId, title = title, value = value))
}

internal fun SettingsViewModel.currentDetailItem(): PlaylistItem? =
    currentDetailUrl()?.let { url -> playlistItems.value.firstOrNull { it.url == url } }
