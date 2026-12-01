package com.johncorser.telly.features.onboarding

import com.johncorser.telly.features.playlist.M3uPlaylist
import com.johncorser.telly.features.playlist.PlaylistLoadResult
import com.johncorser.telly.features.playlist.PlaylistRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Plain JVM-testable state holder for the add-playlist wizard. The UI feeds
 * user intents in; [state] carries the current step, drafts and errors out.
 * The playlist is persisted only when the processed step is confirmed.
 */
class AddPlaylistViewModel(
    internal val scope: CoroutineScope,
    private val loadPlaylist: suspend (String) -> PlaylistLoadResult,
    internal val repository: PlaylistRepository,
) {
    internal val mutableState = MutableStateFlow(WizardUiState())
    val state: StateFlow<WizardUiState> = mutableState.asStateFlow()
    private var loadJob: Job? = null
    internal var parsed: M3uPlaylist? = null

    /** Only the M3U path exists in this slice; other types are inert. */
    fun chooseType(type: PlaylistType) {
        if (type == PlaylistType.M3U) {
            mutableState.update { it.copy(step = WizardStep.URL_ENTRY) }
        }
    }

    /** Validates the URL (http/https only) and kicks off fetch + parse. */
    fun submitUrl() {
        if (state.value.step != WizardStep.URL_ENTRY) return
        val url = state.value.url.trim()
        if (url.toHttpUrlOrNull() == null) {
            mutableState.update { it.copy(error = WizardError.InvalidUrl) }
            return
        }
        mutableState.update { it.copy(step = WizardStep.PROCESSING, error = null) }
        loadJob = scope.launch { load(url) }
    }

    /** The loader never throws (cancellation aside): every failure arrives typed. */
    private suspend fun load(url: String) {
        when (val result = loadPlaylist(url)) {
            is PlaylistLoadResult.Loaded -> showProcessed(url, result.playlist)
            is PlaylistLoadResult.Failed ->
                mutableState.update {
                    it.copy(step = WizardStep.URL_ENTRY, error = WizardError.LoadFailed(result.failure))
                }
        }
    }

    private fun showProcessed(
        url: String,
        playlist: M3uPlaylist,
    ) {
        if (state.value.step != WizardStep.PROCESSING) return
        parsed = playlist
        mutableState.update {
            it.copy(
                step = WizardStep.PROCESSED,
                name = PlaylistSummary.suggestName(url),
                liveCount = PlaylistSummary.liveCount(playlist.channels),
                movieCount = PlaylistSummary.movieCount(playlist.channels),
                groupCount = PlaylistSummary.groupCount(playlist.channels),
            )
        }
    }

    /** Next on the processed step: forward to the EPG step (capture 13),
     * with the M3U's url-tvg pre-filled into the URL draft. */
    fun confirm() {
        if (state.value.step != WizardStep.PROCESSED) return
        val playlist = parsed ?: return
        mutableState.update {
            it.copy(step = WizardStep.EPG_URL, epgUrl = playlist.epgUrl.orEmpty(), error = null)
        }
    }

    /** BACK semantics: one step backwards; false means "leave the wizard". */
    fun back(): Boolean =
        when (state.value.step) {
            WizardStep.URL_ENTRY -> {
                mutableState.update { it.copy(step = WizardStep.TYPE_CHOOSER, error = null) }
                true
            }
            WizardStep.PROCESSING -> {
                loadJob?.cancel()
                mutableState.update { it.copy(step = WizardStep.URL_ENTRY) }
                true
            }
            WizardStep.PROCESSED -> {
                parsed = null
                mutableState.update { it.copy(step = WizardStep.URL_ENTRY) }
                true
            }
            WizardStep.EPG_URL -> {
                mutableState.update { it.copy(step = WizardStep.PROCESSED, error = null) }
                true
            }
            // The add is in flight: swallow BACK so DONE cannot land on an earlier step.
            WizardStep.SAVING -> true
            else -> false
        }
}
