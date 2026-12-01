package com.johncorser.telly.features.settings

import com.johncorser.telly.features.epg.EpgFreshness
import com.johncorser.telly.features.playlist.PlaylistHealth
import com.johncorser.telly.features.playlist.PlaylistStamps
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * How the per-playlist pane and the diagnostics report word the stored
 * stamps: the last update or the typed reason it failed, and the EPG's own
 * freshness. Pure: both states come from the ONE classifier each
 * ([PlaylistHealth], [EpgFreshness]) — the `0 = never` sentinels are never
 * re-interpreted here.
 */
object PlaylistStatusText {
    fun playlist(stamps: PlaylistStamps): String =
        when (val health = PlaylistHealth.of(stamps)) {
            PlaylistHealth.NeverUpdated -> "Never updated"
            is PlaylistHealth.Updated -> "Updated ${at(health.atMs)}"
            is PlaylistHealth.Failed -> "Failed ${at(health.atMs)}: ${health.message}"
        }

    fun epg(stamps: PlaylistStamps): String =
        when (val freshness = EpgFreshness.of(stamps)) {
            EpgFreshness.NeverFetched -> "Never fetched"
            is EpgFreshness.Fresh -> "Updated ${at(freshness.atMs)}"
            is EpgFreshness.Failed -> "Failed ${at(freshness.failedAtMs)}"
        }

    private fun at(atMs: Long): String = FORMAT.format(Date(atMs))

    private val FORMAT = SimpleDateFormat("MMM d, HH:mm", Locale.US)
}
