package com.johncorser.telly.features.onboarding

import com.johncorser.telly.core.state.StateMachine
import com.johncorser.telly.features.playlist.PlaylistLoadFailure

/** Wizard pages, in forward order. */
@StateMachine("Onboarding wizard")
enum class WizardStep {
    TYPE_CHOOSER,
    URL_ENTRY,
    PROCESSING,
    PROCESSED,
    EPG_URL,

    /** Done pressed on the EPG step; the playlist is being persisted (Done/BACK are inert). */
    SAVING,
    DONE,
}

/** Playlist source kinds offered by the type chooser. */
enum class PlaylistType { M3U, XTREAM_CODES, STALKER_PORTAL }

/** TV/VOD radio choice on the processed step (UI state only for now). */
enum class PlaylistKind { TV, VOD }

/** User-visible wizard failures: the URL shape, or WHY the load failed (typed). */
sealed interface WizardError {
    data object InvalidUrl : WizardError

    data class LoadFailed(
        val failure: PlaylistLoadFailure,
    ) : WizardError
}

/** Immutable snapshot of the add-playlist wizard. */
data class WizardUiState(
    val step: WizardStep = WizardStep.TYPE_CHOOSER,
    val url: String = "",
    val error: WizardError? = null,
    val name: String = "",
    val kind: PlaylistKind = PlaylistKind.TV,
    val liveCount: Int = 0,
    val movieCount: Int = 0,
    val groupCount: Int = 0,
    /** EPG step draft (capture 13): pre-filled from the M3U's url-tvg. */
    val epgUrl: String = "",
) {
    val channelCount: Int get() = liveCount + movieCount
}
