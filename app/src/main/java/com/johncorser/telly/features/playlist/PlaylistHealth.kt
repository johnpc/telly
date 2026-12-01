package com.johncorser.telly.features.playlist

import com.johncorser.telly.core.state.StateMachine

/**
 * The persisted per-playlist stamps (Room `playlists` row): when the last
 * import landed, when the last load failed and why, plus the EPG pair the
 * freshness classifier reads. `0 = never`, interpreted ONLY by
 * [PlaylistHealth.of] / `EpgFreshness.of`.
 */
data class PlaylistStamps(
    val lastUpdatedMs: Long = 0,
    val lastFailure: String? = null,
    val lastFailedAtMs: Long = 0,
    val epgLastUpdatedMs: Long = 0,
    val epgFailedAtMs: Long = 0,
)

/** What the per-playlist settings pane says about the last update attempt. */
@StateMachine("Playlist health")
sealed interface PlaylistHealth {
    /** Imported once at add time and never refreshed/failed since, or nothing recorded. */
    data object NeverUpdated : PlaylistHealth

    data class Updated(
        val atMs: Long,
    ) : PlaylistHealth

    /** The newest attempt failed with [message] at [atMs]; [lastSuccessMs] = 0 when it never succeeded. */
    data class Failed(
        val message: String,
        val atMs: Long,
        val lastSuccessMs: Long,
    ) : PlaylistHealth

    companion object {
        fun of(stamps: PlaylistStamps): PlaylistHealth =
            when {
                stamps.lastFailure != null && stamps.lastFailedAtMs > stamps.lastUpdatedMs ->
                    Failed(stamps.lastFailure, stamps.lastFailedAtMs, stamps.lastUpdatedMs)
                stamps.lastUpdatedMs > 0 -> Updated(stamps.lastUpdatedMs)
                else -> NeverUpdated
            }
    }
}
