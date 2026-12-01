package com.johncorser.telly.features.playlist.db

import androidx.room.Dao
import androidx.room.Query

/**
 * The playlist row's health stamp: why the newest re-load failed and when
 * ([com.johncorser.telly.features.playlist.PlaylistHealth] classifies it
 * against `lastUpdatedMs`). Its own DAO so [PlaylistDao] keeps carrying
 * only the identity/content queries.
 */
@Dao
interface PlaylistHealthDao {
    /** A failed re-load of a stored URL: the typed reason + when (the stored copy stays). */
    @Query("UPDATE playlists SET lastFailure = :failure, lastFailedAtMs = :failedAtMs WHERE url = :url")
    suspend fun markLoadFailed(
        url: String,
        failure: String,
        failedAtMs: Long,
    )
}
