package com.johncorser.telly.features.settings

import com.johncorser.telly.core.refresh.RefreshGate
import com.johncorser.telly.features.playlist.PlaylistLoadFailure
import com.johncorser.telly.features.playlist.PlaylistLoadResult
import com.johncorser.telly.features.playlist.PlaylistRepository

/** What one "Update playlist" did — the typed reason travels, never a boolean. */
sealed interface PlaylistUpdateResult {
    data class Updated(
        val channelCount: Int,
    ) : PlaylistUpdateResult

    data class Failed(
        val failure: PlaylistLoadFailure,
    ) : PlaylistUpdateResult
}

/**
 * "Update playlist" / "Update all playlists": re-runs the wizard's fetch +
 * parse + import path for an already-stored URL. A failure leaves the
 * stored copy untouched and is RECORDED on the row (reason + stamp) so the
 * settings pane and the diagnostics report can show it later.
 */
class PlaylistUpdater(
    private val loadPlaylist: suspend (String) -> PlaylistLoadResult,
    private val repository: PlaylistRepository,
    /** Shared with the EPG refresher: imports never overlap an EPG write. */
    private val gate: RefreshGate = RefreshGate(),
    private val clock: () -> Long = { 0L },
) {
    suspend fun update(sourceUrl: String): PlaylistUpdateResult =
        gate.run("Playlist refresh", onTimeout = TIMED_OUT) {
            when (val result = loadPlaylist(sourceUrl)) {
                is PlaylistLoadResult.Loaded -> {
                    repository.add(sourceUrl, result.playlist)
                    PlaylistUpdateResult.Updated(result.playlist.channels.size)
                }
                is PlaylistLoadResult.Failed -> {
                    repository.markLoadFailed(sourceUrl, result.failure.message(), clock())
                    PlaylistUpdateResult.Failed(result.failure)
                }
            }
        }

    /** Updates every URL in order; the result per URL. */
    suspend fun updateAll(sourceUrls: List<String>): Map<String, PlaylistUpdateResult> =
        sourceUrls.associateWith { update(it) }

    /** True when the playlist was fetched and re-imported (the refresher's boolean seam). */
    suspend fun updateSucceeded(sourceUrl: String): Boolean = update(sourceUrl) is PlaylistUpdateResult.Updated

    private companion object {
        /** The gate abandoned the run: the import itself ran past its wall-time bound. */
        val TIMED_OUT: PlaylistUpdateResult =
            PlaylistUpdateResult.Failed(PlaylistLoadFailure.TimedOut(RefreshGate.TIMEOUT_MS, bytesReceived = 0))
    }
}
