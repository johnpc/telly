package com.johncorser.telly

import android.util.Log
import com.johncorser.telly.core.REFRESH_LOG_TAG
import com.johncorser.telly.core.ServiceLocator
import com.johncorser.telly.core.epgRefresher
import com.johncorser.telly.core.searchHistoryStore
import com.johncorser.telly.core.settings.ParentalControls
import com.johncorser.telly.core.settings.TellySettings
import com.johncorser.telly.core.sharedBlockSession
import com.johncorser.telly.core.sharedRefreshGate
import com.johncorser.telly.features.playlist.PlaylistLoader
import com.johncorser.telly.features.playlist.PlaylistUrlChanger
import com.johncorser.telly.features.recording.RecordingSettingsHook
import com.johncorser.telly.features.recording.recordingCenter
import com.johncorser.telly.features.reminders.remindersHub
import com.johncorser.telly.features.search.SearchHistory
import com.johncorser.telly.features.settings.BlockedChannels
import com.johncorser.telly.features.settings.PlaylistKeyMigration
import com.johncorser.telly.features.settings.PlaylistUpdater
import com.johncorser.telly.features.settings.SettingsActions
import com.johncorser.telly.features.settings.SettingsBackupManager
import com.johncorser.telly.features.settings.SettingsGraph
import com.johncorser.telly.features.settings.SettingsStores

// MainActivity's settings-slice assembly (kept out of MainActivity.kt for
// the file-length gate; all logic lives in the tested settings classes).

/** Assembles the settings slice over the shared composition root. */
internal fun MainActivity.settingsGraph(loader: PlaylistLoader): SettingsGraph {
    val settings = ServiceLocator.settingsRepository(this)
    val repository = ServiceLocator.playlistRepository(this)
    return SettingsGraph(
        settings = settings,
        playlists = repository,
        parental = ParentalControls(settings, relock = sharedBlockSession::relock),
        actions =
            SettingsActions(
                updater = PlaylistUpdater(loader::load, repository, sharedRefreshGate, ServiceLocator.clock),
                updateEpgNow = {
                    // Logged so a missing "EPG updated" toast in a leg is diagnosable (#18).
                    ServiceLocator.epgRefresher(this).refreshAllNow().size.also {
                        Log.i(REFRESH_LOG_TAG, "Update EPG: $it playlist(s) refreshed")
                    }
                },
                backup = SettingsBackupManager(settings, repository, filesDir),
                changePlaylistUrl =
                    PlaylistUrlChanger(
                        loadPlaylist = loader::load,
                        repository = repository,
                        rekeySettings = { old, new -> PlaylistKeyMigration.apply(settings, old, new) },
                        rekeyEpgSources = ServiceLocator.epgSourceStore(this)::rekeyPlaylist,
                    )::change,
                clearVodPositions = { ServiceLocator.database(this).vodPositionDao().clearAll() },
                recordings = RecordingSettingsHook(ServiceLocator.recordingCenter(this)),
            ),
        diagnostics = settingsDiagnostics(loader),
        stores =
            SettingsStores(
                epgSources = ServiceLocator.epgSourceStore(this),
                blocked = BlockedChannels(ServiceLocator.database(this).channelDao()),
                autoBackup = autoBackupState(this).status,
                searchHistory =
                    SearchHistory(
                        store = ServiceLocator.searchHistoryStore(this),
                        saveEnabled = { settings.get(TellySettings.SEARCH_SAVE_HISTORY) },
                    ),
            ),
    ).apply { reminders = ServiceLocator.remindersHub(this@settingsGraph).settingsFeed }
}
