package com.johncorser.telly.features.playlist

import kotlinx.coroutines.flow.Flow

/** A playlist the user added, keyed by the URL it was loaded from. */
data class StoredPlaylist(
    val sourceUrl: String,
    val playlist: M3uPlaylist,
    val name: String? = null,
    /** Last-update / last-failure / EPG stamps (settings + diagnostics read them). */
    val stamps: PlaylistStamps = PlaylistStamps(),
)

/**
 * Storage boundary for user playlists. The Room-backed implementation is
 * the production one; the in-memory one remains for fast JVM tests.
 */
interface PlaylistRepository {
    /** All stored playlists, in insertion order. */
    val playlists: Flow<List<StoredPlaylist>>

    /**
     * Adds [playlist]; re-adding the same [sourceUrl] replaces the old copy.
     * A null [name] keeps the existing name (or derives a default).
     */
    suspend fun add(
        sourceUrl: String,
        playlist: M3uPlaylist,
        name: String? = null,
    )

    /** Renames the playlist stored under [sourceUrl] (settings: rename). */
    suspend fun rename(
        sourceUrl: String,
        name: String,
    )

    /**
     * Re-keys the playlist stored under [oldUrl] to [newUrl] in place, keeping
     * its name and channels. False when [oldUrl] is unknown or [newUrl] is
     * already taken by another playlist.
     */
    suspend fun changeUrl(
        oldUrl: String,
        newUrl: String,
    ): Boolean

    /** Deletes the playlist stored under [sourceUrl] and its channels. */
    suspend fun delete(sourceUrl: String)

    /**
     * Records that re-loading [sourceUrl] failed with [failure] at [atMs]; the
     * stored copy stays. A no-op for a URL that is not stored (wizard loads).
     */
    suspend fun markLoadFailed(
        sourceUrl: String,
        failure: String,
        atMs: Long,
    )
}
