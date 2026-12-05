package com.johncorser.telly.features.player

import com.johncorser.telly.features.player.tracks.TrackFacade
import kotlinx.coroutines.flow.StateFlow

/** Playback status exposed to the UI; [Error] carries a displayable cause. */
sealed interface PlayerState {
    data object Idle : PlayerState

    data object Buffering : PlayerState

    data object Playing : PlayerState

    /**
     * A live stream dropped, stalled or errored and the engine is re-preparing
     * it: [attempt] of [of] on the reconnect budget's backoff (the pill reads
     * "Reconnecting 2/4"). Transient — resolves to [Playing] on success or
     * [Error] once the budget is spent. Stays through the retry's own
     * buffering so the pill never flickers between attempts.
     */
    data class Reconnecting(
        val attempt: Int,
        val of: Int,
    ) : PlayerState

    /** A finite stream (archive / VOD / capture) reached its end. */
    data object Ended : PlayerState

    /** [message] is displayable ("HTTP 503", "Connection timed out"); see PlaybackFailure. */
    data class Error(
        val message: String,
    ) : PlayerState
}

/** Stream characteristics feeding the info-overlay badges (HD / FPS / MONO). */
data class VideoDetails(
    val width: Int,
    val height: Int,
    val frameRate: Float,
    val audioChannels: Int,
)

/**
 * Seam between playback logic and Media3 (see CLAUDE.md decisions log):
 * ViewModels talk to this interface only, so JVM tests inject a fake engine
 * and never touch ExoPlayer.
 */
interface PlayerEngine {
    val state: StateFlow<PlayerState>
    val video: StateFlow<VideoDetails?>

    /** True while playback is user-paused; [load] and [stop] reset it. */
    val paused: StateFlow<Boolean>

    fun load(streamUrl: String)

    fun stop()

    fun release()

    /** Multiview audio ownership: only the focused pane's engine is unmuted. */
    fun setMuted(muted: Boolean)

    /** User pause (catch-up transport ⏸); a no-op while already paused. */
    fun pause()

    /** Resumes a [pause]d stream. */
    fun resume()

    /** Current playback position (catch-up transport readout). */
    fun positionMs(): Long

    /** Absolute seek within a finite (catch-up) stream. */
    fun seekTo(positionMs: Long)

    /** Track selection + audio-sync seam (quick-bar pickers); inert by default. */
    val tracks: TrackFacade get() = TrackFacade.NONE

    /** Live Hardware/Software decoder preference; tunes apply per-channel overrides. */
    val decoders: DecoderPreferences get() = DecoderPreferences.NONE

    /**
     * Live playback statistics of the tuned stream ("Stream info" overlay +
     * the diagnostics report). Engines that collect none expose the empty
     * session, so every reader can render without a null check.
     */
    val stats: StateFlow<PlaybackSessionSummary> get() = PlaybackSessionSummary.NONE
}
