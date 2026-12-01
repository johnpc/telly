package com.johncorser.telly.features.settings

import com.johncorser.telly.core.settings.ParentalControls
import com.johncorser.telly.core.settings.SettingsRepository
import com.johncorser.telly.features.epg.EpgSource
import com.johncorser.telly.features.epg.EpgSourceStore
import com.johncorser.telly.features.playlist.PlaylistRepository
import com.johncorser.telly.features.playlist.db.ChannelEntity
import com.johncorser.telly.features.reminders.ReminderListItem
import com.johncorser.telly.features.reminders.ReminderSettingsFeed
import com.johncorser.telly.features.reminders.confirmDeleteReminderOverlay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn

/**
 * Plain JVM-testable state holder for the right-sheet settings stack. Rows
 * are rebuilt from the store + playlists on every change; row activations
 * are dispatched generically (toggle table, picker table) with the
 * leftovers in SettingsViewModelActions.kt.
 */
class SettingsViewModel(
    internal val scope: CoroutineScope,
    graph: SettingsGraph,
    internal val callbacks: SettingsCallbacks,
) {
    internal val settings: SettingsRepository = graph.settings
    internal val playlistRepository: PlaylistRepository = graph.playlists
    internal val epgSources: EpgSourceStore = graph.stores.epgSources
    internal val parental: ParentalControls = graph.parental
    internal val blocked: BlockedChannels? = graph.stores.blocked
    internal val searchHistory = graph.stores.searchHistory
    internal val updater: PlaylistUpdater = graph.actions.updater
    internal val diagnostics: SettingsDiagnostics = graph.diagnostics
    internal val changePlaylistUrl: suspend (oldUrl: String, newUrl: String) -> Boolean =
        graph.actions.changePlaylistUrl
    internal val updateEpgNow: suspend () -> Int = graph.actions.updateEpgNow
    internal val backup: SettingsBackupManager = graph.actions.backup
    internal val reminders: ReminderSettingsFeed? = graph.reminders
    internal val clearVodPositions: suspend () -> Unit = graph.actions.clearVodPositions
    internal val recordings = graph.actions.recordings

    /** The ONE app-version fact (About row + the diagnostics report header). */
    internal val versionName: String = graph.diagnostics.environment.appVersionName

    /** Bumped after actions that change derived rows (recording storage). */
    internal val refresh = MutableStateFlow(0)

    internal val mutableState = MutableStateFlow(SettingsUiState(overlay = entryGate(parental)))
    val state: StateFlow<SettingsUiState> = mutableState.asStateFlow()

    /** Manual refresh actions: the busy row + transient completion message. */
    internal val refreshStatus = MutableStateFlow(RefreshStatus())
    val refreshState: StateFlow<RefreshStatus> = refreshStatus.asStateFlow()

    val playlistItems: StateFlow<List<PlaylistItem>> = playlistItemsFlow()

    /** Custom EPG sources, in added order (Settings -> EPG -> EPG sources). */
    val epgSourceItems: StateFlow<List<EpgSource>> =
        epgSources.sources.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Scheduled reminders in air order (Settings -> Other -> Reminders). */
    val reminderItems: StateFlow<List<ReminderListItem>> =
        (reminders?.items ?: flowOf(emptyList())).stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Blocked channels (Parental controls -> Blocked channels). */
    val blockedItems: StateFlow<List<ChannelEntity>> =
        (blocked?.channels ?: flowOf(emptyList())).stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Auto-backup status (General row summary; updates as exports land). */
    private val autoBackupStatus: StateFlow<AutoBackupStatus> =
        graph.stores.autoBackup.stateIn(scope, SharingStarted.Eagerly, AutoBackupStatus())

    /** The active sheet's rows (root section list when nothing is pushed). */
    val rows: StateFlow<List<SettingsRow>> =
        combine(mutableState, playlistItems, feedItems(), rowTicks(), refreshStatus) { state, pls, feeds, _, busy ->
            activeRows(state.activePane, pls, feeds).markBusy(busy.busyRowId)
        }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** The deeper panes' live lists, joined for the rows combine above. */
    private fun feedItems() =
        combine(epgSourceItems, reminderItems, blockedItems, autoBackupStatus) { sources, rem, blockedCh, backup ->
            SettingsFeeds(sources, rem, blockedCh, backup)
        }

    /** "Require PIN for Settings": the sheet opens behind a PIN prompt (BACK leaves). */
    private fun entryGate(parental: ParentalControls): SettingsOverlay? =
        SettingsOverlay.PinVerify(PinTarget.SETTINGS).takeIf { parental.isSettingsLocked() && parental.hasPin }

    /** OK on a row. Locked rows are unfocusable and never reach this. */
    fun activate(rowId: String) {
        val toggle = SettingsToggles.byRowId[rowId]
        val picker = SettingsPickers.byRowId[rowId]
        when {
            rowId.startsWith(RowIds.SECTION_PREFIX) ->
                openSection(SettingsSection.valueOf(rowId.removePrefix(RowIds.SECTION_PREFIX)))
            rowId == RowIds.PARENTAL_MASTER -> toggleParentalMaster()
            toggle != null -> flip(toggle)
            picker != null ->
                showOverlay(
                    SettingsOverlay.Picker(picker, SettingsPickers.currentRaw(picker, settings.snapshot())),
                )
            rowId.startsWith(
                RowIds.PLAYLIST_PREFIX,
            ) -> push(SettingsPane.PlaylistDetail(rowId.removePrefix(RowIds.PLAYLIST_PREFIX)))
            rowId.startsWith(RowIds.EPG_CUSTOM_SOURCE_PREFIX) ->
                rowId.removePrefix(RowIds.EPG_CUSTOM_SOURCE_PREFIX).toLongOrNull()?.let {
                    push(SettingsPane.EpgSourceDetail(it))
                }
            rowId.startsWith(RowIds.REMINDER_PREFIX) -> confirmDeleteReminderOverlay(rowId)
            rowId.startsWith(BlockRowIds.CHANNEL_PREFIX) -> unblockChannel(rowId)
            else -> runAction(rowId)
        }
    }
}
